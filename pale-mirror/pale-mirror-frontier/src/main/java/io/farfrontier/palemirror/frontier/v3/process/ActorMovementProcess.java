package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.ProposedEvent;
import io.farfrontier.palemirror.frontier.v3.api.ScheduleId;
import io.farfrontier.palemirror.frontier.v3.api.SimInstant;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAction;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Canonical goal/route execution, independent of the activity that issued the order. */
public final class ActorMovementProcess {
    public static final String PROGRESS = "frontier.actor.movement.progress";
    private static final long COLD_TICKS_PER_EDGE = 20L;
    public static long maximumJourneyTicks() { return Math.multiplyExact((long) TimedKnownRoute.MAX_SURFACES, COLD_TICKS_PER_EDGE); }
    private ActorMovementProcess() { }

    /** One admission batch for an owned order and its mandatory shared continuation. */
    public static List<ProposedEvent> planStart(ActorMovement movement) {
        return List.of(new ProposedEvent(movement.order().actorId(), new ActorMovementStarted(movement)),
                new ProposedEvent(movement.order().actorId(), new ScheduleEffect.Created(
                        progress(movement, Math.addExact(movement.issuedAtTick(), 1L)))));
    }

    public static FrontierWorldState reduceStarted(FrontierWorldState state, SubjectId subject,
                                                   ActorMovementStarted started) {
        ActorMovement movement = started.movement();
        ActorLocation actor = state.actorLocations().get(subject);
        if (!subject.equals(movement.order().actorId())
                || actor == null || actor.condition().status() != ActorLifeStatus.ALIVE
                || state.actorMovements().containsKey(subject)
                || ActorExecutionCoordinator.sceneOwns(state, subject))
            throw new IllegalArgumentException("movement start lacks exclusive living actor authority");
        // Admission retains an exact goal, not an assertion that a route has already executed.
        if (!actor.navigationProfile().capabilities().contains(movement.order().capability()))
            throw new IllegalArgumentException("movement requires a capability absent from the actor's declared navigation profile");
        ActorMovementProviders.require(movement).validate(state, movement);
        var movements = ImmutableLookupMap.withEntry(state.actorMovements(), subject, movement);
        return ResidentActivityProcess.retargetHotResident(ActorMovementProviders.require(movement).start(state, movement,
                FrontierWorldStateUpdate.begin().actorMovements(movements)), subject, movement.issuedAtTick());
    }

    public static ScheduledAction progress(ActorMovement movement, long dueAt) {
        if (dueAt <= movement.issuedAtTick()) throw new IllegalArgumentException("movement progress precedes order");
        MovementOrder order = movement.order();
        return new ScheduledAction(new ScheduleId("schedule:actor-movement-"
                + order.actorId().value().replace(':', '-') + "-" + movement.executionId().generation() + "-" + order.goalRevision()),
                new SimInstant(dueAt), 12, order.actorId(), PROGRESS, 1);
    }

    /** Shared owner-transition assessment; only canonical acceptance applies its planned events. */
    public static ActivityInterruptionPlanner.Assessment ownerTransitionCheckpoint(FrontierWorldState state,
            io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId execution, long atTick) {
        return new ActorMovementInterruptionPlanner().assessForOwnerTransition(state,execution,atTick);
    }

    public static BodyPosition bodyAt(FrontierWorldState state, SubjectId actorId, long atTick) {
        return ActorMovementProjection.bodyAt(state, actorId, atTick);
    }

    /** The declared owner retires a settled/cancelled goal atomically with its references.
     * Common movement alone checkpoints a COLD interval or the current observed HOT body. */
    public static FrontierWorldState retireOwned(FrontierWorldState state, ActorMovement expected, long tick, FrontierWorldStateUpdate ownedUpdate) {
        var actorId = expected.order().actorId();
        if (!expected.equals(state.actorMovements().get(actorId)) || tick < expected.issuedAtTick())
            throw new IllegalArgumentException("movement retirement has a stale exact goal or clock");
        state.actorExecutions().requireCurrent(expected.executionId());
        ActorMovementProviders.require(expected).validate(state, expected);
        var movements = ImmutableLookupMap.withoutEntry(state.actorMovements(), actorId);
        var actors = ImmutableLookupMap.withEntry(state.actorLocations(), actorId,
                state.actorLocations().get(actorId).withBody(bodyAt(state, actorId, tick)));
        return state.withChanges(ownedUpdate.actorMovements(movements).actorLocations(actors));
    }

    public static boolean held(FrontierWorldState state, ScheduledAction action) {
        if (!PROGRESS.equals(action.kind())) return false;
        ActorMovement movement = state.actorMovements().get(action.subject());
        if (movement == null) return false;
        ActorLocation actor = state.actorLocations().get(action.subject());
        if (actor == null || actor.condition().status() != ActorLifeStatus.ALIVE) return false;
        if (!ActorExecutionCoordinator.coldAvailable(state, action.subject()))
            return true;
        // The queue may inspect every overdue action on each tick. A route search belongs to
        // the admitted action, never to this predicate; otherwise one hungry cohort repeatedly
        // recompiles all settlement occupancy before any movement can commit.
        // Even an unexpectedly early retained due must reach the planner so it can be
        // moved to the route's exact arrival tick. Holding it would compare against
        // the same stale due forever, including after recovery.
        return false;
    }

    public static List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action, long currentTick) {
        long now = Math.max(currentTick, action.dueAt().ticks());
        return choose(state, action, now).events(state, action, now);
    }

    /** A mechanical decision contains no old mutation clock. Route departures
     * are dated by their current publication; an existing arrival keeps its deadline. */
    sealed interface Decision {
        List<ProposedEvent> events(FrontierWorldState state, ScheduledAction action, long tick);
        default boolean validAt(long tick) { return true; }
    }
    record CancelDecision() implements Decision {
        public List<ProposedEvent> events(FrontierWorldState state, ScheduledAction action, long tick) {
            return List.of(new ProposedEvent(action.subject(), new ScheduleEffect.Cancelled(action.id())));
        }
    }
    record GroundDecision(BodyPosition from, SurfaceAnchor landing) implements Decision {
        public List<ProposedEvent> events(FrontierWorldState state, ScheduledAction action, long tick) {
            var movement = state.actorMovements().get(action.subject());
            return List.of(new ProposedEvent(action.subject(), new ActorMovementGrounded(movement.executionId(),
                    movement.order().goalRevision(), tick, from, landing)),
                    rescheduled(action, movement, Math.addExact(tick, 1L)));
        }
    }
    record WaitDecision(java.util.OptionalLong arrival) implements Decision {
        public boolean validAt(long tick) { return arrival.isEmpty() || tick < arrival.getAsLong(); }
        public List<ProposedEvent> events(FrontierWorldState state, ScheduledAction action, long tick) {
            if (!validAt(tick)) throw new IllegalArgumentException("movement wait crossed its retained arrival");
            return List.of(rescheduled(action, state.actorMovements().get(action.subject()),
                    arrival.orElseGet(() -> Math.addExact(tick, 20L))));
        }
    }
    record AdvanceDecision(Optional<SurfaceAnchor> arrived, Optional<PedestrianRouteReceipt> route,
            boolean terminal, long nextDelay) implements Decision {
        public List<ProposedEvent> events(FrontierWorldState state, ScheduledAction action, long tick) {
            var movement = state.actorMovements().get(action.subject());
            var events = new ArrayList<ProposedEvent>();
            events.add(new ProposedEvent(action.subject(), new ActorMovementColdAdvanced(action.subject(),
                    movement.order().goalRevision(), tick, arrived, movement.executionId(), route)));
            if (terminal) {
                events.addAll(ActorMovementProviders.require(movement).arrived(state, movement, tick));
                events.add(new ProposedEvent(action.subject(), new ScheduleEffect.Cancelled(action.id())));
            } else events.add(rescheduled(action, movement, Math.addExact(tick, nextDelay)));
            return List.copyOf(events);
        }
    }
    private static ProposedEvent rescheduled(ScheduledAction action, ActorMovement movement, long due) {
        return new ProposedEvent(action.subject(), new ScheduleEffect.Rescheduled(action.id(), progress(movement, due)));
    }
    static Decision choose(FrontierWorldState state, ScheduledAction action, long now) {
        ActorMovement movement = state.actorMovements().get(action.subject());
        if (!PROGRESS.equals(action.kind())) throw new IllegalArgumentException("movement owner rejects a foreign schedule kind");
        if (movement == null || !action.id().equals(progress(movement, action.dueAt().ticks()).id())) return new CancelDecision();
        var grounding = ActorMovementGrounding.plan(state, movement, now);
        if (grounding.isPresent()) return new GroundDecision(grounding.orElseThrow().from(), grounding.orElseThrow().landing());
        var candidate = coldStep(state, movement, now);
        if (candidate.isEmpty()) {
            if (held(state, action)) throw new IllegalArgumentException("movement has no current COLD boundary");
            var arrival = movement.coldTravel().filter(travel -> firstKnownBarrier(state, movement, travel) < 0 && !travel.arrivedBy(now))
                    .map(travel -> java.util.OptionalLong.of(travel.arrivalTick())).orElseGet(java.util.OptionalLong::empty);
            return new WaitDecision(arrival);
        }
        var step = candidate.orElseThrow();
        boolean dead = state.actorLocations().get(action.subject()).condition().status() != ActorLifeStatus.ALIVE;
        boolean terminal = dead || movement.coldTravel().isEmpty()
                && movement.order().arrivedAt(state.actorLocations().get(action.subject()).supportingSurface())
                || step.arrivedSurface().filter(movement.order()::arrivedAt).isPresent();
        long delay = terminal ? 0L : step.plannedRoute().isPresent()
                ? Math.subtractExact(timedSegment(state, movement, step.plannedRoute().orElseThrow().route(), now).arrivalTick(), now) : 1L;
        return new AdvanceDecision(step.arrivedSurface(), step.plannedRoute(), terminal, delay);
    }

    private static Optional<ActorMovementColdAdvanced> coldStep(FrontierWorldState state,
                                                                  ActorMovement movement, long now) {
        return coldStep(state, movement, now, ActorPositionView.canonical(state, now));
    }
    private static Optional<ActorMovementColdAdvanced> coldStep(FrontierWorldState state,
                                                                ActorMovement movement, long now, ActorPositionView positions) {
        SubjectId actorId = movement.order().actorId();
        ActorLocation actor = state.actorLocations().get(actorId);
        if (actor == null) return Optional.empty();
        if (actor.condition().status() != ActorLifeStatus.ALIVE)
            return Optional.of(new ActorMovementColdAdvanced(actorId, movement.order().goalRevision(), now, movement.executionId()));
        if (!ActorExecutionCoordinator.coldAvailable(state, actorId))
            return Optional.empty();
        if (movement.coldTravel().isPresent()) {
            TimedKnownRoute travel = movement.coldTravel().orElseThrow();
            if (firstKnownBarrier(state, movement, travel) >= 0)
                return Optional.of(new ActorMovementColdAdvanced(actorId, movement.order().goalRevision(), now, movement.executionId()));
            if (!travel.arrivedBy(now)) return Optional.empty();
            return Optional.of(new ActorMovementColdAdvanced(actorId, movement.order().goalRevision(), now,
                    Optional.of(travel.route().getLast()), movement.executionId()));
        }
        if (movement.order().arrivedAt(actor.supportingSurface()))
            return Optional.of(new ActorMovementColdAdvanced(actorId, movement.order().goalRevision(), now, movement.executionId()));
        try {
            var route = segmentRoute(state, movement, now, positions);
            if (route.size() <= 1) return Optional.empty();
            return Optional.of(new ActorMovementColdAdvanced(actorId, movement.order().goalRevision(), now,
                    Optional.empty(), movement.executionId(), Optional.of(new PedestrianRouteReceipt(route))));
        } catch (KnownPedestrianNavigation.RouteUnavailable unavailable) {
            return Optional.empty();
        }
    }

    public static FrontierWorldState reduceColdAdvanced(FrontierWorldState state, SubjectId subject,
                                                         ActorMovementColdAdvanced step) {
        return reduceColdAdvanced(state, subject, step, ActorPositionView.canonical(state, step.atTick()));
    }
    private static FrontierWorldState reduceColdAdvanced(FrontierWorldState state, SubjectId subject,
                                                          ActorMovementColdAdvanced step, ActorPositionView positions) {
        ActorMovement movement = state.actorMovements().get(step.actorId());
        if (!subject.equals(step.actorId()) || movement == null
                || !movement.executionId().equals(step.executionId())
                || movement.order().goalRevision() != step.goalRevision()
                || !ActorExecutionCoordinator.coldAvailable(state, subject))
            throw new IllegalArgumentException("COLD movement lacks exact current order or causal boundary");
        state.actorExecutions().requireCurrent(movement.executionId());
        ActorLocation actor = state.actorLocations().get(subject);
        if (step.plannedRoute().isPresent()) {
            var route = step.plannedRoute().orElseThrow().route();
            if (movement.coldTravel().isPresent() || actor.condition().status() != ActorLifeStatus.ALIVE
                    || !route.getFirst().equals(actor.supportingSurface()) || step.atTick() < movement.issuedAtTick())
                throw new IllegalArgumentException("accepted route lacks its exact current departure");
            ActorMovementProviders.require(movement).requireColdRoute(state, movement, route, step.atTick(), positions);
        } else if ((movement.coldTravel().isEmpty() && actor.condition().status() == ActorLifeStatus.ALIVE
                && !movement.order().arrivedAt(actor.supportingSurface()))
                || !step.equals(coldStep(state, movement, step.atTick()).orElse(null)))
            throw new IllegalArgumentException("COLD movement has no accepted route or causal arrival");
        if (actor.condition().status() != ActorLifeStatus.ALIVE) {
            return state.withChanges(FrontierWorldStateUpdate.begin()
                    .actorMovements(ImmutableLookupMap.withoutEntry(state.actorMovements(), subject))
                    .actorExecutions(ActorMovementProviders.require(movement).arrivalAuthority(state, movement)));
        }
        if (movement.coldTravel().isEmpty()) {
            if (movement.order().arrivedAt(actor.supportingSurface())) {
                return state.withChanges(FrontierWorldStateUpdate.begin()
                        .actorMovements(ImmutableLookupMap.withoutEntry(state.actorMovements(), subject))
                        .actorExecutions(ActorMovementProviders.require(movement).arrivalAuthority(state, movement)));
            }
            var next = ImmutableLookupMap.withEntry(state.actorMovements(), subject,
                    movement.withColdTravel(timedSegment(state, movement,
                        step.plannedRoute().orElseThrow().route(), step.atTick())));
            return state.withChanges(FrontierWorldStateUpdate.begin().actorMovements(next));
        }
        TimedKnownRoute travel = movement.coldTravel().orElseThrow();
        SurfaceAnchor arrived = step.arrivedSurface().orElse(null);
        int safeIndex = travel.indexAt(Math.min(step.atTick(), travel.arrivalTick() - 1L));
        int barrier = firstKnownBarrier(state, movement, travel);
        if (barrier >= 0) safeIndex = Math.min(safeIndex, barrier - 1);
        BodyPosition body = arrived == null
                ? BodyPosition.above(travel.route().get(safeIndex))
                : BodyPosition.above(arrived);
        var actors = ImmutableLookupMap.withEntry(state.actorLocations(), subject,
                actor.withBody(body));
        boolean completed = arrived != null && movement.order().arrivedAt(arrived);
        var next = completed ? ImmutableLookupMap.withoutEntry(state.actorMovements(), subject)
                : ImmutableLookupMap.withEntry(state.actorMovements(), subject, movement.withoutColdTravel());
        return state.withChanges(FrontierWorldStateUpdate.begin().actorLocations(actors).actorMovements(next)
                .actorExecutions(completed ? ActorMovementProviders.require(movement).arrivalAuthority(state, movement)
                        : state.actorExecutions()));
    }

    public static FrontierWorldState reduceHotObserved(FrontierWorldState state, SubjectId subject,
                                                       ActorMovementHotObserved observed, long atTick) {
        ActorMovement movement = state.actorMovements().get(observed.actorId());
        AmbientActorLease lease = state.ambientLeases().get(observed.actorId());
        ActorLocation actor = state.actorLocations().get(observed.actorId());
        if (!subject.equals(observed.actorId()) || movement == null || actor == null
                || !movement.executionId().equals(observed.executionId())
                || movement.order().goalRevision() != observed.goalRevision()
                || lease == null || lease.status() != AmbientLeaseStatus.HOT
                || lease.goal() != AmbientGoalKind.ACTOR_MOVEMENT
                || lease.revision() != observed.ambientRevision()
                || !lease.goalBody().supportingSurface().equals(movement.order().legalStations().getFirst()))
            throw new IllegalArgumentException("HOT movement lacks exact order, lease or actor");
        state.actorExecutions().requireCurrent(movement.executionId());
        observed.observation().require(state, movement.executionId(), lease.revision(), observed.observedBody());
        boolean arrived = movement.order().arrivedAt(observed.observedBody().supportingSurface());
        if (!arrived)
            throw new IllegalArgumentException("HOT movement receipt is not a semantic goal arrival");
        var movements = ImmutableLookupMap.withoutEntry(state.actorMovements(), subject);
        FrontierWorldState next = state.withChanges(FrontierWorldStateUpdate.begin()
                .actorMovements(movements)
                .actorExecutions(ActorMovementProviders.require(movement).arrivalAuthority(state, movement)));
        return ResidentActivityProcess.retargetHotResident(next, subject, atTick);
    }

    public static List<ProposedEvent> planHotObserved(FrontierWorldState state,
                                                      ActorMovementHotObserved observed, long atTick) {
        reduceHotObserved(state, observed.actorId(), observed, atTick);
        ActorMovement prior = state.actorMovements().get(observed.actorId());
        var events = new ArrayList<ProposedEvent>();
        events.add(new ProposedEvent(observed.actorId(), observed));
        events.addAll(ActorMovementProviders.require(prior).arrived(state, prior, atTick));
        events.add(new ProposedEvent(observed.actorId(), new ScheduleEffect.Cancelled(
                progress(prior, Math.addExact(prior.issuedAtTick(), 1L)).id())));
        return List.copyOf(events);
    }

    /** The same movement owner accepts one observed mixed-provider route; no physical actor is advanced. */
    public static List<ProposedEvent> planColdRequested(FrontierWorldState state, ActorMovementColdRequested request, long now) {
        var movement = state.actorMovements().get(request.execution().actorId());
        if (movement == null || !movement.executionId().equals(request.execution())
                || movement.order().goalRevision() != request.goalRevision() || movement.coldTravel().isPresent())
            throw new IllegalArgumentException("movement observation has no exact unstarted COLD leg");
        var subjects = ActorMovementProviders.require(movement).positionSubjects(state, movement);
        var positions = request.positions().positions(state, now, subjects);
        var step = coldStep(state, movement, now, positions).filter(value -> value.plannedRoute().isPresent())
                .orElseThrow(() -> new IllegalArgumentException("movement observation cannot start a COLD leg"));
        var started = new ActorMovementColdRouteStarted(step, request.positions());
        reduceColdRouteStarted(state, movement.order().actorId(), started);
        var due = timedSegment(state, movement, step.plannedRoute().orElseThrow().route(), now).arrivalTick();
        var action = progress(movement, due);
        return List.of(new ProposedEvent(movement.order().actorId(), started),
                new ProposedEvent(movement.order().actorId(), new ScheduleEffect.Rescheduled(action.id(), action)));
    }
    public static FrontierWorldState reduceColdRouteStarted(FrontierWorldState state, SubjectId subject,
                                                            ActorMovementColdRouteStarted started) {
        var movement = state.actorMovements().get(subject);
        if (movement == null) throw new IllegalArgumentException("observed route lost its exact movement");
        var positions = started.positions().positions(state, started.advance().atTick(),
                ActorMovementProviders.require(movement).positionSubjects(state, movement));
        return reduceColdAdvanced(state, subject, started.advance(), positions);
    }

    private static List<SurfaceAnchor> segmentRoute(FrontierWorldState state, ActorMovement movement, long now, ActorPositionView positions) {
        MovementOrder order = movement.order();
        var provider = ActorMovementProviders.require(movement);
        return provider.coldSegment(state, movement,
                provider.nextSegment(state, movement, state.actorLocations().get(order.actorId()).supportingSurface()), now, positions);
    }

    private static TimedKnownRoute timedSegment(FrontierWorldState state, ActorMovement movement,
                                               List<SurfaceAnchor> route, long now) {
        MovementOrder order = movement.order();
        AmbientActorLease lease = state.ambientLeases().get(order.actorId());
        long epoch = lease == null ? 1L : Math.addExact(lease.revision(), 1L);
        // A valid owner route may cross a service exit long before its final goal.
        // Checkpoint that real departure so the incumbent does not hold the point
        // for the whole journey. The original route receipt still receives the
        // provider's complete geometry, goal and task-constraint validation.
        route = ServiceDepartureSegments.bounded(state, route);
        return new TimedKnownRoute(ActorMovement.segmentOrder(order, route.getLast()), route,
                now, ActorMovementProviders.require(movement).ticksPerEdge(state, movement), epoch);
    }

    private static int firstKnownBarrier(FrontierWorldState state, ActorMovement movement, TimedKnownRoute travel) {
        int physical = ActorMovementProjection.firstKnownBarrier(state, travel);
        // A retained route can predate a service declaration or this entry protocol.
        // Checkpoint it before the boundary; never replay its final entrance without a turn.
        int service = ActorMovementProviders.require(movement).serviceApproach(state, movement)
                .map(access -> ServiceAccessCoordinator.boundary(state, access.pointId()).firstEntry(travel.route()))
                .filter(index -> index > 1).orElse(-1);
        return physical < 0 ? service : service < 0 ? physical : Math.min(physical, service);
    }

    public static boolean travelIntersects(ActorMovement movement, BlockPosition cell) {
        if (movement.coldTravel().isEmpty()) return false;
        List<SurfaceAnchor> route = movement.coldTravel().orElseThrow().route();
        for (int index = 1; index < route.size(); index++) {
            BlockPosition support = route.get(index).support();
            if (cell.equals(support) || cell.equals(support.offset(0, 1, 0))
                    || cell.equals(support.offset(0, 2, 0))) return true;
        }
        return false;
    }
}
