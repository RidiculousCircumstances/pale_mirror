package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import java.util.*;

/** The producer retains this exact committed creation request until its new owner acknowledges it. */
public record ManufacturedEquipmentOrigin(ProductionOutputAuthority.Independent authority,ProductionOperation operation,
        ProductionStationRecipeChanged completion,ContainerRecord container,ContainerSurface surface,
        Optional<PhysicalCustodyLease> physicalCustody) implements ProducedEquipmentOrigin {
    public ManufacturedEquipmentOrigin {
        Objects.requireNonNull(authority);Objects.requireNonNull(operation);Objects.requireNonNull(completion);
        Objects.requireNonNull(container);Objects.requireNonNull(surface);Objects.requireNonNull(physicalCustody);
        var station=container.productionStation().orElseThrow(()->new IllegalArgumentException("manufactured item requires its real station provider"));
        var boundary=completion.boundary();var item=boundary.exactAfter().orElseThrow();
        if(!authority.producer().subject().equals(station.id()) || !operation.stationId().equals(station.id())
                || !operation.id().equals(boundary.operationId()) || !operation.complete() || !operation.transformed()
                || operation.inputCustody().materials().isEmpty() || operation.inputCustody().maintenanceTarget().isPresent()
                || boundary.exactBefore().isPresent() || !operation.outputId().equals(item.id()) || item.count()!=1
                || !item.economicOwnerId().equals(container.ownerId()) || !boundary.containerId().equals(container.id())
                || !boundary.stationId().equals(station.id()) || !item.custody().equals(new InventoryCustody.ContainerSlot(container.id(),station.outputSlot()))
                || !surface.containerId().equals(container.id()) || !surface.fixed()
                || completion.stage()==ProductionStationRecipeChanged.Stage.HOT_PREPARED
                || completion.stage()==ProductionStationRecipeChanged.Stage.HOT_COMPLETED && (!completion.observedExact().equals(boundary.exactAfter())
                    || surface.status()!=ContainerSurfaceStatus.ACTIVE || physicalCustody.isEmpty())
                || completion.stage()==ProductionStationRecipeChanged.Stage.COLD_COMPLETED && physicalCustody.isPresent())
            throw new IllegalArgumentException("manufactured item lost its committed operation, exact output, declared provider or execution location");
        physicalCustody.ifPresent(lease->{
            if(!lease.objectId().equals(container.id()) || !lease.scopeId().equals(ReferenceContainerCustody.scopeId(container.id()))
                    || !lease.providerId().equals(ReferenceContainerCustody.PROVIDER_ID) || lease.status()!=PhysicalCustodyLeaseStatus.ACQUIRED
                    || lease.authorityEpoch()!=boundary.authorityEpoch())throw new IllegalArgumentException("manufactured item lost its exact native provider epoch");
        });
    }
    @Override public ExactItemStack item(){return completion.boundary().exactAfter().orElseThrow();}
    @Override public Optional<EquipmentContainerMove.Storage> warehouse(){return Optional.empty();}
    @Override public SurfaceAnchor serviceStation(){return container.productionStation().orElseThrow().workerStation();}
    @Override public ExactEquipmentState initial(WorldId world) {
        if(!world.equals(authority.world().owner().world()))throw new IllegalArgumentException("manufactured item belongs to another registered world");
        var home=item().economicOwnerId();
        return ExactEquipmentState.fresh(owner(world),item(),Map.of(
                new CanonicalOwnerId(world,CanonicalOwnerId.Kind.SETTLEMENT_SECURITY,home),Set.of(ActorActivityKind.GUARD),
                new CanonicalOwnerId(world,CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY,home),Set.of(ActorActivityKind.PRODUCTION,ActorActivityKind.EQUIPMENT_SERVICE),
                new CanonicalOwnerId(world,CanonicalOwnerId.Kind.CULTIVATION,home),Set.of(ActorActivityKind.FIELD_HARVEST)));
    }
}
