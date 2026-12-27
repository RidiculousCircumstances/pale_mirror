package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentExactEquipment;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentResourceStock;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** The actual native-adapter advice must agree with the COLD placement port;
 * no Minecraft body or fake native completion is needed for this boundary. */
class FrontierV3EquipmentReceiverAvailabilityTest {
    @Test void anAvailableReceiverStillNeedsAnAlternativeWhenItsApproachWasRejected() {
        var f = fixture(false);
        var capacity = FrontierV3OwnedEquipmentTransactions.receiverAvailable(null, f.bindings(), f.stock(), f.item(), f.endpoint(), false);
        assertTrue(FrontierV3OwnedEquipmentReceiving.needsReselection(capacity,
                Optional.of(io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.NO_PATH)));
        assertTrue(FrontierV3OwnedEquipmentReceiving.needsReselection(capacity,
                Optional.of(io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.SAFETY_LIMIT)));
        assertFalse(FrontierV3OwnedEquipmentReceiving.needsReselection(capacity,
                Optional.of(io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.UNKNOWN_GEOMETRY)),
                "unresolved knowledge is not a rejected approach");
        assertEquals(new InventoryCustody.Actor(ACTOR), f.item().item().custody());
    }
    private static final WorldId WORLD = new WorldId("test:receiver");
    private static final SubjectId HOME = new SubjectId("settlement:one"), BOX = new SubjectId("container:receiver"), ACTOR = new SubjectId("resident:courier");
    private static final CanonicalOwnerId STOCK = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME);
    private static final CanonicalOwnerId CLIENT = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.LOGISTICS, HOME);
    private record Fixture(FrontierV3SecurityOwners.Bindings bindings, FrontierV3SecurityOwners.ResourceHandle stock,
                           ExactEquipmentState item, ShipmentEndpoint endpoint, ResourceStockSource source) { }

    @Test void savedDetachedReceiverWithSpaceMustNotVetoAnExecutableColdPlacement() {
        var f = fixture(false);
        assertTrue(f.source().permitsCold());
        assertEquals(Optional.of(true), FrontierV3OwnedEquipmentTransactions.receiverAvailable(null, f.bindings(), f.stock(), f.item(), f.endpoint(), false));
        assertEquals(new InventoryCustody.Actor(ACTOR), f.item().item().custody(), "advice cannot deposit or release the carried item");
    }

    @Test void aFinishedWorkerLeavesTheToolInTheStoreUnderfoot() {
        var f = fixture(false); var common = FrontierRulesets.withCommonWork(FrontierRulesets.installed("frontier-v3-natural-solo-30-r14"), "test-common-work");
        var stores = f.stock().sources.values(); var here = StorageInteractionStations.potential(new BlockPosition(0, 64, 0)).getFirst();
        var issuer = f.endpoint().withStation(SurfaceAnchor.at(40, 63, 0));
        assertEquals(Optional.of(f.endpoint().withStation(here)), EquipmentReceivingSearch.here(common, here, issuer, f.item(), stores, endpoint -> true));
        assertTrue(EquipmentReceivingSearch.here(common, here, issuer, f.item(), stores, endpoint -> false).isEmpty(), "a full store keeps the current return");
        assertTrue(EquipmentReceivingSearch.here(common, SurfaceAnchor.at(20, 63, 0), issuer, f.item(), stores, endpoint -> true).isEmpty(), "a store elsewhere is not at hand");
        assertTrue(EquipmentReceivingSearch.here(common, here, f.endpoint().withStation(here), f.item(), stores, endpoint -> true).isEmpty(), "the return is already here");
        assertTrue(EquipmentReceivingSearch.here(FrontierRulesets.installed("frontier-v3-natural-solo-30-r14"), here, issuer, f.item(), stores, endpoint -> true).isEmpty(), "earlier rules are unchanged");
    }

    @Test void fullDetachedReceiverIsRejectedAndLoadingIsAWait() {
        var full = fixture(true);
        assertEquals(Optional.of(false), FrontierV3OwnedEquipmentTransactions.receiverAvailable(null, full.bindings(), full.stock(), full.item(), full.endpoint(), false));
        var f = fixture(false);
        var publisher = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, HOME);
        var loading = f.source().begin(new OwnerOperationId(publisher, OwnerOperationId.Kind.RESOURCE_SOURCE_LOAD, 2), List.of(), ContainerExactImage.empty(STOCK, BOX));
        f.stock().published(projection(state(1, loading)));
        assertEquals(Optional.empty(), FrontierV3OwnedEquipmentTransactions.receiverAvailable(null, f.bindings(), f.stock(), f.item(), f.endpoint(), false),
                "loading cannot authorize placement or be classified as a full receiver");
    }

    @Test void anAcceptedManufactureOccupiesTheSameCapacityAndLeaseImageBeforeDirectoryRecovery() {
        var f = forgeWithUnregisteredBirth();
        var snapshot = FrontierV3ColdStorageCapacity.captureExact(f.bindings(), f.stock(), f.source()).orElseThrow();
        assertEquals(Set.of(1), snapshot.capacity().individualSlots());
        assertEquals(new SubjectId("item:manufactured"), snapshot.exact().slots().get(1).item().id());
        assertEquals(Optional.of(true), FrontierV3OwnedEquipmentTransactions.receiverAvailable(null, f.bindings(), f.stock(), f.item(), f.endpoint(), false),
                "a newly made output must not crash a courier placing another tool in maintenance");
        assertEquals(new InventoryCustody.Actor(ACTOR), f.item().item().custody(), "availability is not a transfer");
    }

    @Test void recoveredBirthUsesItsCurrentSlotInsteadOfItsHistoricalOutputSlot() {
        var f = forgeWithUnregisteredBirth();
        var current = equipment(new SubjectId("item:manufactured"), new InventoryCustody.ContainerSlot(BOX, 3));
        new FrontierV3SecurityOwners.EquipmentHandle(null, current.owner(), null, f.bindings())
                .published(new PersistentExactEquipment.Projection(0, current));
        var snapshot = FrontierV3ColdStorageCapacity.captureExact(f.bindings(), f.stock(), f.source()).orElseThrow();
        assertEquals(Set.of(3), snapshot.exact().slots().keySet());
        assertEquals(Optional.of(false), FrontierV3OwnedEquipmentTransactions.receiverAvailable(null, f.bindings(), f.stock(), f.item(), f.endpoint(), false),
                "current exact custody occupies maintenance and must not be replaced with the old output birth");
    }

    private static Fixture forgeWithUnregisteredBirth() {
        var socket = SurfaceAnchor.at(0, 63, 0); var stationAt = FacilityFacing.NORTH.step(socket, 1);
        var spec = new ProductionStationSpec(new SubjectId("station:forge"), new SubjectId("facility:forge"), BOX, ProductionEquipment.FORGE,
                ProductionStationSpec.Capability.FABRICATION, new ProductionStationSpec.WorkplaceId("forge"), stationAt, socket, FacilityFacing.NORTH,
                0, 1, 2, OptionalInt.of(3));
        var endpoint = new ShipmentEndpoint.ProductionPort(HOME, spec, ActorContainerItemOrder.StationPort.MAINTENANCE_TARGET, stationAt);
        var container = new ContainerRecord(BOX, HOME, spec.inventorySize(), ContainerPurpose.PRODUCTION_STATION, Optional.of(spec));
        var surface = new ContainerSurface(BOX, new BlockPosition(0, 64, 0), ContainerSurfaceStatus.ACTIVE);
        var custody = new PhysicalCustodyLease(ReferenceContainerCustody.scopeId(BOX), BOX, ReferenceContainerCustody.PROVIDER_ID, 1, 0, 0, PhysicalCustodyLeaseStatus.ACQUIRED, null);
        var source = new ResourceStockSource(STOCK, BOX, 1, ResourceStockSource.Phase.DETACHED, List.of(), ContainerExactImage.empty(STOCK, BOX), Optional.empty(), 0, Optional.empty());
        var seed = new ResourceStockGenesis(HOME, FungibleResourceLedger.empty(), List.of(new ResourceStockGenesis.Source(container, surface, custody)));
        var stock = new FrontierV3SecurityOwners.ResourceHandle(seed, STOCK, null);
        var producer = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.PRODUCTION_STATION, spec.id());
        var input = new CustodyAccount(new SubjectId("account:input"), spec.custody(ActorContainerItemOrder.StationPort.INPUT), Map.of(new SubjectId("lot:consumed"), 1), Map.of());
        var birth = equipment(new SubjectId("item:manufactured"), new InventoryCustody.ContainerSlot(BOX, spec.outputSlot())).item();
        var operation = new ProductionOperation(new ProductionOperation.Id(new SubjectId("operation:manufacture")), spec.id(), new SubjectId("order:manufacture"),
                new ProductionRecipe.Id("test:iron_sword"), new ProductionOperation.FungibleInput(input.id(), input.lotQuantities(), Map.of()), birth.id(), 1, 1,
                Optional.of(new WorkProgress(1000, 1000, 1, 0, 1)), false, new ProductionOperation.SettlementInitiator(HOME), Optional.empty());
        var use = new StationStockUse.Manufacture(producer, spec, input, operation, birth);
        var accepted = new StationStockCold(STOCK, new OwnerOperationId(producer, OwnerOperationId.Kind.RESOURCE_STATION_USE, 1), use, source);
        stock.published(projection(new ResourceStockState(STOCK, 1, FungibleResourceLedger.empty(), ResourceStockSources.fresh(List.of(source)),
                Map.of(CLIENT, Set.of(ActorActivityKind.COURIER)), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(producer, accepted),
                ResourceStockNativeState.fresh(), Map.of(), ResourceCargoState.fresh(), Map.of())));
        var bindings = new FrontierV3SecurityOwners.Bindings(WORLD);
        bindings.provider(new EquipmentContainerMove.StationOutput(container, surface, custody));
        return new Fixture(bindings, stock, equipment(new SubjectId("item:carried"), new InventoryCustody.Actor(ACTOR)), endpoint, source);
    }

    private static Fixture fixture(boolean full) {
        var point = SurfaceAnchor.at(0, 63, 0);
        var endpoint = new ShipmentEndpoint.Storage(HOME, BOX, point, Optional.empty(), point);
        var container = ContainerRecord.storage(BOX, HOME, 27, StorageBlockKind.CHEST,
                new ResourceStoragePolicy(endpoint, ResourceStorageFilter.all(), 0, ResourceStorageRole.WAREHOUSE));
        var surface = new ContainerSurface(BOX, new BlockPosition(0, 64, 0), ContainerSurfaceStatus.ACTIVE);
        var custody = new PhysicalCustodyLease(ReferenceContainerCustody.scopeId(BOX), BOX, ReferenceContainerCustody.PROVIDER_ID, 1, 0, 0, PhysicalCustodyLeaseStatus.ACQUIRED, null);
        var source = new ResourceStockSource(STOCK, BOX, 1, ResourceStockSource.Phase.DETACHED, List.of(), ContainerExactImage.empty(STOCK, BOX), Optional.empty(), 0, Optional.empty());
        var seed = new ResourceStockGenesis(HOME, FungibleResourceLedger.empty(), List.of(new ResourceStockGenesis.Source(container, surface, custody)));
        var stock = new FrontierV3SecurityOwners.ResourceHandle(seed, STOCK, null);
        stock.published(projection(state(0, source)));
        var bindings = new FrontierV3SecurityOwners.Bindings(WORLD);
        bindings.provider(new EquipmentContainerMove.Storage(container, surface, custody, EquipmentContainerMove.CapacityAuthority.INDEPENDENT_RESOURCE_OWNERS));
        if (full) for (int slot = 0; slot < 27; slot++) {
            var stored = equipment(new SubjectId("item:stored-" + slot), new InventoryCustody.ContainerSlot(BOX, slot));
            new FrontierV3SecurityOwners.EquipmentHandle(null, stored.owner(), null, bindings).published(new PersistentExactEquipment.Projection(0, stored));
        }
        return new Fixture(bindings, stock, equipment(new SubjectId("item:carried"), new InventoryCustody.Actor(ACTOR)), endpoint, source);
    }
    private static ExactEquipmentState equipment(SubjectId id, InventoryCustody custody) {
        return ExactEquipmentState.fresh(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.EXACT_CUSTODY, id),
                new ExactItemStack(id, HOME, "minecraft:iron_sword", 1, custody, new ItemCondition(250, 0)), Map.of(CLIENT, Set.of(ActorActivityKind.COURIER)));
    }
    private static ResourceStockState state(long revision, ResourceStockSource source) {
        return new ResourceStockState(STOCK, revision, FungibleResourceLedger.empty(), ResourceStockSources.fresh(List.of(source)),
                Map.of(CLIENT, Set.of(ActorActivityKind.COURIER)), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), ResourceStockNativeState.fresh(), Map.of(), ResourceCargoState.fresh(), Map.of());
    }
    private static PersistentResourceStock.Projection projection(ResourceStockState state) {
        return new PersistentResourceStock.Projection(state.revision(), new PersistentResourceStock.Indexed(state, List.of(), Map.of(), Map.of(),
                Set.of(), Set.of(), Map.of(), new PersistentResourceStock.SupplyView(Map.of(), Set.of()), List.of()), Set.of());
    }
}
