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

class GuardMovementAdviceTest {
    private static final class Base { static final FrontierWorldState STATE = GuardDutyTest.armed(); }
    private record Fixture(FrontierWorldState state, GuardDuty duty, ActorMovement movement, ScheduledAction action) { }
    private static Fixture fixture(boolean equipment) {
        var state = Base.STATE;
        var duty = state.strategicPlans().guards().values().iterator().next();
        if (equipment) {
            state = returnSword(state, duty);
            duty = duty.acquiring(duty.weapon(), duty.source());
            state = state.withStrategicPlans(state.strategicPlans().withGuard(duty));
        } else {
            state = new ModelEventDriver().apply(state, GuardWorkProcess.progress(state,
                    GuardContinuation.progress(duty.id(), 21000), 21000), 21000);
            duty = state.strategicPlans().guards().get(duty.id());
            assertTrue(duty.mission().isPresent());
        }
        var actor = duty.execution().actorId();
        var home = FrontierWorldStateSupport.settlement(state.bootstrap(), duty.home());
        var origin = DeclaredRouteFixtures.openStreet(state, home);
        var order = equipment ? duty.order() : duty.missionOrder();
        assertFalse(order.arrivedAt(origin));
        state = state.withActorBody(actor, origin.standingBody());
        ActorMovementContext context = equipment ? new ActorMovementContext.GuardEquipment(duty.id(), duty.revision())
                : new ActorMovementContext.GuardMissionLeg(duty.id(), duty.revision());
        var movement = new ActorMovement(order, 21001, context, duty.execution());
        state = ActorMovementProcess.reduceStarted(state, actor, new ActorMovementStarted(movement));
        return new Fixture(state, duty, movement, ActorMovementProcess.progress(movement, 21002));
    }
    private static FrontierWorldState returnSword(FrontierWorldState state, GuardDuty duty) {
        var sword = state.inventory().items().get(duty.weapon());
        return state.withInventory(state.inventory().moveObservedItem(sword.id(), sword.custody(),
                new InventoryCustody.ContainerSlot(duty.source().containerId(), state.inventory().firstFreeSlot(duty.source().containerId()).orElseThrow())));
    }
    private static ScheduledAdvisory<FrontierWorldState> advice(FrontierWorldState state, ScheduledAction action, long at) {
        return FrontierWorldRuntimeDefinition.configuration(state.bootstrap()).scheduledPlanner()
                .advice(state, action, new SimInstant(at)).orElseThrow();
    }
    private static List<ProposedEvent> publish(ScheduledAdvisory.Completion<FrontierWorldState> completed, FrontierWorldState state, long at) {
        return completed.revalidate(state, new SimInstant(at)).orElseThrow(() -> new AssertionError(completed.rejectionReason())).prepare().get();
    }
    private static ActorMovementColdAdvanced advance(List<ProposedEvent> events) {
        return events.stream().map(ProposedEvent::payload).filter(ActorMovementColdAdvanced.class::isInstance)
                .map(ActorMovementColdAdvanced.class::cast).findFirst().orElseThrow();
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void independentMotionDoesNotDiscardTheRouteAndDelayedPublicationStartsOneCurrentClock(boolean equipment) throws Exception {
        var f = fixture(equipment);
        var work = advice(f.state(), f.action(), 21002);
        assertEquals(new ScheduledExecutionOwner(equipment ? ScheduledExecutionOwner.Kind.SETTLEMENT : ScheduledExecutionOwner.Kind.COMBAT,
                f.duty().home()), work.executionOwner());
        var completed = work.prepare();
        var other = f.state().bootstrap().settlements().getLast().residents().getLast().id();
        var current = f.state().withActorBody(other, f.state().actorLocations().get(other).body().offset(1, 0, 0));
        List<ProposedEvent> events;
        try (var forbidden = PedestrianRoutePlanning.bind((geometry, start, target) -> { throw new AssertionError("publication started a replacement search"); })) {
            events = publish(completed, current, 21009);
        }
        var event = advance(events);
        assertEquals(21009, event.atTick());
        assertTrue(event.plannedRoute().isPresent());
        assertEquals(f.movement().executionId(), event.executionId());
        var after = new ModelEventDriver().apply(current, events, 21009);
        var retained = after.actorMovements().get(f.action().subject()).coldTravel().orElseThrow();
        assertEquals(21009, retained.departedAtTick());
        var next = events.stream().map(ProposedEvent::payload).filter(ScheduleEffect.Rescheduled.class::isInstance)
                .map(ScheduleEffect.Rescheduled.class::cast).findFirst().orElseThrow();
        assertEquals(retained.arrivalTick(), next.replacement().dueAt().ticks());
        assertEquals(current.actorLocations(), after.actorLocations(), "a committed route is not an arrival");
        assertEquals(current.inventory(), after.inventory());
        var codec = new FrontierWorldStateCodec();
        assertEquals(after, codec.decode(codec.encode(after)));
        assertThrows(IllegalArgumentException.class, () -> ActorMovementProcess.reduceColdAdvanced(after, f.action().subject(), event),
                "one route departure cannot be committed twice");
    }

    @Test void changedLocalBodyCustodyAndGoalRejectAnAlreadyComputedRoute() {
        var f = fixture(false); var completed = advice(f.state(), f.action(), 21002).prepare();
        assertTrue(completed.revalidate(f.state().withActorBody(f.action().subject(),
                f.state().actorLocations().get(f.action().subject()).body().offset(1, 0, 0)), new SimInstant(21003)).isEmpty());
        var physical = ActorBodyAuthority.demand(f.state(), f.action().subject());
        assertTrue(completed.revalidate(physical, new SimInstant(21003)).isEmpty(), "physical preparation already excludes COLD publication");
        var changed = ActorMovementProcess.retireOwned(f.state(), f.movement(), 21003, FrontierWorldStateUpdate.begin()
                .strategicPlans(f.state().strategicPlans().withGuard(f.duty().acquiring(f.duty().weapon(), f.duty().source()))));
        assertTrue(completed.revalidate(changed, new SimInstant(21003)).isEmpty(), "the old mission cannot survive a goal revision");
        var point = advance(publish(completed, f.state(), 21003)).plannedRoute().orElseThrow().route().getLast();
        var obstacle = f.state().recordPhysicalDelta(new PhysicalDelta(point.support().offset(0, 1, 0), PhysicalDeltaKind.UNKNOWN_SCAR,
                Optional.empty(), Optional.empty(), "test:movement-publication-obstacle"));
        assertTrue(completed.revalidate(obstacle, new SimInstant(21003)).isEmpty());
        assertTrue(completed.revalidate(f.state(), new SimInstant(21001)).isEmpty(), "publication cannot precede its preparation instant");
    }

    @Test void aWaitCannotCrossItsRetainedArrivalAndRecoveryDoesNotRestartTheJourney() {
        var f = fixture(false); var driver = new ModelEventDriver();
        var travelling = driver.apply(f.state(), publish(advice(f.state(), f.action(), 21002).prepare(), f.state(), 21002), 21002);
        var movement = travelling.actorMovements().get(f.action().subject());
        var travel = movement.coldTravel().orElseThrow();
        assertTrue(travel.arrivalTick() > 21003);
        var early = ActorMovementProcess.progress(movement, 21003);
        var wait = advice(travelling, early, 21003).prepare();
        var waiting = publish(wait, travelling, travel.arrivalTick() - 1);
        assertEquals(travel.arrivalTick(), assertInstanceOf(ScheduleEffect.Rescheduled.class, waiting.getFirst().payload()).replacement().dueAt().ticks());
        assertTrue(wait.revalidate(travelling, new SimInstant(travel.arrivalTick())).isEmpty(), "arrival needs its next decision, not an overdue wait");
        assertEquals("MOVEMENT_CLOCK", wait.rejectionReason());
        var codec = new FrontierWorldStateCodec(); var recovered = codec.decode(codec.encode(travelling));
        assertEquals(travel, recovered.actorMovements().get(f.action().subject()).coldTravel().orElseThrow());
        var due = ActorMovementProcess.progress(movement, travel.arrivalTick());
        var events = publish(advice(recovered, due, travel.arrivalTick()).prepare(), recovered, travel.arrivalTick() + 7);
        assertEquals(Optional.of(travel.route().getLast()), advance(events).arrivedSurface());
        var arrived = driver.apply(recovered, events, travel.arrivalTick() + 7);
        assertEquals(travel.route().getLast(), arrived.actorLocations().get(f.action().subject()).supportingSurface());
        assertThrows(IllegalArgumentException.class, () -> ActorMovementProcess.reduceColdAdvanced(arrived, f.action().subject(), advance(events)));
    }

    @Test void aNewServiceOccupantInvalidatesTheFormerVacantEntranceProof() {
        var f = fixture(true); var completed = advice(f.state(), f.action(), 21002).prepare();
        var peer = f.state().strategicPlans().guards().values().stream().filter(d -> !d.id().equals(f.duty().id())).findFirst().orElseThrow();
        var state = returnSword(f.state(), peer);
        peer = peer.acquiring(peer.weapon(), peer.source());
        assertEquals(f.duty().source().containerId(), peer.source().containerId());
        var occupied = state.withStrategicPlans(state.strategicPlans().withGuard(peer))
                .withActorBody(peer.execution().actorId(), peer.source().station().standingBody());
        assertFalse(ServiceAccessCoordinator.available(occupied, GuardAuthority.service(f.duty())));
        assertTrue(completed.revalidate(occupied, new SimInstant(21003)).isEmpty(), "vacancy is a negative read, not perpetual permission to enter");
        assertEquals("MOVEMENT_INPUTS", completed.rejectionReason());
    }

    @Test void completedNoPathStaysARefusalWithoutAWriterSearchButNewGeometryRetiresIt() throws Exception {
        var f = fixture(false); ScheduledAdvisory.Completion<FrontierWorldState> completed;
        try (var binding = PedestrianRoutePlanning.bind((geometry, start, target) ->
                new PedestrianRouteResult(PedestrianRouteResult.Status.NO_PATH, List.of(), 1, 1, "test:completed-movement-no-path"))) {
            completed = advice(f.state(), f.action(), 21002).prepare();
        }
        try (var forbidden = PedestrianRoutePlanning.bind((geometry, start, target) -> { throw new AssertionError("negative publication searched again"); })) {
            var events = publish(completed, f.state(), 21005);
            assertEquals(1, events.size());
            var retry = assertInstanceOf(ScheduleEffect.Rescheduled.class, events.getFirst().payload());
            assertEquals(f.action().id(), retry.scheduleId()); assertEquals(21025, retry.replacement().dueAt().ticks());
        }
        var target = f.movement().order().legalStations().getFirst();
        var changed = f.state().recordPhysicalDelta(new PhysicalDelta(target.support().offset(0, 1, 0), PhysicalDeltaKind.UNKNOWN_SCAR,
                Optional.empty(), Optional.empty(), "test:negative-movement-route-changed"));
        assertTrue(completed.revalidate(changed, new SimInstant(21005)).isEmpty());
    }

    @Test void theKernelParksAndResumesTheSameMovementWithoutAnExactWorker() throws Exception {
        var f = fixture(false); var base = FrontierWorldRuntimeDefinition.configuration(f.state().bootstrap()); var actual = base.scheduledPlanner();
        var checked = new ScheduledActionPlanner<FrontierWorldState>() {
            public List<ProposedEvent> plan(FrontierWorldState s, ScheduledAction a) { return actual.plan(s, a); }
            public Optional<ScheduledAdvisory<FrontierWorldState>> advice(FrontierWorldState s, ScheduledAction a, SimInstant t) { return actual.advice(s, a, t); }
            public ScheduledCalculation begin(FrontierWorldState s, ScheduledAction a, SimInstant t) { throw new AssertionError("guard movement entered the global exact worker"); }
            public ScheduledCalculation beginPreparation(ScheduledPreparation p) {
                assertInstanceOf(ScheduledPreparation.Ready.class, p); return ScheduledActionPlanner.super.beginPreparation(p);
            }
        };
        var engine = FrontierEngines.createCanonicalStateAccess(new FrontierEngineConfiguration<>(base.worldId(), f.state(), new SimInstant(21001),
                base.commandPlanner(), checked, base.reducer(), base.stateCodec(), base.projectionMapper(), base.limits(), List.of(f.action()),
                base.transactionCommitter(), base.stateValidator(), base.executionMetrics(), base.kernelQuarantineReporter()));
        var waits = new PedestrianPlanningWakeIndex();
        try (var routes = new CooperativePedestrianPlanner(); var binding = PedestrianRoutePlanning.bind(routes);
                var wakeBinding = PedestrianPlanningContinuations.bind(waits)) {
            var waiting = engine.advanceTo(new SimInstant(21002), new WorkBudget(1, 1000));
            assertEquals(EngineStatus.Kind.ACTIVE, waiting.status().kind(), waiting.status().toString());
            assertEquals(f.state(), engine.canonicalState().state());
            assertTrue(engine.retainsScheduledAction(f.action())); assertFalse(engine.hasPendingCalculation());
            assertTrue(waits.waitingCount() > 0); assertTrue((routes.pendingCount() + routes.deferredCount()) > 0);
            for (int slice = 0; slice < 2000 && (routes.pendingCount() + routes.deferredCount()) > 0; slice++) routes.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK, () -> true);
            assertEquals(0, (routes.pendingCount() + routes.deferredCount()));
            waits.changed(routes.drainChanges(), PedestrianRoutePlanning::readFact);
            assertTrue(waits.ready(new SimInstant(21002), engine::retainsScheduledAction).contains(f.action()));
            assertTrue(engine.signalScheduledReadiness(f.action())); waits.resumed(f.action(), f.action());
            var resumed = engine.advanceTo(new SimInstant(21002), new WorkBudget(1, 1000));
            assertEquals(EngineStatus.Kind.ACTIVE, resumed.status().kind(), resumed.status().toString());
            var after = engine.canonicalState().state();
            assertTrue(after.actorMovements().get(f.action().subject()).coldTravel().isPresent());
            assertEquals(f.state().actorLocations(), after.actorLocations()); assertEquals(f.state().inventory(), after.inventory());
            assertFalse(engine.retainsScheduledAction(f.action()));
        }
    }
}
