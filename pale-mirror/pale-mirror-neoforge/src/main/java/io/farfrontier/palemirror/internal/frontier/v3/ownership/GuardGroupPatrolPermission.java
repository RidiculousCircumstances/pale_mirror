package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;

/** Current exact guard, body and issued loan facts at group publication. Route
 * search and Minecraft observation have finished before this bounded gate. */
public record GuardGroupPatrolPermission(GuardRecruitmentState home, GuardRecruitmentEvent.Route event,
        Map<SubjectId, ActorActuationFacts> bodies, Map<SubjectId, ResidentAuthorityState> authorities,
        Map<SubjectId, ExactEquipmentState> equipment) {
    public GuardGroupPatrolPermission {
        Objects.requireNonNull(home); Objects.requireNonNull(event); bodies = Map.copyOf(bodies); authorities = Map.copyOf(authorities); equipment = Map.copyOf(equipment);
    }
    public boolean permits() {
        if (event instanceof GuardRecruitmentEvent.RouteObserved) return validTransition();
        if (event instanceof GuardRecruitmentEvent.RouteSelectionFailed) return validTransition();
        if (event instanceof GuardRecruitmentEvent.RouteSelecting selecting) {
            var value = selecting.selection();
            return value.cause().owner().equals(home.owner()) && value.members().values().stream().allMatch(execution -> current(execution)
                    && home.security().response(execution.activityOwnerId()).isEmpty()
                    && bodies.get(execution.actorId()).location().body().equals(value.origins().get(execution.actorId()))) && validTransition();
        }
        var group = event instanceof GuardRecruitmentEvent.RouteStarted started ? started.patrol() : home.routePatrols().patrol().orElse(null);
        if (group == null || !group.cause().owner().equals(home.owner())) return false;
        boolean ready = group.members().values().stream().allMatch(this::current);
        boolean responding = group.members().values().stream().anyMatch(execution -> home.security().response(execution.activityOwnerId()).isPresent());
        if (event instanceof GuardRecruitmentEvent.RouteStarted) {
            if (!ready || responding) return false;
            for (var entry : group.bodies().entrySet()) if (!entry.getValue().equals(bodies.get(entry.getKey()).location().body())) return false;
        } else if (event instanceof GuardRecruitmentEvent.RouteArrived arrived) {
            if (!ready || responding || !group.members().containsKey(arrived.actor())
                    || !bodies.get(arrived.actor()).location().supportingSurface().equals(arrived.observed())) return false;
        } else if (event instanceof GuardRecruitmentEvent.RouteMode mode) {
            if (mode.mode() == GuardRoutePatrol.Mode.PAUSED) {
                boolean displaced = group.members().keySet().stream().anyMatch(actor -> bodies.containsKey(actor) && group.displaced(actor, bodies.get(actor).location().body()));
                if (ready && !responding && !displaced) return false;
            } else if (!ready || responding) return false;
            if (mode.mode() == GuardRoutePatrol.Mode.ACTIVE && group.bodies().entrySet().stream()
                    .anyMatch(entry -> !entry.getValue().equals(bodies.get(entry.getKey()).location().body()))) return false;
        } else if (event instanceof GuardRecruitmentEvent.RouteEnded ended) {
            if (ended.obstruction().isPresent()) {
                var position = ended.obstruction().orElseThrow();
                if (!ready || responding || bodies.values().stream().noneMatch(body -> near(body.location().supportingSurface(), position))) return false;
            }
        }
        return validTransition();
    }
    private boolean current(ActorExecutionId execution) {
        var appointed = home.appointments().get(execution.activityOwnerId()); var body = bodies.get(execution.actorId()); var authority = authorities.get(execution.actorId());
        if (appointed == null || !appointed.duty().execution().equals(execution) || appointed.duty().phase() != GuardDuty.Phase.ON_DUTY
                || appointed.retirement().isPresent() || appointed.equipmentTransfer().isPresent() || appointed.returnDisposal().isPresent()
                || appointed.storedDeath().isPresent() || appointed.storedRecall().isPresent()
                || body == null || !body.world().equals(home.owner().world()) || !body.executionAdmitted() || !body.execution().equals(Optional.of(execution))
                || body.location().condition().status() != ActorLifeStatus.ALIVE || authority == null || !authority.permitsActuation(execution)) return false;
        var item = equipment.get(appointed.duty().weapon());
        return item != null && !item.retired() && item.owner().equals(appointed.equipmentOwner()) && item.transfer().isEmpty() && !item.combatPending()
                && item.item().custody().equals(new InventoryCustody.Actor(execution.actorId()))
                && item.reservation().filter(value -> value.operation().equals(appointed.reservation()) && ExactEquipmentState.borrowerMatches(value, execution)).isPresent();
    }
    private boolean validTransition() {
        try { event.apply(home); return true; }
        catch (IllegalArgumentException stale) { return false; }
    }
    private static boolean near(SurfaceAnchor actor, BlockPosition cell) {
        long x = (long) actor.x() - cell.x(), y = (long) actor.y() - cell.y(), z = (long) actor.z() - cell.z();
        return x * x + y * y + z * z <= 9;
    }
}
