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
            var perWorker = new HashMap<String, Set<String>>();
            process.labourCapacity().forEach((worker, ticks) ->
                    perWorker.put(worker, Set.copyOf(windows.get(worker).headMap(ticks, true).values())));
            register(eligible, process, perWorker);
        }
        return new ProductionLabour(new SharedCapacityAllocation(eligible, capacity));
    }
    public ProductionLabour(List<SupplyPlanner.Process> processes, Map<String, Long> capacity) {
        var eligible = new HashMap<String, Set<String>>();
        for (var process : processes) {
            var perWorker = new HashMap<String, Set<String>>();
            process.labourCapacity().keySet().forEach(worker -> perWorker.put(worker, Set.of(worker)));
            register(eligible, process, perWorker);
        }
        allocation = new SharedCapacityAllocation(eligible, capacity);
    }
    private static void register(Map<String, Set<String>> eligible, SupplyPlanner.Process process,
            Map<String, Set<String>> perWorker) {
        var bands = new HashSet<String>();
        perWorker.values().forEach(bands::addAll);
        eligible.put(process.id(), bands);
        for (int index = 0; index < process.labourScopes().size(); index++) {
            var scope = process.labourScopes().get(index);
            var selected = new HashSet<String>();
            scope.workers().forEach(worker -> selected.addAll(perWorker.get(worker)));
            eligible.put(scopeKey(process, index), selected);
        }
    }
    private static String scopeKey(SupplyPlanner.Process process, int index) {
        return process.id() + "/labour-scope/" + index;
    }
    private ProductionLabour(SharedCapacityAllocation allocation) { this.allocation = allocation; }
    long available(SupplyPlanner.Process process) { return allocation.available(process.id()); }
    public Optional<ProductionLabour> allocate(SupplyPlanner.Process process, long ticks) {
        if (!process.labourScopes().isEmpty()) throw new IllegalArgumentException("scoped labour requires an output prefix");
        return allocation.allocate(process.id(), ticks).map(value -> value == allocation ? this : new ProductionLabour(value));
    }
    long maximum(SupplyPlanner.Process process, long prior, long maximum) {
        if (process.labourScopes().isEmpty()) return Math.min(maximum,
                process.recipesForLabour(Math.addExact(process.labourTicks(prior), available(process))) - prior);
        long low = 0, high = maximum;
        while (low < high) {
            long middle = low + Math.ceilDiv(high - low, 2);
            if (allocate(process, prior, middle).isPresent()) low = middle;
            else high = middle - 1;
        }
        return low;
    }
    Optional<ProductionLabour> allocate(SupplyPlanner.Process process, long prior, long batches) {
        long total = Math.addExact(prior, batches);
        if (process.labourScopes().isEmpty()) return allocate(process, process.labourTicks(total) - process.labourTicks(prior));
        var current = allocation;
        for (int index = 0; index < process.labourScopes().size(); index++) {
            var scope = process.labourScopes().get(index);
            var next = current.allocate(scopeKey(process, index), scope.work(total) - scope.work(prior));
            if (next.isEmpty()) return Optional.empty();
            current = next.orElseThrow();
        }
        return Optional.of(current == allocation ? this : new ProductionLabour(current));
    }
}
