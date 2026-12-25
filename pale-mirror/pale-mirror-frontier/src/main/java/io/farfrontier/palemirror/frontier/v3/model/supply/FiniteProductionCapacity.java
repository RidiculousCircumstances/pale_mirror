package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;

/** Conjunctive finite requirements over shared exact resources. These are
 * hypothetical capacities, never inventory reservations or physical authority. */
public record FiniteProductionCapacity(List<Requirement> requirements, Optional<EquipmentTimeline.Use> equipment) {
    public FiniteProductionCapacity(List<Requirement> requirements) { this(requirements, Optional.empty()); }
    public FiniteProductionCapacity timed(EquipmentTimeline.Use use) {
        return new FiniteProductionCapacity(requirements, Optional.of(use));
    }
    public record Limit(int recipes, long units) {
        public Limit { if (recipes < 1 || units < 0) throw new IllegalArgumentException("invalid finite production requirement"); }
    }
    /** One cumulative use may be supplied only by these eligible resources. */
    public record Requirement(Map<String, Long> available, List<Limit> cumulative) {
        public Requirement {
            available = Map.copyOf(available); cumulative = List.copyOf(cumulative);
            if (available.isEmpty() || available.size() > 256 || cumulative.isEmpty() || cumulative.size() > 4096
                    || available.entrySet().stream().anyMatch(entry -> entry.getKey().isBlank() || entry.getValue() < 0))
                throw new IllegalArgumentException("invalid finite production capacity");
            for (int i = 1; i < cumulative.size(); i++) if (cumulative.get(i).recipes() <= cumulative.get(i - 1).recipes()
                    || cumulative.get(i).units() < cumulative.get(i - 1).units())
                throw new IllegalArgumentException("finite production requirements went backwards");
        }
        long required(long recipes) { return FiniteProductionCapacity.required(cumulative, recipes); }
    }
    public FiniteProductionCapacity(Map<String, Long> available, List<Limit> cumulative) {
        this(List.of(new Requirement(available, cumulative)));
    }
    public FiniteProductionCapacity {
        requirements = List.copyOf(requirements);
        // Older read-only choice packets contain only the finite curves.
        if (equipment == null) equipment = Optional.empty();
        if (requirements.isEmpty() || requirements.size() > 256) throw new IllegalArgumentException("unbounded finite requirements");
        int extent = requirements.getFirst().cumulative().getLast().recipes();
        var capacities = new HashMap<String, Long>();
        for (var requirement : requirements) {
            if (requirement.cumulative().getLast().recipes() != extent) throw new IllegalArgumentException("inconsistent finite extent");
            requirement.available().forEach((id, amount) -> {
                var previous = capacities.putIfAbsent(id, amount);
                if (previous != null && !previous.equals(amount)) throw new IllegalArgumentException("inconsistent shared finite capacity");
            });
        }
        if (capacities.size() > 256) throw new IllegalArgumentException("unbounded finite resources");
    }
    public int maximumRecipes() { return requirements.getFirst().cumulative().getLast().recipes(); }
    public Map<String, Long> available() {
        var result = new HashMap<String, Long>(); requirements.forEach(value -> result.putAll(value.available())); return Map.copyOf(result);
    }
    public FiniteProductionCapacity and(FiniteProductionCapacity other) {
        if (equipment.isPresent() && other.equipment.isPresent() && !equipment.equals(other.equipment))
            throw new IllegalArgumentException("incompatible equipment calendars");
        var result = new ArrayList<>(requirements); result.addAll(other.requirements());
        return new FiniteProductionCapacity(result, equipment.or(other::equipment));
    }
    static long required(List<Limit> cumulative, long recipes) {
        if (recipes == 0) return 0;
        int low = 0, high = cumulative.size();
        while (low < high) {
            int middle = (low + high) >>> 1;
            if (cumulative.get(middle).recipes() >= recipes) high = middle; else low = middle + 1;
        }
        if (low == cumulative.size()) throw new NoSuchElementException("production exceeds cumulative capacity");
        return cumulative.get(low).units();
    }
    /** Every curve is allocated atomically against the same shared resources.
     * Matching can move earlier hypothetical assignments between eligible tools. */
    static final class Budget {
        private SharedCapacityAllocation allocation;
        Budget(List<SupplyPlanner.Process> processes) {
            var capacities = new HashMap<String, Long>(); var eligible = new HashMap<String, Set<String>>();
            for (var process : processes) process.finite().ifPresent(value -> {
                value.available().forEach((id, amount) -> {
                    var previous = capacities.putIfAbsent(id, amount);
                    if (previous != null && !previous.equals(amount)) throw new IllegalArgumentException("inconsistent shared finite capacity");
                });
                for (int i = 0; i < value.requirements().size(); i++)
                    eligible.put(key(process, i), value.requirements().get(i).available().keySet());
            });
            allocation = new SharedCapacityAllocation(eligible, capacities);
        }
        Budget(Budget source) { allocation = source.allocation; }
        private static String key(SupplyPlanner.Process process, int index) { return process.id() + "/finite/" + index; }
        private Optional<SharedCapacityAllocation> extended(SupplyPlanner.Process process, long prior, long additional) {
            return extended(process, prior, additional, -1);
        }
        private Optional<SharedCapacityAllocation> extended(SupplyPlanner.Process process, long prior, long additional, int replaced) {
            var next = allocation;
            if (process.finite().isEmpty()) return Optional.of(next);
            var requirements = process.finite().orElseThrow().requirements();
            for (int i = 0; i < requirements.size(); i++) {
                if (i == replaced) continue;
                var requirement = requirements.get(i);
                long needed = Math.subtractExact(requirement.required(Math.addExact(prior, additional)), requirement.required(prior));
                var assigned = next.allocate(key(process, i), needed);
                if (assigned.isEmpty()) return Optional.empty();
                next = assigned.orElseThrow();
            }
            return Optional.of(next);
        }
        /** Only the substituted wear curve is released. Land, crew and
         * mutually exclusive source options still spend their shared limits. */
        boolean substitute(SupplyPlanner.Process process, long prior, long additional, int replaced) {
            var next = extended(process, prior, additional, replaced);
            next.ifPresent(value -> allocation = value);
            return next.isPresent();
        }
        boolean permits(SupplyPlanner.Process process, long prior, long additional) { return extended(process, prior, additional).isPresent(); }
        long maximum(SupplyPlanner.Process process, long prior, long maximum) {
            if (process.finite().isEmpty()) return maximum;
            long low = 0, high = maximum;
            while (low < high) { long middle = low + Math.ceilDiv(high - low, 2);
                if (permits(process, prior, middle)) low = middle; else high = middle - 1; }
            return low;
        }
        void consume(SupplyPlanner.Process process, long prior, long additional) {
            allocation = extended(process, prior, additional).orElseThrow(() -> new IllegalArgumentException("production overcommits finite capacity"));
        }
    }
}
