package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** The day by which raw material has to be won: when the town's own stock runs out at the rate of the accepted plan,
 * less the time that a new supply takes to arrive.
 * One rule for ore, coal, timber and crops. Every fuel counts towards the heat that a missing fuel stands for. */
final class RawSupplyDates {
    private final Map<String, Long> missing;
    private final Map<String, Integer> stored;
    private final ProductionCatalog catalog;
    private final Set<String> fuels;
    private final Map<String, io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPolicy> policies;
    private final long usualLead;
    private final long horizon;
    private final long tick;

    RawSupplyDates(FrontierRuleset rules, Map<String, Long> missing, Map<String, Integer> stored, long tick) {
        this.missing = Map.copyOf(missing);
        this.stored = Map.copyOf(stored);
        this.catalog = rules.production();
        this.fuels = Set.copyOf(rules.goodsTrade().supplyPlanning().fuelPerResident().keySet());
        this.policies = rules.goodsTrade().supplyPlanning().commodities();
        this.usualLead = rules.residentLife().workTicks();
        this.horizon = Math.multiplyExact(rules.residentLife().dayTicks(),
                rules.goodsTrade().supplyPlanning().economics().map(value -> (long) value.horizonDays()).orElse(1L));
        this.tick = tick;
    }

    /** Empty while the plan misses nothing of this kind. */
    OptionalLong due(String item) {
        long lacking = missing.getOrDefault(item, 0L);
        if (lacking <= 0) return OptionalLong.empty();
        long held = stored.getOrDefault(item, 0);
        long burn = heat(item);
        if (burn > 0) {
            held = 0;
            for (var entry : stored.entrySet()) held = Math.addExact(held, Math.multiplyExact(heat(entry.getKey()), (long) entry.getValue()));
            lacking = Math.multiplyExact(lacking, burn);
        }
        long left = (long) ((double) horizon * held / Math.addExact(held, lacking));
        var policy = policies.get(item);
        return OptionalLong.of(Math.addExact(tick, Math.max(0, left - (policy == null ? usualLead : policy.leadTicks()))));
    }
    /** Heat counts only for the kinds that make up the fuel reserve. Timber is dated as timber. */
    private long heat(String item) {
        if (!fuels.contains(item)) return 0;
        return catalog.fuels().stream().filter(fuel -> fuel.itemKind().equals(item)).mapToLong(ProductionCatalog.Fuel::burnTicks).findFirst().orElse(0);
    }
}
