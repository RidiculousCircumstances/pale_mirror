package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.kernel.CommandPlan;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class ActorMovementProcessTest {
    @ParameterizedTest @ValueSource(booleans = {false, true})
    void unsupportedDepartureFindsContactBeforeRoutingAndPreservesTheExactOrderAcrossRecovery(boolean partial) {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:airborne-movement"), 421L));
        var home = state.bootstrap().settlements().getFirst(); var actor = home.residents().getFirst().id();
        var point = ServiceBoundaryComposition.geometry(state, ServiceBoundaryComposition.declaration(state,
                FrontierWorldState.depotId(home.id())).identity());
        state = state.withActorBody(actor, point.station().standingBody());
        var floor = point.station();
        // This fixture starts with an already admitted order; optional idle-work
        // policy selection is independent of contact recovery.
        var movement = new ActorMovement(new MovementOrder(actor, actor, 0L, 2L, List.of(floor),
                TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.EXACT_STATION), 1L,
                new ActorMovementContext.ServiceExit(ServiceBoundaryComposition.declaration(state,
                        FrontierWorldState.depotId(home.id())).identity()),
                state.actorExecutions().next(actor, ActorActivityKind.SERVICE_EXIT, actor));
        state = retainMovement(state, movement);
        if (partial) {
            floor = SurfaceAnchor.at(floor.x(), floor.y() + 1, floor.z());
            state = new NavigationGeometryObserved(state.navigationGeometry().revision(), Map.of(floor.support(),
                    NavigationObservation.known(new NavigationCell(new NavigationShape(List.of(
                        new NavigationShape.Box(0,0,0,1,.625,1))), true))))
                    .apply(state, NavigationGeometryObserved.OWNER);
            state = state.withActorBody(actor, new BodyPosition(floor.x(), floor.y(), floor.z()));
        } else state = state.withActorBody(actor, floor.standingBody().offset(0,1,0));
        var codec = new FrontierWorldStateCodec(); state = codec.decode(codec.encode(state));
        var action = ActorMovementProcess.progress(movement, 2);
        var preparation = FrontierWorldRuntimeDefinition.configuration(state.bootstrap()).scheduledPlanner()
                .preparation(state, action, new io.farfrontier.palemirror.frontier.v3.api.SimInstant(2)).orElseThrow();
        var completion = java.util.concurrent.CompletableFuture.supplyAsync(preparation::prepare).join();
        var plan = completion.get();
        var event = assertInstanceOf(ActorMovementGrounded.class, plan.getFirst().payload());
        var wire = FrontierWorldRuntimeDefinition.payloadCodecs();
        assertEquals(event, wire.decode(event.type(),wire.encode(event)));
        var after = ActorMovementGrounding.reduce(state,actor,event);
        assertEquals(floor.standingBody(),after.actorLocations().get(actor).body());
        assertEquals(state.actorMovements(),after.actorMovements());
        assertEquals(state.inventory(),after.inventory());
        assertEquals(state.actorExecutions(),after.actorExecutions());
        assertEquals(after,codec.decode(codec.encode(after)));
        assertTrue(ActorMovementGrounding.plan(after,movement,3).isEmpty());
        assertThrows(IllegalArgumentException.class,()->ActorMovementGrounding.reduce(after,actor,event));
        var original = state;
        var foreign = new ActorMovementGrounded(event.execution(),event.goalRevision()+1,event.atTick(),event.from(),event.landing());
        assertThrows(IllegalArgumentException.class,()->ActorMovementGrounding.reduce(original,actor,foreign));
    }

    @Test void serviceTurnoverQueueReadinessLeavesDestinationSearchToItsOwner() throws Exception {
        var initial = FrontierWorldState.initial(FrontierBootstrapper.create(
                new WorldId("frontier:turnover-readiness"), 421L));
        var home = initial.bootstrap().settlements().getFirst();
        var actor = home.residents().getFirst().id();
        var point = ServiceBoundaryComposition.geometry(initial, ServiceBoundaryComposition.declaration(initial, FrontierWorldState.depotId(home.id())).identity());
        var state = initial.withActorBody(actor, point.station().standingBody());
        try (var binding = PedestrianRoutePlanning.bind((geometry, from, to) -> {
            throw new AssertionError("queue readiness cannot choose a parking route");
        })) {
            assertTrue(ResidentServiceTurnover.mayPlan(state, actor, 1L));
            assertFalse(FrontierWorldRuntimeDefinition.scheduledHeld(state, ResidentActivityProcess.review(actor, 24_000L)));
            assertTrue(state.actorMovements().isEmpty());
        }
    }

    @Test void visitorClearsTheActualForeignServicePointWithoutChangingResidence() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:visitor-turnover"), 421L));
        var home = state.bootstrap().settlements().getFirst();
        var host = state.bootstrap().settlements().get(1);
        var actor = home.residents().getFirst().id();
        var point = ServiceBoundaryComposition.geometry(state, ServiceBoundaryComposition.declaration(state, FrontierWorldState.depotId(host.id())).identity());
        state = state.withActorBody(actor, point.station().standingBody());
        var occupied = ServiceAccessCoordinator.turnoverPoint(state, actor).orElseThrow();
        assertEquals(point, ServiceBoundaryComposition.geometry(state, occupied.identity()));
        var movement = ResidentServiceTurnover.select(state, actor, 1L).orElseThrow();
        assertEquals(new ActorMovementContext.ServiceExit(occupied.identity()), movement.context());
        ActorMovementProviders.require(movement).validate(state, movement);
        assertFalse(ServiceAreaDestinations.temporary(point, movement.order().legalStations().getFirst()));
        var retained = retainMovement(state, movement);
        assertEquals(home.id(), retained.humanPopulation().resident(actor).settlementId());
        var codec = new FrontierWorldStateCodec();
        assertEquals(retained, codec.decode(codec.encode(retained)));
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void idleOccupantLeavesServiceFootprintThroughPersistedInterruptibleMovement(boolean apron) {
        FrontierWorldState state = FrontierWorldState.initial(FrontierBootstrapper.create(
                new WorldId("frontier:service-buffer-turnover"), 421L));
        Settlement settlement = state.bootstrap().settlements().getFirst();
        SubjectId actor = settlement.residents().getFirst().id();
        ServiceAccessPoint point = ServiceBoundaryComposition.geometry(state, ServiceBoundaryComposition.declaration(state, FrontierWorldState.depotId(settlement.id())).identity());
        var origin = apron ? point.egressSurfaces().stream().findFirst().orElseThrow() : point.station();
        assertTrue(ServiceAreaDestinations.temporary(point, origin));
        state = state.withActorBody(actor, origin.standingBody());
        ActorMovement movement = ResidentServiceTurnover.select(state, actor, 1L).orElseThrow();
        var declaredExit = assertInstanceOf(ActorMovementContext.ServiceExit.class, movement.context());
        var sourceBoundary = ServiceBoundaryComposition.require(state, declaredExit.point()).boundary();
        assertFalse(ServiceAreaDestinations.temporary(point, movement.order().legalStations().getFirst()));
        assertTrue(point.boundary().cleared(movement.order().legalStations().getFirst().standingBody()));
        var planned = ResidentActivityProcess.plan(state, ResidentActivityProcess.review(actor, 1L));
        ActorMovementStarted started = assertInstanceOf(ActorMovementStarted.class, planned.getFirst().payload());
        assertEquals(movement, started.movement());
        var codecs = FrontierWorldRuntimeDefinition.payloadCodecs();
        assertEquals(started, codecs.decode(started.type(), codecs.encode(started)));
        FrontierWorldState before = state;
        assertThrows(IllegalArgumentException.class, () -> ActorMovementProcess.reduceStarted(before,
                settlement.residents().get(1).id(), started));
        state = ActorMovementProcess.reduceStarted(state, actor, started);
        assertEquals(before.humanPopulation().nutrition(actor), state.humanPopulation().nutrition(actor),
                "leaving cannot create a feeding receipt");
        assertEquals(state, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(state)));
        FrontierWorldState retained = state;
        assertThrows(IllegalArgumentException.class, () -> ActorMovementProcess.reduceStarted(retained, actor, started));
        long clock = 2L;
        // Source storage and its enclosing facility can have separate exit
        // checkpoints. Drive the semantic arrival with a finite hang bound,
        // rather than assuming exactly two route intervals.
        for (int leg = 0; leg < 16 && state.actorMovements().containsKey(actor); leg++) {
            var order = state.actorMovements().get(actor);
            long due = Math.max(clock, order.coldTravel().map(value -> value.arrivalTick()).orElse(clock));
            var advanced = assertInstanceOf(ActorMovementColdAdvanced.class,
                    ActorMovementProcess.plan(state, ActorMovementProcess.progress(order, due), due).getFirst().payload());
            var wire = FrontierWorldRuntimeDefinition.payloadCodecs();
            assertEquals(advanced, wire.decode(advanced.type(), wire.encode(advanced)));
            if (advanced.plannedRoute().isPresent()) {
                try (var empty = new CooperativePedestrianPlanner(); var binding = PedestrianRoutePlanning.bind(empty)) {
                    state = ActorMovementProcess.reduceColdAdvanced(state, actor, advanced);
                    assertEquals(0, (empty.pendingCount() + empty.deferredCount()), "replay validates the receipt without scheduling a new search");
                } catch (Exception error) { throw new AssertionError(error); }
            } else state = ActorMovementProcess.reduceColdAdvanced(state, actor, advanced);
            if (state.actorMovements().get(actor) != null
                    && state.actorMovements().get(actor).coldTravel().isPresent()) {
                assertInstanceOf(ActivityInterruptionPlanner.Waiting.class,
                        new ActorMovementInterruptionPlanner().assess(state, actor, 1L),
                        "a historical wake cannot interrupt a newer route departure");
                var checkpoint = new ActorMovementInterruptionPlanner().assess(state, actor, due);
                assertEquals(sourceBoundary.cleared(ActorMovementProcess.bodyAt(state, actor, due)),
                        checkpoint instanceof ActivityInterruptionPlanner.Ready,
                        "only the optional journey after clearing the source is interruptible");
                FrontierWorldState travelling = state;
                assertDoesNotThrow(() -> ResidentActivityProcess.admission(travelling,
                        ResidentActivityProcess.review(actor, due)));
            }
            clock = due + 1L;
        }
        assertFalse(state.actorMovements().containsKey(actor), "uncompleted movement=" + state.actorMovements().get(actor));
        assertEquals(movement.order().legalStations().getFirst(), state.actorLocations().get(actor).supportingSurface());
        assertTrue(ResidentServiceTurnover.select(state, actor, 100L).isEmpty(),
                "resting outside the temporary area must not start an endless idle journey");
    }
    @Test void unavailableKnownRouteIsCheckedOnlyWhenAdmittedAndKeepsTheExactOrder() {
        FrontierWorldState initial = FrontierWorldState.initial(FrontierBootstrapper.create(
                new WorldId("frontier:actor-movement-route-wait"), 421L));
        Settlement settlement = initial.bootstrap().settlements().getFirst();
        SubjectId actorId = settlement.residents().getFirst().id();
        FrontierWorldState state = initial.withActorBody(actorId,
                ServiceBoundaryComposition.geometry(initial, ServiceBoundaryComposition.declaration(initial, FrontierWorldState.depotId(settlement.id())).identity()).station().standingBody());
        SurfaceAnchor destination = clearingSurface(state, actorId, FrontierWorldState.depotId(settlement.id()));
        MovementOrder order = new MovementOrder(actorId, actorId, 0L, 1L, List.of(destination),
                TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.EXACT_STATION);
        ActorMovement movement = new ActorMovement(order, 27_000L,
                new ActorMovementContext.ServiceExit(ServiceBoundaryComposition.declaration(initial, FrontierWorldState.depotId(settlement.id())).identity()),
                state.actorExecutions().next(actorId, ActorActivityKind.SERVICE_EXIT, actorId));
        state = retainMovement(state, movement);
        state = state.recordPhysicalDelta(new PhysicalDelta(destination.support(), PhysicalDeltaKind.UNKNOWN_SCAR,
                Optional.empty(), Optional.empty(), "test:blocked-movement-destination"));
        var action = ActorMovementProcess.progress(movement, 27_001L);
        assertFalse(ActorMovementProcess.held(state, action));
        var events = ActorMovementProcess.plan(state, action, 27_001L);
        assertEquals(1, events.size());
        var retry = assertInstanceOf(io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect.Rescheduled.class,
                events.getFirst().payload());
        assertEquals(action.id(), retry.scheduleId());
        assertEquals(ActorMovementProcess.progress(movement, 27_021L), retry.replacement());
        assertEquals(movement, state.actorMovements().get(actorId));
    }

    @Test void separateMovementKeepsTheActorUnavailableToWorkAndAnotherMealUntilArrival() {
        FrontierWorldState state = FrontierWorldState.initial(FrontierBootstrapper.create(
                new WorldId("frontier:actor-movement-exclusive"), 421L));
        Settlement settlement = state.bootstrap().settlements().getFirst();
        SubjectId actorId = settlement.residents().getFirst().id();
        ResidentProfile resident = state.humanPopulation().resident(actorId);
        SurfaceAnchor destination = clearingSurface(state, actorId, FrontierWorldState.depotId(settlement.id()));
        MovementOrder order = new MovementOrder(actorId, actorId, 0L, 1L, List.of(destination),
                TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.EXACT_STATION);
        ActorMovement movement = new ActorMovement(order, 27_000L,
                new ActorMovementContext.ServiceExit(ServiceBoundaryComposition.declaration(state, FrontierWorldState.depotId(settlement.id())).identity()),
                state.actorExecutions().next(actorId, ActorActivityKind.SERVICE_EXIT, actorId));
        assertTrue(FrontierWorldStateSupport.availableForNewAssignment(state, resident));
        state = retainMovement(state, movement);
        assertFalse(FrontierWorldStateSupport.availableForNewAssignment(state, resident));
        assertFalse(ResidentActivityCoordinator.mayStartOrdinaryWork(state, actorId, 27_001L));
        assertFalse(ResidentActivityCoordinator.ordinaryWorkPermitted(state, actorId, 27_001L));
        assertTrue(ResidentActivityCoordinator.requestsYield(state, actorId, 27_001L));
        assertTrue(ResidentMealOpportunity.find(state, actorId).isEmpty());
        state = state.withChanges(FrontierWorldStateUpdate.begin().actorMovements(Map.of())
                .actorExecutions(state.actorExecutions().finish(movement.executionId())));
        assertTrue(FrontierWorldStateSupport.availableForNewAssignment(state, resident));
    }

    @Test void changedKnownRouteAtomicallyCheckpointsTheSameActorBeforeHotOrRestartCanSeeIt() {
        FrontierWorldState initial = FrontierWorldState.initial(FrontierBootstrapper.create(
                new WorldId("frontier:actor-movement-obstruction"), 421L));
        Settlement settlement = initial.bootstrap().settlements().getFirst();
        SubjectId actorId = settlement.residents().getFirst().id();
        SubjectId depotId = FrontierWorldState.depotId(settlement.id());
        SurfaceAnchor station = ServiceBoundaryComposition.geometry(initial, ServiceBoundaryComposition.declaration(initial, FrontierWorldState.depotId(settlement.id())).identity()).station();
        FrontierWorldState state = initial.withActorBody(actorId, station.standingBody());
        SurfaceAnchor destination = clearingSurface(state, actorId, FrontierWorldState.depotId(settlement.id()));
        MovementOrder order = new MovementOrder(actorId, actorId, 0L, 1L, List.of(destination),
                TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.EXACT_STATION);
        ActorMovement movement = new ActorMovement(order, 27_000L,
                new ActorMovementContext.ServiceExit(ServiceBoundaryComposition.declaration(initial, depotId).identity()),
                state.actorExecutions().next(actorId, ActorActivityKind.SERVICE_EXIT, actorId));
        SubjectId foreignSettlement = initial.bootstrap().settlements().get(1).id();
        FrontierWorldState beforeOrder = state;
        assertThrows(IllegalArgumentException.class, () -> retainMovement(beforeOrder,
                new ActorMovement(order, 27_000L,
                        new ActorMovementContext.ServiceExit(foreignSettlement, depotId), movement.executionId())));
        assertThrows(IllegalArgumentException.class, () -> retainMovement(beforeOrder,
                new ActorMovement(order, 27_000L, new ActorMovementContext.ServiceExit(settlement.id(),
                        FrontierWorldState.depotId(foreignSettlement)), movement.executionId())));
        assertThrows(IllegalArgumentException.class, () -> beforeOrder.withChanges(
                FrontierWorldStateUpdate.begin().actorMovements(Map.of(foreignSettlement, movement))));
        state = retainMovement(state, movement);
        var initialAction = ActorMovementProcess.progress(movement, 27_001L);
        var started = ActorMovementProcess.plan(state, initialAction, 27_001L);
        state = ActorMovementProcess.reduceColdAdvanced(state, actorId,
                assertInstanceOf(ActorMovementColdAdvanced.class, started.getFirst().payload()));
        state = new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(state));
        var route = state.actorMovements().get(actorId).coldTravel().orElseThrow();
        if (route.route().size() <= 2) {
            long exitAt = route.arrivalTick();
            state = ActorMovementProcess.reduceColdAdvanced(state, actorId, assertInstanceOf(ActorMovementColdAdvanced.class,
                    ActorMovementProcess.plan(state, ActorMovementProcess.progress(state.actorMovements().get(actorId), exitAt), exitAt).getFirst().payload()));
            var nextLeg = state.actorMovements().get(actorId);
            state = ActorMovementProcess.reduceColdAdvanced(state, actorId, assertInstanceOf(ActorMovementColdAdvanced.class,
                    ActorMovementProcess.plan(state, ActorMovementProcess.progress(nextLeg, exitAt + 1), exitAt + 1).getFirst().payload()));
            route = state.actorMovements().get(actorId).coldTravel().orElseThrow();
        }
        assertTrue(route.route().size() > 2, "the obstruction fixture requires a real intermediate support");
        var premature = ActorMovementProcess.progress(state.actorMovements().get(actorId),
                route.departedAtTick() + 1L);
        assertFalse(ActorMovementProcess.held(state, premature));
        var corrected = assertInstanceOf(io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect.Rescheduled.class,
                ActorMovementProcess.plan(state, premature, premature.dueAt().ticks()).getFirst().payload());
        assertEquals(route.arrivalTick(), corrected.replacement().dueAt().ticks());
        long midpoint = route.departedAtTick() + route.ticksPerEdge();
        BodyPosition asOf = ActorMovementProcess.bodyAt(state, actorId, midpoint);
        assertNotEquals(route.route().getFirst().standingBody(), asOf);
        assertNotEquals(destination.standingBody(), asOf);
        PhysicalDelta changed = new PhysicalDelta(route.route().get(2).support(), PhysicalDeltaKind.UNKNOWN_SCAR,
                Optional.empty(), Optional.empty(), "test:movement-route-obstruction");
        CommandPlan.Accepted planned = assertInstanceOf(CommandPlan.Accepted.class,
                FrontierWorldPhysicalObservationProcess.plan(state, new PhysicalDeltaObserved(changed), midpoint));
        ActorMovementColdAdvanced checkpoint = assertInstanceOf(ActorMovementColdAdvanced.class,
                planned.events().get(1).payload());
        assertEquals(midpoint, checkpoint.atTick());
        assertTrue(checkpoint.arrivedSurface().isEmpty());
        assertEquals(checkpoint, FrontierWorldRuntimeDefinition.payloadCodecs().decode(checkpoint.type(),
                FrontierWorldRuntimeDefinition.payloadCodecs().encode(checkpoint)));
        var base = FrontierWorldRuntimeDefinition.configuration(state.bootstrap().worldId(), 421L);
        var configured = new io.farfrontier.palemirror.frontier.v3.kernel.FrontierEngineConfiguration<>(
                state.bootstrap().worldId(), state, new io.farfrontier.palemirror.frontier.v3.api.SimInstant(midpoint),
                base.commandPlanner(), base.scheduledPlanner(), base.reducer(), base.stateCodec(),
                base.projectionMapper(), base.limits(), List.of(ActorMovementProcess.progress(
                        state.actorMovements().get(actorId), route.arrivalTick())), base.transactionCommitter());
        var engine = io.farfrontier.palemirror.frontier.v3.kernel.FrontierEngines.create(configured);
        var commandId = new io.farfrontier.palemirror.frontier.v3.api.CommandId("command:actor-movement-obstruction");
        var accepted = engine.submit(new io.farfrontier.palemirror.frontier.v3.api.FrontierCommand(1,
                commandId, state.bootstrap().worldId(), engine.checkpoint().revision(),
                new io.farfrontier.palemirror.frontier.v3.api.SimInstant(midpoint),
                FrontierWorldRuntimeDefinition.PHYSICAL_EXECUTOR,
                io.farfrontier.palemirror.frontier.v3.api.CauseChain.root(commandId),
                new PhysicalDeltaObserved(changed)));
        assertInstanceOf(io.farfrontier.palemirror.frontier.v3.api.CommandResult.Accepted.class, accepted,
                accepted::toString);
        FrontierWorldState committed = new FrontierWorldStateCodec().decode(engine.checkpoint().canonicalState());
        assertEquals(asOf, committed.actorLocations().get(actorId).body());
        assertTrue(committed.actorMovements().get(actorId).coldTravel().isEmpty());
        state = state.recordPhysicalDelta(changed);
        state = ActorMovementProcess.reduceColdAdvanced(state, actorId, checkpoint);
        assertEquals(asOf, state.actorLocations().get(actorId).body());
        assertTrue(state.actorMovements().get(actorId).coldTravel().isEmpty());
        assertEquals(state, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(state)));
    }
    @Test void lateMovementCompletionCannotFinishSuccessorEvenWithReusedRouteRevision() {
        FrontierWorldState initial = FrontierWorldState.initial(FrontierBootstrapper.create(
                new WorldId("frontier:execution-late-movement"), 421L));
        Settlement settlement = initial.bootstrap().settlements().getFirst();
        SubjectId actor = settlement.residents().getFirst().id();
        SurfaceAnchor body = initial.actorLocations().get(actor).supportingSurface();
        var order = new MovementOrder(actor, actor, 0L, 1L, List.of(body), TraversalCapability.PEDESTRIAN,
                MovementOrder.ArrivalPolicy.EXACT_STATION);
        var old = new ActorMovement(order, 1L,
                new ActorMovementContext.ServiceExit(ServiceBoundaryComposition.declaration(initial, FrontierWorldState.depotId(settlement.id())).identity()),
                initial.actorExecutions().next(actor, ActorActivityKind.SERVICE_EXIT, actor));
        var first = retainMovement(initial, old);
        var oldEvent = new ActorMovementColdAdvanced(actor, 1L, 2L, old.executionId());
        var afterFirst = ActorMovementProcess.reduceColdAdvanced(first, actor, oldEvent);
        assertFalse(afterFirst.actorMovements().containsKey(actor));
        var successor = new ActorMovement(order, 1L, old.context(),
                afterFirst.actorExecutions().next(actor, ActorActivityKind.SERVICE_EXIT, actor));
        var next = retainMovement(afterFirst, successor);
        assertNotEquals(ActorMovementProcess.progress(old, 2L).id(), ActorMovementProcess.progress(successor, 2L).id());
        assertThrows(IllegalArgumentException.class, () -> ActorMovementProcess.reduceColdAdvanced(next, actor, oldEvent));
        assertEquals(successor, next.actorMovements().get(actor));
        next.actorExecutions().requireCurrent(successor.executionId());
        assertEquals(next, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(next)));
    }

    @Test void hotGoalReceiptRequiresIndependentPoseAndCapturedBodyScopeBeforeFinishing() {
        var initial = FrontierWorldState.initial(FrontierBootstrapper.create(
                new WorldId("frontier:movement-common-body-arrival"), 421L));
        var settlement = initial.bootstrap().settlements().getFirst();
        var actor = settlement.residents().getFirst().id();
        var depot = FrontierWorldState.depotId(settlement.id());
        var station = ServiceBoundaryComposition.geometry(initial, ServiceBoundaryComposition.declaration(initial, depot).identity()).station();
        var state = initial.withActorBody(actor, station.standingBody());
        var destination = clearingSurface(state, actor, depot);
        var order = new MovementOrder(actor, actor, 0L, 1L, List.of(destination), TraversalCapability.PEDESTRIAN,
                MovementOrder.ArrivalPolicy.EXACT_STATION);
        var movement = new ActorMovement(order, 1L, new ActorMovementContext.ServiceExit(ServiceBoundaryComposition.declaration(initial, depot).identity()),
                state.actorExecutions().next(actor, ActorActivityKind.SERVICE_EXIT, actor));
        state = retainMovement(state, movement);
        var lease = AmbientActorProcess.nextLease(state, actor, new io.farfrontier.palemirror.frontier.v3.api.SimInstant(2L));
        state = AmbientLeaseStateProcess.prepare(state, lease);
        state = ModeledActorBodyFacts.present(state, actor);
        state = AmbientLeaseStateProcess.transition(state, actor, AmbientLeaseStatus.HOT);
        var witness = ModeledActorBodyFacts.hotObservation(state, movement.executionId(), lease.revision());
        var arrived = new ActorMovementHotObserved(actor, order.goalRevision(), lease.revision(), destination.standingBody(), witness);
        var uninspected = state;
        assertThrows(IllegalArgumentException.class, () -> ActorMovementProcess.reduceHotObserved(uninspected, actor, arrived, 3L));
        var atStart = new ActorMovementHotObserved(actor, order.goalRevision(), lease.revision(), station.standingBody(), witness);
        assertThrows(IllegalArgumentException.class, () -> ActorMovementProcess.reduceHotObserved(uninspected, actor, atStart, 3L),
                "an independently known non-goal body is not semantic completion");
        state = ModeledActorBodyFacts.inspected(state, actor, destination.standingBody());
        state = new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(state));
        var inspected = state;
        var actuation = witness.actuation();
        var staleBody = new ActorHotObservation(new ActorActuationId(new ActorBodyId(actor,
                actuation.body().physicalEpoch() + 1L), movement.executionId()), lease.revision());
        assertThrows(IllegalArgumentException.class, () -> ActorMovementProcess.reduceHotObserved(inspected, actor,
                new ActorMovementHotObserved(actor, order.goalRevision(), lease.revision(), destination.standingBody(), staleBody), 3L));
        var staleScope = new ActorHotObservation(actuation, lease.revision() + 1L);
        assertThrows(IllegalArgumentException.class, () -> ActorMovementProcess.reduceHotObserved(inspected, actor,
                new ActorMovementHotObserved(actor, order.goalRevision(), staleScope.scopeRevision(), destination.standingBody(), staleScope), 3L));
        var staleExecution = new ActorExecutionId(actor, ActorActivityKind.SERVICE_EXIT, actor, movement.executionId().generation() + 1L);
        assertThrows(IllegalArgumentException.class, () -> ActorMovementProcess.reduceHotObserved(inspected, actor,
                new ActorMovementHotObserved(actor, order.goalRevision(), lease.revision(), destination.standingBody(),
                        new ActorHotObservation(new ActorActuationId(actuation.body(), staleExecution), lease.revision())), 3L));
        var codecs = FrontierWorldRuntimeDefinition.payloadCodecs();
        assertEquals(arrived, codecs.decode(arrived.type(), codecs.encode(arrived)));
        var after = ActorMovementProcess.reduceHotObserved(state, actor, arrived, 3L);
        assertEquals(inspected.actorLocations(), after.actorLocations());
        assertFalse(after.actorMovements().containsKey(actor));
        assertEquals(inspected.inventory(), after.inventory());
        assertEquals(after, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(after)));
        assertThrows(IllegalArgumentException.class, () -> ActorMovementProcess.reduceHotObserved(after, actor, arrived, 3L));
    }

    private static SurfaceAnchor clearingSurface(FrontierWorldState state, SubjectId actor, SubjectId point) {
        var origin = state.actorLocations().get(actor).supportingSurface();
        var clearance = ServiceClearanceRoutes.fromService(state, actor, origin,
                ServiceBoundaryComposition.declaration(state, point).identity());
        return ServiceAreaDestinations.select(clearance, actor, origin, java.util.Set.of(),
                surface -> surface.manhattanDistance(origin) >= 8, surface -> true).orElseThrow();
    }

    private static FrontierWorldState retainMovement(FrontierWorldState state, ActorMovement movement) {
        return state.withChanges(FrontierWorldStateUpdate.begin()
                .actorMovements(Map.of(movement.order().actorId(), movement))
                .actorExecutions(state.actorExecutions().begin(movement.executionId(),
                        movement.executionId().generation() - 1L)));
    }
}
