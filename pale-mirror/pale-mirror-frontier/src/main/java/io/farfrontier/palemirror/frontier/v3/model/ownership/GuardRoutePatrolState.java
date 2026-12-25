package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Bounded unresolved observations and one exact inspection, owned by security.
 * A terminal receipt suppresses redispatch for the same still-missing surface;
 * observing restoration retires that loss, allowing a later new incident. */
public record GuardRoutePatrolState(CanonicalOwnerId owner, long sequence, Optional<TraversalTopology> declaredRoute,
        Map<BlockPosition, Loss> losses, Optional<GuardRoutePatrol> patrol, Optional<GuardPatrolSelection> selection) {
    public record Loss(GuardRoutePatrol.Cause cause, boolean inspected) {
        public Loss { Objects.requireNonNull(cause); }
    }
    public GuardRoutePatrolState {
        Objects.requireNonNull(owner); Objects.requireNonNull(declaredRoute); losses = Map.copyOf(losses); Objects.requireNonNull(patrol); Objects.requireNonNull(selection);
        if (owner.kind() != CanonicalOwnerId.Kind.SETTLEMENT_SECURITY || sequence < 0 || losses.size() > TraversalTopology.MAX_NODES
                || losses.entrySet().stream().anyMatch(entry -> !entry.getValue().cause().owner().equals(owner)
                    || !entry.getKey().equals(entry.getValue().cause().surface()) || !declaredRoute.equals(Optional.of(entry.getValue().cause().route())))
                || patrol.filter(value -> !value.cause().owner().equals(owner)).isPresent()
                || selection.filter(value -> !value.cause().owner().equals(owner)).isPresent()
                || selection.filter(GuardPatrolSelection::active).isPresent() && patrol.filter(value -> value.patrol().active()).isPresent())
            throw new IllegalArgumentException("route inspection changed its owner or bounded known losses");
    }
    public static GuardRoutePatrolState fresh(CanonicalOwnerId owner) { return new GuardRoutePatrolState(owner, 0, Optional.empty(), Map.of(), Optional.empty(), Optional.empty()); }
    public boolean controls(io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId execution) {
        return selection.filter(value -> value.member(execution)).isPresent()
                || patrol.filter(value -> value.patrol().active() && value.member(execution)).isPresent();
    }
    public Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder> movement(GuardDuty duty) {
        if (duty.phase() != GuardDuty.Phase.ON_DUTY) return Optional.empty();
        var held = selection.filter(value -> value.member(duty.execution()));
        if (held.isPresent()) return Optional.of(new io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder(duty.id(), duty.execution().actorId(), 39,
                Math.max(1, sequence), List.of(held.orElseThrow().origins().get(duty.execution().actorId()).supportingSurface()), TraversalCapability.PEDESTRIAN,
                io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder.ArrivalPolicy.EXACT_STATION));
        return patrol.flatMap(value -> value.goal(duty)).filter(order -> blockedStep(duty).isEmpty());
    }
    public Optional<BlockPosition> blockedStep(GuardDuty duty) {
        var group = patrol.filter(value -> value.patrol().active() && value.member(duty.execution()) && value.mode() == GuardRoutePatrol.Mode.ACTIVE);
        if (group.isEmpty()) return Optional.empty();
        var goal = group.orElseThrow().goal(duty); if (goal.isEmpty()) return Optional.empty();
        var origin = group.orElseThrow().bodies().get(duty.execution().actorId()).supportingSurface(); var target = goal.orElseThrow().legalStations().getFirst();
        if (origin.equals(target)) return Optional.empty();
        return FrontierRouteNetwork.physicalSurfaceCells(List.of(origin.support(), target.support())).stream().filter(losses::containsKey).findFirst();
    }
    public Optional<GuardRoutePatrol.Cause> pending() {
        if (patrol.filter(value -> value.patrol().active()).isPresent()) return Optional.empty();
        return losses.values().stream().filter(value -> !value.inspected()).map(Loss::cause)
                .min(Comparator.comparingLong(GuardRoutePatrol.Cause::tick).thenComparing(GuardRoutePatrol.Cause::id));
    }
    public GuardRoutePatrolState observed(TraversalTopology route, BlockPosition position, boolean blocked, long tick) {
        if (tick < 0 || !FrontierRouteNetwork.containsOperationSurfaceCell(route.linearCorridorSurfaces().stream().map(SurfaceAnchor::support).toList(), position))
            throw new IllegalArgumentException("route observation is outside its declared corridor");
        if (declaredRoute.filter(value -> !value.equals(route)).isPresent() && !losses.isEmpty())
            throw new IllegalArgumentException("route observation changed a retained unresolved route declaration");
        if (blocked == losses.containsKey(position)) return this;
        var changed = new LinkedHashMap<>(losses); long next = sequence;
        if (blocked) {
            next = Math.incrementExact(next);
            var cause = new GuardRoutePatrol.Cause(owner, new SubjectId("route-inspection:" + owner.subject().value().replace(':', '-') + "-" + next), route, position, tick);
            changed.put(position, new Loss(cause, false));
        } else changed.remove(position);
        return new GuardRoutePatrolState(owner, next, Optional.of(route), changed, patrol, selection);
    }
    public GuardRoutePatrolState selecting(GuardPatrolSelection selected) {
        if (!selected.active() || selection.filter(GuardPatrolSelection::active).isPresent() || !pending().equals(Optional.of(selected.cause())))
            throw new IllegalArgumentException("patrol selection lost its cause or exclusive guards");
        return new GuardRoutePatrolState(owner, sequence, declaredRoute, losses, patrol, Optional.of(selected));
    }
    public GuardRoutePatrolState selectionFailed(GuardPatrolSelection expected, RoutePatrolBlockReason reason) {
        if (!selection.equals(Optional.of(expected))) throw new IllegalArgumentException("stale patrol selection outcome");
        var failed = expected.failed(reason); var changed = new LinkedHashMap<>(losses); var loss = changed.get(expected.cause().surface());
        if (loss != null && loss.cause().equals(expected.cause())) changed.put(expected.cause().surface(), new Loss(loss.cause(), true));
        return new GuardRoutePatrolState(owner, sequence, declaredRoute, changed, patrol, Optional.of(failed));
    }
    public GuardRoutePatrolState started(GuardRoutePatrol selected, Map<SubjectId, GuardRecruitmentState.Appointment> appointments) {
        if (selection.filter(value -> value.active() && value.cause().equals(selected.cause()) && value.members().equals(selected.members()) && value.unit().equals(selected.patrol().unit())
                    && value.origins().equals(selected.bodies())).isEmpty() || !pending().equals(Optional.of(selected.cause())) || !selected.patrol().active() || selected.revision() != 1 || selected.mode() != GuardRoutePatrol.Mode.ACTIVE
                || selected.members().values().stream().anyMatch(execution -> {
                    var person = appointments.get(execution.activityOwnerId());
                    return person == null || !person.duty().execution().equals(execution) || person.duty().phase() != GuardDuty.Phase.ON_DUTY
                            || person.retirement().isPresent() || person.returnDisposal().isPresent() || person.equipmentTransfer().isPresent()
                            || person.storedDeath().isPresent() || person.storedRecall().isPresent();
                })) throw new IllegalArgumentException("group admission lost its observed cause or exact armed guard appointments");
        return new GuardRoutePatrolState(owner, sequence, declaredRoute, losses, Optional.of(selected), Optional.empty());
    }
    public GuardRoutePatrolState updated(GuardRoutePatrol expected, GuardRoutePatrol next) {
        if (!patrol.equals(Optional.of(expected)) || !expected.cause().equals(next.cause()) || next.revision() != expected.revision() + 1)
            throw new IllegalArgumentException("stale group inspection continuation");
        var changed = losses;
        if (!next.patrol().active()) {
            var loss = losses.get(next.cause().surface());
            if (loss != null && loss.cause().equals(next.cause())) {
                changed = new LinkedHashMap<>(losses); changed.put(next.cause().surface(), new Loss(loss.cause(), true));
            }
        }
        return new GuardRoutePatrolState(owner, sequence, declaredRoute, changed, Optional.of(next), selection);
    }
}
