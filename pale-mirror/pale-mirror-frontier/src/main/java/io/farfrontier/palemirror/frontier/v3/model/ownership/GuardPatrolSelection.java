package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import java.util.*;

/** Exact guards yield their peaceful movement before bounded assembly search.
 * Origins are decision provenance, never an alternative current body state. */
public record GuardPatrolSelection(GuardRoutePatrol.Cause cause, RouteUnitManifest unit, Map<SubjectId, ActorExecutionId> members,
        Map<SubjectId, BodyPosition> origins, Optional<RoutePatrolBlockReason> blocked) {
    public GuardPatrolSelection {
        Objects.requireNonNull(cause); Objects.requireNonNull(unit); members = Map.copyOf(members); origins = Map.copyOf(origins); Objects.requireNonNull(blocked);
        if (unit.kind() != RouteUnitKind.PATROL || !unit.ownerId().equals(cause.id()) || !Set.copyOf(unit.memberIds()).equals(members.keySet())
                || members.size() != 2 || !origins.keySet().equals(members.keySet()) || origins.values().stream().distinct().count() != members.size()
                || members.entrySet().stream().anyMatch(entry -> !entry.getKey().equals(entry.getValue().actorId())
                    || entry.getValue().activityKind() != ActorActivityKind.GUARD))
            throw new IllegalArgumentException("patrol preparation lost its distinct exact guard origins");
    }
    public boolean active() { return blocked.isEmpty(); }
    public boolean member(ActorExecutionId execution) { return active() && execution.equals(members.get(execution.actorId())); }
    public GuardPatrolSelection failed(RoutePatrolBlockReason reason) {
        if (!active()) throw new IllegalArgumentException("patrol preparation already ended");
        return new GuardPatrolSelection(cause, unit, members, origins, Optional.of(reason));
    }
}
