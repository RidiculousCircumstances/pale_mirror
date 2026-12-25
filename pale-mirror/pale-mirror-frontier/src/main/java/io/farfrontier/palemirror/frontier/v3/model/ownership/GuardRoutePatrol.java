package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder;
import java.util.*;

/** One security-owned inspection. Guards retain their ordinary grants and weapon
 * loans; this record alone supplies their peaceful group movement and progress. */
public record GuardRoutePatrol(Cause cause, RoutePatrol patrol, Map<SubjectId, ActorExecutionId> members,
        long revision, Mode mode) {
    public enum Mode {
        ACTIVE(1), PAUSED(2), REJOINING(3);
        private final int tag;
        Mode(int tag) { this.tag = tag; }
        public int wireTag() { return tag; }
        public static Mode require(int tag) {
            for (var value : values()) if (value.tag == tag) return value;
            throw new IllegalArgumentException("unknown group patrol mode");
        }
    }
    /** A declared owned route observation, not a command to repair it or a
     * remote confirmation that a patrolling resident has inspected the loss. */
    public record Cause(CanonicalOwnerId owner, SubjectId id, TraversalTopology route, BlockPosition surface, long tick) {
        public Cause {
            Objects.requireNonNull(owner); Objects.requireNonNull(id); Objects.requireNonNull(route); Objects.requireNonNull(surface);
            if (owner.kind() != CanonicalOwnerId.Kind.SETTLEMENT_SECURITY || tick < 0
                    || !FrontierRouteNetwork.containsOperationSurfaceCell(route.linearCorridorSurfaces().stream().map(SurfaceAnchor::support).toList(), surface))
                throw new IllegalArgumentException("patrol cause is outside its declared security route");
        }
    }
    public GuardRoutePatrol {
        Objects.requireNonNull(cause); Objects.requireNonNull(patrol); Objects.requireNonNull(mode); members = Map.copyOf(members);
        if (revision < 1 || !patrol.taskId().equals(cause.id()) || !patrol.settlementId().equals(cause.owner().subject())
                || !patrol.inspectionRoute().equals(cause.route()) || !members.keySet().equals(Set.copyOf(patrol.memberIds()))
                || members.entrySet().stream().anyMatch(entry -> !entry.getKey().equals(entry.getValue().actorId())
                    || entry.getValue().activityKind() != ActorActivityKind.GUARD))
            throw new IllegalArgumentException("group inspection lost its exact route, home or guard cohort");
    }
    public boolean member(ActorExecutionId execution) { return execution.equals(members.get(execution.actorId())); }
    public Map<SubjectId, BodyPosition> bodies() {
        return patrol.status() == RoutePatrolStatus.ASSEMBLING ? patrol.assembly().bodies() : patrol.travel().bodies();
    }
    public Optional<MovementOrder> goal(GuardDuty duty) {
        if (!patrol.active() || mode == Mode.PAUSED || !member(duty.execution()) || duty.phase() != GuardDuty.Phase.ON_DUTY) return Optional.empty();
        var actor = duty.execution().actorId();
        BodyPosition target;
        if (mode == Mode.REJOINING || !patrol.safeAdvances().contains(actor)) target = bodies().get(actor);
        else target = patrol.status() == RoutePatrolStatus.ASSEMBLING
                ? patrol.assembly().members().get(actor).nextBody() : patrol.travel().members().get(actor).nextBody();
        return Optional.of(new MovementOrder(duty.id(), actor, 40, revision, List.of(target.supportingSurface()),
                TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.EXACT_STATION));
    }
    public boolean displaced(SubjectId actor, BodyPosition observed) {
        if (!patrol.active() || !members.containsKey(actor)) return false;
        var origin = bodies().get(actor);
        var next = !patrol.safeAdvances().contains(actor) ? origin : patrol.status() == RoutePatrolStatus.ASSEMBLING
                ? patrol.assembly().members().get(actor).nextBody() : patrol.travel().members().get(actor).nextBody();
        return !LocalNavigationEnvelope.around(origin, next).contains(observed.supportingSurface().support());
    }
    public GuardRoutePatrol mode(Mode next) {
        if (!patrol.active() || next == mode) throw new IllegalArgumentException("patrol has no mode transition");
        return new GuardRoutePatrol(cause, patrol, members, Math.incrementExact(revision), next);
    }
    public GuardRoutePatrol resumed(ActorExecutionId previous, ActorExecutionId next) {
        if (!member(previous) || !next.actorId().equals(previous.actorId()) || !next.activityOwnerId().equals(previous.activityOwnerId())
                || next.activityKind() != ActorActivityKind.GUARD || next.generation() <= previous.generation())
            throw new IllegalArgumentException("group patrol resumption changed its participant");
        var updated = new LinkedHashMap<>(members); updated.put(next.actorId(), next);
        return new GuardRoutePatrol(cause, patrol, updated, Math.incrementExact(revision), Mode.PAUSED);
    }
    public GuardRoutePatrol arrived(long predecessor, SubjectId actor, SurfaceAnchor observed) {
        if (predecessor != revision || mode != Mode.ACTIVE || !patrol.safeAdvances().contains(actor))
            throw new IllegalArgumentException("stale or occupied group checkpoint");
        var target = patrol.status() == RoutePatrolStatus.ASSEMBLING
                ? patrol.assembly().members().get(actor).nextBody() : patrol.travel().members().get(actor).nextBody();
        if (!target.supportingSurface().equals(observed)) throw new IllegalArgumentException("patrol checkpoint was not reached");
        return new GuardRoutePatrol(cause, patrol.advance(actor), members, Math.incrementExact(revision), mode);
    }
    public GuardRoutePatrol ended(RoutePatrol result) {
        if (!patrol.active() || result.active() || !result.taskId().equals(patrol.taskId()) || !result.unit().equals(patrol.unit())
                || result.obstruction().isPresent() && (patrol.status() != RoutePatrolStatus.EN_ROUTE
                    || !result.obstruction().orElseThrow().equals(cause.surface())))
            throw new IllegalArgumentException("patrol result changed its exact operation");
        return new GuardRoutePatrol(cause, result, members, Math.incrementExact(revision), mode);
    }
}
