package io.farfrontier.palemirror.frontier.v3.model.ownership;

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
                && value.owner().world().equals(stock.owner().world()) && OwnedProductionDemand.supports(rules.production(), value.station(), recipe))
                .sorted(Comparator.comparing(value -> value.station().id())).toList();
        if (bakeries.isEmpty() || !bakeries.getFirst().owner().equals(recipient.owner())) return 0;
        boolean active = recipient.supply().filter(value -> value.recipe().equals(recipe.id())).isPresent()
                || recipient.machine().operation().filter(value -> value.recipeId().equals(recipe.id()) && !value.transformed()).isPresent();
        if (!active || recipient.machine().operation().filter(value -> !value.transformed() && !value.materialsPresent(stock.resources())).isPresent()) return 0;
        var stores = containers.stream().filter(container -> ResourceStorageSelection.permitsWithdrawal(container, stock.owner().subject(),
                Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER))).map(ContainerRecord::id).collect(java.util.stream.Collectors.toSet());
        long available = stock.resources().accounts().values().stream().filter(account -> account.custody() instanceof ResourceCustody.Container source
                && source.section().equals(ContainerSectionId.STOCK) && stores.contains(source.containerId()))
                .mapToLong(account -> stock.resources().unclaimedQuantity(account.id(), stock.owner().subject(), "minecraft:wheat")).sum();
        long promised = 0;
        for (var station : stations) {
            if (!station.home().equals(stock.owner().subject()) || !station.owner().world().equals(stock.owner().world()))
                throw new IllegalArgumentException("foreign next-load food backing");
            var operation = station.machine().operation().filter(value -> value.recipeId().equals(recipe.id()) && !value.transformed());
            promised = Math.addExact(promised, operation.map(ProductionOperation::outputQuantity).orElse(0));
            int present = inputWheat(stock, station);
            if (station.supply().isPresent()) {
                var order = station.supply().orElseThrow();
                available = Math.max(0, available - Math.max(0, order.materials().getOrDefault("minecraft:wheat", 0) - present));
                if (order.recipe().equals(recipe.id())) promised = Math.addExact(promised, recipe.product().quantity() * (long) order.batches());
            }
        }
        // Other orders consume the warehouse pool, never this station's already
        // delivered successor. Running ingredients remain unclaimed until transform.
        available = Math.addExact(available, Math.max(0, inputWheat(stock, recipient) - currentWheat(recipient)));
        long outstanding = Math.max(0, food.breadMissing() - promised);
        // INPUT is an inventory, not one stack. Keep just one bounded
        // successor load while the current recipe still owns its ingredients.
        int room = futureCapacity ? 64 : Math.max(0, Math.multiplyExact(recipient.station().inputSlots().size(), 64) - currentWheat(recipient));
        return Math.toIntExact(Math.min(room / recipe.inputUnitsPerBatch(), Math.min(ProductionBatchSizing.maximumRecipeBatches(recipe),
                Math.min(available / recipe.inputUnitsPerBatch(), Math.ceilDiv(outstanding, recipe.product().quantity())))));
    }
    public static int currentWheat(ProductionStationOwnerState station) {
        return station.supply().map(value -> value.materials().getOrDefault("minecraft:wheat", 0)).orElseGet(() -> station.machine().operation()
                .filter(value -> value.recipeId().equals(BakeryRecipes.BREAD) && !value.transformed()).map(ProductionOperation::inputQuantity).orElse(0));
    }
    private static int inputWheat(ResourceStockState stock, ProductionStationOwnerState station) {
        var input = ContainerResourceAccounts.id(station.station().custody(ActorContainerItemOrder.StationPort.INPUT));
        return stock.resources().accounts().containsKey(input) ? stock.resources().unclaimedQuantity(input, station.home(), "minecraft:wheat") : 0;
    }
}
