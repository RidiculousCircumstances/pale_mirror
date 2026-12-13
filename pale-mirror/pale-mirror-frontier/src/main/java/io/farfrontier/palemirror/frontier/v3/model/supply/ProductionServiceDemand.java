package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;

/** One bounded consumer service with interchangeable outputs. Metrics describe
 * the same benefit (for example concurrency and wear), so their values are not
 * added. Assignment of an output is shared across consumers by the joint model;
 * these captured facts neither reserve inventory nor grant work. */
public record ProductionServiceDemand(String key, Map<String, Long> optionLimits, List<Metric> metrics) {
    public record Contribution(long unitsPerItem, ProductionPortfolioChoice.ServiceValue value) {
        public Contribution {
            Objects.requireNonNull(value);
            if (unitsPerItem < 1) throw new IllegalArgumentException("empty service contribution");
        }
    }
    public record Metric(String key, long maximum, Map<String, Contribution> contributions) {
        public Metric {
            contributions = Map.copyOf(contributions);
            if (key.isBlank() || maximum < 1 || contributions.isEmpty())
                throw new IllegalArgumentException("empty service metric");
        }
        public List<Map.Entry<String, Contribution>> ordered(Map<String, Long> values) {
            return contributions.entrySet().stream().sorted(Comparator
                    .<Map.Entry<String, Contribution>>comparingLong(entry -> entry.getValue().value().value(values)).reversed()
                    .thenComparing(Map.Entry::getKey)).toList();
        }
        public long value(Map<String, Long> assigned, Map<String, Long> values) {
            long remaining = maximum, result = 0;
            for (var entry : ordered(values)) {
                long used = Math.min(remaining, Math.multiplyExact(assigned.getOrDefault(entry.getKey(), 0L), entry.getValue().unitsPerItem()));
                result = Math.addExact(result, Math.multiplyExact(used, entry.getValue().value().value(values)));
                remaining -= used;
            }
            return result;
        }
        public long maximumValue(Map<String, Long> values) {
            return Math.multiplyExact(maximum, contributions.values().stream().mapToLong(value -> value.value().value(values)).max().orElse(0));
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
}
