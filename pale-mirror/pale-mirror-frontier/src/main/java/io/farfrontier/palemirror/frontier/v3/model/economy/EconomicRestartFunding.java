package io.farfrontier.palemirror.frontier.v3.model.economy;

import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import java.util.*;

/** Funds complete owner-declared input bundles independently. Advice, never inventory or cash holds. */
final class EconomicRestartFunding {
    record Allocation(Map<String, Long> budgets, Map<String, Long> prices, Set<String> items) { }
    static Allocation allocate(EconomicSnapshot facts, SupplyPlanner.Assessment assessment) {
        var supply = assessment.plan();
        var available = new TreeMap<String, Long>();
        for (var entry : facts.stocks().entrySet()) available.put(entry.getKey(), entry.getValue().covered());
        var allocation = facts.market().allocate().retainSelections(assessment.sourcingSelections());
        // This is financial coverage only. It never enters stock/arrival or the
        // physical recipe projection, especially for conditional purchases.
        for (var entry : allocation.purchased().entrySet()) available.merge(entry.getKey(), entry.getValue(), Math::addExact);
        var funded = new HashSet<String>();
        var order = assessment.restarts().stream().sorted(Comparator
                .<SupplyPlanner.Restart>comparingLong(restart -> supply.require(restart.product()).deadlineTicks())
                .thenComparing(restart -> !facts.stocks().get(restart.product()).policy().essential())
                .thenComparing(SupplyPlanner.Restart::product)).toList();
        for (var restart : order) {
            for (boolean allowLate : new boolean[]{false, true}) {
                var remaining = new TreeMap<>(available); var candidate = allocation.fork();
                boolean obtainable = true;
                for (var entry : restart.inputs().entrySet()) {
                    String item = entry.getKey(); long used = Math.min(entry.getValue(), remaining.get(item));
                    remaining.put(item, remaining.get(item) - used);
                    long missing = entry.getValue() - used;
                    long total = Math.addExact(candidate.purchased().getOrDefault(item, 0L), missing);
                    if (missing > 0 && (total > supply.require(item).purchase()
                            || candidate.purchase(item, missing, allowLate ? Long.MAX_VALUE : supply.require(item).deadlineTicks()) != missing)) {
                        obtainable = false; break;
                    }
                }
                if (!obtainable) continue;
                allocation = candidate; available = remaining;
                for (var item : restart.inputs().keySet()) if (allocation.purchased().getOrDefault(item, 0L) > 0) funded.add(item);
                break;
            }
        }
        var prices = new TreeMap<String, Long>();
        var budgets = allocation.spending();
        allocation.purchased().forEach((item, count) -> prices.put(item, Math.ceilDiv(budgets.get(item), count)));
        return new Allocation(budgets, Map.copyOf(prices), Set.copyOf(funded));
    }
    private EconomicRestartFunding() { }
}
