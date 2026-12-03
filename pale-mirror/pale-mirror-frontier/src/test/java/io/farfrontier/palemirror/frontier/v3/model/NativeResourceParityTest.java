package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.worldgen.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Source parity, real land geometry and registration/recovery boundary; these are unit sources, not native-world evidence. */
class NativeResourceParityTest {
    @Test void revokedCpuGrantPreservesNativeProspectProgressAndTheSelectedOpening() {
        var initial=wornFieldWorld();var home=initial.bootstrap().settlements().getFirst().id();
        var state=reviewed(initial,home,1);
        assertTrue(ProductionStockDemand.read(state,home,"minecraft:cobblestone",1).requested());
        var preparation=NativeExtractionAdmission.prepare(state,home,1);
        try(var grant=io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget.bind(()->false)) {
            assertTrue(preparation.advance().isEmpty(),"one rejected surface cannot establish absent mineral access");
        }
        Optional<NativeExtractionAdmission.Prepared> result=Optional.empty();
        for(int turn=0;turn<100_000 && result.isEmpty();turn++)result=preparation.advance();
        assertTrue(result.isPresent(),"renewed service must finish the retained finite scan");
        var selected=result.orElseThrow().select(state,home,1).orElseThrow().proposal();
        assertTrue(selected.isPresent(),"the funded stone opening must remain reachable after yielding");
        assertEquals(NativeExtractionAdmission.proposal(state,home,1),selected);
        assertTrue(state.extractionSites().deposits().isEmpty(),"CPU progress grants no mine or inventory authority");
    }
    @Test void aKnownProtectedNeighborCanInformCollisionWithoutGrantingACutOrInventingUnknownSpace() {
        var state=world();var home=state.bootstrap().settlements().getFirst().id();
        NativeMiningBlueprint.Plan plan=null;NativeMineralTarget target=null;
        search:for(var prospect:NativeMineralProspects.read(state,home)) {
            if(!prospect.material().before().kind().equals("minecraft:stone"))continue;
            for(var outward:FacilityFacing.values()) {
                var source=new BlockPosition(prospect.source().x(),59,prospect.source().z());int distance=6;
                var candidate=new NativeMineralTarget(prospect.area(),prospect.material().id(),source,outward,
                        SurfaceAnchor.at(source.x()+outward.x()*distance,63,source.z()+outward.z()*distance));
                var compiled=NativeMiningBlueprint.compile(state,home,candidate);
                if(compiled.isPresent()){plan=compiled.orElseThrow();target=candidate;break search;}
            }
        }
        assertNotNull(plan);var selected=target;var before=plan;var ground=new DevelopmentGroundKnowledge(state);
        var side=selected.entrance().support().offset(selected.outward().z(),0,-selected.outward().x());
        assertFalse(ExtractionLandProtection.of(before.layout()).developmentColumns().contains(new TerrainColumn(side.x(),side.z())),
                "the neighboring column is outside the declared excavation and retained substrate");
        KnownBlockGeometry<NavigationBlockState> neighbor=point->ground.at(point).map(sample->
                point.x()==side.x() && point.z()==side.z() ? new KnownBlockGeometry.Sample<>(sample.block(),sample.revision(),KnownBlockGeometry.Sample.Permission.PROTECTED) : sample);
        var refusal=new java.util.concurrent.atomic.AtomicReference<String>();
        assertEquals(before,NativeMiningBlueprint.compile(new NativeMiningBlueprint.Input(state,state.siteUses(),neighbor),home,selected,refusal::set)
                .orElseThrow(()->new AssertionError("known neighbor was hidden from collision: "+refusal.get())));
        var cut=before.layout().cells().getFirst().source();
        KnownBlockGeometry<NavigationBlockState> grassCut=point->ground.at(point).map(sample->point.equals(cut)
                ? new KnownBlockGeometry.Sample<>(new NavigationBlockState("minecraft:short_grass",Map.of()),sample.revision(),sample.permission()) : sample);
        var clearingPlan=NativeMiningBlueprint.compile(new NativeMiningBlueprint.Input(state,state.siteUses(),grassCut),home,selected).orElseThrow();
        var clearing=clearingPlan.layout().cells().stream().filter(cell->cell.source().equals(cut)).findFirst().orElseThrow();
        assertEquals(BlockExtraction.OutputPolicy.CLEARING,clearing.definition().outputPolicy());
        assertTrue(clearing.definition().coldOutput().isEmpty());
        assertTrue(clearingPlan.layout().cells().stream().anyMatch(cell->cell.prerequisites().contains(clearing.id())),
                "the zero-yield cut remains an actual prerequisite of the opening");
        KnownBlockGeometry<NavigationBlockState> protectedGrass=point->grassCut.at(point).map(sample->point.equals(cut)
                ? new KnownBlockGeometry.Sample<>(sample.block(),sample.revision(),KnownBlockGeometry.Sample.Permission.PROTECTED) : sample);
        assertTrue(NativeMiningBlueprint.compile(new NativeMiningBlueprint.Input(state,state.siteUses(),protectedGrass),home,selected).isEmpty());
        KnownBlockGeometry<NavigationBlockState> protectedCut=point->ground.at(point).map(sample->point.equals(cut)
                ? new KnownBlockGeometry.Sample<>(sample.block(),sample.revision(),KnownBlockGeometry.Sample.Permission.PROTECTED) : sample);
        assertTrue(NativeMiningBlueprint.compile(new NativeMiningBlueprint.Input(state,state.siteUses(),protectedCut),home,selected).isEmpty(),
                "reading a protected block never permits removing it even with available parcel rights");
        KnownBlockGeometry<NavigationBlockState> unknownNeighbor=point->point.x()==side.x() && point.z()==side.z() ? Optional.empty() : ground.at(point);
        assertTrue(NativeMiningBlueprint.compile(new NativeMiningBlueprint.Input(state,state.siteUses(),unknownNeighbor),home,selected).isEmpty(),
                "an absent collision probe remains unknown, not an invented clear neighbor");
    }
    @Test void deepSurveyedRampClearsTheSweptHeadroomAndRetainsTraversableEdgesAfterRecovery() {
        var state=world();var home=state.bootstrap().settlements().getFirst().id();
        NativeMiningBlueprint.Plan plan=null;NativeMineralTarget target=null;
        search:for(var prospect:NativeMineralProspects.read(state,home)) {
            if(!prospect.material().before().kind().equals("minecraft:stone"))continue;
            for(var outward:FacilityFacing.values()) {
                // The catalog indexes the top of each stone run. Select a deeper
                // exact stone fact from that same surveyed column for this cut.
                var source=new BlockPosition(prospect.source().x(),59,prospect.source().z());int distance=6;
                var candidate=new NativeMineralTarget(prospect.area(),prospect.material().id(),source,outward,
                        SurfaceAnchor.at(source.x()+outward.x()*distance,63,source.z()+outward.z()*distance));
                var compiled=NativeMiningBlueprint.compile(state,home,candidate);
                if(compiled.isPresent()){plan=compiled.orElseThrow();target=candidate;break search;}
            }
        }
        assertNotNull(plan,"a deep finite ramp must be possible in surveyed stone beneath ordinary soil");
        var lower=plan.layout().accessSurfaces().get(3);
        var ceiling=lower.support().offset(0,3,0);
        assertTrue(plan.layout().cells().stream().anyMatch(cell->cell.source().equals(ceiling)),
                "the intact ceiling above a lower station must be an ordinary extraction dependency");
        var unknown=state.withChanges(FrontierWorldStateUpdate.begin().navigationGeometry(new NavigationGeometryState(1,
                Map.of(ceiling,NavigationObservation.unavailable(NavigationObservation.Kind.NOT_OBSERVED)))));
        assertTrue(NativeMiningBlueprint.compile(unknown,home,target).isEmpty(),"unknown headroom cannot become a promised ramp");
        var survey=state.bootstrap().terrain().surveyedTerrain().orElseThrow();
        var site=new ExtractionSite(new SubjectId("test:deep-native-ramp"),home,plan.layout(),Set.of(),
                new ExtractionOrigin.Surveyed(survey.producer(),state.bootstrap().worldId(),survey.data().sha256(),target));
        // Explicit unit removal history. No native production or live runtime is advanced.
        var deposit=ExtractionDeposit.initial(site,plan.layout().cells().stream().map(ExtractionLayout.Cell::id)
                .collect(java.util.stream.Collectors.toSet()));
        var image=new HashMap<BlockPosition,BlockExtraction.Block>();
        io.farfrontier.palemirror.frontier.v3.model.ownership.MiningSurface.footprint(deposit).forEach(point->image.put(point,blockAt(state,point)));
        var captured=io.farfrontier.palemirror.frontier.v3.model.ownership.MiningSurface.capture(deposit,Optional.empty(),image,Set.of());
        assertTrue(captured.surface().permitsCold(captured.deposit()),"a traversable surveyed ramp must accept its exact saved native predecessor");
        var faceCeiling=target.source().offset(0,2,0);
        assertEquals("minecraft:stone",captured.surface().desired(captured.deposit(),faceCeiling).orElseThrow().kind(),"the legal ceiling must remain stone");
        assertFalse(plan.layout().cellsByPosition().containsKey(faceCeiling),"preserving a ceiling cannot create an extra resource or removal");
        var intrusion=new HashMap<>(image);intrusion.put(site.layout().entrance().support().offset(0,1,0),new BlockExtraction.Block("minecraft:stone",Map.of()));
        var obstructed=io.farfrontier.palemirror.frontier.v3.model.ownership.MiningSurface.capture(deposit,Optional.empty(),intrusion,Set.of());
        assertFalse(obstructed.surface().permitsCold(obstructed.deposit()),"actual standing-space intrusion must still block COLD work");
        var rights=state.siteUses();
        var operation=new io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState.Operation(
                io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState.Kind.EXTRACTION,site.id());
        for(var area:plan.areas().stream().sorted().toList())rights=rights.admit(operation,area,home);
        var removed=state.withChanges(FrontierWorldStateUpdate.begin().siteUses(rights)
                .extractionSites(state.extractionSites().declare(deposit)));
        for(var cell:plan.layout().cells()) {
            var path=site.layout().accessSurfaces();int end=path.indexOf(cell.workstation());
            assertTrue(end>=0);
            KnownPedestrianRouteKnowledge.forFrontier(removed).requireRoute(path.subList(0,end+1));
            deposit=deposit.extracted(cell.id(),1,"fixture:deep-ramp/"+cell.id());
            removed=removed.withChanges(FrontierWorldStateUpdate.begin()
                    .extractionSites(removed.extractionSites().replace(deposit)));
        }
        for(var current:List.of(removed,new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(removed)))) {
            var geometry=KnownPedestrianRouteKnowledge.forFrontier(current).geometry();
            var path=site.layout().accessSurfaces();
            for(int i=1;i<path.size();i++) {
                assertTrue(geometry.canTraverse(path.get(i-1),path.get(i)),"the ramp must permit descent at "+path.get(i));
                assertTrue(geometry.canTraverse(path.get(i),path.get(i-1)),"a miner must also be able to leave the ramp");
            }
        }
    }
    @Test void nativeSoilBeneathLocalStreetsCannotBecomeDevelopmentLandAfterRecovery() {
        var initial = world();
        for (var state : List.of(initial, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(initial)))) {
            var knowledge = new DevelopmentGroundKnowledge(state);
            var fabric = FrontierGrayboxPlan.compileInitialSettlementFabric(state.bootstrap());
            for (var settlement : state.bootstrap().settlements()) {
                var supports = SettlementPedestrianGround.localSupports(state.bootstrap(), settlement.id());
                assertFalse(supports.isEmpty());
                for (var surface : supports.values()) {
                    assertEquals(KnownBlockGeometry.Sample.Permission.PROTECTED,
                            knowledge.at(surface.support()).orElseThrow().permission(),
                            "the pristine native soil beneath a public floor is not available land");
                    assertEquals(KnownBlockGeometry.Sample.Permission.PROTECTED,
                            knowledge.at(surface.support().offset(0, 1, 0)).orElseThrow().permission());
                }
                var land = FieldDevelopmentLand.survey(state, settlement.id(), ResourceSiteKind.WHEAT_FIELD, List.of(), 64);
                assertFalse(land.cells().isEmpty(), "protection must leave ordinary fertile land available");
                assertTrue(land.cells().stream().noneMatch(cell -> {
                    var floor = fabric.cells().get(cell.support().support());
                    return floor != null && !floor.material().emptySpace();
                }), "admitted field cells cannot overlap the actual initial settlement fabric");
            }
        }
    }
    @Test void sourceCatalogPreservesEveryFlatRecipeAndMineralWithoutIssuingItsProducts() {
        var flat=FrontierRulesets.installed("frontier-v3-furnished-restaurant-r38");
        var state=world();var rules=state.bootstrap().ruleset();
        for(var recipe:flat.production().recipes())assertEquals(recipe,rules.production().require(recipe.id()));
        assertTrue(rules.extraction().definitions().containsAll(flat.extraction().definitions()));
        assertEquals(rules.fields().crops().stream().map(FieldBalance.CropPolicy::kind).toList(),rules.fields().cultivationCrops());
        assertTrue(state.extractionSites().deposits().isEmpty());assertTrue(state.siteUses().grants().isEmpty());
        for(var home:state.bootstrap().settlements()) {
            assertEquals(0,ProductiveResourceStock.held(state.inventory(),home.id(),"minecraft:cobblestone"));
            assertEquals(2,state.inventory().items().values().stream().filter(item->item.economicOwnerId().equals(home.id()) && item.itemKind().equals("minecraft:stone_pickaxe")).count());
            assertTrue(io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition.configuration(state.bootstrap()).initialSchedules().stream()
                    .anyMatch(action->action.subject().equals(home.id()) && action.kind().equals("frontier.extraction.review")));
        }
        assertEquals(state,new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(state)));
    }
    @Test void surveyRampUsesExactExistingStoneAndSoilAndRejectsUnknownOrForeignLand() {
        var state=world();var home=state.bootstrap().settlements().getFirst().id();
        NativeMineralTarget selected=null;NativeMiningBlueprint.Plan plan=null;
        for(var prospect:NativeMineralProspects.read(state,home)) {
            if(!prospect.material().before().kind().equals("minecraft:stone"))continue;
            for(var outward:FacilityFacing.values()) {
                var source=prospect.source();int distance=3;
                var target=new NativeMineralTarget(prospect.area(),prospect.material().id(),source,outward,
                        SurfaceAnchor.at(source.x()+outward.x()*distance,63,source.z()+outward.z()*distance));
                var candidate=NativeMiningBlueprint.compile(state,home,target);
                if(candidate.isPresent()){selected=target;plan=candidate.orElseThrow();break;}
            }
            if(plan!=null)break;
        }
        assertNotNull(plan,"a positive surveyed slope must have an admissible ramp outside buildings");
        assertTrue(plan.layout().fixedBlocks().isEmpty());assertTrue(plan.layout().storageSocket().isEmpty());
        assertEquals(selected.source(),selectedSource(plan));
        for(var cell:plan.layout().cells())assertEquals(cell.definition().before(),blockAt(state,cell.source()));
        var target=selected;var point=target.source();
        var unknown=state.withChanges(FrontierWorldStateUpdate.begin().navigationGeometry(new NavigationGeometryState(1,
                Map.of(point,NavigationObservation.unavailable(NavigationObservation.Kind.NOT_OBSERVED)))));
        assertTrue(NativeMiningBlueprint.compile(unknown,home,target).isEmpty());
        var other=state.bootstrap().settlements().getLast().id();
        var area=state.siteUses().areas().get(target.areaId());var areas=new HashMap<>(state.siteUses().areas());
        areas.put(area.id(),new io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState.Area(area.id(),area.kind(),area.extent(),Set.of(home,other)));
        var shared=new io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState(state.siteUses().revision(),areas,Map.of());
        var rights=shared.acquire(target.areaId(),io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState.Kind.EXTRACTION,other,state.siteUses().revision());
        var foreign=state.withChanges(FrontierWorldStateUpdate.begin().siteUses(rights));
        assertTrue(NativeMiningBlueprint.compile(foreign,home,target).isEmpty());
        assertTrue(NativeExtractionAdmission.proposal(state,home,0).isEmpty(),"geometry alone cannot order production before economic acceptance");
        assertTrue(state.extractionSites().deposits().isEmpty());
    }
    @Test void noDemandProofCannotHideNewEconomicDemandOrCrossItsDeclaredOwner() {
        var initial=wornFieldWorld();var home=initial.bootstrap().settlements().getFirst().id();
        var absence=NativeExtractionAdmission.prepare(initial,home,0).advance().orElseThrow();
        assertTrue(absence.select(initial,home,0).orElseThrow().proposal().isEmpty());
        var planner=io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition.configuration(initial.bootstrap()).scheduledPlanner();
        var action=ExtractionContinuation.review(home,0);
        var completion=planner.advice(initial,action,new SimInstant(0)).orElseThrow().prepare();
        var idle=completion.revalidate(initial,new SimInstant(1)).orElseThrow();
        var events=idle.prepare().get();assertEquals(1,events.size());
        var next=assertInstanceOf(io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect.Rescheduled.class,events.getFirst().payload());
        assertEquals(ExtractionContinuation.review(home,1+initial.bootstrap().ruleset().extraction().reviewTicks()),next.replacement());
        assertTrue(initial.extractionSites().work().isEmpty());
        var accepted=reviewed(initial,home,1);
        assertTrue(ProductionStockDemand.read(accepted,home,"minecraft:cobblestone",1).requested());
        assertTrue(absence.select(accepted,home,1).isEmpty(),"new demand invalidates absence; it must not silently suppress opening");
        assertTrue(completion.revalidate(accepted,new SimInstant(1)).isEmpty(),"new economic demand cannot reuse the idle publication");
        assertTrue(absence.select(initial,initial.bootstrap().settlements().getLast().id(),0).isEmpty());
        assertTrue(absence.select(initial,home,-1).isEmpty());
        var recovered=new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(initial));
        assertTrue(absence.select(recovered,home,0).isEmpty(),"recovery rebuilds disposable input proofs");
    }
    @Test void ordinaryEconomicReviewValuesSurveyedStoneAndKeepsCropIntentionsSeparateThroughRecovery() {
        var state=wornFieldWorld();var home=state.bootstrap().settlements().getFirst().id();
        var options=NativeMineralOptions.read(state,home);
        assertTrue(options.stream().anyMatch(deposit->deposit.presentMaterials().stream().anyMatch(material->
                material.coldOutput().stream().anyMatch(output->output.itemKind().equals("minecraft:cobblestone")))));
        assertTrue(state.extractionSites().deposits().isEmpty(),"a counterfactual capacity does not open a mine");
        var action=io.farfrontier.palemirror.frontier.v3.process.GoodsParticipantProcess.review(home,1);
        var events=io.farfrontier.palemirror.frontier.v3.process.GoodsParticipantProcess.plan(state,action,new SimInstant(1));
        var publication=events.stream().map(ProposedEvent::payload).filter(SettlementEconomicPlanPublished.class::isInstance)
                .map(SettlementEconomicPlanPublished.class::cast).findFirst().orElseThrow().plan();
        assertEquals(Set.copyOf(state.bootstrap().ruleset().fields().cultivationCrops()),publication.cultivations().keySet());
        var priced=state;
        for(var event:events) if(event.payload() instanceof GoodsParticipantPricesReviewed prices)
            priced=GoodsParticipantPricing.applyCommitted(priced,event.subject(),prices,1);
        var accepted=SettlementEconomicPublication.apply(priced,home,publication,1);
        assertEquals(accepted,new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(accepted)));
        assertTrue(ProductionStockDemand.read(accepted,home,"minecraft:cobblestone",1).requested(),
                ()->"stone demand="+ProductionStockDemand.read(accepted,home,"minecraft:cobblestone",1)
                        +" ceiling="+publication.productionCeilings().get("minecraft:cobblestone")
                        +" needs="+publication.needs().get("minecraft:cobblestone"));
        // The configured producer must keep the expensive selection independent
        // while current publication still rejects changed inputs and deadlines.
        var planner=io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition.configuration(accepted.bootstrap()).scheduledPlanner();
        var review=ExtractionContinuation.review(home,1);
        var advice=planner.advice(accepted,review,new SimInstant(1)).orElseThrow();
        io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAdvisory.Completion<FrontierWorldState> completion;
        try(var worker=java.util.concurrent.Executors.newSingleThreadExecutor()) {
            completion=worker.submit(()->{
                for(int turn=0;turn<100_000;turn++) {
                    var ready=advice.advance();if(ready.isPresent())return ready.orElseThrow();
                }
                throw new AssertionError("finite surveyed exploration did not finish");
            }).get(20,java.util.concurrent.TimeUnit.SECONDS);
        }catch(Exception failure) { throw new AssertionError("native opening preparation failed",failure); }
        assertTrue(completion.revalidate(accepted,new SimInstant(publication.reviewAtTick())).isEmpty(),
                "a completed search is not current demand after its economic deadline");
        var moved=accepted.bootstrap().settlements().getLast().residents().getFirst().id();
        var body=accepted.actorLocations().get(moved).body();
        var unrelated=accepted.withActorBody(moved,new BodyPosition(body.x()+1,body.y(),body.z()));
        var admitted=completion.revalidate(unrelated,new SimInstant(2)).orElseThrow();
        var planned=admitted.prepare().get();
        var opening=planned.stream().map(ProposedEvent::payload).filter(NativeExtractionSiteOpened.class::isInstance)
                .map(NativeExtractionSiteOpened.class::cast).findFirst().orElseThrow();
        assertEquals(accepted.inventory(),unrelated.inventory(),"exploration cannot issue mined stock");
        var routeWaits=new io.farfrontier.palemirror.frontier.v3.process.PedestrianPlanningWakeIndex();
        try(var routes=new io.farfrontier.palemirror.frontier.v3.model.navigation.CooperativePedestrianPlanner();
                var binding=io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRoutePlanning.bind(routes);
                var waits=io.farfrontier.palemirror.frontier.v3.process.PedestrianPlanningContinuations.bind(routeWaits)) {
            var pending=planner.advice(accepted,review,new SimInstant(1)).orElseThrow().prepare();
            assertEquals(0,(routes.pendingCount() + routes.deferredCount()),"snapshot advice must not acquire live route work");
            var parked=pending.revalidate(accepted,new SimInstant(2)).orElseThrow().prepare().get();
            assertTrue((routes.pendingCount() + routes.deferredCount())>0,"the exact owner must acquire the observed external route wait");
            assertTrue(routeWaits.waiting(review),"an unresolved route must retain its exact owner continuation");
            assertTrue(parked.stream().noneMatch(event->event.payload() instanceof NativeExtractionSiteOpened
                    || event.payload() instanceof ExtractionWorkStarted));
            assertTrue(parked.stream().anyMatch(event->event.payload() instanceof io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect.Rescheduled next
                    && next.replacement().equals(review)),"CPU readiness cannot invent a later business deadline");
        }catch(Exception failure) { throw new AssertionError("cooperative native opening wait failed",failure); }
        var originalPlan=NativeMiningBlueprint.compile(accepted,home,opening.origin().target()).orElseThrow();
        var preparation=originalPlan.layout().cells().stream().filter(cell->!cell.source().equals(opening.origin().target().source())).findFirst().orElseThrow();
        var changedGeometry=accepted.withChanges(FrontierWorldStateUpdate.begin().navigationGeometry(new NavigationGeometryState(1,Map.of(preparation.source(),
                NavigationObservation.known(new NavigationCell(NavigationShape.FULL,true,Optional.of(new NavigationBlockState("minecraft:dirt",Map.of()))))))));
        assertNotEquals(opening.planSha256(),NativeMiningBlueprint.signature(NativeMiningBlueprint.compile(changedGeometry,home,opening.origin().target()).orElseThrow()));
        assertThrows(IllegalArgumentException.class,()->NativeExtractionAdmission.apply(changedGeometry,opening.siteId(),opening,1));
        assertTrue(completion.revalidate(changedGeometry,new SimInstant(2)).isEmpty(),
                "the selected geometry cannot survive changed clearing facts");

        var codecs=io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition.payloadCodecs();
        assertEquals(opening,codecs.decode(opening.type(),codecs.encode(opening)));
        var opened=NativeExtractionAdmission.apply(accepted,opening.siteId(),opening,1);
        assertTrue(completion.revalidate(opened,new SimInstant(2)).isEmpty(),"a previously admitted source cannot be declared twice");
        assertEquals(accepted.inventory(),opened.inventory());
        assertFalse(opened.extractionSites().deposits().isEmpty());
        assertEquals(opened,new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(opened)));
        var stale=new NativeExtractionSiteOpened(opening.operation(),opening.expectedSiteRevision(),opening.siteId(),opening.home(),opening.origin(),opening.landRevision()+1,opening.planSha256(),
                opening.areas(),opening.departureFacility(),opening.departure(),opening.access());
        assertThrows(IllegalArgumentException.class,()->NativeExtractionAdmission.apply(accepted,stale.siteId(),stale,1));
        assertThrows(IllegalArgumentException.class,()->NativeExtractionAdmission.apply(opened,opening.siteId(),opening,1));
        var wrong=new ExtractionOrigin.Surveyed(opening.origin().producer(),opening.origin().worldId(),"b".repeat(64),opening.origin().target());
        var foreign=new NativeExtractionSiteOpened(opening.operation(),opening.expectedSiteRevision(),opening.siteId(),opening.home(),wrong,opening.landRevision(),opening.planSha256(),opening.areas(),
                opening.departureFacility(),opening.departure(),opening.access());
        assertThrows(IllegalArgumentException.class,()->NativeExtractionAdmission.apply(accepted,foreign.siteId(),foreign,1));
    }
    @Test void depletedNativeSourceWithdrawsPristineSurveyCollisionThroughRecovery() {
        var home=new SubjectId("settlement:1");var accepted=reviewed(wornFieldWorld(),home,1);
        var opening=NativeExtractionAdmission.proposal(accepted,home,1).orElseThrow();
        var opened=NativeExtractionAdmission.apply(accepted,opening.siteId(),opening,1);
        var deposit=opened.extractionSites().deposits().get(opening.siteId());
        long first=deposit.development().openedCells().stream().min(Long::compare).orElseThrow();
        var depleted=deposit.extracted(first,1,"fixture:first-native-removal");
        var next=depleted.accessibleSources(Set.of()).getFirst();
        assertFalse(KnownPedestrianRouteKnowledge.forFrontier(opened).clearStation(next.workstation()));
        var removed=opened.withChanges(FrontierWorldStateUpdate.begin().extractionSites(opened.extractionSites().replace(depleted)));
        assertTrue(KnownPedestrianRouteKnowledge.forFrontier(removed).clearStation(next.workstation()),
                "the current source owner must withdraw a mined cube from the immutable native survey");
        var recovered=new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(removed));
        assertEquals(removed,recovered);
        assertTrue(KnownPedestrianRouteKnowledge.forFrontier(recovered).clearStation(next.workstation()));
        var unknown=removed.withChanges(FrontierWorldStateUpdate.begin().navigationGeometry(new NavigationGeometryState(1,
                Map.of(next.workstation().support(),NavigationObservation.unavailable(NavigationObservation.Kind.NOT_OBSERVED)))));
        assertFalse(KnownPedestrianRouteKnowledge.forFrontier(unknown).clearStation(next.workstation()),
                "current unavailable evidence must still fence the declared source contact");
    }
    @Test void cropAdmissionRetainsItsOwnSuitabilityAndCannotOccupyAnotherCropsLand() {
        var state=world();var home=state.bootstrap().settlements().getFirst().id();
        var cotton=FieldDevelopmentLand.survey(state,home,ResourceSiteKind.COTTON_FIELD,List.of(),3);
        assertFalse(cotton.cells().isEmpty());var rules=state.bootstrap().ruleset().fields().cultivation().orElseThrow();
        assertThrows(IllegalArgumentException.class,()->FieldLandAdmission.admit(state,state.resourceSites(),home,
                ResourceSiteKind.WHEAT_FIELD,List.of(),cotton,rules));
        var opened=FieldLandAdmission.admit(state,state.resourceSites(),home,ResourceSiteKind.COTTON_FIELD,List.of(),cotton,rules);
        var changed=state.withChanges(FrontierWorldStateUpdate.begin().resourceSites(opened.sites()).siteUses(opened.rights()));
        var occupied=cotton.cells().stream().map(FieldDevelopmentCell::crop).collect(java.util.stream.Collectors.toSet());
        var wheat=FieldDevelopmentLand.survey(changed,home,ResourceSiteKind.WHEAT_FIELD,List.of(),3);
        assertTrue(wheat.cells().stream().noneMatch(cell->occupied.contains(cell.crop())));
        assertEquals(changed,new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(changed)));
    }
    @Test void oneAcceptedMixedCropDecisionAdmitsBothCropsAtomicallyAndKeepsOneSharedDevelopmentBudget() {
        var initial=world();var home=initial.bootstrap().settlements().getFirst().id();
        // Explicit accepted-intent fixtures exercise land admission, not economic policy or native production.
        var modest=withCropIntent(initial,home,2);
        var result=CultivationPlanning.read(modest,home,1);
        assertEquals(Set.of(ResourceSiteKind.WHEAT_FIELD,ResourceSiteKind.COTTON_FIELD),result.sites().declarations().values().stream()
                .filter(site->site.settlementId().equals(home)).map(ResourceSiteDeclaration::kind).collect(java.util.stream.Collectors.toSet()));
        var changed=modest.withChanges(FrontierWorldStateUpdate.begin().resourceSites(result.sites()).siteUses(result.rights()));
        assertEquals(changed,new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(changed)));
        var large=withCropIntent(initial,home,10000);
        var preparation=CultivationPlanning.prepare(large,home,1);
        Optional<CultivationPlanning.Prepared> completed=Optional.empty();
        for(var ignored:large.bootstrap().ruleset().fields().cultivationCrops()) {
            completed=preparation.advance();if(completed.isPresent())break;
        }
        var choice=completed.orElseThrow();assertTrue(choice.supportsConditionalAdmission());
        var bounded=choice.assess(large,home,2).plan().orElseThrow();
        int selected=bounded.sites().cycles().values().stream().mapToInt(cycle->cycle.sowing().cells().size()).sum();
        assertTrue(selected>0);
        assertTrue(selected<=initial.bootstrap().ruleset().fields().cultivation().orElseThrow().maximumNewCells(),"all crops share one development turn");
    }
    private static FrontierWorldState withCropIntent(FrontierWorldState state,SubjectId home,long desired) {
        var intent=new CultivationEconomicIntent(desired,0,1000000,true);
        return withCropIntents(state,home,Map.of(ResourceSiteKind.WHEAT_FIELD,intent,ResourceSiteKind.COTTON_FIELD,intent));
    }
    private static FrontierWorldState withCropIntents(FrontierWorldState state,SubjectId home,Map<ResourceSiteKind,CultivationEconomicIntent> intents) {
        var events=io.farfrontier.palemirror.frontier.v3.process.GoodsParticipantProcess.plan(state,
                io.farfrontier.palemirror.frontier.v3.process.GoodsParticipantProcess.review(home,1),new SimInstant(1));
        var priced=state;
        for(var event:events)if(event.payload() instanceof GoodsParticipantPricesReviewed prices)
            priced=GoodsParticipantPricing.applyCommitted(priced,event.subject(),prices,1);
        var p=events.stream().map(ProposedEvent::payload).filter(SettlementEconomicPlanPublished.class::isInstance)
                .map(SettlementEconomicPlanPublished.class::cast).findFirst().orElseThrow().plan();
        var plan=new SettlementEconomicPlan(p.revision(),p.inputRevision(),p.atTick(),p.reviewAtTick(),p.domestic(),p.complete(),
                p.productionCeilings(),p.peerVersions(),p.affectedProducts(),intents,p.needs(),p.conditionalQuotes());
        return SettlementEconomicPublication.apply(priced,home,plan,1);
    }
    @Test void economicSafetyPrioritySelectsTheUrgentCropBeforeAFundedReserveCrop() {
        var initial=world();var home=initial.bootstrap().settlements().getFirst().id();
        var accepted=withCropIntents(initial,home,Map.of(ResourceSiteKind.WHEAT_FIELD,new CultivationEconomicIntent(10000,0,1000000,true),
                ResourceSiteKind.COTTON_FIELD,new CultivationEconomicIntent(64,64,1000000,false)));
        var planned=CultivationPlanning.read(accepted,home,1);
        long cotton=planned.sites().declarations().values().stream().filter(site->site.kind()==ResourceSiteKind.COTTON_FIELD)
                .flatMap(site->planned.sites().cycle(site.id()).layout().cells().stream()).mapToLong(cell->FieldAgronomy.yield(initial.bootstrap(),ResourceSiteKind.COTTON_FIELD,cell.crop())).sum();
        assertTrue(cotton>=64,"the scarce development turn must cover the accepted urgent cotton need before a reserve crop");
    }
    @Test void mixedToolDependencyFrontReleasesAnUnproductiveToolButPreservesAPeersSourceReservation() {
        var rules=FrontierRulesets.installed("frontier-v3-natural-resources-r41");
        var soil=rules.extraction().nativeSources().orElseThrow().materials().stream().filter(material->material.before().kind().equals("minecraft:dirt")).findFirst().orElseThrow();
        var rock=rules.extraction().source();var station=SurfaceAnchor.at(0,63,0);
        var layout=ExtractionLayout.surveyed(List.of(new ExtractionLayout.Cell(1,new BlockPosition(1,66,0),station,soil,Set.of()),
                new ExtractionLayout.Cell(2,new BlockPosition(1,65,0),station,rock,Set.of(1L)),
                new ExtractionLayout.Cell(3,new BlockPosition(1,64,0),station,soil,Set.of(2L))),List.of(station),station,
                Map.of(station.support(),rock.before()));
        var deposit=ExtractionDeposit.initial(new ExtractionSite(new SubjectId("test:mixed-tool-front"),new SubjectId("settlement:1"),layout),Set.of(1L,2L,3L));
        java.util.function.Predicate<ExtractionLayout.Cell> shovel=cell->cell.definition().toolRequirement().equals(soil.toolRequirement());
        var required=Set.of(1L,2L,3L);
        assertFalse(ExtractionWorkPolicy.blockedByDifferentTool(deposit,required,Set.of(),shovel));
        var first=deposit.extracted(1,1,"fixture:first-soil");
        assertTrue(ExtractionWorkPolicy.blockedByDifferentTool(first,required,Set.of(),shovel),"later soil must not occupy every worker while the known front needs a pick");
        assertFalse(ExtractionWorkPolicy.blockedByDifferentTool(first,required,Set.of(2L),shovel),"a peer already owns this intervening rock operation");
        var second=first.extracted(2,1,"fixture:intervening-rock");
        assertFalse(ExtractionWorkPolicy.blockedByDifferentTool(second,required,Set.of(),shovel));
    }
    @Test void appendedSurveyedFacePreservesDepletionAndRefusesARegionWithLiveCustody() {
        var home=new SubjectId("settlement:1");var accepted=reviewed(wornFieldWorld(),home,1);
        var opening=NativeExtractionAdmission.proposal(accepted,home,1).orElseThrow();
        var opened=NativeExtractionAdmission.apply(accepted,opening.siteId(),opening,1);
        var original=opened.extractionSites().deposits().get(opening.siteId());
        long first=original.development().openedCells().stream().min(Long::compare).orElseThrow();
        // Explicit unit history, without manufacturing a production receipt or native outcome.
        var depleted=original.extracted(first,1,"fixture:prior-extraction");
        var before=reviewed(opened.withChanges(FrontierWorldStateUpdate.begin().extractionSites(opened.extractionSites().replace(depleted))),home,2);
        NativeMineralTarget target=null;NativeMiningBlueprint.Plan selected=null;
        search:for(var prospect:NativeMineralProspects.read(before,home)) {
            if(!prospect.material().before().kind().equals("minecraft:stone"))continue;
            for(var direction:FacilityFacing.values()) {
                var source=prospect.source();var candidate=new NativeMineralTarget(prospect.area(),prospect.material().id(),source,direction,
                        SurfaceAnchor.at(source.x()+direction.x()*3,63,source.z()+direction.z()*3));
                var plan=NativeMiningBlueprint.compile(before,home,candidate);
                if(plan.isPresent() && !Collections.disjoint(depleted.site().layout().worksitePositions().keySet(),plan.orElseThrow().layout().worksitePositions().keySet())) {
                    target=candidate;selected=plan.orElseThrow();break search;
                }
            }
        }
        assertNotNull(selected,"same-region native append fixture must exercise the custody fence");
        var access=KnownPedestrianRouteKnowledge.forSettlement(before,home,List.of()).accessSelection(opening.departure());
        assertTrue(access.reachable(target.entrance()));
        var source=opening.origin();var origin=new ExtractionOrigin.Surveyed(source.producer(),source.worldId(),source.terrainSha256(),target);
        var event=new NativeExtractionSiteOpened(NativeExtractionSiteOpened.Operation.APPEND_FACE,depleted.development().revision(),opening.siteId(),home,origin,
                before.siteUses().revision(),NativeMiningBlueprint.signature(selected),selected.areas(),opening.departureFacility(),opening.departure(),access.receipt(Set.of(target.entrance())));
        var codecs=io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition.payloadCodecs();
        assertEquals(event,codecs.decode(event.type(),codecs.encode(event)));
        var appended=NativeExtractionAdmission.apply(before,event.siteId(),event,2);
        var after=appended.extractionSites().deposits().get(event.siteId());
        assertEquals(before.inventory(),appended.inventory());assertEquals(depleted.site().origin(),after.site().origin());
        assertTrue(after.cells().entrySet().containsAll(depleted.cells().entrySet()));
        after.site().layout().requireExtensionOf(depleted.site().layout());
        assertEquals(appended,new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(appended)));
        assertThrows(IllegalArgumentException.class,()->NativeExtractionAdmission.apply(appended,event.siteId(),event,2));
        var region=selected.layout().worksitePositions().keySet().stream().filter(depleted.site().layout().worksitePositions()::containsKey).findFirst().orElseThrow();
        var address=new ExtractionRegion(event.siteId(),region.x(),region.z());
        var boundary=new ExtractionSourceBoundary(address,ExtractionSourceBoundary.Operation.PREPARE,0,0,
                ExtractionSourceCustody.fingerprint(before.extractionSites(),address));
        var held=before.withChanges(FrontierWorldStateUpdate.begin().replicaCustody(ExtractionSourceCustody.apply(before,address.objectId(),boundary,1000)));
        assertThrows(IllegalArgumentException.class,()->NativeExtractionAdmission.apply(held,event.siteId(),event,2));
    }
    private static FrontierWorldState wornFieldWorld() {
        var fresh=world();var owner=fresh.bootstrap().settlements().getFirst().id();
        var land=FieldDevelopmentLand.survey(fresh,owner,ResourceSiteKind.WHEAT_FIELD,List.of(),8);
        var field=FieldLandAdmission.admit(fresh,fresh.resourceSites(),owner,ResourceSiteKind.WHEAT_FIELD,List.of(),land,
                fresh.bootstrap().ruleset().fields().cultivation().orElseThrow());
        var initial=fresh.withChanges(FrontierWorldStateUpdate.begin().resourceSites(field.sites()).siteUses(field.rights()));
        var inventory=initial.inventory();
        // Exact reachable failure from MAIN: worn hoes need stone before farming can resume. Unit fixture only.
        for(var item:List.copyOf(inventory.items().values())) if(item.itemKind().equals("minecraft:stone_hoe"))
            inventory=inventory.changeCondition(item,new ItemCondition(item.condition().maximumDamage(),item.condition().maximumDamage()-1));
        return initial.withChanges(FrontierWorldStateUpdate.begin().inventory(inventory));
    }
    private static FrontierWorldState reviewed(FrontierWorldState state,SubjectId home,long tick) {
        var events=io.farfrontier.palemirror.frontier.v3.process.GoodsParticipantProcess.plan(state,
                io.farfrontier.palemirror.frontier.v3.process.GoodsParticipantProcess.review(home,tick),new SimInstant(tick));
        var priced=state;
        for(var event:events)if(event.payload() instanceof GoodsParticipantPricesReviewed prices)
            priced=GoodsParticipantPricing.applyCommitted(priced,event.subject(),prices,tick);
        var plan=events.stream().map(ProposedEvent::payload).filter(SettlementEconomicPlanPublished.class::isInstance)
                .map(SettlementEconomicPlanPublished.class::cast).findFirst().orElseThrow().plan();
        return SettlementEconomicPublication.apply(priced,home,plan,tick);
    }
    private static BlockPosition selectedSource(NativeMiningBlueprint.Plan plan){return plan.layout().cells().getLast().source();}
    private static BlockExtraction.Block blockAt(FrontierWorldState state,BlockPosition source) {
        var block=state.bootstrap().terrain().surveyedTerrain().orElseThrow().cellAt(source).orElseThrow().observedState().orElseThrow();
        return new BlockExtraction.Block(block.kind(),block.properties());
    }
    @Test void compressedVerticalOreRunRetainsEveryLowerFaceForLaterDiscovery() {
        var state = world(); var boot = state.bootstrap(); var home = boot.settlements().getFirst().id();
        var seed = NativeMineralProspects.read(state, home).stream()
                .filter(p -> p.material().before().kind().equals("minecraft:stone")).findFirst().orElseThrow();
        var at = seed.source(); var region = new Region(at.x() >> 4, at.z() >> 4);
        var palette = new ArrayList<>(boot.terrain().surveyedTerrain().orElseThrow().data().palette());
        short ore = (short) palette.size();
        palette.add(new NavigationCell(NavigationShape.FULL, true, Optional.of(new NavigationBlockState("minecraft:coal_ore", Map.of()))));
        var starts = new int[257]; var ends = new short[1024]; var cells = new short[1024];
        var ground = new short[256];
        for (int col = 0; col < 256; col++) {
            int j = col * 4; starts[col] = j; ground[col] = 63;
            ends[j] = 60; cells[j] = 0;
            ends[j + 1] = 63; cells[j + 1] = ore;
            ends[j + 2] = 64; cells[j + 2] = 1;
            ends[j + 3] = 320; cells[j + 3] = 2;
        }
        starts[256] = 1024;
        var survey = new SurveyedTerrain(-64, 320, palette,
                Map.of(region, new SurveyedTerrain.Tile(55, 320, starts, ends, cells, ground)));
        var known = NativeMineralProspects.supplemented(boot, state.siteUses(), home,
                Set.of("minecraft:coal"), Map.of(region, survey));
        var heights = new HashSet<Integer>();
        while (known.hasNext()) for (var p : known.next())
            if (p.source().x() == at.x() && p.source().z() == at.z()) heights.add(p.source().y());
        assertEquals(Set.of(60, 61, 62), heights, "depleting the top cannot hide the rest of a surveyed vertical seam");
        assertTrue(state.extractionSites().deposits().isEmpty(), "enumerating ore cannot admit or extract it");
    }

    @Test void surveyedVeinSharesOpeningAndStopsAtProtectedOrUnknownFaces() {
        var state = world(); var home = state.bootstrap().settlements().getFirst().id();
        var seed = NativeMineralProspects.read(state, home).stream()
                .filter(p -> p.material().before().kind().equals("minecraft:stone")).findFirst().orElseThrow();
        var source = new BlockPosition(seed.source().x(), 63, seed.source().z());
        var target = new NativeMineralTarget(seed.area(), "pale_mirror:coal_extraction", source,
                FacilityFacing.WEST, SurfaceAnchor.at(source.x() - 1, 62, source.z()));
        var ore = new NavigationBlockState("minecraft:coal_ore", Map.of());
        var air = new NavigationBlockState("minecraft:air", Map.of());
        var stone = new NavigationBlockState("minecraft:stone", Map.of());
        var blocked = source.offset(0, 0, 1);
        KnownBlockGeometry<NavigationBlockState> survey = point -> {
            if (point.x() < source.x() - 2 || point.x() > source.x() + 40
                    || point.z() < source.z() - 2 || point.z() > source.z() + 2) return Optional.empty();
            var value = point.y() < 63 ? stone : air;
            if ((point.y() == 63 || point.y() == 64) && (point.z() == source.z() && point.x() >= source.x()
                    || point.equals(blocked))) value = ore;
            return Optional.of(new KnownBlockGeometry.Sample<>(value, 1,
                    point.equals(blocked) ? KnownBlockGeometry.Sample.Permission.PROTECTED : KnownBlockGeometry.Sample.Permission.PUBLIC));
        };
        var plan = NativeMiningBlueprint.compile(new NativeMiningBlueprint.Input(state, state.siteUses(), survey), home, target).orElseThrow();
        var cells = plan.layout().cells();
        assertTrue(cells.size() > 16, "a long connected vein must pass the direct-dependency limit through transitive dependencies");
        assertTrue(cells.size() <= state.bootstrap().ruleset().extraction().nativeSources().orElseThrow().cellsPerAdmission());
        assertFalse(cells.stream().anyMatch(c -> c.source().equals(blocked)), "protected adjacent ore cannot become a cut");
        assertTrue(cells.stream().allMatch(c -> survey.at(c.source()).isPresent()), "unknown continuation grants no production");
        var parents = new HashSet<Long>();
        for (var cell : cells) {
            assertTrue(parents.containsAll(cell.prerequisites()), "each face waits for earlier work");
            if (!parents.isEmpty()) assertFalse(cell.prerequisites().isEmpty());
            parents.add(cell.id());
        }
        assertEquals(plan, NativeMiningBlueprint.compile(new NativeMiningBlueprint.Input(state, state.siteUses(), survey), home, target).orElseThrow());
    }

    static FrontierWorldState world() {
        var rules=FrontierRulesets.installed("frontier-v3-natural-resources-r41");var world=new WorldId("frontier:resource-parity");
        var areas=NaturalPreparationAreas.compile(rules.worldLayout().bounds(),rules.worldLayout().settlements(),rules.genesis().hiveAnchors(),rules.genesis().natural().orElseThrow());
        int[] starts=new int[257];short[] ends=new short[768],cells=new short[768],ground=new short[256],climates=new short[256];
        for(int c=0;c<256;c++){int i=c*3;starts[c]=i;ends[i]=63;ends[i+1]=64;cells[i+1]=1;ends[i+2]=320;cells[i+2]=2;ground[c]=63;}starts[256]=768;
        var tile=new SurveyedTerrain.Tile(55,320,starts,ends,cells,ground,climates);var tiles=new HashMap<Region,SurveyedTerrain.Tile>();areas.forEach(area->tiles.put(area,tile));
        var palette=List.of(new NavigationCell(NavigationShape.FULL,true,Optional.of(new NavigationBlockState("minecraft:stone",Map.of()))),
                new NavigationCell(NavigationShape.FULL,true,Optional.of(new NavigationBlockState("minecraft:grass_block",Map.of("snowy","false")))),
                new NavigationCell(NavigationShape.EMPTY,true,Optional.of(new NavigationBlockState("minecraft:air",Map.of()))));
        var survey=new WorldTerrainSurvey(WorldTerrainSurvey.Producer.NATIVE_GENERATOR,world,140,"a".repeat(64),
                new SurveyedTerrain(-64,320,palette,List.of(new SurfaceClimate("test:plain",700,700,true,false)),tiles));
        return FrontierWorldState.initial(FrontierBootstrapper.create(world,140,rules,TerrainSurfacePlan.surveyed(survey)));
    }
}
