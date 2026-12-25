package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Finite immutable resource input, distinct from a native presence, transfer or equipment acquisition outcome. */
public record ExactEquipmentGenesis(ExactItemStack item, ContainerRecord container, ContainerSurface surface, PhysicalCustodyLease custody) implements ExactEquipmentOrigin {
    public ExactEquipmentGenesis {
        Objects.requireNonNull(item); Objects.requireNonNull(container); Objects.requireNonNull(surface); Objects.requireNonNull(custody);
        if (!(item.custody() instanceof InventoryCustody.ContainerSlot slot) || !slot.containerId().equals(container.id())
                || slot.slot() >= container.slotCount() || !surface.containerId().equals(container.id()) || !surface.fixed()
                || !custody.objectId().equals(container.id()) || custody.status() != PhysicalCustodyLeaseStatus.ACQUIRED
                || container.storage().isEmpty() || !container.storage().orElseThrow().endpoint().settlementId().equals(item.economicOwnerId()))
            throw new IllegalArgumentException("equipment genesis lost its exact declared storage input");
    }
    @Override public Optional<EquipmentContainerMove.Storage> warehouse(){return Optional.of(new EquipmentContainerMove.Storage(container,surface,custody,EquipmentContainerMove.CapacityAuthority.INDEPENDENT_RESOURCE_OWNERS));}
    @Override public SurfaceAnchor serviceStation(){return container.storage().orElseThrow().endpoint().station();}
    public CanonicalOwnerId owner(io.farfrontier.palemirror.frontier.v3.api.WorldId world) {
        return new CanonicalOwnerId(world, CanonicalOwnerId.Kind.EXACT_CUSTODY, item.id());
    }
    public ExactEquipmentState initial(io.farfrontier.palemirror.frontier.v3.api.WorldId world) {
        var owner = owner(world);
        return ExactEquipmentState.fresh(owner, item,
                Map.of(new CanonicalOwnerId(world, CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, item.economicOwnerId()),
                        Set.of(io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.PRODUCTION, io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.EQUIPMENT_SERVICE),
                        new CanonicalOwnerId(world, CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, item.economicOwnerId()), Set.of(io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.GUARD),
                        new CanonicalOwnerId(world, CanonicalOwnerId.Kind.CULTIVATION, item.economicOwnerId()), Set.of(io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.FIELD_HARVEST),
                        new CanonicalOwnerId(world, CanonicalOwnerId.Kind.FORESTRY, item.economicOwnerId()), Set.of(io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.FORESTRY),
                        new CanonicalOwnerId(world, CanonicalOwnerId.Kind.EXTRACTION, item.economicOwnerId()), Set.of(io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.EXTRACTION),
                        new CanonicalOwnerId(world, CanonicalOwnerId.Kind.LOGISTICS, item.economicOwnerId()), Set.of(io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.COURIER)));
    }
}
