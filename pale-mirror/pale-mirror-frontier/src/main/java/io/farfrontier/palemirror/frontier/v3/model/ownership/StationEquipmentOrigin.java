package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import java.util.*;

/** Birth from the owned station's adopted material consequence, without a legacy engine receipt. */
public record StationEquipmentOrigin(ProductionOutputAuthority.Independent authority, ProductionOperation operation,
        StationStockUse.Manufacture completion, ContainerRecord container, ContainerSurface surface,
        Optional<PhysicalCustodyLease> physicalCustody) implements ProducedEquipmentOrigin {
    public StationEquipmentOrigin {
        Objects.requireNonNull(authority); Objects.requireNonNull(operation); Objects.requireNonNull(completion);
        Objects.requireNonNull(container); Objects.requireNonNull(surface); Objects.requireNonNull(physicalCustody);
        if (!authority.producer().equals(completion.producer()) || !authority.world().owner().world().equals(completion.producer().world())
                || !operation.equals(completion.operation().confirmTransformation())
                || !container.productionStation().equals(Optional.of(completion.station())) || !container.id().equals(surface.containerId()) || !surface.fixed()
                || !itemOf(completion).economicOwnerId().equals(container.ownerId()))
            throw new IllegalArgumentException("manufactured tool lost its owned station completion or declared source");
        physicalCustody.ifPresent(lease -> {
            if (!lease.objectId().equals(container.id()) || lease.status() != PhysicalCustodyLeaseStatus.ACQUIRED
                    || !lease.scopeId().equals(ReferenceContainerCustody.scopeId(container.id())) || !lease.providerId().equals(ReferenceContainerCustody.PROVIDER_ID)
                    || surface.status() != ContainerSurfaceStatus.ACTIVE)
                throw new IllegalArgumentException("manufactured tool has another physical provider");
        });
    }
    private static ExactItemStack itemOf(StationStockUse.Manufacture completion) { return completion.output(); }
    @Override public ExactItemStack item() { return completion.output(); }
    @Override public Optional<EquipmentContainerMove.Storage> warehouse() { return Optional.empty(); }
    @Override public SurfaceAnchor serviceStation() { return completion.station().workerStation(); }
    @Override public ExactEquipmentState initial(WorldId world) {
        if (!world.equals(authority.world().owner().world())) throw new IllegalArgumentException("manufactured item belongs to another world");
        var home = item().economicOwnerId();
        return ExactEquipmentState.fresh(owner(world), item(), Map.of(
                new CanonicalOwnerId(world, CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, home), Set.of(ActorActivityKind.GUARD),
                new CanonicalOwnerId(world, CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, home), Set.of(ActorActivityKind.PRODUCTION, ActorActivityKind.EQUIPMENT_SERVICE),
                new CanonicalOwnerId(world, CanonicalOwnerId.Kind.CULTIVATION, home), Set.of(ActorActivityKind.FIELD_HARVEST),
                new CanonicalOwnerId(world, CanonicalOwnerId.Kind.FORESTRY, home), Set.of(ActorActivityKind.FORESTRY),
                new CanonicalOwnerId(world, CanonicalOwnerId.Kind.EXTRACTION, home), Set.of(ActorActivityKind.EXTRACTION),
                        new CanonicalOwnerId(world, CanonicalOwnerId.Kind.LOGISTICS, home), Set.of(ActorActivityKind.COURIER)));
    }
}
