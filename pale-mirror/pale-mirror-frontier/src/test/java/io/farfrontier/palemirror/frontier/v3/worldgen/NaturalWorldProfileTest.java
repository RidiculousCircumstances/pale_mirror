package io.farfrontier.palemirror.frontier.v3.worldgen;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import io.farfrontier.palemirror.frontier.v3.model.geometry.BlockVolume;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.security.ProtectionObligations;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class NaturalWorldProfileTest {
    @Test void sterileProfileVersionsPlantPreparationWithoutChangingEarlierProfiles() {
        var old=FrontierRulesets.installed("frontier-v3-natural-world-r39");
        var fixed=FrontierRulesets.installed("frontier-v3-natural-world-r40");
        assertEquals(InitialSitePreparation.VANILLA_VEGETATION_V1,old.genesis().sitePreparation());
        assertEquals(InitialSitePreparation.VANILLA_VEGETATION_V2,fixed.genesis().sitePreparation());
        assertEquals(old.worldLayout(),fixed.worldLayout());
        assertEquals(old.production(),fixed.production());assertEquals(old.initialSettlementStocks(),fixed.initialSettlementStocks());
        assertNotEquals(old.contentSha256(),fixed.contentSha256());
        assertEquals(InitialSitePreparation.VANILLA_VEGETATION_V2,InitialSitePreparation.require(4));
    }

    @Test void deeperThreeTownSurveyPreservesSitesAndEconomicRules() {
        var old = FrontierRulesets.installed("frontier-v3-natural-three-r43");
        var deeper = FrontierRulesets.installed("frontier-v3-natural-three-r44");
        var before = old.genesis().natural().orElseThrow();
        var after = deeper.genesis().natural().orElseThrow();
        assertEquals(8, before.depthBelowGround());
        assertEquals(32, after.depthBelowGround());
        assertEquals(old.worldLayout(), deeper.worldLayout());
        assertEquals(old.genesis().foundingResidents(), deeper.genesis().foundingResidents());
        assertEquals(before.connections(3), after.connections(3));
        assertEquals(NaturalPreparationAreas.compile(old.worldLayout().bounds(), old.worldLayout().settlements(),
                old.genesis().hiveAnchors(), before),
                NaturalPreparationAreas.compile(deeper.worldLayout().bounds(), deeper.worldLayout().settlements(),
                        deeper.genesis().hiveAnchors(), after));
        assertEquals(old.production(), deeper.production());
        assertEquals(old.extraction(), deeper.extraction());
        assertEquals(old.forestry(), deeper.forestry());
        assertEquals(old.fields(), deeper.fields());
        assertEquals(old.tools(), deeper.tools());
        assertEquals(old.goodsTrade(), deeper.goodsTrade());
        assertEquals(old.initialSettlementStocks(), deeper.initialSettlementStocks());
        assertEquals(old.workCatalog(), deeper.workCatalog());
        assertEquals(old.labour(), deeper.labour());
        assertEquals(old.residentLife(), deeper.residentLife());
        assertEquals(old.expedition(), deeper.expedition());
        assertNotEquals(old.contentSha256(), deeper.contentSha256());
    }

    @Test void initialNaturalWorldHasNoInventedReadyFieldsQuarriesOrAuthoredTrees() {
        var rules=FrontierRulesets.installed("frontier-v3-natural-world-r39");
        var areas=NaturalPreparationAreas.compile(rules.worldLayout().bounds(),rules.worldLayout().settlements(),
                rules.genesis().hiveAnchors(),rules.genesis().natural().orElseThrow());
        int[] starts=new int[257];short[] ends=new short[512],ids=new short[512],ground=new short[256];
        for(int c=0;c<256;c++){starts[c]=c*2;ends[c*2]=64;ends[c*2+1]=320;ids[c*2+1]=1;ground[c]=63;}
        starts[256]=512;
        var tile=new SurveyedTerrain.Tile(55,320,starts,ends,ids,ground);
        var tiles=new java.util.HashMap<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region,SurveyedTerrain.Tile>();
        for(var area:areas)tiles.put(area,tile);
        var palette=List.of(
                new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell(io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationShape.FULL,true,
                        Optional.of(new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationBlockState("minecraft:stone",Map.of()))),
                new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell(io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationShape.EMPTY,true,
                        Optional.of(new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationBlockState("minecraft:air",Map.of()))));
        var world=new io.farfrontier.palemirror.frontier.v3.api.WorldId("frontier:natural-test");
        var survey=new WorldTerrainSurvey(WorldTerrainSurvey.Producer.NATIVE_GENERATOR,world,140,"a".repeat(64),
                new SurveyedTerrain(-64,320,palette,tiles));
        var bootstrap=FrontierBootstrapper.create(world,140,rules,TerrainSurfacePlan.surveyed(survey));
        var state=FrontierWorldState.initial(bootstrap);
        assertTrue(FrontierResourceSitePlan.compile(bootstrap).isEmpty());
        assertTrue(state.resourceSites().declarations().isEmpty());
        assertTrue(GrayboxQuarryPlan.producerSettlements(bootstrap).isEmpty());
        assertTrue(GrayboxNaturalGeology.compile(bootstrap).isEmpty());
        {
        // Knowledge and a nominal operating right are different dependencies.
        var home = bootstrap.settlements().getFirst(); int radius = rules.genesis().natural().orElseThrow().settlementSurveyRadius();
        var origin = new BlockPosition(home.anchor().x()+radius-24,64,home.anchor().z()+radius-24);
        assertTrue(bootstrap.terrain().knownSupportYAt(origin.x(),origin.z()).isPresent());
        var areaId = new SubjectId("a:protection-knowledge");
        var area = new SiteUseState.Area(areaId,SiteUseState.Kind.FORESTRY,
                new BlockVolume(origin.offset(-4,-1,-4),origin.offset(4,8,4)),Set.of(home.id()));
        var declaredAreas = new HashMap<>(state.siteUses().areas()); declaredAreas.put(areaId,area);
        var declared = state.withChanges(FrontierWorldStateUpdate.begin().siteUses(new SiteUseState(state.siteUses().revision()+1,
                declaredAreas,state.siteUses().grants(),state.siteUses().operations())));
        var absent = ForestKnowledge.prepareKnownBy(declared,home.id()); assertTrue(absent.headers().isEmpty());
        var log = new io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction.Block("minecraft:oak_log",Map.of("axis","y"));
        var tree = new TreeDescriptor(new TreeId(UUID.fromString("4a68122e-55bc-49b4-94c6-3602694a95c4")),1,"minecraft:tree_feature","minecraft:oak",origin,
                TreeBlocks.capture(origin,Map.of(origin,log,origin.offset(0,1,0),log)));
        var captured = declared.withChanges(FrontierWorldStateUpdate.begin().forest(declared.forest().admit(tree)));
        assertFalse(absent.current(captured,home.id()),"new local capture changes an absence proof");
        var genesis = new io.farfrontier.palemirror.frontier.v3.persistence.FrontierGenesisCodec.Image(bootstrap, captured.forest());
        assertEquals(genesis, io.farfrontier.palemirror.frontier.v3.persistence.FrontierGenesisCodec.decode(
                io.farfrontier.palemirror.frontier.v3.persistence.FrontierGenesisCodec.encode(genesis)));
        var changedTree = ForestTree.initial(tree).without(0);
        var progressed = new ForestState(Map.of(tree.owningRegion(), Map.of(tree.id(), changedTree)));
        assertThrows(IllegalArgumentException.class, () -> new io.farfrontier.palemirror.frontier.v3.persistence.FrontierGenesisCodec.Image(bootstrap, progressed));
        var known = ForestKnowledge.prepareKnownBy(captured,home.id()); assertEquals(1,known.headers().size());
        var noRight = ProtectionObligations.prepare(captured,home.id()); assertTrue(noRight.advance(PreparationSliceBudget.inline()));
        var rights = captured.siteUses().acquire(areaId,SiteUseState.Kind.FORESTRY,home.id(),captured.siteUses().revision());
        var operation = new SiteUseState.Operation(SiteUseState.Kind.FORESTRY,areaId); rights=rights.bind(operation,rights.grants().get(areaId));
        var granted = captured.withChanges(FrontierWorldStateUpdate.begin().siteUses(rights));
        assertTrue(known.current(granted,home.id()),"title changes do not rewrite known sources");
        assertFalse(noRight.result().current(granted,home.id()));
        var protection = ProtectionObligations.prepare(granted,home.id());
        try (var grant = PreparationSliceBudget.bind(()->false)) {
            for (int n=0;!protection.advance(PreparationSliceBudget.bounded(2));n++) assertTrue(n<10_000);
        }
        var proof = protection.result(); assertTrue(proof.targets().stream().anyMatch(value->value.id().equals(areaId)));
        var operations = new HashMap<>(rights.operations()); operations.remove(operation);
        var withdrawn = granted.withChanges(FrontierWorldStateUpdate.begin().siteUses(new SiteUseState(rights.revision()+1,rights.areas(),rights.grants(),operations)));
        assertTrue(known.current(withdrawn,home.id())); assertFalse(proof.current(withdrawn,home.id()));
        }
        // One unknown cell invalidates a parcel, not the remaining geography.
        var building=bootstrap.settlements().getFirst().structures().getFirst();
        var volume=building.placement().volume(building.definition().fabric());
        var unknown=new BlockPosition(volume.min().x()+2,65,volume.min().z()+2);
        int column=Math.floorMod(unknown.x(),16)*16+Math.floorMod(unknown.z(),16);
        var runEnds=new ArrayList<Short>();var runCells=new ArrayList<Short>();var offsets=new int[257];
        for(int c=0;c<256;c++) {
            offsets[c]=runEnds.size();runEnds.add((short)64);runCells.add((short)0);
            if(c==column) {
                runEnds.add((short)65);runCells.add((short)1);
                runEnds.add((short)66);runCells.add(SurveyedTerrain.UNKNOWN_CELL);
            }
            runEnds.add((short)320);runCells.add((short)1);
        }
        offsets[256]=runEnds.size();short[] changedEnds=new short[runEnds.size()],changedCells=new short[runCells.size()];
        for(int n=0;n<changedEnds.length;n++){changedEnds[n]=runEnds.get(n);changedCells[n]=runCells.get(n);}
        var region=new io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region(unknown.x()>>4,unknown.z()>>4);
        tiles.put(region,new SurveyedTerrain.Tile(55,320,offsets,changedEnds,changedCells,ground));
        var changed=new WorldTerrainSurvey(WorldTerrainSurvey.Producer.NATIVE_GENERATOR,world,140,"a".repeat(64),new SurveyedTerrain(-64,320,palette,tiles));
        var alternative=assertDoesNotThrow(()->FrontierBootstrapper.create(world,140,rules,TerrainSurfacePlan.surveyed(changed)));
        assertNotEquals(bootstrap.settlements().getFirst().layout(),alternative.settlements().getFirst().layout());
        for(var home:alternative.settlements())for(var placed:home.structures())
            assertFalse(placed.placement().volume(placed.definition().fabric()).contains(unknown));

    }
    @Test void soloHasOneIndependentTownAndOneFiniteDayOfProvisions() {
        var rules = FrontierRulesets.installed("frontier-v3-natural-solo-30");
        var control = FrontierRulesets.installed("frontier-v3-natural-twelve-r43");
        var home = new SubjectId("settlement:1");
        assertEquals(List.of(control.worldLayout().settlements().getFirst()),rules.worldLayout().settlements());
        assertTrue(rules.genesis().natural().orElseThrow().connections(1).isEmpty());
        assertTrue(control.genesis().foundingResidents().isEmpty());
        assertEquals(30, FrontierBootstrapper.settlementProgram(140,0,rules,rules.worldLayout().settlementStyles().get(home)).residents());
        assertEquals(List.of(new InitialSettlementStock(home,"minecraft:bread",60)),
                rules.initialSettlementStocks().stream().filter(s -> rules.residentLife().foods().find(s.itemKind()).isPresent()).toList());
        assertEquals(control.production(),rules.production());
        assertEquals(control.residentLife(),rules.residentLife());
        assertEquals(control.labour(),rules.labour());
        assertThrows(IllegalArgumentException.class, () -> new WorldGenesisSpec(rules.genesis().provider(),
                rules.genesis().worksites(),rules.genesis().hiveAnchors(),rules.genesis().natural(),112,OptionalInt.of(41)));
    }
    @Test void regionalProductionMustSupplyItsOwnMealsFromFounding() {
        var rules = FrontierRulesets.installed("frontier-v3-natural-twelve-r43");
        assertTrue(rules.initialSettlementStocks().stream()
                .noneMatch(stock -> rules.residentLife().foods().find(stock.itemKind()).isPresent()));
    }
    @Test void expandedNativeTimberCatalogRetainsAFiniteMarketBound() {
        var rules=FrontierRulesets.installed("frontier-v3-natural-world-r39").goodsTrade();
        var sample=rules.policies().get(GoodsPolicyKind.PUBLIC_SETTLEMENT).getFirst();
        var goods=java.util.stream.IntStream.range(0,GoodsTradeRules.MAX_COMMODITIES).mapToObj(index->
                new GoodsTradeRules.Commodity("test:bounded-"+index,0,0,sample.minimumSellPrice(),sample.maximumBuyPrice())).toList();
        assertDoesNotThrow(()->new GoodsTradeRules(rules.reviewInterval(),rules.orderLifetime(),rules.maximumBatch(),rules.maximumPairReviews(),
                Map.of(GoodsPolicyKind.PUBLIC_SETTLEMENT,goods,GoodsPolicyKind.OWN_ACCOUNT_COMPANY,goods),
                io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanningRules.disabled(),rules.pricing()));
        var excessive=new ArrayList<>(goods);excessive.add(new GoodsTradeRules.Commodity("test:excessive",0,0,sample.minimumSellPrice(),sample.maximumBuyPrice()));
        assertThrows(IllegalArgumentException.class,()->new GoodsTradeRules(rules.reviewInterval(),rules.orderLifetime(),rules.maximumBatch(),rules.maximumPairReviews(),
                Map.of(GoodsPolicyKind.PUBLIC_SETTLEMENT,excessive,GoodsPolicyKind.OWN_ACCOUNT_COMPANY,goods),
                io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanningRules.disabled(),rules.pricing()));
    }
    @Test void nativeProfileDeclaresGeographyWithoutSyntheticDepositsGroveOrFarmRoles() {
        var base=FrontierRulesets.installed("frontier-v3-furnished-restaurant-r38");
        var natural=FrontierRulesets.installed("frontier-v3-natural-world-r39");
        assertEquals(WorldGenesisSpec.Provider.NATURAL_NOISE,natural.genesis().provider());
        assertEquals(WorldGenesisSpec.Worksites.ECONOMIC_DEVELOPMENT,natural.genesis().worksites());
        assertEquals(2,natural.worldLayout().settlements().size());assertEquals(Optional.of(Set.of()),natural.worldLayout().extractionProducers());
        assertTrue(natural.extraction().geology().isEmpty());assertTrue(natural.extraction().terraces().isEmpty());
        assertTrue(natural.extraction().surfaceCut().isEmpty());assertTrue(natural.extraction().rockRise().isEmpty());assertTrue(natural.extraction().pocket().isEmpty());
        assertTrue(natural.extraction().additionalPockets().isEmpty());
        assertEquals(ForestryRules.Source.NATIVE_TREES,natural.forestry().source());assertTrue(natural.forestry().enabled());assertTrue(natural.forestry().patches().isEmpty());
        assertEquals(base.initialSettlementStocks().stream().filter(stock->Set.of("settlement:1","settlement:2").contains(stock.settlementId().value())).toList(),natural.initialSettlementStocks());
        assertEquals(base.goodsTrade().pricing(),natural.goodsTrade().pricing());
        assertEquals(base.production().require(BakeryRecipes.BREAD),natural.production().require(BakeryRecipes.BREAD));
        assertEquals(base.production().automaticPolicies(),natural.production().automaticPolicies());assertEquals(base.labour(),natural.labour());
        assertEquals(base.forestry().reserveItems(),natural.forestry().reserveItems());
        for(var species:List.of("oak","spruce","birch","acacia","dark_oak","cherry","jungle")) {
            String log="minecraft:"+species+"_log",plank="minecraft:"+species+"_planks";
            assertEquals(300,natural.production().requireFuel(log).burnTicks());
            assertEquals(4,natural.production().require(new ProductionRecipe.Id("pale_mirror:"+species+"_planks")).outputForInput(1));
            assertTrue(natural.production().recipes().stream().filter(recipe->recipe.product().itemKind().equals("minecraft:stick"))
                    .anyMatch(recipe->recipe.singleIngredient().accepts(plank) && recipe.outputForInput(2)==4));
            assertTrue(natural.goodsTrade().supplyPlanning().commodities().containsKey(log));
            assertTrue(natural.goodsTrade().supplyPlanning().commodities().containsKey(plank));
            assertEquals(0,natural.goodsTrade().policies().get(GoodsPolicyKind.PUBLIC_SETTLEMENT).stream()
                    .filter(goods->goods.itemKind().equals(log) || goods.itemKind().equals(plank)).mapToInt(goods->goods.targetFixed()+goods.targetPerResident()).sum());
        }
        assertEquals(40,natural.goodsTrade().policies().get(GoodsPolicyKind.PUBLIC_SETTLEMENT).size());
        assertEquals(ForestryRules.Source.NATIVE_TREES,natural.forestry().withReserve(512,256).source());
        assertThrows(IllegalArgumentException.class,()->FrontierBootstrapper.create(new io.farfrontier.palemirror.frontier.v3.api.WorldId("frontier:natural-test"),140,natural));
    }
}
