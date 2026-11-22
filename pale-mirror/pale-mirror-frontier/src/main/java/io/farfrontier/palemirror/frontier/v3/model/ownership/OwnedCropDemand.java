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
