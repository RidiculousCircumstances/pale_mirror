package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;

/** Hypothetical worker-ticks shared across the selected production portfolio. */
public final class ProductionLabour {
    private final SharedCapacityAllocation allocation;

    /** Ordinary availability is contained in flexible availability. A band is
     * shared by all jobs that can use it, including jobs with a wider window. */
    static ProductionLabour quote(List<SupplyPlanner.Process> processes) {
        var windows = new TreeMap<String, NavigableMap<Long, String>>();
        for (var process : processes) process.labourCapacity().forEach((worker, ticks) ->
                windows.computeIfAbsent(worker, ignored -> new TreeMap<>()).put(ticks, ""));
        var capacity = new HashMap<String, Long>();
        for (var window : windows.values()) {
            long previous = 0;
            for (var band : window.entrySet()) {
                var key = Integer.toString(capacity.size());
                band.setValue(key);
                capacity.put(key, band.getKey() - previous);
                previous = band.getKey();
            }
        }
        var eligible = new HashMap<String, Set<String>>();
        for (var process : processes) {
            var bands = new HashSet<String>();
            process.labourCapacity().forEach((worker, ticks) ->
                    bands.addAll(windows.get(worker).headMap(ticks, true).values()));
            eligible.put(process.id(), bands);
        }
        return new ProductionLabour(new SharedCapacityAllocation(eligible, capacity));
    }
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
