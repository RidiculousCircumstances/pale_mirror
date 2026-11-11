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

class GuardEquipmentProgressAdviceTest {
    private static final Map<FrontierBootstrap,FrontierEngineConfiguration<FrontierWorldState,FrontierWorldProjection>> CONFIGURATIONS=new IdentityHashMap<>();
    private record Fixture(FrontierWorldState state,GuardDuty duty,ScheduledAction action) { }
    private static FrontierEngineConfiguration<FrontierWorldState,FrontierWorldProjection> configuration(FrontierWorldState state) {
        return CONFIGURATIONS.computeIfAbsent(state.bootstrap(),FrontierWorldRuntimeDefinition::configuration);
    }
    private static ScheduledAdvisory<FrontierWorldState> advice(FrontierWorldState state,ScheduledAction action,long tick) {
        return configuration(state).scheduledPlanner().advice(state,action,new SimInstant(tick)).orElseThrow();
    }
    private static List<ProposedEvent> publish(ScheduledAdvisory.Completion<FrontierWorldState> completion,FrontierWorldState state,long tick) {
        var preparation=completion.revalidate(state,new SimInstant(tick)).orElseThrow(()->new AssertionError(completion.rejectionReason()));
        assertInstanceOf(ScheduledPreparation.Ready.class,preparation);
        return preparation.prepare().get();
    }
    private static Fixture fixture(boolean returning) {
        var selected=GuardEquipmentSelectionAdviceTest.fixture(returning,false);
        var state=new ModelEventDriver().apply(selected.state(),publish(advice(selected.state(),selected.action(),21002).prepare(),selected.state(),21002),21002);
        var duty=state.strategicPlans().guards().get(selected.duty().id());
        state=state.withActorBody(duty.execution().actorId(),duty.source().station().standingBody());
        assertTrue(GuardAuthority.goalAvailable(state,duty));assertTrue(ServiceAccessCoordinator.available(state,GuardAuthority.service(duty)));
        return new Fixture(state,duty,GuardContinuation.progress(duty.id(),21004));
    }
    private static FrontierWorldState foreignMotion(Fixture f) {
        var actor=f.state().bootstrap().settlements().getLast().residents().getLast().id();
        return f.state().withActorBody(actor,f.state().actorLocations().get(actor).body().offset(1,0,0));
    }
    @Test void delayedColdIssueTransfersOnceAndCreatesACurrentClockClearanceWithoutWriterSearch() throws Exception {
        var f=fixture(false);var completion=advice(f.state(),f.action(),21004).prepare();var current=foreignMotion(f);
        List<ProposedEvent> events;
        try(var forbidden=PedestrianRoutePlanning.bind((geometry,from,to)->{throw new AssertionError("equipment publication performed route selection");})) {
            events=publish(completion,current,21017);
        }
        var after=new ModelEventDriver().apply(current,events,21017);var actor=f.duty().execution().actorId();
        assertEquals(new InventoryCustody.Actor(actor),after.inventory().items().get(f.duty().weapon()).custody());
        assertEquals(GuardDuty.Phase.ON_DUTY,after.strategicPlans().guards().get(f.duty().id()).phase());
        var clearance=after.actorMovements().get(actor);assertNotNull(clearance);
        assertEquals(21017,clearance.issuedAtTick());assertEquals(21018,clearance.order().goalRevision());
        assertInstanceOf(ActorMovementContext.ResourceAccessExit.class,clearance.context());assertEquals(f.duty().execution(),clearance.executionId());
        assertEquals(current.actorLocations(),after.actorLocations(),"equipment receipt does not teleport the resident out of the source");
        var codec=new FrontierWorldStateCodec();assertEquals(after,codec.decode(codec.encode(after)));
        assertTrue(completion.revalidate(after,new SimInstant(21018)).isEmpty(),"an issue cannot be published twice");
    }
    @ParameterizedTest @ValueSource(booleans={false,true})
    void aCurrentNativeRequestUsesThePublicationClockWithoutChangingCustodyBeforeItsReceipt(boolean returning) throws Exception {
        var f=fixture(returning);var actor=f.duty().execution().actorId();
        var state=ActorBodyAuthority.demand(f.state(),actor);assertFalse(ActorExecutionCoordinator.coldAvailable(state,actor));
        var completion=advice(state,f.action(),21004).prepare();List<ProposedEvent> events;
        try(var forbidden=PedestrianRoutePlanning.bind((geometry,from,to)->{throw new AssertionError("native request publication selected a route");})) {
            events=publish(completion,state,21019);
        }
        var intent=events.stream().map(ProposedEvent::payload).filter(PhysicalIntentPrepared.class::isInstance)
                .map(PhysicalIntentPrepared.class::cast).findFirst().orElseThrow().intent();
        assertEquals(returning?PhysicalIntentKind.EQUIPMENT_RETURN:PhysicalIntentKind.EQUIPMENT_ISSUE,intent.kind());
        assertEquals(21019,intent.equipmentServiceRequest().orElseThrow().requestedAtTick());
        var after=new ModelEventDriver().apply(state,events,21019);
        assertEquals(state.inventory(),after.inventory());assertEquals(f.duty(),after.strategicPlans().guards().get(f.duty().id()));
        assertTrue(GuardAuthority.equipmentPending(after,f.duty()));assertTrue(completion.revalidate(after,new SimInstant(21020)).isEmpty());
        var waitingAction=GuardContinuation.progress(f.duty().id(),21020);
        var waiting=advice(after,waitingAction,21020).prepare();var hold=waiting.hold(after,new SimInstant(21020)).orElseThrow().proof();
        assertTrue(hold.stillHeld().test(after));assertTrue(hold.wakeKeys().contains(f.duty().source().containerId()));
        assertTrue(waiting.revalidate(after,new SimInstant(21020)).isEmpty());assertEquals("GUARD_EQUIPMENT_WAIT",waiting.rejectionReason());
        var base=configuration(after);
        var engine=FrontierEngines.createCanonicalStateAccess(new FrontierEngineConfiguration<>(base.worldId(),after,new SimInstant(21019),
                base.commandPlanner(),base.scheduledPlanner(),base.reducer(),base.stateCodec(),base.projectionMapper(),base.limits(),List.of(waitingAction),
                base.transactionCommitter(),base.stateValidator(),base.executionMetrics(),base.kernelQuarantineReporter()));
        for(long tick:new long[]{21020,21070}) {
            var held=engine.advanceTo(new SimInstant(tick),new WorkBudget(3,1000));
            assertEquals(EngineStatus.Kind.ACTIVE,held.status().kind(),held.status().toString());assertFalse(engine.hasPendingCalculation());
            assertEquals(after,engine.canonicalState().state());assertTrue(engine.retainsScheduledAction(waitingAction),"receipt wait cannot become a periodic rescheduled action");
        }
    }
    @Test void changedExitGeometryStockAndBodyAuthorityRetireAnAlreadyPreparedColdIssue() {
        var f=fixture(false);var completion=advice(f.state(),f.action(),21004).prepare();
        var prepared=ResourceAccessClearance.prepare(f.state(),f.duty().source().containerId(),f.duty().execution());
        var exit=prepared.movement(21004).orElseThrow().order().legalStations().getFirst();
        var damaged=f.state().recordPhysicalDelta(new PhysicalDelta(exit.support().offset(0,1,0),PhysicalDeltaKind.UNKNOWN_SCAR,
                Optional.empty(),Optional.empty(),"test:equipment-clearance-changed"));
        assertFalse(prepared.current(damaged));assertTrue(completion.revalidate(damaged,new SimInstant(21005)).isEmpty());
        var actor=f.duty().execution().actorId();assertTrue(completion.revalidate(ActorBodyAuthority.demand(f.state(),actor),new SimInstant(21005)).isEmpty());
        var item=f.state().inventory().items().get(f.duty().weapon());
        var stolen=f.state().withInventory(f.state().inventory().moveObservedItem(item.id(),item.custody(),new InventoryCustody.Player(new UUID(131,81))));
        assertTrue(completion.revalidate(stolen,new SimInstant(21005)).isEmpty());assertTrue(completion.revalidate(f.state(),new SimInstant(21003)).isEmpty());
    }
    @Test void aColdReturnClearsTheActualSourceAndReleasesTheAppointmentOnlyAfterDeparture() {
        var f=fixture(true);var driver=new ModelEventDriver();
        var state=driver.apply(f.state(),publish(advice(f.state(),f.action(),21004).prepare(),f.state(),21013),21013);
        assertInstanceOf(InventoryCustody.ContainerSlot.class,state.inventory().items().get(f.duty().weapon()).custody());
        assertTrue(state.actorExecutions().owns(f.duty().execution().actorId(),f.duty().execution().activityKind(),f.duty().id()));
        var action=GuardContinuation.progress(f.duty().id(),21014);
        state=driver.apply(state,publish(advice(state,action,21014).prepare(),state,21021),21021);
        var movement=state.actorMovements().get(f.duty().execution().actorId());assertNotNull(movement);
        assertEquals(21021,movement.issuedAtTick());assertEquals(21022,movement.order().goalRevision());
        long tick=21022;
        for(int step=0;step<32 && state.actorMovements().containsKey(f.duty().execution().actorId());step++) {
            movement=state.actorMovements().get(f.duty().execution().actorId());
            tick=Math.max(tick,movement.coldTravel().map(TimedKnownRoute::arrivalTick).orElse(tick));
            var due=ActorMovementProcess.progress(movement,tick);
            state=driver.apply(state,publish(advice(state,due,tick).prepare(),state,tick),tick);tick++;
        }
        assertFalse(state.actorMovements().containsKey(f.duty().execution().actorId()));
        assertTrue(ServiceAccessCoordinator.boundary(state,f.duty().source().containerId()).cleared(state.actorLocations().get(f.duty().execution().actorId()).body()));
        var finish=GuardContinuation.progress(f.duty().id(),tick);
        state=driver.apply(state,publish(advice(state,finish,tick).prepare(),state,tick),tick);
        assertFalse(state.strategicPlans().guards().containsKey(f.duty().id()));
        assertFalse(WorkEquipmentClaimComposition.reserved(state).contains(f.duty().weapon()));
        assertEquals(Optional.empty(),state.actorExecutions().actors().get(f.duty().execution().actorId()).current());
        var codec=new FrontierWorldStateCodec();assertEquals(state,codec.decode(codec.encode(state)));
    }
    @Test void guardBookkeepingCanYieldToTheExistingClearanceDespiteNewBodyObservations() {
        var f=fixture(false);var driver=new ModelEventDriver();
        var state=driver.apply(f.state(),publish(advice(f.state(),f.action(),21004).prepare(),f.state(),21017),21017);
        var actor=f.duty().execution().actorId();var movement=state.actorMovements().get(actor);assertNotNull(movement);
        var action=GuardContinuation.progress(f.duty().id(),21018);var completion=advice(state,action,21018).prepare();
        var observed=state.withActorBody(actor,state.actorLocations().get(actor).body().offset(0,0,1));
        var events=publish(completion,observed,21022);assertEquals(1,events.size());assertInstanceOf(ScheduleEffect.Cancelled.class,events.getFirst().payload());
        var after=driver.apply(observed,events,21022);
        assertEquals(observed.actorLocations(),after.actorLocations());assertEquals(observed.actorMovements(),after.actorMovements());
        assertEquals(observed.inventory(),after.inventory());assertEquals(observed.strategicPlans(),after.strategicPlans());
        var retired=ActorMovementProcess.retireOwned(state,movement,21022,FrontierWorldStateUpdate.begin());
        assertTrue(completion.revalidate(retired,new SimInstant(21022)).isEmpty());
    }
    @Test void withdrawalUsesTheCurrentBodyAndCannotRetireARestoredSource() {
        var f=fixture(false);var actor=f.duty().execution().actorId();var driver=new ModelEventDriver();
        var knowledge=ResourceStorageNavigation.forDeparture(f.state(),f.duty().source().station(),f.duty().source()).forActor(f.state(),actor);
        var origin=java.util.stream.IntStream.range(3,12).mapToObj(dx->KnownPedestrianGround.forFrontier(f.state())
                .at(f.duty().source().station().x()+dx,f.duty().source().station().z())).filter(knowledge::clearStation).findFirst().orElseThrow();
        var state=f.state().withActorBody(actor,origin.standingBody());
        var movement=new ActorMovement(f.duty().order(),21004,new ActorMovementContext.GuardEquipment(f.duty().id(),f.duty().revision()),f.duty().execution());
        state=driver.apply(state,ActorMovementProcess.planStart(movement),21004);
        var item=state.inventory().items().get(f.duty().weapon());
        var lost=state.withInventory(state.inventory().moveObservedItem(item.id(),item.custody(),new InventoryCustody.Player(new UUID(171,51))));
        var action=GuardContinuation.progress(f.duty().id(),21005);var completion=advice(lost,action,21005).prepare();
        assertTrue(completion.revalidate(state,new SimInstant(21006)).isEmpty(),"a newly restored exact source invalidates withdrawal");
        var observed=lost.withActorBody(actor,origin.offset(0,0,1).standingBody());
        var after=driver.apply(observed,publish(completion,observed,21008),21008);
        assertFalse(after.actorMovements().containsKey(actor));assertEquals(observed.actorLocations(),after.actorLocations());
        assertEquals(observed.inventory(),after.inventory());assertEquals(f.duty(),after.strategicPlans().guards().get(f.duty().id()));
    }
    @Test void staffingWithdrawalInterruptsTheCurrentCheckpointAndRestoredPermissionRejectsIt() {
        var f=fixture(false);var actor=f.duty().execution().actorId();var driver=new ModelEventDriver();
        var knowledge=ResourceStorageNavigation.forDeparture(f.state(),f.duty().source().station(),f.duty().source()).forActor(f.state(),actor);
        var origin=java.util.stream.IntStream.range(3,12).mapToObj(dx->KnownPedestrianGround.forFrontier(f.state())
                .at(f.duty().source().station().x()+dx,f.duty().source().station().z())).filter(knowledge::clearStation).findFirst().orElseThrow();
        var initial=f.state().withActorBody(actor,origin.standingBody());
        var movement=new ActorMovement(f.duty().order(),21004,new ActorMovementContext.GuardEquipment(f.duty().id(),f.duty().revision()),f.duty().execution());
        initial=driver.apply(initial,ActorMovementProcess.planStart(movement),21004);
        var permissions=SettlementWorkPolicy.permissions(initial,f.duty().home()).withoutResident(actor);
        var withdrawn=initial.withStrategicPlans(initial.strategicPlans().withWorkPermissions(f.duty().home(),permissions));
        assertTrue(GuardStaffingRelease.requested(withdrawn,f.duty()));
        var action=GuardContinuation.progress(f.duty().id(),21005);var completed=advice(withdrawn,action,21005).prepare();
        assertTrue(completed.revalidate(initial,new SimInstant(21006)).isEmpty(),"restored staffing must retire a prepared withdrawal");
        var observed=withdrawn.withActorBody(actor,origin.offset(0,0,1).standingBody());
        var events=publish(completed,observed,21008);
        var checkpoint=events.stream().map(ProposedEvent::payload).filter(ActorMovementInterrupted.class::isInstance)
                .map(ActorMovementInterrupted.class::cast).findFirst().orElseThrow();
        assertEquals(21008,checkpoint.atTick());assertEquals(observed.actorLocations().get(actor).body(),checkpoint.retainedBody());
        var following=driver.apply(observed,events,21008);
        assertFalse(following.actorMovements().containsKey(actor));assertEquals(observed.actorLocations(),following.actorLocations());
        assertEquals(observed.inventory(),following.inventory(),"checkpointing never confiscates or transfers the weapon");
        var finish=GuardContinuation.progress(f.duty().id(),21009);
        following=driver.apply(following,publish(advice(following,finish,21009).prepare(),following,21011),21011);
        assertFalse(following.strategicPlans().guards().containsKey(f.duty().id()));
        assertEquals(Optional.empty(),following.actorExecutions().actors().get(actor).current());
    }
    @Test void anUnarmedOnDutyGuardReleasesOnlyItsWithdrawnAppointment() throws Exception {
        var f=GuardEquipmentSelectionAdviceTest.fixture(false,false);var duty=f.duty().equipped();var actor=duty.execution().actorId();
        var initial=f.state().withStrategicPlans(f.state().strategicPlans().withGuard(duty));
        var withdrawn=initial.withStrategicPlans(initial.strategicPlans().withWorkPermissions(duty.home(),
                SettlementWorkPolicy.permissions(initial,duty.home()).withoutResident(actor)));
        assertFalse(GuardEquipment.carried(withdrawn,duty));assertTrue(GuardStaffingRelease.requested(withdrawn,duty));
        var completed=advice(withdrawn,f.action(),21002).prepare();
        assertTrue(completed.revalidate(initial,new SimInstant(21003)).isEmpty(),"restoring staffing permission revokes a prepared release");
        assertTrue(completed.revalidate(ActorBodyAuthority.demand(withdrawn,actor),new SimInstant(21003)).isEmpty(),"another physical incarnation revokes the old release proof");
        var other=withdrawn.bootstrap().settlements().getLast().residents().getLast().id();
        var changed=withdrawn.withActorBody(other,withdrawn.actorLocations().get(other).body().offset(1,0,0));
        List<ProposedEvent> events;
        try(var forbidden=PedestrianRoutePlanning.bind((g,a,b)->{throw new AssertionError("terminal release searched for work or a route");})) {
            events=publish(completed,changed,21009);
        }
        var after=new ModelEventDriver().apply(changed,events,21009);
        assertFalse(after.strategicPlans().guards().containsKey(duty.id()));assertTrue(after.actorExecutions().actors().get(actor).current().isEmpty());
        assertEquals(changed.actorLocations(),after.actorLocations());assertEquals(changed.inventory(),after.inventory());
        assertTrue(events.contains(ResidentActivityProcess.wakeAfterActivity(actor,21009)));
        assertTrue(completed.revalidate(after,new SimInstant(21010)).isEmpty());
    }
    @Test void theKernelEquipsWithoutTheGlobalExactWorker() {
        var f=fixture(false);var base=configuration(f.state());var actual=base.scheduledPlanner();
        var checked=new ScheduledActionPlanner<FrontierWorldState>() {
            public List<ProposedEvent> plan(FrontierWorldState state,ScheduledAction action){return actual.plan(state,action);}
            public Optional<ScheduledAdvisory<FrontierWorldState>> advice(FrontierWorldState state,ScheduledAction action,SimInstant at){return actual.advice(state,action,at);}
            public ScheduledCalculation begin(FrontierWorldState state,ScheduledAction action,SimInstant at){throw new AssertionError("finite equipment execution entered exact worker");}
            public ScheduledCalculation beginPreparation(ScheduledPreparation preparation){assertInstanceOf(ScheduledPreparation.Ready.class,preparation);return ScheduledActionPlanner.super.beginPreparation(preparation);}
        };
        var engine=FrontierEngines.createCanonicalStateAccess(new FrontierEngineConfiguration<>(base.worldId(),f.state(),new SimInstant(21003),
                base.commandPlanner(),checked,base.reducer(),base.stateCodec(),base.projectionMapper(),base.limits(),List.of(f.action()),
                base.transactionCommitter(),base.stateValidator(),base.executionMetrics(),base.kernelQuarantineReporter()));
        var advanced=engine.advanceTo(new SimInstant(21004),new WorkBudget(1,1000));
        assertEquals(EngineStatus.Kind.ACTIVE,advanced.status().kind(),advanced.status().toString());assertFalse(engine.hasPendingCalculation());
        assertEquals(GuardDuty.Phase.ON_DUTY,engine.canonicalState().state().strategicPlans().guards().get(f.duty().id()).phase());
        assertInstanceOf(ActorMovementContext.ResourceAccessExit.class,engine.canonicalState().state().actorMovements().get(f.duty().execution().actorId()).context());
    }
}
