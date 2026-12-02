package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;
import org.pcollections.TreePMap;

/** Finite, shared non-stock capacity in one hypothetical plan, e.g. usable
 * wear of exact tools. No repair, inventory reservation or physical authority. */
public record FiniteProductionCapacity(Map<String, Long> available, List<Limit> cumulative) {
    public record Limit(int recipes, long units) {
        public Limit { if (recipes < 1 || units < 0) throw new IllegalArgumentException("invalid finite production requirement"); }
    }
    public FiniteProductionCapacity {
        available = Map.copyOf(available); cumulative = List.copyOf(cumulative);
        if (available.isEmpty() || available.size() > 256 || cumulative.isEmpty() || cumulative.size() > 4096
                || available.entrySet().stream().anyMatch(entry -> entry.getKey().isBlank() || entry.getValue() < 0))
            throw new IllegalArgumentException("invalid finite production capacity");
        for (int i = 1; i < cumulative.size(); i++) if (cumulative.get(i).recipes() <= cumulative.get(i - 1).recipes()
                || cumulative.get(i).units() < cumulative.get(i - 1).units()) throw new IllegalArgumentException("finite production requirements went backwards");
    }
    long required(long recipes) {
        return required(cumulative, recipes);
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
    /** Shared implementation for supply advice and branch-local chain trials.
     * Deterministic depletion is conservative for overlapping alternative sets;
     * it never claims an optimal matching of arbitrary tools. */
    static final class Budget {
        private TreePMap<String, Long> remaining;
        Budget(List<SupplyPlanner.Process> processes) {
            remaining = TreePMap.empty();
            for (var process : processes) process.finite().ifPresent(value -> value.available().forEach((id, amount) -> {
                var previous = remaining.get(id);
                if (previous == null) remaining = remaining.plus(id, amount);
                if (previous != null && !previous.equals(amount)) throw new IllegalArgumentException("inconsistent shared finite capacity");
            }));
        }
        Budget(Budget source) { remaining = source.remaining; }
        boolean permits(SupplyPlanner.Process process, long prior, long additional) {
            return process.finite().map(value -> Math.subtractExact(value.required(Math.addExact(prior, additional)), value.required(prior))
                    <= value.available().keySet().stream().mapToLong(id -> remaining.get(id)).reduce(0, Math::addExact)).orElse(true);
        }
        long maximum(SupplyPlanner.Process process, long prior, long maximum) {
            if (process.finite().isEmpty()) return maximum;
            long low = 0, high = maximum;
            while (low < high) { long middle = low + Math.ceilDiv(high - low, 2);
                if (permits(process, prior, middle)) low = middle; else high = middle - 1; }
            return low;
        }
        void consume(SupplyPlanner.Process process, long prior, long additional) {
            if (additional == 0 || process.finite().isEmpty()) return;
            if (!permits(process, prior, additional)) throw new IllegalArgumentException("production overcommits finite capacity");
            process.finite().ifPresent(value -> {
                long needed = Math.subtractExact(value.required(Math.addExact(prior, additional)), value.required(prior));
                for (var id : new TreeSet<>(value.available().keySet())) { long used = Math.min(needed, remaining.get(id));
                    remaining = remaining.plus(id, remaining.get(id) - used); needed -= used; }
            });
        }
    }
}
