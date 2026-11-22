package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Registered crop shortfalls from the existing production plan plus the food reserve. */
public final class OwnedCropDemand {
    private OwnedCropDemand() { }
    public static Map<ResourceSiteKind, Long> read(FrontierRuleset rules, HouseholdFoodDemand.Demand food, Map<String, Long> raw) {
        var result = new EnumMap<ResourceSiteKind, Long>(ResourceSiteKind.class);
        for (var crop : rules.fields().cultivationCrops()) result.put(crop, raw.getOrDefault(crop.resourceKind(), 0L));
        result.merge(ResourceSiteKind.WHEAT_FIELD, food.wheatMissing(), Math::max);
        return Map.copyOf(result);
    }
    /** The food owner already propagated its actual metabolic flow through
     * the selected bread recipe. Other current crop needs are finite restocks. */
    public static Map<ResourceSiteKind, io.farfrontier.palemirror.frontier.v3.model.supply.SupplyReservePlanner.Rate> consumption(
            FrontierRuleset rules, HouseholdFoodDemand.Demand food) {
        var result = new EnumMap<ResourceSiteKind, io.farfrontier.palemirror.frontier.v3.model.supply.SupplyReservePlanner.Rate>(ResourceSiteKind.class);
        for (var crop : rules.fields().cultivationCrops()) result.put(crop, io.farfrontier.palemirror.frontier.v3.model.supply.SupplyReservePlanner.Rate.ZERO);
        result.put(ResourceSiteKind.WHEAT_FIELD, food.wheatConsumption());
        return Map.copyOf(result);
    }
    /** Economic urgency survives raw-input expansion and unavailable capacity.
     * The food owner explicitly declares the current wheat-to-bread need. */
    public static Map<ResourceSiteKind, Long> deadlines(FrontierRuleset rules, HouseholdFoodDemand.Demand food, OwnedProductionDemand.Result production) {
        var result = new EnumMap<ResourceSiteKind, Long>(ResourceSiteKind.class);
        for (var crop : rules.fields().cultivationCrops()) result.put(crop, production.supply().require(crop.resourceKind()).deadlineTicks());
        if (food.wheatMissing() > 0) result.merge(ResourceSiteKind.WHEAT_FIELD, production.supply().require(FoodCatalog.BREAD).deadlineTicks(), Math::min);
        return Map.copyOf(result);
    }
    /** Stable sorting preserves the caller's admission rotation among equally
     * urgent work; quantities of unrelated recipe batches are not comparable. */
    public static Comparator<ResourceSiteKind> priority(Map<ResourceSiteKind, Long> missing, Map<ResourceSiteKind, Long> deadlines) {
        return Comparator.<ResourceSiteKind>comparingInt(crop -> missing.getOrDefault(crop, 0L) > 0 ? 0 : 1)
                .thenComparingLong(crop -> Objects.requireNonNull(deadlines.get(crop), "crop lacks its declared economic deadline"));
    }
    /** Dispatch against the consumer's current buffer, not whether this worker
     * delivered once earlier. Several producers may together complete a batch. */
    public record Dispatch(int consumerBatch, int stored, int producerCargo, int quantity) { }
    public static Dispatch dispatch(CultivationOwnerState field, ResourceStockState stock,
            Collection<ContainerRecord> containers, ResourceSiteKind crop, int consumerBatch) {
        if (!field.owner().world().equals(stock.owner().world()) || !field.owner().subject().equals(stock.owner().subject())
                || consumerBatch < 1 || consumerBatch > 64)
            throw new IllegalArgumentException("crop dispatch lost its owner or consumer batch");
        int stored = OwnedStockAvailability.stored(stock, containers).getOrDefault(crop.resourceKind(), 0);
        int cargo = field.jobs().values().stream().map(CultivationJob::cargoAccount)
                .filter(account -> stock.resources().accounts().containsKey(account))
                .mapToInt(account -> stock.resources().unclaimedQuantity(account, field.owner().subject(), crop.resourceKind())).sum();
        int remaining = Math.max(0, consumerBatch - stored);
        int quantity = remaining == 0 ? 64 / consumerBatch * consumerBatch : cargo >= remaining ? 1 : remaining;
        return new Dispatch(consumerBatch, stored, cargo, quantity);
    }
    /** Minimum material batch requested by the current consumer plan. Actual
     * dispatch compares this with the fresh available buffer and producer cargo.
     * This advice grants no
     * stock and never marks an in-transit input ready for manufacturing. */
    public static Map<ResourceSiteKind, Integer> deliveryQuantities(FrontierRuleset rules, OwnedProductionDemand.Result production) {
        var result = new EnumMap<ResourceSiteKind, Integer>(ResourceSiteKind.class);
        for (var crop : rules.fields().cultivationCrops()) {
            int quantity = 64;
            for (var request : production.requests()) {
                int input = request.recipe().ingredients().stream().filter(group -> group.acceptedItems().contains(crop.resourceKind()))
                        .mapToInt(group -> group.quantity()).sum();
                if (input > 0) quantity = Math.min(quantity, input);
            }
            result.put(crop, quantity);
        }
        return Map.copyOf(result);
    }
}
