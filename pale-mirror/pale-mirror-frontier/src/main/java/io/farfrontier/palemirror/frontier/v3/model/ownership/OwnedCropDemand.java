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
}
