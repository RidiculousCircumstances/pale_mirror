package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ActorMovementInterruptionPlannerTest {
    @Test void unavailableInterruptionRouteRetainsTheWholeTaskWithoutQuarantiningTheWorld() {
        var state = fixture(false);
        var actor = new SubjectId("resident:1-1");
        var action = ResidentActivityProcess.review(actor, 24_000L);
        for (var status : List.of(PedestrianRouteResult.Status.NO_PATH, PedestrianRouteResult.Status.UNKNOWN_GEOMETRY,
                PedestrianRouteResult.Status.PLANNING)) {
            var interruption = new ActivityInterruptionPlanner() {
                @Override public boolean mayAttempt(FrontierWorldState current, SubjectId resident, long atTick) { return true; }
                @Override public Assessment assess(FrontierWorldState current, SubjectId resident, long atTick) {
                    throw new KnownPedestrianNavigation.RouteUnavailable(status, "test:changed-exit");
                }
            };
            var events = ResidentActivityProcess.plan(state, action, 24_000L, interruption);
            assertEquals(1, events.size());
            var retry = assertInstanceOf(io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect.Rescheduled.class,
                    events.getFirst().payload());
            assertEquals(action.id(), retry.scheduleId());
            assertTrue(retry.replacement().dueAt().ticks() > 24_000L);
            assertTrue(state.actorMovements().containsKey(actor));
            assertFalse(state.humanPopulation().meals().containsKey(actor));
        }
        var invalid = new ActivityInterruptionPlanner() {
            @Override public boolean mayAttempt(FrontierWorldState current, SubjectId resident, long atTick) { return true; }
            @Override public Assessment assess(FrontierWorldState current, SubjectId resident, long atTick) {
                throw new IllegalArgumentException("test:foreign-authority");
            }
        };
        assertThrows(IllegalArgumentException.class, () -> ResidentActivityProcess.plan(state, action, 24_000L, invalid),
                "authority errors remain errors; only navigation refusals are retryable");
    }
    @Test void queueInterruptionEligibilityDoesNotSearchOrAuthorizeFoodWhileMovementIsRetained() throws Exception {
        var state = fixture(false);
        var actor = new SubjectId("resident:1-1");
        var action = ResidentActivityProcess.review(actor, 24_000L);
        var movement = state.actorMovements().get(actor);
        var planner = new ActorMovementInterruptionPlanner();
        var snapshot = new io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec();
        var before = snapshot.encode(state);
        try (var binding = PedestrianRoutePlanning.bind((geometry, from, to) -> {
            throw new AssertionError("queue admission cannot initialize movement or food routes");
        })) {
            assertTrue(planner.mayAttempt(state, actor, 24_000L));
            assertFalse(FrontierWorldRuntimeDefinition.scheduledHeld(state, action));
            assertTrue(ResidentMealOpportunity.candidate(state, actor, 24_000L).isEmpty(),
                    "an interruption hint cannot make ordinary food admission bypass its retained movement");
            assertSame(movement, state.actorMovements().get(actor));
            assertArrayEquals(before, snapshot.encode(state));
            var event = new ActorMovementInterrupted(actor, movement.order().goalRevision() + 1,
                    24_000L, state.actorLocations().get(actor).body(), movement.executionId());
            assertThrows(IllegalArgumentException.class,
                    () -> ResidentMealOpportunity.candidateForMovementInterruption(state, event));
            var restored = snapshot.decode(before);
            assertTrue(planner.mayAttempt(restored, actor, 24_000L), "admission is reconstructed from canonical facts");
        }
        assertFalse(planner.mayAttempt(state, actor, 23_899L), "an old wake cannot replace newer movement");
        assertFalse(planner.mayAttempt(fixture(true), actor, 24_000L), "mandatory service clearance remains exact");
        var resources = state.inventory().fungibleResources();
        var account = ReferenceContainerCustody.scopeId(CommunalDiningPlan.initialFoodStorage(state.bootstrap(),
                state.humanPopulation().resident(actor).settlementId()));
        var empty = resources.destroy(account, Map.of(new SubjectId("lot:interruption-bread"), 64), Map.of());
        var noFood = state.withInventory(state.inventory().withFungibleResources(empty));
        assertFalse(planner.mayAttempt(noFood, actor, 24_000L), "hunger without food must not churn interruption plans");
    }

    @Test void interruptionAcknowledgementRequiresItsDeclaredResidentAndExactBasis() {
        var state = fixture(false); var actor = new SubjectId("resident:1-1");
        var ready = new ActorMovementInterruptionPlanner().assess(state, actor, 24_000L);
        var result = assertInstanceOf(ActivityInterruptionPlanner.Ready.class, ready);
        assertSame(result, result.validate(state, actor));
        assertThrows(IllegalArgumentException.class, () -> result.validate(state, new SubjectId("resident:1-2")));
        assertThrows(IllegalArgumentException.class, () -> result.validate(
                state.withActorBody(actor, state.actorLocations().get(actor).body().offset(1, 0, 0)), actor));
    }
    @Test void interruptionCancelsItsOwnContinuationAndStartsFoodInOneEngineTransaction() {
        FrontierWorldState state = fixture(false);
        SubjectId actor = new SubjectId("resident:1-1");
        ActorMovement movement = state.actorMovements().get(actor);
        var base = FrontierWorldRuntimeDefinition.configuration(state.bootstrap().worldId(), 421L);
        var config = new io.farfrontier.palemirror.frontier.v3.kernel.FrontierEngineConfiguration<>(
                state.bootstrap().worldId(), state, new io.farfrontier.palemirror.frontier.v3.api.SimInstant(23_999L),
                base.commandPlanner(), base.scheduledPlanner(), base.reducer(), base.stateCodec(),
                base.projectionMapper(), base.limits(), List.of(ResidentActivityProcess.review(actor, 24_000L),
                    ActorMovementProcess.progress(movement, 24_001L)), base.transactionCommitter());
        var engine = io.farfrontier.palemirror.frontier.v3.kernel.FrontierEngines.create(config);
        var result = engine.advanceTo(new io.farfrontier.palemirror.frontier.v3.api.SimInstant(24_000L),
                new io.farfrontier.palemirror.frontier.v3.kernel.WorkBudget(1, 512));
        assertEquals(io.farfrontier.palemirror.frontier.v3.api.EngineStatus.Kind.ACTIVE,
                result.status().kind(), () -> result.status().failureDetail().orElse("quarantined"));
        var after = new io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec()
                .decode(engine.checkpoint().canonicalState());
        assertFalse(after.actorMovements().containsKey(actor));
        assertTrue(after.humanPopulation().meals().containsKey(actor));
        assertEquals(state.actorLocations().get(actor).body(), after.actorLocations().get(actor).body());
    }

    @Test void hotMovementKeepsTheSameAuthorityAndChangesPurposeWithoutRelocation() {
        FrontierWorldState state = fixture(false);
        SubjectId actor = new SubjectId("resident:1-1");
        BodyPosition body = state.actorLocations().get(actor).body();
        var lease = new AmbientActorLease(actor, body,
                new io.farfrontier.palemirror.frontier.v3.api.SimInstant(23_900L), 1L,
                AmbientLeaseStatus.HOT, AmbientGoalKind.ACTOR_MOVEMENT,
                state.actorMovements().get(actor).order().legalStations().getFirst().standingBody());
        state = state.withChanges(FrontierWorldStateUpdate.begin().ambientLeases(Map.of(actor, lease)));
        var ready = assertInstanceOf(ActivityInterruptionPlanner.Ready.class,
                new ActorMovementInterruptionPlanner().assess(state, actor, 24_000L));
        assertEquals(body, ready.following().actorLocations().get(actor).body());
        assertEquals(lease, ready.following().ambientLeases().get(actor));
        var planned = ResidentActivityProcess.plan(state, ResidentActivityProcess.review(actor, 24_000L));
        assertInstanceOf(ActorMovementInterrupted.class, planned.getFirst().payload());
        assertTrue(planned.stream().anyMatch(event -> event.payload() instanceof ResidentMealStarted));
    }
    @Test void aHungryResidentCanReplaceAnUnfinishedHomeJourneyWithoutReachingHome() {
        FrontierWorldState state = fixture(false);
        SubjectId actor = new SubjectId("resident:1-1");
        BodyPosition before = state.actorLocations().get(actor).body();
        ActorMovement movement = state.actorMovements().get(actor);
        assertFalse(movement.order().arrivedAt(before.supportingSurface()));
        var action = ResidentActivityProcess.review(actor, 24_000L);
        assertFalse(ResidentActivityProcess.held(state, action));
        var planned = FrontierWorldRuntimeDefinition.planScheduled(state, action);
        var interrupted = assertInstanceOf(ActorMovementInterrupted.class, planned.getFirst().payload());
        assertEquals(before, interrupted.retainedBody());
        assertTrue(planned.stream().anyMatch(event -> event.payload() instanceof ResidentMealStarted));
        assertEquals(interrupted, FrontierWorldRuntimeDefinition.payloadCodecs().decode(interrupted.type(),
                FrontierWorldRuntimeDefinition.payloadCodecs().encode(interrupted)));
        FrontierWorldState next = ActorMovementInterruptionPlanner.reduce(state, actor, interrupted);
        assertFalse(next.actorMovements().containsKey(actor));
        assertEquals(before, next.actorLocations().get(actor).body());
        assertThrows(IllegalArgumentException.class, () -> ActorMovementInterruptionPlanner.reduce(next, actor, interrupted));
        assertThrows(IllegalArgumentException.class, () -> ActorMovementInterruptionPlanner.reduce(state, actor,
                new ActorMovementInterrupted(actor, movement.order().goalRevision() + 1L, 24_000L, before, movement.executionId())));
    }

    @Test void serviceClearanceCannotBeSkippedToStartAnotherActivity() {
        FrontierWorldState state = fixture(true);
        SubjectId actor = new SubjectId("resident:1-1");
        var waiting = assertInstanceOf(ActivityInterruptionPlanner.Waiting.class,
                new ActorMovementInterruptionPlanner().assess(state, actor, 24_000L));
        assertEquals(ActivityInterruptionPlanner.Reason.SERVICE_CLEARANCE, waiting.reason());
        assertTrue(ActorMovementInterruptionPlanner.ownerTransitionEvents(state,state.actorMovements().get(actor).executionId(),24_000L).isEmpty(),
                "the event-only continuation cannot bypass mandatory service clearance");
        assertTrue(ResidentActivityProcess.held(state, ResidentActivityProcess.review(actor, 24_000L)));
    }

    private static FrontierWorldState fixture(boolean atService) {
        FrontierWorldState initial = FrontierWorldState.initial(FrontierBootstrapper.create(
                new WorldId("frontier:activity-interruption"), 421L));
        Settlement settlement = initial.bootstrap().settlements().getFirst();
        SubjectId actor = settlement.residents().getFirst().id();
        var point = ServiceBoundaryComposition.declaration(initial, FrontierWorldState.depotId(settlement.id()));
        var port = ServiceBoundaryComposition.geometry(initial, point.identity());
        var home = initial.actorLocations().get(actor).supportingSurface();
        var body = atService ? port.station() : SurfaceAnchor.at(home.x(), home.y(), home.z() + 1);
        var order = new MovementOrder(actor, actor, 0L, 10L, List.of(home), TraversalCapability.PEDESTRIAN,
                MovementOrder.ArrivalPolicy.EXACT_STATION);
        var movement = new ActorMovement(order, 23_900L,
                new ActorMovementContext.ServiceExit(point.identity()),
                initial.actorExecutions().next(actor, io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.SERVICE_EXIT, actor));
        SubjectId account = ReferenceContainerCustody.scopeId(FrontierWorldState.depotId(settlement.id()));
        var resources = initial.inventory().fungibleResources().transformCold(account,
                Map.of(new SubjectId("lot:bootstrap-1-wheat"), 64), Map.of(),
                new ResourceLot(new SubjectId("lot:interruption-bread"), settlement.id(), ResidentMeal.BREAD_KIND,
                        64, "test", List.of()));
        return KitchenFoodFixture.relocateDepotFood(initial.withInventory(initial.inventory().withFungibleResources(resources)), settlement.id()).withActorBody(actor, body.standingBody())
                .withChanges(FrontierWorldStateUpdate.begin().actorMovements(Map.of(actor, movement))
                        .actorExecutions(initial.actorExecutions().begin(movement.executionId(), 0L)));
    }
}
