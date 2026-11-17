package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.FixedPosition;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import java.util.*;

/** One declared handoff of an already borrowed item. The operation, grant,
 * exact body, item and container belong to their existing owners, not a second
 * physical-intent lifecycle or another work family's role schema. */
public record EquipmentVisit(ActorContainerItemOrder.Direction direction, EquipmentServiceRequest service, FixedPosition origin) {
    private record Use(CanonicalOwnerId.Kind controller, ActorActivityKind activity, ServiceAccessDemand.Kind service) { }
    private static final Set<Use> USES = Set.of(
            new Use(CanonicalOwnerId.Kind.LOGISTICS, ActorActivityKind.COURIER, ServiceAccessDemand.Kind.COURIER),
            new Use(CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, ActorActivityKind.PRODUCTION, ServiceAccessDemand.Kind.PRODUCTION),
            new Use(CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, ActorActivityKind.GUARD, ServiceAccessDemand.Kind.GUARD_EQUIPMENT),
            new Use(CanonicalOwnerId.Kind.CULTIVATION, ActorActivityKind.FIELD_HARVEST, ServiceAccessDemand.Kind.FIELD_HARVEST),
            new Use(CanonicalOwnerId.Kind.EXTRACTION, ActorActivityKind.EXTRACTION, ServiceAccessDemand.Kind.EXTRACTION),
            new Use(CanonicalOwnerId.Kind.FORESTRY, ActorActivityKind.FORESTRY, ServiceAccessDemand.Kind.FORESTRY));
    public EquipmentVisit { Objects.requireNonNull(direction); Objects.requireNonNull(service); Objects.requireNonNull(origin); }
    public void require(CanonicalOwnerId controller, ActorExecutionId execution) {
        var identity = service.identity();
        if (!USES.contains(new Use(controller.kind(), execution.activityKind(), identity.kind()))
                || !identity.ownerId().equals(execution.activityOwnerId()) || !identity.actorId().equals(execution.actorId()))
            throw new IllegalArgumentException("equipment visit lost its declared controller/activity/service tuple or exact borrower");
    }
}
