package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;

/** Pure conversion of an uncovered energy obligation to a declared fuel alternative. */
public record FuelRequirement(String item, long quantity) {
    /** A finite, currently held prefix and the selected source for its remainder.
     * The prefix is not permission to manufacture an unselected alternative. */
    public record Provision(Map<String, Long> held, Optional<FuelRequirement> recovery) {
        public Provision { held = Map.copyOf(held); Objects.requireNonNull(recovery); }
        public Map<String, Long> quantities() {
            var result = new TreeMap<>(held);
            recovery.ifPresent(value -> result.merge(value.item(), value.quantity(), Math::addExact));
            return result;
        }
    }

    public static Provision provision(long heat, Map<String, Long> fuels, String selected,
            java.util.function.ToLongFunction<String> availableNow) {
        if (heat < 1 || !fuels.containsKey(selected) || fuels.values().stream().anyMatch(value -> value < 1))
            throw new IllegalArgumentException("positive heat and a declared recovery fuel required");
        var held = new TreeMap<String, Long>();
        var ordered = fuels.keySet().stream().sorted(Comparator
                .comparing((String item) -> !item.equals(selected))
                .thenComparing(Comparator.<String>comparingLong(item -> Math.multiplyExact(
                        Math.max(0, availableNow.applyAsLong(item)), fuels.get(item))).reversed())
                .thenComparing(Comparator.naturalOrder())).toList();
        for (String item : ordered) {
            long take = Math.min(Math.max(0, availableNow.applyAsLong(item)), Math.ceilDiv(heat, fuels.get(item)));
            if (take > 0) {
                held.put(item, take);
                heat = Math.max(0, heat - Math.multiplyExact(take, fuels.get(item)));
            }
            if (heat == 0) break;
        }
        return new Provision(held, heat == 0 ? Optional.empty()
                : Optional.of(new FuelRequirement(selected, Math.ceilDiv(heat, fuels.get(selected)))));
    }
    public FuelRequirement {
        Objects.requireNonNull(item);
        if (item.isBlank() || quantity < 1) throw new IllegalArgumentException("invalid fuel requirement");
    }
    public static FuelRequirement select(long heat, Map<String, Long> fuels, Map<String, SupplyPlanner.Stock> stocks) {
        return select(heat, fuels, item -> Objects.requireNonNull(stocks.get(item), "undeclared fuel").covered());
    }
    public static FuelRequirement select(long heat, Map<String, Long> fuels, java.util.function.ToLongFunction<String> covered) {
        if (heat < 1 || fuels.isEmpty() || fuels.values().stream().anyMatch(value -> value < 1))
            throw new IllegalArgumentException("positive heat and declared fuels required");
        var selected = fuels.entrySet().stream().sorted(Comparator
                .<Map.Entry<String, Long>>comparingLong(e -> Math.max(0,
                        Math.ceilDiv(heat, e.getValue()) - covered.applyAsLong(e.getKey())))
                .thenComparing(Map.Entry::getKey)).findFirst().orElseThrow();
        return new FuelRequirement(selected.getKey(), Math.ceilDiv(heat, selected.getValue()));
    }
}
