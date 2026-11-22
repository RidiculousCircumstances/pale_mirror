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
    /** First-dispatch quantity to feed the next requested production batch,
     * instead of waiting for a full pocket. Later dispatches may amortize travel
     * over larger whole batches. This advice grants no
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
