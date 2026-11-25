package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.process.*;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;

class GuardEquipmentSelectionAdviceTest {
    @Test void equipmentSourceCanBeSelectedFromTheObservedSideOfAFenceWithoutCentredArrival() {
        var f=fixture(false,true);var id=f.duty().execution().actorId();var state=f.state();
        var location=state.actorLocations().get(id);var origin=location.supportingSurface();
        var observations=new HashMap<BlockPosition,io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationObservation>();
        for(int dx=-1;dx<=2;dx++)for(int dz=-1;dz<=1;dz++)for(int dy=0;dy<=3;dy++)
            observations.put(origin.support().offset(dx,dy,dz),io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationObservation.known(dy==0
                    ?io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell.SOLID:io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell.AIR));
        var fence=new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell(
                new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationShape(List.of(
                        new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationShape.Box(.375,0,0,.625,1.5,1))),true);
        observations.put(origin.support().offset(0,1,0),io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationObservation.known(fence));
        var point=new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact(origin,origin.x()+.925000011921,origin.y()+1,origin.z()+.5);
        var pose=new io.farfrontier.palemirror.frontier.v3.model.execution.ActorDeparturePose(
                new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId(id,1),point);
        state=state.withChanges(FrontierWorldStateUpdate.begin().navigationGeometry(
                state.navigationGeometry().observe(state.navigationGeometry().revision(),observations)).actorLocations(
                ImmutableLookupMap.withEntry(state.actorLocations(),id,location.withPhysicalObservation(location.body(),location.condition(),Optional.of(pose)))));
        var generic=ResourceStorageNavigation.forDeparture(state,origin,f.replacement()).forProfile(location.navigationProfile());
        assertTrue(generic.geometry().blocked(origin));
        var knowledge=generic.forActor(state,id);
        assertFalse(knowledge.geometry().blocked(origin));assertFalse(knowledge.clearStation(origin));
        var selected=WorkEquipmentSelection.select(state,f.duty().home(),id,GuardEquipment.requirements(f.duty().method()),Set.of()).orElseThrow();
        assertEquals(f.duty().weapon(),selected.item().id());
        var route=selected.route().orElseThrow().route();assertEquals(origin,route.getFirst());
        assertTrue(route.size()>1);knowledge.requireRoute(route);
    }
    private static final class Base { static final FrontierWorldState STATE=GuardDutyTest.armed(); }
    record Fixture(FrontierWorldState state,GuardDuty duty,ScheduledAction action,ShipmentEndpoint replacement) { }
    static Fixture fixture(boolean returning,boolean distant) {
        var state=Base.STATE;var duty=state.strategicPlans().guards().values().iterator().next();
        var home=FrontierWorldStateSupport.settlement(state.bootstrap(),duty.home());
        var ground=DeclaredRouteFixtures.openStreet(state,home);
        var id=new SubjectId("container:equipment-cursor-test");
        var contact=KnownPedestrianGround.forFrontier(state).at(ground.x()+1,ground.z());
        var endpoint=new ShipmentEndpoint.Storage(home.id(),id,contact,Optional.empty(),contact);
        var record=ContainerRecord.storage(id,home.id(),27,StorageBlockKind.CHEST,
                new ResourceStoragePolicy(endpoint,ResourceStorageFilter.all(),100,ResourceStorageRole.WAREHOUSE));
        var block=ground.support().offset(0,1,0);
        state=new ResourceStorageDeclared(record,block).apply(state,home.id());
        if(returning) {
            var sword=state.inventory().items().get(duty.weapon());
            state=state.withInventory(state.inventory().changeCondition(sword,new ItemCondition(sword.condition().maximumDamage(),sword.condition().maximumDamage()-1)));
            state=new ModelEventDriver().apply(state,GuardWorkProcess.progress(state,GuardContinuation.progress(duty.id(),21000),21000),21000);
            duty=state.strategicPlans().guards().get(duty.id());assertEquals(GuardDuty.Phase.RETURNING,duty.phase());
            state=state.withInventory(state.inventory().withSurfaceStatus(duty.source().containerId(),ContainerSurfaceStatus.CONFLICT));
        } else {
            var sword=state.inventory().items().get(duty.weapon());
            state=state.withInventory(state.inventory().moveObservedItem(sword.id(),sword.custody(),new InventoryCustody.ContainerSlot(id,0)));
            duty=duty.acquiring(duty.weapon(),duty.source());
        }
        state=state.withStrategicPlans(state.strategicPlans().withGuard(duty));
        var origin=new SurfaceAnchor(block);
        if(distant) {
            var knowledge=ResourceStorageNavigation.forDeparture(state,ground,endpoint).forProfile(UnitNavigationProfile.VILLAGER);
            origin=java.util.stream.IntStream.range(24,64).mapToObj(dx->KnownPedestrianGround.forFrontier(Base.STATE).at(ground.x()+dx,ground.z()))
                    .filter(knowledge::clearStation).findFirst().orElseThrow();
        }
        state=state.withActorBody(duty.execution().actorId(),origin.standingBody());
        return new Fixture(state,duty,GuardContinuation.progress(duty.id(),21002),endpoint);
    }
    private static ScheduledAdvisory<FrontierWorldState> advice(Fixture f) {
        return FrontierWorldRuntimeDefinition.configuration(f.state().bootstrap()).scheduledPlanner().advice(f.state(),f.action(),new SimInstant(21002)).orElseThrow();
    }
    private static List<ProposedEvent> publish(ScheduledAdvisory.Completion<FrontierWorldState> completion,FrontierWorldState state,long tick) {
        return completion.revalidate(state,new SimInstant(tick)).orElseThrow(()->new AssertionError(completion.rejectionReason())).prepare().get();
    }
    @ParameterizedTest @ValueSource(booleans={false,true})
    void anOnDutyGuardCanReplaceALostWeaponOrReturnItWhenStaffingIsWithdrawn(boolean returning) throws Exception {
        var f=fixture(returning,false);var duty=f.duty().equipped();
        var state=f.state().withStrategicPlans(f.state().strategicPlans().withGuard(duty));
        if(returning) {
            var item=state.inventory().items().get(duty.weapon());
            state=state.withInventory(state.inventory().changeCondition(item,new ItemCondition(item.condition().maximumDamage(),0)));
            state=state.withStrategicPlans(state.strategicPlans().withWorkPermissions(duty.home(),
                    SettlementWorkPolicy.permissions(state,duty.home()).withoutResident(duty.execution().actorId())));
            assertTrue(GuardEquipment.held(state,duty));assertTrue(GuardStaffingRelease.requested(state,duty));
        } else assertFalse(GuardEquipment.carried(state,duty));
        var current=new Fixture(state,duty,f.action(),f.replacement());var completed=advice(current).prepare();
        List<ProposedEvent> events;
        try(var forbidden=PedestrianRoutePlanning.bind((geometry,from,to)->{throw new AssertionError("on-duty publication searched again");})) {
            events=publish(completed,state,21013);
        }
        var after=new ModelEventDriver().apply(state,events,21013);
        assertEquals(returning?GuardDuty.Phase.RETURNING:GuardDuty.Phase.EQUIPPING,after.strategicPlans().guards().get(duty.id()).phase());
        assertEquals(state.inventory(),after.inventory());assertEquals(state.actorLocations(),after.actorLocations());
        if(returning) {
            var restored=state.withStrategicPlans(state.strategicPlans().withWorkPermissions(duty.home(),SettlementWorkPolicy.permissions(f.state(),duty.home())));
            assertTrue(completed.revalidate(restored,new SimInstant(21013)).isEmpty(),"restoring coverage permission cancels the prepared return");
        }
    }
    @ParameterizedTest @ValueSource(booleans={false,true})
    void selectionSurvivesForeignMotionPublishesAtTheCurrentClockAndDoesNotTransferTheItem(boolean returning) throws Exception {
        var f=fixture(returning,false);var work=advice(f);
        assertEquals(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT,f.duty().home()),work.executionOwner());
        assertEquals(ScheduledExecutionUrgency.ORDINARY,work.executionUrgency());
        var completed=work.prepare();
        var foreign=f.state().bootstrap().settlements().getLast().residents().getLast().id();
        var current=f.state().withActorBody(foreign,f.state().actorLocations().get(foreign).body().offset(1,0,0));
        List<ProposedEvent> events;
        try(var forbidden=PedestrianRoutePlanning.bind((geometry,from,to)->{throw new AssertionError("equipment publication searched again");})) {
            events=publish(completed,current,21013);
        }
        var selected=events.stream().map(ProposedEvent::payload).filter(GuardDutyEvent.Changed.class::isInstance).map(GuardDutyEvent.Changed.class::cast).findFirst().orElseThrow();
        assertEquals(returning?GuardDutyEvent.Change.RETURN_SELECTED:GuardDutyEvent.Change.RESELECTED,selected.change());
        assertEquals(f.duty().weapon(),selected.selection().orElseThrow().item());
        var after=new ModelEventDriver().apply(current,events,21013);
        assertEquals(current.inventory(),after.inventory(),"selection grants neither resource custody nor arrival");
        assertEquals(current.actorLocations(),after.actorLocations());assertFalse(after.actorMovements().containsKey(f.duty().execution().actorId()));
        assertEquals(f.duty().revision()+1,after.strategicPlans().guards().get(f.duty().id()).revision());
        assertTrue(events.contains(GuardContinuation.wake(f.duty().id(),21013)));
        var codec=new FrontierWorldStateCodec();assertEquals(after,codec.decode(codec.encode(after)));
    }
    @ParameterizedTest @ValueSource(booleans={false,true})
    void sourceOrReceiverCustodyAndOwnBodyAreRecheckedBeforePublication(boolean returning) {
        var f=fixture(returning,false);var completed=advice(f).prepare();
        var selection=publish(completed,f.state(),21003).stream().map(ProposedEvent::payload).filter(GuardDutyEvent.Changed.class::isInstance)
                .map(GuardDutyEvent.Changed.class::cast).findFirst().orElseThrow().selection().orElseThrow();
        var changed=f.state().withInventory(f.state().inventory().withSurfaceStatus(selection.source().containerId(),ContainerSurfaceStatus.CONFLICT));
        assertTrue(completed.revalidate(changed,new SimInstant(21003)).isEmpty());
        var actor=f.duty().execution().actorId();
        assertTrue(completed.revalidate(f.state().withActorBody(actor,f.state().actorLocations().get(actor).body().offset(1,0,0)),new SimInstant(21003)).isEmpty());
        assertTrue(completed.revalidate(ActorBodyAuthority.demand(f.state(),actor),new SimInstant(21003)).isEmpty());
        assertTrue(completed.revalidate(f.state(),new SimInstant(21001)).isEmpty());
        var item=f.state().inventory().items().get(f.duty().weapon());
        var stolen=f.state().withInventory(f.state().inventory().moveObservedItem(item.id(),item.custody(),new InventoryCustody.Player(new UUID(31,19))));
        assertTrue(completed.revalidate(stolen,new SimInstant(21003)).isEmpty());
    }
    @Test void negativeRouteIsNotResearchedOnTheWriterAndChangedContactGeometryInvalidatesIt() throws Exception {
        var f=fixture(false,true);ScheduledAdvisory.Completion<FrontierWorldState> completed;
        try(var noPath=PedestrianRoutePlanning.bind((geometry,from,to)->new PedestrianRouteResult(PedestrianRouteResult.Status.NO_PATH,List.of(),1,1,"test:equipment-no-path"))) {
            completed=advice(f).prepare();
        }
        try(var forbidden=PedestrianRoutePlanning.bind((geometry,from,to)->{throw new AssertionError("negative equipment route was researched");})) {
            assertInstanceOf(ScheduleEffect.Rescheduled.class,publish(completed,f.state(),21009).getFirst().payload());
        }
        var target=f.replacement().station();
        var damaged=f.state().recordPhysicalDelta(new PhysicalDelta(target.support().offset(0,1,0),PhysicalDeltaKind.UNKNOWN_SCAR,
                Optional.empty(),Optional.empty(),"test:equipment-negative-contact-damaged"));
        assertTrue(completed.revalidate(damaged,new SimInstant(21009)).isEmpty());
    }
    @Test void aCompletedNegativeForAnAlternativeContactRetainsTheActualPortOfEachQuery() throws Exception {
        var f=fixture(false,true);var preferred=f.replacement().station();
        var state=f.state().recordPhysicalDelta(new PhysicalDelta(preferred.support().offset(0,1,0),PhysicalDeltaKind.UNKNOWN_SCAR,
                Optional.empty(),Optional.empty(),"test:preferred-equipment-contact-blocked"));
        var detailed=new ArrayList<SurfaceAnchor>();
        var planner=new PedestrianRoutePlanner() {
            public PedestrianRouteResult query(PedestrianRouteGeometry geometry,SurfaceAnchor from,SurfaceAnchor to) {
                detailed.add(to);return new PedestrianRouteResult(PedestrianRouteResult.Status.NO_PATH,List.of(),1,1,"test:alternate-contact-no-path");
            }
            public PedestrianRouteResult query(PedestrianRouteGeometry geometry,SurfaceAnchor from,SurfaceAnchor to,PedestrianRouteExtent extent) {
                return extent.estimateOnly()?new PedestrianRouteResult(PedestrianRouteResult.Status.ESTIMATED,List.of(),1,1,"test:contact-estimate",
                        Optional.of(new PedestrianRouteEstimate(from,to,Math.max(1,from.manhattanDistance(to))))):query(geometry,from,to);
            }
        };
        var current=new Fixture(state,f.duty(),f.action(),f.replacement());ScheduledAdvisory.Completion<FrontierWorldState> completed;
        try(var binding=PedestrianRoutePlanning.bind(planner)){completed=advice(current).prepare();}
        assertFalse(detailed.isEmpty());assertTrue(detailed.stream().noneMatch(preferred::equals),"the blocked hint must be replaced by a supported contact");
        try(var forbidden=PedestrianRoutePlanning.bind((geometry,from,to)->{throw new AssertionError("alternative contact was rediscovered at publication");})) {
            assertInstanceOf(ScheduleEffect.Rescheduled.class,publish(completed,state,21003).getFirst().payload());
        }
    }
    @Test void aRetainedReturnCanChooseAnotherWarehouseAfterTheWeaponWasRepaired() {
        var f=fixture(true,false);var worn=f.state().inventory().items().get(f.duty().weapon());
        var repaired=f.state().withInventory(f.state().inventory().changeCondition(worn,new ItemCondition(worn.condition().maximumDamage(),0)));
        assertTrue(GuardEquipment.held(repaired,f.duty()));assertFalse(GuardStaffingRelease.requested(repaired,f.duty()));
        var current=new Fixture(repaired,f.duty(),f.action(),f.replacement());
        var events=publish(advice(current).prepare(),repaired,21004);
        var after=new ModelEventDriver().apply(repaired,events,21004);
        assertEquals(GuardDuty.Phase.RETURNING,after.strategicPlans().guards().get(f.duty().id()).phase());
        assertNotEquals(f.duty().source().containerId(),after.strategicPlans().guards().get(f.duty().id()).source().containerId());
        assertEquals(repaired.inventory(),after.inventory());
    }
    @Test void revokingTheCpuGrantAdvancesOneCandidateAndRetainsTheNextWithoutReplayingThePrefix() throws Exception {
        var f=fixture(false,true);var origin=f.state().actorLocations().get(f.duty().execution().actorId()).supportingSurface();
        var queryCounts=new java.util.concurrent.atomic.AtomicInteger();
        var search=new ResourceStorageRouteSearch<>(f.state(),f.duty().execution().actorId(),List.of(
                new ResourceStorageRouteSearch.Candidate<>("first",f.replacement()),
                new ResourceStorageRouteSearch.Candidate<>("second",f.duty().source())));
        try(var noPath=PedestrianRoutePlanning.bind((geometry,from,to)->{
            queryCounts.incrementAndGet();return new PedestrianRouteResult(PedestrianRouteResult.Status.NO_PATH,List.of(),1,1,"test:cursor-no-path");
        });var grant=PreparationSliceBudget.bind(()->false)) {
            assertFalse(search.advance(8),"one finite candidate progresses despite an exhausted CPU grant");
            assertFalse(search.waiting());int first=queryCounts.get();assertTrue(first>0);
            assertTrue(search.advance(8));assertTrue(queryCounts.get()>first);assertTrue(search.found().isEmpty());
            int finished=queryCounts.get();assertTrue(search.advance(8));assertEquals(finished,queryCounts.get(),"a finished cursor does no further work");
        }
        try(var forbidden=PedestrianRoutePlanning.bind((geometry,from,to)->{throw new AssertionError("negative cursor publication performed routing");})) {
            assertTrue(search.current(f.state()));
        }
    }
    @Test void aRouteWaitIsAddressedToTheStockAndRetiresWhenThatStockOrItsCustodyIsLost() throws Exception {
        var f=fixture(false,true);ScheduledAdvisory.Completion<FrontierWorldState> completed;
        try(var planning=PedestrianRoutePlanning.bind((geometry,from,to)->new PedestrianRouteResult(
                PedestrianRouteResult.Status.PLANNING,List.of(),0,0,"test:equipment-route-pending"))) {
            completed=advice(f).prepare();
        }
        var held=completed.hold(f.state(),new SimInstant(21003)).orElseThrow().proof();
        assertEquals(f.action(),held.action());assertTrue(held.wakeKeys().contains(f.replacement().containerId()));
        assertTrue(held.wakeKeys().contains(f.duty().weapon()));assertTrue(held.stillHeld().test(f.state()));
        var lostContainer=f.state().withInventory(f.state().inventory().withSurfaceStatus(f.replacement().containerId(),ContainerSurfaceStatus.CONFLICT));
        assertFalse(held.stillHeld().test(lostContainer));
        var item=f.state().inventory().items().get(f.duty().weapon());
        var stolen=f.state().withInventory(f.state().inventory().moveObservedItem(item.id(),item.custody(),new InventoryCustody.Player(new UUID(91,71))));
        assertFalse(held.stillHeld().test(stolen));assertTrue(completed.revalidate(f.state(),new SimInstant(21003)).isEmpty());
    }
    @Test void aWaitingProofDoesNotChangeWhenItsCursorContinuesOnAnotherWorker() throws Exception {
        var f=fixture(false,true);var actor=f.state().actorLocations().get(f.duty().execution().actorId());var origin=actor.supportingSurface();
        var search=WorkEquipmentSelection.search(f.state(),f.duty().home(),f.duty().execution().actorId(),GuardEquipment.requirements(f.duty().method()),Set.of());
        java.util.function.BiPredicate<FrontierWorldState,Set<SubjectId>> waitingProof;
        try(var pending=PedestrianRoutePlanning.bind((geometry,from,to)->new PedestrianRouteResult(PedestrianRouteResult.Status.PLANNING,List.of(),0,0,"test:immutable-wait"))) {
            assertTrue(search.advance(8));assertTrue(search.waiting());waitingProof=search.proof();assertTrue(waitingProof.test(f.state(),Set.of()));
        }
        var id=f.duty().execution().actorId();var location=f.state().actorLocations().get(id);
        var contact=new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact(origin,origin.x()+.925,origin.y()+1,origin.z()+.5);
        var changedPose=location.withPhysicalObservation(location.body(),location.condition(),Optional.of(
                new io.farfrontier.palemirror.frontier.v3.model.execution.ActorDeparturePose(
                        new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId(id,1),contact)));
        var sameCell=f.state().withChanges(FrontierWorldStateUpdate.begin().actorLocations(
                ImmutableLookupMap.withEntry(f.state().actorLocations(),id,changedPose)));
        assertFalse(waitingProof.test(sameCell,Set.of()),"a route wait cannot inherit another sub-cell departure in the same body cell");
        assertTrue(search.advance(8));assertFalse(search.waiting());var selected=search.selection().orElseThrow();
        var path=selected.route().orElseThrow().route();
        var away=java.util.stream.Stream.of(origin.offset(8,0,0),origin.offset(-8,0,0),origin.offset(0,0,8),origin.offset(0,0,-8))
                .filter(point->path.stream().allMatch(onPath->onPath.manhattanDistance(point)>4)).findFirst().orElseThrow();
        var changed=f.state().recordPhysicalDelta(new PhysicalDelta(away.support().offset(0,1,0),PhysicalDeltaKind.UNKNOWN_SCAR,
                Optional.empty(),Optional.empty(),"test:old-contact-survey-changed"));
        assertTrue(search.current(changed,Set.of()),"the final selected path still fits");
        assertFalse(waitingProof.test(changed,Set.of()),"an older wait retains its surveyed facts instead of reading the mutable cursor's new result");
    }
    @Test void aRouteWaitResumesTheSameKernelActionWithoutStartingAnExactWorker() throws Exception {
        var f=fixture(false,true);var base=FrontierWorldRuntimeDefinition.configuration(f.state().bootstrap());var actual=base.scheduledPlanner();
        var checked=new ScheduledActionPlanner<FrontierWorldState>() {
            public List<ProposedEvent> plan(FrontierWorldState s,ScheduledAction a){return actual.plan(s,a);}
            public Optional<ScheduledAdvisory<FrontierWorldState>> advice(FrontierWorldState s,ScheduledAction a,SimInstant at){return actual.advice(s,a,at);}
            public ScheduledCalculation begin(FrontierWorldState s,ScheduledAction a,SimInstant at){throw new AssertionError("equipment entered the exact worker");}
            public ScheduledCalculation beginPreparation(ScheduledPreparation p){assertInstanceOf(ScheduledPreparation.Ready.class,p);return ScheduledActionPlanner.super.beginPreparation(p);}
        };
        var engine=FrontierEngines.createCanonicalStateAccess(new FrontierEngineConfiguration<>(base.worldId(),f.state(),new SimInstant(21001),
                base.commandPlanner(),checked,base.reducer(),base.stateCodec(),base.projectionMapper(),base.limits(),List.of(f.action()),
                base.transactionCommitter(),base.stateValidator(),base.executionMetrics(),base.kernelQuarantineReporter()));
        var waits=new PedestrianPlanningWakeIndex();
        try(var routes=new CooperativePedestrianPlanner();var binding=PedestrianRoutePlanning.bind(routes);var wake=PedestrianPlanningContinuations.bind(waits)) {
            var pending=engine.advanceTo(new SimInstant(21002),new WorkBudget(1,1000));
            assertEquals(EngineStatus.Kind.ACTIVE,pending.status().kind(),pending.status().toString());
            assertTrue(waits.waitingCount()>0);assertTrue((routes.pendingCount() + routes.deferredCount())>0);assertFalse(engine.hasPendingCalculation());
            assertEquals(f.state(),engine.canonicalState().state());assertTrue(engine.retainsScheduledAction(f.action()));
            for(int turn=0;turn<2000 && (routes.pendingCount() + routes.deferredCount())>0;turn++)routes.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK,()->true);
            assertEquals(0,(routes.pendingCount() + routes.deferredCount()));waits.changed(routes.drainChanges(),PedestrianRoutePlanning::readFact);
            assertTrue(waits.ready(new SimInstant(21002),engine::retainsScheduledAction).contains(f.action()));
            assertTrue(engine.signalScheduledReadiness(f.action()));waits.resumed(f.action(),f.action());
            for(int turn=0;turn<8 && engine.canonicalState().state().strategicPlans().guards().get(f.duty().id()).equals(f.duty());turn++) {
                var resumed=engine.advanceTo(new SimInstant(21002),new WorkBudget(1,1000));
                assertEquals(EngineStatus.Kind.ACTIVE,resumed.status().kind(),resumed.status().toString());
                if((routes.pendingCount() + routes.deferredCount())>0) {
                    for(int slice=0;slice<2000 && (routes.pendingCount() + routes.deferredCount())>0;slice++)routes.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK,()->true);
                    waits.changed(routes.drainChanges(),PedestrianRoutePlanning::readFact);
                    if(waits.ready(new SimInstant(21002),engine::retainsScheduledAction).contains(f.action())) {
                        assertTrue(engine.signalScheduledReadiness(f.action()));waits.resumed(f.action(),f.action());
                    }
                }
            }
            assertEquals(f.duty().revision()+1,engine.canonicalState().state().strategicPlans().guards().get(f.duty().id()).revision());
            assertEquals(f.state().inventory(),engine.canonicalState().state().inventory());assertFalse(engine.hasPendingCalculation());
        }
    }
}
