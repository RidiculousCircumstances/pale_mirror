package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;

/** One bounded consumer service with interchangeable outputs. Metrics describe
 * the same benefit (for example concurrency and wear), so their values are not
 * added. Assignment of an output is shared across consumers by the joint model;
 * these captured facts neither reserve inventory nor grant work. */
public record ProductionServiceDemand(String key, Map<String, Long> optionLimits, List<Metric> metrics) {
    public record Contribution(long unitsPerItem, long expensePerUnit) {
        public Contribution {
            if (unitsPerItem < 1 || expensePerUnit < 0) throw new IllegalArgumentException("invalid service contribution");
        }
    }
    public record Metric(String key, long maximum, ProductionPortfolioChoice.ServiceValue value,
            Map<String, Contribution> contributions) {
        public Metric {
            Objects.requireNonNull(value);
            contributions = Map.copyOf(contributions);
            if (key.isBlank() || maximum < 1 || contributions.isEmpty())
                throw new IllegalArgumentException("empty service metric");
        }
        public List<Map.Entry<String, Contribution>> ordered() {
            return contributions.entrySet().stream().sorted(Comparator
                    .<Map.Entry<String, Contribution>>comparingLong(entry -> entry.getValue().expensePerUnit())
                    .thenComparing(Map.Entry::getKey)).toList();
        }
        private long credited(Map<String, Long> assigned, boolean expense) {
            long remaining = maximum, result = 0;
            for (var entry : ordered()) {
                long used = Math.min(remaining, Math.multiplyExact(assigned.getOrDefault(entry.getKey(), 0L), entry.getValue().unitsPerItem()));
                result = Math.addExact(result, Math.multiplyExact(used, expense ? entry.getValue().expensePerUnit() : 1));
                remaining -= used;
            }
            return result;
        }
        public long value(Map<String, Long> assigned, Map<String, Long> values) {
            return Math.multiplyExact(credited(assigned, false), value.value(values));
        }
        /** Charge productive use of the selected service, not the unused life
         * of every manufactured option. Cheapest assigned capacity is used first. */
        public long useExpense(Map<String, Long> assigned) { return credited(assigned, true); }
        public long maximumValue(Map<String, Long> values) {
            return Math.multiplyExact(maximum, value.value(values));
        }
    }
    public ProductionServiceDemand {
        optionLimits = Map.copyOf(optionLimits); metrics = List.copyOf(metrics);
        var options = optionLimits.keySet();
        if (key.isBlank() || optionLimits.isEmpty() || optionLimits.size() > 256 || metrics.isEmpty() || metrics.size() > 256
                || optionLimits.entrySet().stream().anyMatch(entry -> entry.getKey().isBlank() || entry.getValue() < 1)
                || metrics.stream().map(Metric::key).distinct().count() != metrics.size()
                || metrics.stream().anyMatch(metric -> !options.containsAll(metric.contributions().keySet())))
            throw new IllegalArgumentException("invalid bounded production service");
    }
    public long value(Map<String, Long> assigned, Map<String, Long> values) {
        if (!optionLimits.keySet().containsAll(assigned.keySet()) || assigned.entrySet().stream()
                .anyMatch(entry -> entry.getValue() < 0 || entry.getValue() > optionLimits.get(entry.getKey())))
            throw new IllegalArgumentException("service assignment exceeds its captured options");
        return metrics.stream().mapToLong(metric -> metric.value(assigned, values)).max().orElse(0);
    }
    public long maximumValue(Map<String, Long> values) {
        return metrics.stream().mapToLong(metric -> metric.maximumValue(values)).max().orElse(0);
    }
    public long useExpense(Map<String, Long> assigned) {
        return metrics.stream().mapToLong(metric -> metric.useExpense(assigned)).reduce(0L, Math::addExact);
    }
}
