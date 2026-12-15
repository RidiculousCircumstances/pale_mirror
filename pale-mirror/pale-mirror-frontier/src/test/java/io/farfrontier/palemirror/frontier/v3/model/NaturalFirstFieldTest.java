package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.persistence.LandUseOwnerCodec;
import io.farfrontier.palemirror.frontier.v3.persistence.LandSurveyArchive;
import io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.LandUseOwnerState;
import io.farfrontier.palemirror.frontier.v3.worldgen.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NaturalFirstFieldTest {
    @Test void foliageAcrossBothTownsBecomesExplicitSiteWorkAndSurvivesExactRecovery() {
        var state=world(new SurfaceClimate("test:plain",700,700,true,false),true);
        var cleared=InitialPavingPreparation.clearance(state.bootstrap());assertFalse(cleared.isEmpty());
        var plan=FrontierGrayboxPlan.compileStableStructuralBaseline(state);
        assertTrue(FrontierRouteNetwork.surfaceCells(state.bootstrap()).isEmpty(),
                "native initial waypoints reuse admitted town paving instead of widening into unprepared terrain");
        var checkedOwners=new HashSet<SubjectId>();
        for(var point:cleared) {
            assertTrue(plan.cells().get(point).material().emptySpace(),"road geometry must have a real owned AIR postimage: "+point);
            var cell=plan.cells().get(point);
            if(checkedOwners.add(cell.ownerId()))
                assertEquals(cell,FrontierGrayboxPlan.intactSemanticCell(state.bootstrap(),state.hiveColony(),cell.ownerId(),point),
                        "physical composition and observed intact ownership must resolve the same cell");
            assertEquals("minecraft:acacia_leaves",state.bootstrap().terrain().surveyedTerrain().orElseThrow().cellAt(point)
                    .orElseThrow().observedState().orElseThrow().kind());
        }
        assertTrue(state.bootstrap().settlements().stream().flatMap(home->home.structures().stream())
                .map(building->io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingSitePlan.compile(state.bootstrap().terrain(),building))
                .anyMatch(site->site.removedBlocks()>0),"building volumes also retain their exact foliage work");
        var codec=new FrontierWorldStateCodec();var restored=codec.decode(codec.encode(state));assertEquals(state,restored);
        assertEquals(InitialSitePreparation.VANILLA_VEGETATION_V1,restored.bootstrap().terrain().preparation());
        assertTrue(state.forest().treeDirectory().isEmpty());assertTrue(state.siteUses().grants().isEmpty());
    }
    @Test void initialConnectivityUsesTheSharedWalkingProofAndRefusesAnUnknownSeamWithoutGrantingTransport() {
        var state=world(new SurfaceClimate("test:plain",700,700,true,false));
        var endpoints = state.bootstrap().settlements().stream().map(home -> state.inventory().containers()
                .get(FrontierWorldState.depotId(home.id())).storage().orElseThrow().endpoint()).toList();
        var knowledge = ShipmentEndpointComposition.knowledge(state, endpoints)
                .forProfile(io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile.VILLAGER);
        var proof = knowledge.plannedItinerary(endpoints.getFirst().station(), endpoints.getLast().station());
        assertTrue(proof.edges()>0);assertTrue(state.shipments().shipments().isEmpty());
        var survey=state.bootstrap().terrain().surveyedTerrain().orElseThrow();var data=survey.data();
        var homes=state.bootstrap().ruleset().worldLayout().settlements();var from=homes.getFirst();var to=homes.getLast();
        boolean splitX=Math.abs(from.x()-to.x())>=Math.abs(from.z()-to.z());
        int seam=Math.floorDiv(splitX?(from.x()+to.x())/2:(from.z()+to.z())/2,16);
        var tiles=new HashMap<>(data.tiles());tiles.keySet().removeIf(region -> (splitX?region.x():region.z())==seam);
        var separated=new WorldTerrainSurvey(survey.producer(),survey.worldId(),survey.seed(),survey.generationSha256(),
                new SurveyedTerrain(data.minY(),data.maxY(),data.palette(),data.climates(),tiles));
        var disconnected=FrontierWorldState.initial(FrontierBootstrapper.create(state.bootstrap().worldId(),140,
                state.bootstrap().ruleset(),TerrainSurfacePlan.surveyed(separated)));
        var unavailable=assertThrows(io.farfrontier.palemirror.frontier.v3.model.navigation.KnownPedestrianNavigation.RouteUnavailable.class,
                () -> ShipmentEndpointComposition.knowledge(disconnected, endpoints)
                        .forProfile(io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile.VILLAGER)
                        .plannedItinerary(endpoints.getFirst().station(), endpoints.getLast().station()));
        assertEquals(io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.UNKNOWN_GEOMETRY,unavailable.status());
        assertTrue(disconnected.shipments().shipments().isEmpty());assertTrue(disconnected.siteUses().grants().isEmpty());
    }
    @Test void naturalGenesisIssuesOnlyDeclaredPublicStocksWithoutTheGrayboxSupplierDemonstration() {
        var state=world(new SurfaceClimate("test:plain",700,700,true,false));
        for(var home:state.bootstrap().settlements()) {
            var declared=new TreeMap<String,Integer>();
            state.bootstrap().ruleset().initialSettlementStocks().stream().filter(stock -> stock.settlementId().equals(home.id()))
                    .forEach(stock -> declared.merge(stock.itemKind(),stock.quantity(),Math::addExact));
            var issued=new TreeMap<String,Integer>();
            state.inventory().fungibleResources().lots().values().stream().filter(lot -> lot.economicOwnerId().equals(home.id()))
                    .forEach(lot -> issued.merge(lot.itemKind(),lot.quantity(),Math::addExact));
            assertEquals(declared,issued,"native towns receive their declared finite starter stocks, without an index-based grain/bread role");
        }
    }
    @Test void forestProtectionUsesAKnownSourceInsteadOfInventingSupportInTheUnsurveyedPartOfAClaim() {
        var initial=world(new SurfaceClimate("test:plain",700,700,true,false));var home=new SubjectId("settlement:1");
        var id=new SubjectId("test:partially-surveyed-forest");var origin=new BlockPosition(3440,64,2224);
        var area=new SiteUseState.Area(id,SiteUseState.Kind.FORESTRY,
                new BlockVolume(new BlockPosition(3440,-64,2224),new BlockPosition(4200,319,2900)),Set.of(home));
        var rights=new SiteUseState(0,Map.of(id,area),Map.of()).admit(new SiteUseState.Operation(SiteUseState.Kind.FORESTRY,id),id,home);
        var state=initial.withChanges(FrontierWorldStateUpdate.begin().siteUses(rights));
        assertTrue(state.bootstrap().terrain().knownSupportYAt(4073,2562).isEmpty());
        assertTrue(io.farfrontier.palemirror.frontier.v3.model.security.ProtectionObligations.read(state,home).stream()
                .noneMatch(target -> target.kind()==io.farfrontier.palemirror.frontier.v3.model.security.ProtectedTarget.Kind.FOREST_AREA),
                "title alone supplies neither biological sources nor an invented watch surface");
        var tree=new TreeDescriptor(new TreeId(UUID.fromString("00000000-0000-0000-0000-000000000142")),1,
                "minecraft:tree_feature","minecraft:oak",origin,TreeBlocks.capture(origin,Map.of(
                        origin,new BlockExtraction.Block("minecraft:oak_log",Map.of("axis","y")))));
        var observed=ForestObservation.apply(state,new ForestObservation.Generated(state.bootstrap().ruleset().contentSha256(),List.of(tree)),1);
        var target=io.farfrontier.palemirror.frontier.v3.model.security.ProtectionObligations.read(observed,home).stream()
                .filter(value -> value.kind()==io.farfrontier.palemirror.frontier.v3.model.security.ProtectedTarget.Kind.FOREST_AREA).findFirst().orElseThrow();
        assertEquals(id,target.id());assertEquals(SurfaceAnchor.at(origin.x(),63,origin.z()),target.observationAnchor());
        assertEquals(state.inventory(),observed.inventory(),"knowledge and protection never manufacture material stock");
    }
    @Test void scoutWaitsForAnUnsurveyedCircuitWithoutAcquiringExecutionOrMoving() {
        var state=world(new SurfaceClimate("test:plain",700,700,true,false));
        var scout=state.bootstrap().hive().bioforms().stream().filter(Bioform::isScout).findFirst().orElseThrow();
        var action=io.farfrontier.palemirror.frontier.v3.process.HiveScoutPatrolProcess.patrol(scout.id(),1,1600);
        var before=state.actorLocations().get(scout.id());
        var events=assertDoesNotThrow(()->io.farfrontier.palemirror.frontier.v3.process.HiveScoutPatrolProcess.plan(state,action));
        assertTrue(events.stream().noneMatch(event->event.payload() instanceof ScoutPatrolStarted || event.payload() instanceof ScoutPatrolAdvanced));
        assertEquals(1,events.size());assertInstanceOf(io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect.Created.class,events.getFirst().payload());
        assertEquals(before,state.actorLocations().get(scout.id()));
        assertTrue(io.farfrontier.palemirror.frontier.v3.process.HiveScoutPatrolProcess.active(state,scout.id()).isEmpty());
    }

    static FrontierWorldState world(SurfaceClimate climate) {
        return world(climate,false);
    }
    private static FrontierWorldState world(SurfaceClimate climate,boolean foliage) {
        var rules=FrontierRulesets.installed("frontier-v3-natural-world-r39");
        var world=new WorldId("frontier:first-field");
        var areas=NaturalPreparationAreas.compile(rules.worldLayout().bounds(),rules.worldLayout().settlements(),
                rules.genesis().hiveAnchors(),rules.genesis().natural().orElseThrow());
        int bands=foliage?4:3;
        int[] starts=new int[257];short[] ends=new short[256*bands],cells=new short[256*bands],ground=new short[256],climates=new short[256];
        for(int c=0;c<256;c++){
            int offset=c*bands;starts[c]=offset;ends[offset]=63;ends[offset+1]=64;cells[offset+1]=1;ground[c]=63;
            if(foliage){ends[offset+2]=66;cells[offset+2]=3;}
            ends[offset+bands-1]=320;cells[offset+bands-1]=2;
        }
        starts[256]=ends.length;
        var tile=new SurveyedTerrain.Tile(55,320,starts,ends,cells,ground,climates);
        var tiles=new HashMap<Region,SurveyedTerrain.Tile>();for(var area:areas)tiles.put(area,tile);
        var palette=List.of(new NavigationCell(NavigationShape.FULL,true,Optional.of(new NavigationBlockState("minecraft:stone",Map.of()))),
                new NavigationCell(NavigationShape.FULL,true,Optional.of(new NavigationBlockState("minecraft:grass_block",Map.of("snowy","false")))),
                new NavigationCell(NavigationShape.EMPTY,true,Optional.of(new NavigationBlockState("minecraft:air",Map.of()))),
                new NavigationCell(NavigationShape.FULL,true,Optional.of(new NavigationBlockState("minecraft:acacia_leaves",Map.of("distance","1","persistent","false","waterlogged","false")))));
        var survey=new WorldTerrainSurvey(WorldTerrainSurvey.Producer.NATIVE_GENERATOR,world,140,"a".repeat(64),
                new SurveyedTerrain(-64,320,palette,List.of(climate),tiles));
        return FrontierWorldState.initial(FrontierBootstrapper.create(world,140,rules,TerrainSurfacePlan.surveyed(survey)));
    }
    @Test void firstFieldUsesARealFarmApproachAndRetainsUnpreparedSoilAndExactFacilityThroughRecovery() {
        var state=world(new SurfaceClimate("test:arbitrary_name",700,700,true,false));
        var home=new SubjectId("settlement:1");assertTrue(state.resourceSiteDescriptors().isEmpty());
        assertTrue(CultivationEconomicEvaluation.evaluate(state,home,0).isPresent(),"the economic owner can evaluate undeveloped land without an invented starter field");
        assertTrue(state.resourceSiteDescriptors().isEmpty(),"a hypothetical option does not create production");
        var survey=FieldDevelopmentLand.survey(state,home,List.of(),8);
        assertEquals(8,survey.cells().size());
        var farm=FrontierWorldStateSupport.settlement(state.bootstrap(),home).structures().stream().filter(b->b.id().equals(survey.facilityId())).findFirst().orElseThrow();
        assertEquals(StructureKind.FARM,farm.kind());assertFalse(FrontierTraversalPlan.facilityPorts(farm).isEmpty());
        var result=FieldLandAdmission.admit(state,state.resourceSites(),home,List.of(),survey,state.bootstrap().ruleset().fields().cultivation().orElseThrow());
        assertEquals(1,result.declared().size());var site=result.sites().declarations().get(result.declared().getFirst());
        assertEquals(farm.id(),site.facilityId());assertEquals(home,site.settlementId());
        var cycle=result.sites().cycle(site.id());assertEquals(8,cycle.layout().cells().size());
        assertTrue(cycle.layout().cells().stream().map(cell->cycle.cell(cell.id())).allMatch(cell->cell.soil().untilled() && cell.crop()==ResourceFieldCycle.Crop.ABSENT));
        var changed=state.withChanges(FrontierWorldStateUpdate.begin().resourceSites(result.sites()).siteUses(result.rights()));
        assertThrows(IllegalArgumentException.class,()->survey.require(changed,home,List.of()));
        var codec=new FrontierWorldStateCodec();assertEquals(changed,codec.decode(codec.encode(changed)));
    }
    @Test void firstFieldCanReachSurveyedSoilPastANearbyProtectedParcel() {
        var state = world(new SurfaceClimate("test:plain", 700, 700, true, false));
        var home = state.bootstrap().settlements().getFirst();
        var farm = home.structures().stream().filter(value -> value.kind() == StructureKind.FARM).findFirst().orElseThrow();
        var approaches = FrontierTraversalPlan.facilityPorts(farm).stream().flatMap(port -> port.exteriorApproach().stream()).toList();
        int x = approaches.stream().mapToInt(SurfaceAnchor::x).min().orElseThrow() - 132;
        int z = approaches.getFirst().z();
        var id = new SubjectId("test:far-cropland");
        var area = new SiteUseState.Area(id, SiteUseState.Kind.CULTIVATION,
                new BlockVolume(new BlockPosition(x - 3, 63, z - 3), new BlockPosition(x, 64, z + 3)), Set.of(home.id()));
        var near = new SubjectId("test:protected-cropland");
        var centre = approaches.getFirst().support();
        var protectedArea = new SiteUseState.Area(near, SiteUseState.Kind.CULTIVATION,
                new BlockVolume(centre.offset(-95, -32, -95), centre.offset(95, 32, 95)), Set.of(home.id()));
        var rights = new SiteUseState(0, Map.of(id, area, near, protectedArea), Map.of());
        var protectedColumns = new ArrayList<BlockPosition>();
        for (int dx = -95; dx <= 95; dx++)
            for (int dz = -95; dz <= 95; dz++) protectedColumns.add(centre.offset(dx, 0, dz));
        var input = new FieldDevelopmentLand.Input(state, state.resourceSites(), rights, RegionalColumnSet.fromPositions(protectedColumns));
        var survey = FieldDevelopmentLand.survey(input, home.id(), List.of(), 8);
        assertTrue(survey.searchObservation().sampled()>65_536,"nearby unavailable land must not permanently hide the later parcel behind a repeated sampling prefix");
        assertFalse(survey.searchObservation().surveyLimitReached());
        var admitted = FieldLandAdmission.admit(input, state.resourceSites(), home.id(), ResourceSiteKind.WHEAT_FIELD, List.of(), survey,
                state.bootstrap().ruleset().fields().cultivation().orElseThrow());
        assertFalse(admitted.declared().isEmpty(), "search must find usable soil beyond a closer parcel that cannot be cultivated");
        var field = admitted.sites().cycle(admitted.declared().getFirst());
        assertTrue(field.layout().cells().stream().allMatch(cell -> area.extent().contains(cell.crop())));
        assertTrue(field.layout().cells().stream().allMatch(cell -> field.cell(cell.id()).crop() == ResourceFieldCycle.Crop.ABSENT));
    }
    @Test void extraNativeSurveyRecoversClimateAndMineralProspectsWithoutChangingGenesisOrGrantingLand() {
        var state = world(new SurfaceClimate("test:plain", 700, 700, true, false));
        var bootstrap = state.bootstrap();
        var home = bootstrap.settlements().getFirst().id();
        var baseline = bootstrap.terrain().surveyedTerrain().orElseThrow().data();
        var example = baseline.tiles().values().iterator().next();
        int baseX = (bootstrap.bounds().minX() + 15) >> 4;
        int baseZ = (bootstrap.bounds().minZ() + 15) >> 4;
        var region = java.util.stream.IntStream.range(baseX, baseX + 32).mapToObj(x -> new Region(x, baseZ))
                .filter(candidate -> !baseline.tiles().containsKey(candidate)).findFirst().orElseThrow();
        int x = region.x() * 16, z = region.z() * 16;
        var crop = new BlockPosition(x, 64, z);
        var terrain = new SurveyedTerrain(baseline.minY(), baseline.maxY(), baseline.palette(), baseline.climates(), Map.of(region, example));
        assertEquals(0, FieldAgronomy.yield(bootstrap, ResourceSiteKind.WHEAT_FIELD, crop));
        assertTrue(FieldAgronomy.admitsProspectedLand(bootstrap, terrain));
        var volume = new BlockVolume(new BlockPosition(x, baseline.minY(), z), new BlockPosition(x + 15, baseline.maxY() - 1, z + 15));
        var start = new LandUseOwnerState(
                new CanonicalOwnerId(bootstrap.worldId(),
                        CanonicalOwnerId.Kind.LAND_USE, new SubjectId("world:land")),
                state.siteUses());
        var area = new SiteUseState.Area(new SubjectId("natural:scouted-cultivation"), SiteUseState.Kind.CULTIVATION, volume, Set.of(home));
        var event = new LandUseOwnerState.Discover(home, area, Optional.of(terrain));
        var codec = LandUseOwnerCodec.discovery(event);
        var admitted = LandUseOwnerCodec.change(codec).apply(start);
        var firstRelease = codec.clone();
        firstRelease[0] = 1;
        assertEquals(admitted, LandUseOwnerCodec.change(firstRelease).apply(start));
        var recovered = LandUseOwnerCodec.snapshot(
                LandUseOwnerCodec.snapshot(admitted));
        assertTrue(recovered.rights().grants().isEmpty());
        assertFalse(bootstrap.terrain().surveyedTerrain().orElseThrow().tiles().containsKey(region));
        assertTrue(FieldAgronomy.yield(bootstrap, ResourceSiteKind.WHEAT_FIELD, crop, recovered.surveys()) > 0);
        assertTrue(FieldAgronomy.growthStagesBetween(bootstrap, crop, 0, 24_000, recovered.surveys()) > 0);
        if (bootstrap.ruleset().extraction().nativeSources().isPresent()) {
            String output = "minecraft:cobblestone";
            assertTrue(NativeMineralProspects.hasRequestedMineral(bootstrap, terrain, Set.of(output)));
            var mine = new SiteUseState.Area(new SubjectId("natural:scouted-extraction"), SiteUseState.Kind.EXTRACTION, volume, Set.of(home));
            var rights = recovered.rights().discover(mine, home);
            assertTrue(NativeMineralProspects.supplemented(bootstrap, rights, home, Set.of(output), recovered.surveys()).next()
                    .stream().anyMatch(prospect -> mine.extent().contains(prospect.source())));
        }
    }
    @Test void surveyOfAdditionalTownsSurvivesRecoveryBeyondFormerSharedLimit(
            @org.junit.jupiter.api.io.TempDir java.nio.file.Path directory) throws Exception {
        var start = world(new SurfaceClimate("test:plain", 700, 700, true, false));
        var bootstrap = start.bootstrap();
        var data = bootstrap.terrain().surveyedTerrain().orElseThrow().data();
        var tile = data.tiles().values().iterator().next();
        var land = new LandUseOwnerState(new CanonicalOwnerId(bootstrap.worldId(),
                CanonicalOwnerId.Kind.LAND_USE, new SubjectId("world:land")), new SiteUseState(0, Map.of(), Map.of()));
        for (int index = 0; index < 194; index++) {
            var region = new Region(index, 0);
            int x = index * 16;
            var home = bootstrap.settlements().get(index % 2).id();
            var terrain = new SurveyedTerrain(data.minY(), data.maxY(), data.palette(), data.climates(), Map.of(region, tile));
            var kind = index % 2 == 0 ? SiteUseState.Kind.CULTIVATION : SiteUseState.Kind.EXTRACTION;
            var area = new SiteUseState.Area(new SubjectId("land:sample-" + index), kind,
                    new BlockVolume(new BlockPosition(x, data.minY(), 0), new BlockPosition(x + 15, data.maxY() - 1, 15)), Set.of(home));
            land = new LandUseOwnerState.Discover(home, area, Optional.of(terrain)).apply(land);
            if (index == 0) land = new LandUseOwnerState.Admit(home, Map.of(
                    new SiteUseState.Operation(kind, new SubjectId("field:first")), Set.of(area.id()))).apply(land);
        }
        var archive = new LandSurveyArchive(directory);
        byte[] checkpoint = LandUseOwnerCodec.snapshot(land, archive);
        var resumed = LandUseOwnerCodec.snapshot(checkpoint, new LandSurveyArchive(directory));
        assertEquals(land, resumed);
        var lost = resumed.surveys().get(new Region(193, 0));
        java.nio.file.Files.delete(directory.resolve(lost.sha256()));
        assertThrows(IllegalArgumentException.class, () -> LandUseOwnerCodec.snapshot(checkpoint, new LandSurveyArchive(directory)));
    }
    @Test void nativeForestKnowledgeDoesNotGrantLandAndSelectionRetainsAnExclusiveRecoverableRight() {
        var initial=world(new SurfaceClimate("test:plain",700,700,true,false));
        var home=new SubjectId("settlement:1");var other=new SubjectId("settlement:2");
        assertTrue(ForestryStockDemand.enabled(initial,home));
        assertTrue(ForestKnowledge.knownBy(initial,home).isEmpty(),"surveyed land is not a biological tree declaration");
        assertTrue(initial.siteUses().grants().isEmpty());
        var config=io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition.configuration(initial.bootstrap());
        assertEquals(2,config.initialSchedules().stream().filter(action->action.kind().equals(ForestryContinuation.REVIEW)).count());
        var origin=new BlockPosition(3440,64,2224);
        var logs=Map.of(origin,new BlockExtraction.Block("minecraft:acacia_log",Map.of("axis","y")),
                origin.offset(0,1,0),new BlockExtraction.Block("minecraft:acacia_log",Map.of("axis","y")));
        var tree=new TreeDescriptor(new TreeId(UUID.fromString("00000000-0000-0000-0000-000000000140")),1,
                "minecraft:tree_feature","minecraft:acacia",origin,TreeBlocks.capture(origin,logs));
        var state=ForestObservation.apply(initial,new ForestObservation.Generated(initial.bootstrap().ruleset().contentSha256(),List.of(tree)),1);
        var header=ForestKnowledge.knownBy(state,home).stream().filter(value->value.tree().matches(tree)).findFirst().orElseThrow();
        assertTrue(ForestKnowledge.knownBy(state,other).isEmpty(),"distant settlement does not acquire exact local source knowledge from technical world capture");
        assertTrue(ForestryLandAdmission.prospective(state,other,header).isEmpty(),"an unclaimed distant parcel is not a local source grant");
        var seeded=FrontierWorldState.initial(initial.bootstrap(),state.forest());
        assertEquals(state,seeded,"initial captured knowledge grants neither resources nor rights");
        var seededConfig=io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldConfigurationFactory.create(initial.bootstrap(),state.forest());
        assertEquals(seeded,seededConfig.initialState());
        assertEquals(initial.inventory(),seeded.inventory());
        var source=state.forest().require(TreeReference.declaredBy(tree));
        var depleted=state.forest().replace(source,source.without(0));
        assertThrows(IllegalArgumentException.class,()->FrontierWorldState.initial(initial.bootstrap(),depleted));
        assertTrue(state.siteUses().grants().isEmpty(),"knowledge ingress grants no operating title");
        var rights=ForestryLandAdmission.prospective(state,home,header).orElseThrow();
        var use=ForestryLandAdmission.grant(rights,home,header);
        var target=new ForestryWork.Target(header.tree(),1,SurfaceAnchor.at(3441,63,2224),2,header.operation(),use);
        assertEquals(rights,ForestryLandAdmission.require(state,home,target));
        var changed=state.withChanges(FrontierWorldStateUpdate.begin().siteUses(rights));
        var codec=new FrontierWorldStateCodec();assertEquals(changed,codec.decode(codec.encode(changed)));
        assertEquals(rights,ForestryLandAdmission.require(changed,home,target));
        assertTrue(ForestryLandAdmission.prospective(changed,other,header).isEmpty(),"foreign knowledge cannot bypass an operating title");
        var stale=new SiteUseState.Grant(use.area(),use.kind(),home,use.generation()+1);
        assertThrows(IllegalArgumentException.class,()->ForestryLandAdmission.require(state,home,
                new ForestryWork.Target(target.tree(),1,target.station(),2,target.operation(),stale)));
        var work=state.bootstrap().ruleset().workCatalog().require("minecraft:acacia_log",WorkOperation.EXTRACT);
        assertTrue(work.workUnits()>0,"native species must resolve through the existing work catalogue");
        var border=origin.offset(15,0,0);
        var crossing=new TreeDescriptor(new TreeId(UUID.fromString("00000000-0000-0000-0000-000000000141")),1,
                "minecraft:tree_feature","minecraft:oak",border,TreeBlocks.capture(border,Map.of(
                    border,new BlockExtraction.Block("minecraft:oak_log",Map.of("axis","y")),
                    border.offset(2,0,0),new BlockExtraction.Block("minecraft:oak_log",Map.of("axis","y")))));
        var extended=ForestObservation.apply(changed,new ForestObservation.Generated(changed.bootstrap().ruleset().contentSha256(),List.of(crossing)),2);
        var crossHeader=ForestKnowledge.knownBy(extended,home).stream().filter(value->value.tree().matches(crossing)).findFirst().orElseThrow();
        assertTrue(ForestryLandAdmission.prospective(extended,home,crossHeader).isEmpty(),"an existing grant cannot spend another parcel for a border tree");
    }
    @Test void dryOrFrozenClimateDoesNotBecomeCultivableThroughABiomeNameOrUniformFallback() {
        var dry=world(new SurfaceClimate("minecraft:plains",1200,0,false,false));
        assertTrue(FieldDevelopmentLand.survey(dry,new SubjectId("settlement:1"),List.of(),8).cells().isEmpty());
        var cold=world(new SurfaceClimate("test:fertile",700,700,true,true));
        assertTrue(FieldDevelopmentLand.survey(cold,new SubjectId("settlement:1"),List.of(),8).cells().isEmpty());
        assertEquals(0,FieldAgronomy.yield(cold.bootstrap(),new BlockPosition(3584,64,2304)));
        assertEquals(0,FieldAgronomy.yield(cold.bootstrap(),new BlockPosition(3584,65,2304)),"wrong ground elevation has no climate proof");
    }
}
