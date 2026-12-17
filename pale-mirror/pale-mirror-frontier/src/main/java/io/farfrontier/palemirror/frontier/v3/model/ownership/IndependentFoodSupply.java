package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.ClaimAllocation;
import java.util.*;

/** One immutable owner snapshot of a feasible lower estimate of free finite supply and already assigned
 * portions. Combining free capacity with a different stock receipt double-counts
 * food moving from free stock into that receipt. This advice grants no stock. */
public record IndependentFoodSupply(Map<String, Long> capacity, Map<ResourceConsumptionCommitment.Use, Integer> assigned, CapacityKind capacityKind) {
    public enum CapacityKind { FEASIBLE_ESTIMATE }
    public IndependentFoodSupply(Map<String,Long> capacity,Map<ResourceConsumptionCommitment.Use,Integer> assigned) {
        this(capacity,assigned,CapacityKind.FEASIBLE_ESTIMATE);
    }
    public static final IndependentFoodSupply EMPTY = new IndependentFoodSupply(Map.of(), Map.of());
    public IndependentFoodSupply {
        capacity = Map.copyOf(capacity); assigned = Map.copyOf(assigned);
        if (capacity.values().stream().anyMatch(value -> value < 0) || assigned.values().stream().anyMatch(value -> value < 0))
            throw new IllegalArgumentException("negative independent preparation supply");
    }
    public static IndependentFoodSupply read(Map<String, Long> capacity, ResourceStockState stock) {
        var assigned = new HashMap<ResourceConsumptionCommitment.Use, Integer>();
        for (var held : stock.allocations().consumptions().values()) {
            int count = held.covered() + held.reservations().keySet().stream().map(stock.resources().claims()::get)
                    .filter(Objects::nonNull).mapToInt(ClaimAllocation::quantity).sum();
            assigned.put(held.use(), count);
        }
        return new IndependentFoodSupply(capacity, assigned);
    }
    public boolean supports(ResourceConsumptionCommitment use) {
        return capacity.getOrDefault(use.item(), 0L) >= Math.max(0, use.quantity() - assigned.getOrDefault(use.use(), 0));
    }
}
