package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;

/** Hypothetical worker-ticks shared across the selected production portfolio. */
public final class ProductionLabour {
    private final SharedCapacityAllocation allocation;
    public ProductionLabour(List<SupplyPlanner.Process> processes, Map<String, Long> capacity) {
        var eligible = new HashMap<String, Set<String>>();
        processes.forEach(process -> eligible.put(process.id(), process.labourCapacity().keySet()));
        allocation = new SharedCapacityAllocation(eligible, capacity);
    }
    private ProductionLabour(SharedCapacityAllocation allocation) { this.allocation = allocation; }
    long available(SupplyPlanner.Process process) { return allocation.available(process.id()); }
    public Optional<ProductionLabour> allocate(SupplyPlanner.Process process, long ticks) {
        return allocation.allocate(process.id(), ticks).map(value -> value == allocation ? this : new ProductionLabour(value));
    }
}
