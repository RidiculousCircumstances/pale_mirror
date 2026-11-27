package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Warehouse replenishment uses the contents of a local buffer, while station orders can pull directly. */
public final class LocalBufferDeliveries {
    private static final int LOAD = 64;

    private LocalBufferDeliveries() { }

    public static boolean isWarehouse(ContainerRecord container, Set<SubjectId> authoredBuffers) {
        return !authoredBuffers.contains(container.id()) && container.storage()
                .filter(policy -> policy.role() == ResourceStorageRole.WAREHOUSE).isPresent();
    }

    private static boolean isBuffer(ContainerRecord container, Set<SubjectId> authoredBuffers) {
        return container.storage().filter(policy -> policy.role() == ResourceStorageRole.LOCAL_BUFFER
                || authoredBuffers.contains(container.id())).isPresent();
    }

    public static List<CargoDeliveryNeed> read(CanonicalOwnerId requester, ResourceStockState stock,
            Collection<ContainerRecord> stores, Set<SubjectId> authoredBuffers, Collection<ExactEquipmentState> equipment, Collection<LogisticsJob> couriers,
            Collection<CargoDeliveryNeed> stationNeeds, Map<String, Long> warehouseTargets) {
        var home = requester.subject();
        var bufferStores = stores.stream().filter(container -> isBuffer(container, authoredBuffers))
                .sorted(Comparator.comparing(ContainerRecord::id)).toList();
        if (bufferStores.isEmpty() || warehouseTargets.isEmpty()) return List.of();
        var ledger = stock.resources();
        var warehouses = stores.stream().filter(container -> isWarehouse(container, authoredBuffers)).toList();
        var warehouseStock = OwnedStockAvailability.stored(stock, warehouses);
        var result = new ArrayList<CargoDeliveryNeed>();
        var exactSlots = new HashMap<SubjectId, Integer>();
        equipment.stream().filter(item -> !item.retired()).map(ExactEquipmentState::item)
                .forEach(item -> {
                    if (item.custody() instanceof InventoryCustody.ContainerSlot slot) exactSlots.merge(slot.containerId(), 1, Integer::sum);
                });
        var manifestCounts = new HashMap<String, Long>();
        for (var courier : couriers) {
            if (!courier.requester().equals(requester) || courier.phase() == LogisticsJob.Phase.CLEARING
                    || courier.phase() == LogisticsJob.Phase.RELEASING || !(courier.cargo() instanceof LogisticsJob.Materials cargo)) continue;
            var portion = (ActorContainerItemOrder.Portion.Fungible) cargo.trip().place().portion();
            long quantity = portion.lotQuantities().values().stream().mapToLong(Integer::longValue).sum();
            manifestCounts.merge(portion.itemKind(), quantity, Math::addExact);
        }
        var blockedByStation = new HashSet<String>();
        stationNeeds.stream().filter(need -> need.route() instanceof CargoDeliveryNeed.Supply).filter(need ->
                need.remainingAfter(couriers, stock.allocations()).isPresent()).forEach(need -> {
                    if (need.payload() instanceof CargoDeliveryNeed.Material material) blockedByStation.add(material.kind());
                });
        var remainingWarehouse = new HashMap<String, Long>();
        var remainingUnassigned = new HashMap<String, Long>();
        warehouseTargets.forEach((kind, target) -> {
            remainingWarehouse.put(kind, Math.max(0, target - warehouseStock.getOrDefault(kind, 0) - manifestCounts.getOrDefault(kind, 0L)));
            remainingUnassigned.put(kind, Math.max(0, stock.allocations().available(kind, Optional.empty()) - manifestCounts.getOrDefault(kind, 0L)));
        });
        for (var buffer : bufferStores) {
            var storage = buffer.storage().orElseThrow();
            var source = stock.sources().containers().get(buffer.id());
            if (source == null || source.phase() == ResourceStockSource.Phase.CONFLICT) continue;
            if (!(storage.endpoint().custody() instanceof ResourceCustody.Container custody)) continue;
            var account = ledger.accounts().get(ContainerResourceAccounts.id(custody));
            if (account == null) continue;
            var occupied = new HashMap<String, Long>();
            account.lotQuantities().forEach((id, quantity) -> occupied.merge(ledger.lots().get(id).itemKind(), (long) quantity, Math::addExact));
            long slotsUsed = occupied.values().stream().mapToLong(value -> Math.ceilDiv(value, LOAD)).sum()
                    + exactSlots.getOrDefault(buffer.id(), 0);
            boolean nearCapacity = slotsUsed >= buffer.slotCount() - 1L;
            for (String kind : new TreeSet<>(occupied.keySet())) {
                if (!remainingWarehouse.containsKey(kind) || !storage.filter().accepts(kind)) continue;
                if (!nearCapacity && blockedByStation.contains(kind)) continue;
                long needed = nearCapacity ? LOAD : remainingWarehouse.get(kind);
                int quantity = Math.toIntExact(Math.min(LOAD, Math.min(needed, Math.min(remainingUnassigned.get(kind),
                        ledger.unclaimedQuantity(account.id(), home, kind)))));
                if (quantity == 0 || !nearCapacity && quantity < Math.min(LOAD, needed)) continue;
                var id = new SubjectId("delivery:buffer/" + buffer.id().value().replace(':', '/') + "/" + kind.replace(':', '/'));
                if (couriers.stream().anyMatch(courier -> courier.requester().equals(requester) && courier.request().equals(id))) continue;
                if (warehouses.stream().noneMatch(container -> ResourceStorageSelection.permits(container, home, kind, Set.of(ResourceStorageRole.WAREHOUSE)))) continue;
                result.add(new CargoDeliveryNeed(requester, id, new CargoDeliveryNeed.Drain(storage.endpoint()), new CargoDeliveryNeed.Material(kind, quantity)));
                remainingWarehouse.computeIfPresent(kind, (item, value) -> Math.max(0, value - quantity));
                remainingUnassigned.computeIfPresent(kind, (item, value) -> value - quantity);
            }
        }
        return List.copyOf(result);
    }
}
