package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Production supplies neutral requests. Couriers receive no recipes or machine
 * clocks and cannot decide what this producer should manufacture. */
public final class StationDeliveryNeeds {
    private StationDeliveryNeeds() { }
    public static List<CargoDeliveryNeed> read(FrontierRuleset rules, ProductionStationOwnerState state, ResourceStockState stock,
            List<ContainerRecord> stores, Collection<ExactEquipmentState> equipment, SurfaceAnchor exterior, int speed, long tick) {
        return read(rules, state, stock, stores, equipment, exterior, speed, tick, 0);
    }
    public static List<CargoDeliveryNeed> read(FrontierRuleset rules, ProductionStationOwnerState state, ResourceStockState stock,
            List<ContainerRecord> stores, Collection<ExactEquipmentState> equipment, SurfaceAnchor exterior, int speed, long tick, long backedHeatFloor) {
        var result = new ArrayList<CargoDeliveryNeed>(); var operation = state.machine().operation().orElse(null); var order = state.supply().orElse(null);
        if (order != null) {
            var input = ContainerResourceAccounts.id(state.station().custody(ActorContainerItemOrder.StationPort.INPUT));
            for (var material : new TreeMap<>(order.materials()).entrySet()) {
                int present = stock.resources().accounts().containsKey(input) ? stock.resources().unclaimedQuantity(input, state.home(), material.getKey()) : 0;
                if (present < material.getValue()) result.add(new CargoDeliveryNeed(state.owner(), id(state, order.sequence(), "input-" + material.getKey()),
                        new CargoDeliveryNeed.Supply(port(state, ActorContainerItemOrder.StationPort.INPUT, exterior)), new CargoDeliveryNeed.Material(material.getKey(), material.getValue() - present)));
            }
            order.maintenance().ifPresent(target -> equipment.stream().filter(value -> value.owner().subject().equals(target.id()) && !value.nativePending() && value.reservation().isEmpty())
                    .flatMap(value -> value.currentItem().stream()).filter(item -> item.custody() instanceof InventoryCustody.ContainerSlot slot
                            && !(slot.containerId().equals(state.station().containerId()) && slot.slot() == state.station().maintenanceSlot().orElse(-1)))
                    .forEach(item -> {
                        var slot = (InventoryCustody.ContainerSlot) item.custody();
                        stores.stream().filter(store -> store.id().equals(slot.containerId()) && ResourceStorageSelection.permitsWithdrawal(store, state.home(), Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER)))
                                .flatMap(store -> store.storage().stream()).forEach(storage -> result.add(new CargoDeliveryNeed(state.owner(), id(state, order.sequence(), "maintenance"),
                                        new CargoDeliveryNeed.Relocate(storage.endpoint(), port(state, ActorContainerItemOrder.StationPort.MAINTENANCE_TARGET, exterior)),
                                        new CargoDeliveryNeed.Equipment(new CanonicalOwnerId(state.owner().world(), CanonicalOwnerId.Kind.EXACT_CUSTODY, item.id())))));
                    }));
        }
        var recipe = order != null ? rules.production().require(order.recipe()) : operation != null && !operation.transformed() ? rules.production().require(operation.recipeId()) : null;
        if (recipe != null) ProductionFuelPolicy.nextDelivery(rules.production(), rules.workCatalog(), recipe, state.machine(), state.station(), stock.resources(), state.home(), stores,
                order == null ? 1 : order.batches(), speed, tick, backedHeatFloor).ifPresent(fuel -> result.add(new CargoDeliveryNeed(state.owner(), order == null ? operationId(state, operation, "fuel-" + fuel.item()) : id(state, order.sequence(),
                        "fuel-" + fuel.item()),
                        new CargoDeliveryNeed.Supply(port(state, ActorContainerItemOrder.StationPort.FUEL, exterior)), new CargoDeliveryNeed.Material(fuel.item(), Math.toIntExact(fuel.quantity())))));
        if (operation != null && operation.transformed()) {
            var outputPort = port(state, ActorContainerItemOrder.StationPort.OUTPUT, exterior); var output = ContainerResourceAccounts.id(outputPort.custody());
            var selected = rules.production().require(operation.recipeId());
            if (selected.outcome() instanceof ProductionRecipeOutcome.Fungible && stock.resources().accounts().containsKey(output)) {
                int present = stock.resources().unclaimedQuantity(output, state.home(), selected.product().itemKind());
                if (present > 0) result.add(new CargoDeliveryNeed(state.owner(), operationId(state, operation, "output"), new CargoDeliveryNeed.Collect(outputPort),
                        new CargoDeliveryNeed.Material(selected.product().itemKind(), Math.min(64, present))));
            } else equipment.stream().filter(value -> value.owner().subject().equals(operation.outputId()) && !value.nativePending() && value.reservation().isEmpty()
                    && value.currentItem().filter(item -> item.custody().equals(new InventoryCustody.ContainerSlot(state.station().containerId(), state.station().outputSlot()))).isPresent())
                    .forEach(value -> result.add(new CargoDeliveryNeed(state.owner(), operationId(state, operation, "exact-output"), new CargoDeliveryNeed.Collect(outputPort), new CargoDeliveryNeed.Equipment(value.owner()))));
        }
        return List.copyOf(result);
    }
    private static ShipmentEndpoint.ProductionPort port(ProductionStationOwnerState state, ActorContainerItemOrder.StationPort port, SurfaceAnchor exterior) {
        return new ShipmentEndpoint.ProductionPort(state.home(), state.station(), port, exterior);
    }
    private static SubjectId operationId(ProductionStationOwnerState state, ProductionOperation operation, String purpose) {
        return new SubjectId("delivery:" + state.station().id().value().replace(':', '-') + "-" + operation.id().value().value().replace(':', '-') + "-" + purpose.replace(':', '-'));
    }
    private static SubjectId id(ProductionStationOwnerState state, long sequence, String purpose) {
        return new SubjectId("delivery:" + state.station().id().value().replace(':', '-') + "-" + sequence + "-" + purpose.replace(':', '-'));
    }
}
