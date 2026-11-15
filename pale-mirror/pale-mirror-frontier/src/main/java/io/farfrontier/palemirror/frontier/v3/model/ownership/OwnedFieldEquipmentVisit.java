package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import java.util.*;

/** Field tool handoff uses the existing exact-equipment owner/native executor.
 * This declaration never reads the historical whole-world field jobs. */
public final class OwnedFieldEquipmentVisit {
    private OwnedFieldEquipmentVisit() { }
    public static ExactEquipmentChange.Reserve reserve(ExactEquipmentState equipment, ResidentAuthorityState.Grant grant, ShipmentEndpoint source, long sequence) {
        requireField(grant);
        return new ExactEquipmentChange.Reserve(equipment.owner(), new OwnerOperationId(grant.controller(), OwnerOperationId.Kind.EQUIPMENT_RESERVE, sequence),
                equipment.revision(), equipment.item(), grant.request(), source);
    }
    public static ExactEquipmentChange.Transfer transfer(ExactEquipmentState equipment, ResidentAuthorityState.Grant grant,
            OwnerOperationId reservation, ActorActuationId actuation, ShipmentEndpoint endpoint, InventoryCustody.ContainerSlot slot,
            PhysicalCustodyLease custody, FixedPosition actorPosition, PhysicalIntentKind direction, long sequence, long tick) {
        requireField(grant);
        if (!grant.execution().equals(actuation.execution()) || !equipment.reservation().filter(value -> value.operation().equals(reservation)).isPresent())
            throw new IllegalArgumentException("field tool visit lost its admitted holder or reservation");
        var work = grant.execution().activityOwnerId(); var actor = grant.execution().actorId();
        var roles = PhysicalIntentRoleBinding.fieldEquipment(direction, work, actor, equipment.item().id(), endpoint.containerId());
        var id = new PhysicalIntentId("physical:field-tool-" + work.value().replace(':', '-') + "-" + sequence);
        var intent = new PhysicalIntent(id, direction, PhysicalIntentStatus.PREPARED, work, roles, actorPosition, 0,
                direction == PhysicalIntentKind.EQUIPMENT_ISSUE ? PhysicalPostcondition.EQUIPMENT_ISSUED_OBSERVED : PhysicalPostcondition.EQUIPMENT_RETURNED_OBSERVED,
                Optional.empty(), direction == PhysicalIntentKind.EQUIPMENT_RETURN ? Optional.of(new PhysicalContainerSlot(slot.containerId(), slot.slot())) : Optional.empty(),
                Optional.empty(), PhysicalIntentLifecycleOwner.RESOURCE_SITE_HARVEST, Optional.empty(),
                Optional.of(new EquipmentServiceRequest(new ServiceAccessDemand.Identity(ServiceAccessDemand.Kind.FIELD_HARVEST, work, actor, endpoint.containerId()), tick)));
        return new ExactEquipmentChange.Transfer(equipment.owner(), new OwnerOperationId(grant.controller(), OwnerOperationId.Kind.EQUIPMENT_TRANSFER, sequence),
                reservation, equipment.revision(), equipment.item(), actuation, intent, endpoint, slot, custody);
    }
    /** Preparation runs before the ordinary review. A settled return still has
     * RETURN_TOOL for one continuation; its next action is loan release, not a
     * second transfer from a hand which no longer owns the tool. */
    public static boolean requiresTransfer(CultivationJob job, ExactEquipmentState equipment) {
        if (!job.toolClaim().target().equals(equipment.owner()) || job.toolRequest().isPresent() || equipment.retired() || equipment.nativePending() || !equipment.reservation().equals(Optional.of(job.toolClaim()))) return false;
        return switch (job.phase()) {
            case TAKE_TOOL -> equipment.item().custody() instanceof InventoryCustody.ContainerSlot slot && slot.containerId().equals(job.toolClaim().source().containerId());
            case RETURN_TOOL -> equipment.item().custody().equals(new InventoryCustody.Actor(job.actor()));
            default -> false;
        };
    }
    public static ColdEquipmentUse.Prepared coldTransfer(ExactEquipmentState equipment, ResidentAuthorityState.Grant grant,
            OwnerOperationId reservation, OwnedWorkEffect.ColdResult actor, ResourceStockSource source, ContainerExactImage exact, ColdContainerCapacity capacity,
            ShipmentEndpoint endpoint, int slot, ActorContainerItemOrder.Direction direction, long sequence) {
        requireField(grant);
        if (!equipment.reservation().filter(value -> value.operation().equals(reservation) && ExactEquipmentState.borrowerMatches(value, grant.execution())).isPresent())
            throw new IllegalArgumentException("COLD field tool visit lost its admitted reservation");
        var claim = new ContainerColdLease.Claim(source, new OwnerOperationId(equipment.owner(), OwnerOperationId.Kind.CONTAINER_COLD_USE, equipment.revision() + 1),
                grant.execution().actorId(), equipment.item(), direction, slot, capacity, exact, endpoint);
        return new ColdEquipmentUse.Prepared(equipment.owner(), new OwnerOperationId(grant.controller(), OwnerOperationId.Kind.EQUIPMENT_COLD_TRANSFER, sequence),
                equipment.revision(), reservation, grant, actor.actor(), actor.vacancy(), claim);
    }
    private static void requireField(ResidentAuthorityState.Grant grant) {
        if (grant.controller().kind() != CanonicalOwnerId.Kind.CULTIVATION || grant.execution().activityKind() != ActorActivityKind.FIELD_HARVEST)
            throw new IllegalArgumentException("tool service lacks its independent cultivation grant");
    }
    /** Legacy reducers cannot validate independent owners from an old world image.
     * The owned executor instead checks current item, body, grant and service visit. */
    public static void rejectHistoricalWorld(FrontierWorldState state, PhysicalIntent intent) {
        throw new IllegalArgumentException("independent field tool service requires its actual cultivation/item/body owners");
    }
    public static Optional<SurfaceAnchor> rejectHistoricalStation(FrontierWorldState state, PhysicalIntent intent) {
        rejectHistoricalWorld(state, intent); return Optional.empty();
    }
}
