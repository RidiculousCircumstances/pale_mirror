package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.FrontierRuleset;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import java.util.*;

/** What stations really used up, kept by the stock that lost it. A plan books only the batches still missing, so it
 * understates a day's use; a reserve needs the use itself. Recipes are not named here: whatever a station takes counts.
 * @param day the settlement day being counted
 * @param current units used up since that day began
 * @param dailyMilli smoothed thousandths of a unit a day */
public record ProductionUse(long day, Map<String, Long> current, Map<String, Long> dailyMilli) {
    public static final long DAY_TICKS = 24_000;
    /** Each finished day moves the average by this part: about four days of memory. */
    private static final int SMOOTHING = 4;
    /** Less than one unit in twenty days is no longer a use. */
    private static final long FORGOTTEN_MILLI = 50;
    private static final int MAX_ITEMS = 256;
    public static final ProductionUse NONE = new ProductionUse(0, Map.of(), Map.of());
    public ProductionUse {
        current = Map.copyOf(current); dailyMilli = Map.copyOf(dailyMilli);
        if (day < 0 || current.size() > MAX_ITEMS || dailyMilli.size() > MAX_ITEMS
                || current.values().stream().anyMatch(value -> value < 1) || dailyMilli.values().stream().anyMatch(value -> value < 1))
            throw new IllegalArgumentException("invalid production use");
    }
    public ProductionUse used(Map<String, Long> materials) {
        if (materials.isEmpty()) return this;
        var next = new TreeMap<>(current);
        materials.forEach((item, quantity) -> next.merge(item, quantity, Math::addExact));
        return new ProductionUse(day, next, dailyMilli);
    }
    public SupplyReservePlanner.Rate rate(String item) {
        return SupplyReservePlanner.Rate.of(dailyMilli.getOrDefault(item, 0L), Math.multiplyExact(DAY_TICKS, 1000L));
    }
    /** Closes the days that ended before {@code today}; units of a gap without any plan are spread over its days. */
    public ProductionUse on(long today) {
        if (today <= day) return this;
        long elapsed = today - day;
        var items = new TreeSet<>(dailyMilli.keySet()); items.addAll(current.keySet());
        var next = new TreeMap<String, Long>();
        for (var item : items) {
            long share = Math.multiplyExact(current.getOrDefault(item, 0L), 1000L) / elapsed, average = dailyMilli.getOrDefault(item, 0L);
            for (long i = 0; i < Math.min(elapsed, 64); i++) average += (share - average) / SMOOTHING;
            if (average >= FORGOTTEN_MILLI) next.put(item, average);
        }
        return new ProductionUse(today, Map.of(), next);
    }
    /** One rule for everything production takes from the store: use times the time to replace it and its safety share,
     * plus one lot. Goods whose reserve another need already sets are left to it by the caller. */
    public Map<String, Long> reserves(FrontierRuleset rules) {
        var supply = rules.goodsTrade().supplyPlanning();
        if (!supply.plansAhead()) return Map.of();
        var needs = new TreeMap<String, SupplyReservePlanner.Need>(); var timing = new TreeMap<String, SupplyReservePlanner.Timing>();
        for (var item : dailyMilli.keySet()) if (supply.commodities().containsKey(item)) {
            needs.put(item, new SupplyReservePlanner.Need(rate(item), 0)); timing.put(item, supply.inputTiming(item));
        }
        var result = new TreeMap<String, Long>();
        new SupplyReservePlanner().plan(needs, List.of(), timing, supply.inputReserve()).forEach((item, target) -> result.put(item, target.quantity()));
        return result;
    }
}
