package io.farfrontier.palemirror.frontier.v3.model.ownership;

import java.util.*;

/** Dated, nonbinding capacity information. It is not a production decision,
 * material allocation or permission to dispatch a conditional sale. */
public record ProductionForecast(long asOfTick, long validUntilTick, IndependentFoodSupply food,
        Map<String, Integer> sourceCapacity, Optional<OwnedProductionDemand.FoodOutlook> outlook,
        Set<String> pendingAssessments) {
    /** Independently completed food proof. Other portfolio capacities may
     * still be unknown; this does not replace their dated publication. */
    public record FoodCapacity(long asOfTick, long validUntilTick, IndependentFoodSupply supply) {
        public FoodCapacity {
            Objects.requireNonNull(supply);
            if (asOfTick < 0 || validUntilTick <= asOfTick) throw new IllegalArgumentException("invalid dated food capacity");
        }
        public boolean current(long tick) { return tick >= asOfTick && tick < validUntilTick; }
    }
    public FoodCapacity foodCapacity() { return new FoodCapacity(asOfTick, validUntilTick, food); }
    public ProductionForecast {
        Objects.requireNonNull(food); Objects.requireNonNull(outlook);
        sourceCapacity = Map.copyOf(sourceCapacity); pendingAssessments = Set.copyOf(pendingAssessments);
        if (asOfTick < 0 || validUntilTick <= asOfTick || sourceCapacity.values().stream().anyMatch(value -> value < 0))
            throw new IllegalArgumentException("invalid dated production forecast");
    }
    public static ProductionForecast read(long tick, long horizon, OwnedProductionDemand.Result result) {
        if (result.pendingAssessments().contains("PORTFOLIO_OUTLOOK"))
            throw new IllegalArgumentException("domestic preparation is not a capacity forecast");
        return new ProductionForecast(tick, Math.addExact(tick, horizon), result.independentFoodSupply(),
                result.sourceCapacity(), result.foodOutlook(), result.pendingAssessments());
    }
    public boolean current(long tick) { return tick >= asOfTick && tick < validUntilTick; }
}
