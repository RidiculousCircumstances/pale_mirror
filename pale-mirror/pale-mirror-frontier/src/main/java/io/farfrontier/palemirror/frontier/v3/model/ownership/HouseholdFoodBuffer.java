package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Advice for one real, bounded successor load. No stock or job is created here. */
public final class HouseholdFoodBuffer {
    private HouseholdFoodBuffer() { }
    public static int nextBatches(FrontierRuleset rules, HouseholdFoodDemand.Demand food, ResourceStockState stock,
            List<ProductionStationOwnerState> stations, ProductionStationOwnerState recipient, Collection<ContainerRecord> containers) {
        return nextBatches(rules, food, stock, stations, recipient, containers, false);
    }
    /** Heat may arrive before the current ingredients leave INPUT. Its backing
     * is still one real successor load, not the current slot's free space. */
    public static int backedSuccessorBatches(FrontierRuleset rules, HouseholdFoodDemand.Demand food, ResourceStockState stock,
            List<ProductionStationOwnerState> stations, ProductionStationOwnerState recipient, Collection<ContainerRecord> containers) {
        return nextBatches(rules, food, stock, stations, recipient, containers, true);
    }
    private static int nextBatches(FrontierRuleset rules, HouseholdFoodDemand.Demand food, ResourceStockState stock,
            List<ProductionStationOwnerState> stations, ProductionStationOwnerState recipient, Collection<ContainerRecord> containers, boolean futureCapacity) {
        var recipe = rules.production().require(BakeryRecipes.BREAD);
        if (food.breadMissing() == 0) return 0;
        var bakeries = stations.stream().filter(value -> value.home().equals(stock.owner().subject())
                && value.owner().world().equals(stock.owner().world()) && rules.production().supports(value.station(), recipe))
                .sorted(Comparator.comparing(value -> value.station().id())).toList();
        var stores = containers.stream().filter(container -> ResourceStorageSelection.permitsWithdrawal(container, stock.owner().subject(),
                Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER))).map(ContainerRecord::id).collect(java.util.stream.Collectors.toSet());
        long shared = stock.resources().accounts().values().stream().filter(account -> account.custody() instanceof ResourceCustody.Container source
                && source.section().equals(ContainerSectionId.STOCK) && stores.contains(source.containerId()))
                .mapToLong(account -> stock.resources().unclaimedQuantity(account.id(), stock.owner().subject(), "minecraft:wheat")).sum();
        long promised = 0;
        var orders = new HashMap<SubjectId, StationSupplyOrder>();
        for (var station : stations) {
            if (!station.home().equals(stock.owner().subject()) || !station.owner().world().equals(stock.owner().world()))
                throw new IllegalArgumentException("foreign next-load food backing");
            var operation = station.machine().operation().filter(value -> value.recipeId().equals(recipe.id()) && !value.transformed());
            promised = Math.addExact(promised, operation.filter(value -> value.materialsPresent(stock.resources()))
                    .map(ProductionOperation::outputQuantity).orElse(0));
            int present = inputWheat(stock, station);
            var live = StationSupplyPlanning.promisedOrder(station, stock)
                    .filter(order -> !stock.allocations().currentIntent(order.intent()).equals(Optional.of(false)));
            if (live.isPresent()) {
                var order = StationSupplyPlanning.admittedOrder(stock, live.orElseThrow());
                orders.put(station.owner().subject(), order);
                shared = Math.max(0, shared - Math.max(0, order.materials().getOrDefault("minecraft:wheat", 0) - present));
                if (order.recipe().equals(recipe.id()) && stock.allocations().acceptsPreparation(live.orElseThrow()))
                    promised = Math.addExact(promised, recipe.product().quantity() * (long) order.batches());
            }
        }
        long remaining = Math.ceilDiv(Math.max(0, food.breadMissing() - promised), recipe.product().quantity());
        var granted = new LinkedHashMap<SubjectId, Integer>();
        var capacity = new LinkedHashMap<SubjectId, Integer>();
        // Delivered surplus belongs to its own oven. Allocate it before the shared
        // pool, so neither a preceding idle oven nor another order can hide it.
        for (var station : bakeries) {
            var order = orders.get(station.owner().subject());
            boolean active = order != null && order.recipe().equals(recipe.id())
                    || station.machine().operation().filter(value -> value.recipeId().equals(recipe.id()) && !value.transformed()).isPresent();
            if (!active || station.machine().operation().filter(value -> !value.transformed() && !value.materialsPresent(stock.resources())).isPresent()) continue;
            int room = futureCapacity ? 64 : Math.max(0, Math.multiplyExact(station.station().inputSlots().size(), 64) - currentWheat(station, orders.get(station.owner().subject())));
            int limit = Math.min(room / recipe.inputUnitsPerBatch(), ProductionBatchSizing.maximumRecipeBatches(recipe));
            int privateGrain = Math.max(0, inputWheat(stock, station) - currentWheat(station, orders.get(station.owner().subject())));
            int batches = Math.toIntExact(Math.min(remaining, Math.min(limit, privateGrain / recipe.inputUnitsPerBatch())));
            capacity.put(station.station().id(), limit);
            granted.put(station.station().id(), batches);
            remaining -= batches;
        }
        // Every query derives the same disjoint advice. Only the economic stock
        // owner admits spending; this neither reserves nor manufactures resources.
        for (var station : bakeries) {
            var id = station.station().id();
            if (!granted.containsKey(id)) continue;
            int previous = granted.get(id);
            int privateGrain = Math.max(0, inputWheat(stock, station) - currentWheat(station, orders.get(station.owner().subject())));
            long available = Math.addExact(shared, Math.max(0, privateGrain - Math.multiplyExact(previous, recipe.inputUnitsPerBatch())));
            int extra = Math.toIntExact(Math.min(remaining, Math.min(capacity.get(id) - previous, available / recipe.inputUnitsPerBatch())));
            long consumed = Math.multiplyExact(extra, recipe.inputUnitsPerBatch());
            shared -= Math.max(0, consumed - Math.max(0, privateGrain - Math.multiplyExact(previous, recipe.inputUnitsPerBatch())));
            granted.put(id, previous + extra);
            remaining -= extra;
        }
        return granted.getOrDefault(recipient.station().id(), 0);
    }
    private static int currentWheat(ProductionStationOwnerState station, StationSupplyOrder order) {
        return order != null ? order.materials().getOrDefault("minecraft:wheat", 0) : station.machine().operation()
                .filter(value -> value.recipeId().equals(BakeryRecipes.BREAD) && !value.transformed()).map(ProductionOperation::inputQuantity).orElse(0);
    }
    private static int inputWheat(ResourceStockState stock, ProductionStationOwnerState station) {
        var input = ContainerResourceAccounts.id(station.station().custody(ActorContainerItemOrder.StationPort.INPUT));
        return stock.resources().accounts().containsKey(input) ? stock.resources().unclaimedQuantity(input, station.home(), "minecraft:wheat") : 0;
    }
}
