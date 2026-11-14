package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;

import java.util.Objects;
import java.util.Optional;

/** Exact physical storage surface; Minecraft containers later represent these same slots. */
public record ContainerRecord(SubjectId id, SubjectId ownerId, int slotCount,
                              ContainerPurpose purpose,
                              Optional<ProductionStationSpec> productionStation,
                              Optional<ResourceStoragePolicy> storage,
                              Optional<StorageBlockKind> storageBlock,
                              FungibleContainerLayout fungibleLayout,java.util.Map<Integer,IndependentContainerSlot> independentSlots) {
    public static final int MAX_SLOTS = 54;
    public ContainerRecord(SubjectId id,SubjectId ownerId,int slotCount,ContainerPurpose purpose,Optional<ProductionStationSpec> productionStation,
            Optional<ResourceStoragePolicy> storage,Optional<StorageBlockKind> storageBlock,FungibleContainerLayout fungibleLayout) {
        this(id,ownerId,slotCount,purpose,productionStation,storage,storageBlock,fungibleLayout,java.util.Map.of());
    }
    public ContainerRecord {
        Objects.requireNonNull(id, "container id"); Objects.requireNonNull(ownerId, "container owner");
        productionStation = Objects.requireNonNull(productionStation, "production station declaration");
        Objects.requireNonNull(purpose, "container purpose");
        storage = Objects.requireNonNull(storage, "explicit optional warehouse capability");
        storageBlock = Objects.requireNonNull(storageBlock, "explicit ordinary storage provider");
        if ((purpose == ContainerPurpose.RESOURCE_STORAGE) != storageBlock.isPresent())
            throw new IllegalArgumentException("ordinary storage requires its exact declared physical provider");
        Objects.requireNonNull(fungibleLayout,"retained container placement");independentSlots=java.util.Map.copyOf(independentSlots);
        for(var entry:independentSlots.entrySet()) {
            var grant=entry.getValue();
            if(entry.getKey()<0 || entry.getKey()>=slotCount || entry.getKey()!=grant.slot().slot()
                    || !grant.slot().containerId().equals(id) || !grant.economicOwner().equals(ownerId))
                throw new IllegalArgumentException("independent capacity grant has another provider, slot or economic scope");
            if(grant.cause() instanceof IndependentContainerSlot.Manufacture source
                    && (productionStation.isEmpty() || !productionStation.orElseThrow().id().equals(source.producer().subject())
                        || productionStation.orElseThrow().outputSlot()!=entry.getKey()))
                throw new IllegalArgumentException("manufacturing capacity grant lost its exact station output");
        }
        if (storage.isPresent() && productionStation.isPresent())
            throw new IllegalArgumentException("production station cannot be an ordinary warehouse");
        storage.ifPresent(policy -> {
            if (!policy.endpoint().containerId().equals(id) || !policy.endpoint().settlementId().equals(ownerId))
                throw new IllegalArgumentException("storage declaration has foreign identity");
        });
        if ((purpose == ContainerPurpose.PRODUCTION_STATION) != productionStation.isPresent())
            throw new IllegalArgumentException("container purpose does not match its station declaration");
        if ((purpose == ContainerPurpose.RESOURCE_STORAGE)
                != storage.map(policy -> policy.endpoint() instanceof ShipmentEndpoint.Storage).orElse(false))
            throw new IllegalArgumentException("resource storage requires its complete ordinary access declaration");
        if (slotCount <= 0 || slotCount > MAX_SLOTS) throw new IllegalArgumentException("container slot count must be 1..54");
        if (fungibleLayout.slots().keySet().stream().anyMatch(slot -> slot >= slotCount))
            throw new IllegalArgumentException("retained placement targets a slot outside this container");
        productionStation.ifPresent(station -> {
            if (!station.containerId().equals(id) || station.inputSlots().stream().anyMatch(slot -> slot >= slotCount) || station.outputSlot() >= slotCount
                    || (station.fuelSlot().isPresent() && station.fuelSlot().getAsInt() >= slotCount)
                    || station.maintenanceSlot().isPresent() && station.maintenanceSlot().getAsInt() >= slotCount)
                throw new IllegalArgumentException("production station does not own its declared bounded container");
        });
    }

    public ContainerRecord(SubjectId id, SubjectId ownerId, int slotCount, ContainerPurpose purpose,
                           Optional<ProductionStationSpec> productionStation, Optional<ResourceStoragePolicy> storage) {
        this(id, ownerId, slotCount, purpose, productionStation, storage, Optional.empty(), FungibleContainerLayout.empty());
    }

    public static ContainerRecord storage(SubjectId id, SubjectId ownerId, int slots,
            StorageBlockKind kind, ResourceStoragePolicy policy) {
        return new ContainerRecord(id, ownerId, slots, ContainerPurpose.RESOURCE_STORAGE,
                Optional.empty(), Optional.of(policy), Optional.of(kind), FungibleContainerLayout.empty());
    }

    public ContainerRecord(SubjectId id, SubjectId ownerId, int slotCount, ContainerPurpose purpose,
            Optional<ProductionStationSpec> productionStation, Optional<ResourceStoragePolicy> storage,
            FungibleContainerLayout layout) {
        this(id, ownerId, slotCount, purpose, productionStation, storage, Optional.empty(), layout);
    }

    public ContainerCompartmentLayout compartmentLayout() {
        return productionStation.map(ProductionStationSpec::compartmentLayout)
                .orElseGet(() -> ContainerCompartmentLayout.stock(slotCount));
    }

    public ContainerRecord withFungibleLayout(FungibleContainerLayout layout) {
        return new ContainerRecord(id,ownerId,slotCount,purpose,productionStation,storage,storageBlock,layout,independentSlots);
    }

    public ContainerRecord(SubjectId id, SubjectId ownerId, int slotCount, ContainerPurpose purpose,
                           Optional<ProductionStationSpec> productionStation) {
        this(id, ownerId, slotCount, purpose, productionStation, Optional.empty());
    }

    /** A resource origin stores provider identity/capability, not a copy of this provider's current capacity grants. */
    public ContainerRecord declaration() {
        return independentSlots.isEmpty()?this:new ContainerRecord(id,ownerId,slotCount,purpose,productionStation,storage,storageBlock,fungibleLayout,java.util.Map.of());
    }
    public ContainerRecord withIndependentSlots(java.util.Map<Integer,IndependentContainerSlot> slots) {
        return new ContainerRecord(id,ownerId,slotCount,purpose,productionStation,storage,storageBlock,fungibleLayout,slots);
    }
    public ContainerRecord withStorage(ResourceStoragePolicy policy) {
        return new ContainerRecord(id,ownerId,slotCount,purpose,productionStation,Optional.of(policy),storageBlock,fungibleLayout,independentSlots);
    }

    public ContainerRecord(SubjectId id, SubjectId ownerId, int slotCount) {
        this(id, ownerId, slotCount, ContainerPurpose.UNSCOPED, Optional.empty());
    }

    public ContainerRecord(SubjectId id, SubjectId ownerId, int slotCount, ContainerPurpose purpose) {
        this(id, ownerId, slotCount, purpose, Optional.empty());
    }
}
