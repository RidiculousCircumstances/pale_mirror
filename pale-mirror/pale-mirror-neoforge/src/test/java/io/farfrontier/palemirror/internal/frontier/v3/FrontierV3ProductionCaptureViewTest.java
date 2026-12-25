package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.ownership.SettlementManufacturing;
import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3ProductionCaptureViewTest {
    private static final WorldId WORLD = new WorldId("test:production-capture-view");
    private static final SubjectId HOME = new SubjectId("settlement:home"), OTHER = new SubjectId("settlement:other");
    private static final CanonicalOwnerId STOCK = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME);
    private static final String LOG = "minecraft:oak_log";

    @Test void eligibleDeclarationsReuseTheImmutableImageAndPreserveReceivingOrder() {
        var first = store("first", HOME, 10, ResourceStorageFilter.all(), ResourceStorageRole.WAREHOUSE);
        var second = store("second", HOME, 20, ResourceStorageFilter.all(), ResourceStorageRole.LOCAL_BUFFER);
        var foreign = store("foreign", OTHER, 30, ResourceStorageFilter.all(), ResourceStorageRole.WAREHOUSE);
        var wheat = store("wheat", HOME, 40, new ResourceStorageFilter(false, Set.of("minecraft:wheat"), Map.of()), ResourceStorageRole.WAREHOUSE);
        var declarations = List.of(second, foreign, first, wheat);
        var eligible = SettlementManufacturing.storageCandidates(HOME, declarations, LOG);
        assertEquals(List.of(second, first), eligible);
        assertSame(eligible, SettlementManufacturing.storageCandidates(HOME, declarations, LOG));
        assertEquals(eligible, ProductionCaptureParity.readReference(() -> SettlementManufacturing.storageCandidates(HOME, declarations, LOG)));
        assertEquals(List.of(first, second), SettlementManufacturing.storageCandidates(HOME, List.of(first, second), LOG));
        var mutable = new ArrayList<>(declarations);
        assertEquals(eligible, SettlementManufacturing.storageCandidates(HOME, mutable, LOG));
        mutable.remove(first);
        assertEquals(List.of(second), SettlementManufacturing.storageCandidates(HOME, mutable, LOG));
    }

    @Test void theSameDeclarationsCannotRetainAStaleNativeAvailabilityImage() {
        var first = store("first", HOME, 10, ResourceStorageFilter.all(), ResourceStorageRole.WAREHOUSE);
        var second = store("second", HOME, 20, ResourceStorageFilter.all(), ResourceStorageRole.LOCAL_BUFFER);
        var stores = List.of(first, second);
        var firstSource = ResourceStockSource.fresh(STOCK, first.id());
        var secondSource = ResourceStockSource.fresh(STOCK, second.id());
        var initial = ResourceStockSources.fresh(List.of(firstSource, secondSource));
        var physical = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, HOME);
        var loading = firstSource.begin(new OwnerOperationId(physical, OwnerOperationId.Kind.RESOURCE_SOURCE_LOAD, 1),
                List.of(), ContainerExactImage.empty(STOCK, first.id()));
        var pending = ResourceStockSources.fresh(List.of(loading, secondSource));
        var restored = ResourceStockSources.fresh(List.of(loading.cancelled(), secondSource));
        var reader = new FrontierV3OwnedProductionAllocation.StoreAvailability();
        var available = reader.read(initial);
        assertEquals(Set.of(first.id(), second.id()), available);
        assertSame(available, reader.read(initial));
        assertEquals(Set.of(second.id()), reader.read(pending));
        assertEquals(Set.of(first.id(), second.id()), reader.read(restored));
        assertEquals(List.of(first.storage().orElseThrow().endpoint().station().support(), second.storage().orElseThrow().endpoint().station().support()),
                SettlementManufacturing.storageContacts(HOME, stores, stock(initial), LOG));
        assertEquals(List.of(second.storage().orElseThrow().endpoint().station().support()),
                SettlementManufacturing.storageContacts(HOME, stores, stock(pending), LOG));
        assertEquals(2, SettlementManufacturing.storageContacts(HOME, stores, stock(restored), LOG).size());
    }
    private static ContainerRecord store(String suffix, SubjectId home, int x, ResourceStorageFilter filter, ResourceStorageRole role) {
        var id = new SubjectId("container:" + suffix);
        var contact = SurfaceAnchor.at(x, 65, 0);
        return ContainerRecord.storage(id, home, 27, StorageBlockKind.CHEST,
                new ResourceStoragePolicy(new ShipmentEndpoint.Storage(home, id, contact, Optional.empty(), contact), filter, 0, role));
    }
    private static ResourceStockState stock(ResourceStockSources sources) {
        var house = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, HOME);
        return ResourceStockState.fresh(STOCK, FungibleResourceLedger.empty(), Map.of(house, Set.of(ActorActivityKind.MEAL)), sources);
    }
}
