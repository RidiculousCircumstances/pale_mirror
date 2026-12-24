package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;

/** One bounded consumer service with interchangeable outputs. Overlapping
 * capital metrics (for example concurrency and wear) take their maximum;
 * independent work benefits are added. Output assignment is shared across consumers by the joint model;
 * these captured facts neither reserve inventory nor grant work. */
public record ProductionServiceDemand(String key, Map<String, Long> optionLimits, List<Metric> metrics, Set<String> localOnlyOptions,
        Optional<Recovery> recovery) {
    /** Dates share one captured world tick. Targets are preferences, not process cutoffs. */
    public record Recovery(long capturedAt, long horizon, Optional<Gap> gap, Map<String, Long> targets) {
        public record Gap(OptionalLong positionsAt, OptionalLong wearAt) {
            public Gap {
                if (positionsAt.isEmpty() && wearAt.isEmpty() || positionsAt.orElse(0) < 0 || wearAt.orElse(0) < 0)
                    throw new IllegalArgumentException("invalid capacity shortage");
            }
            public long afterTicks() {
                return Math.min(positionsAt.orElse(Long.MAX_VALUE), wearAt.orElse(Long.MAX_VALUE));
            }
        }
        public Recovery {
            targets = Map.copyOf(targets);
            Objects.requireNonNull(gap);
            if (capturedAt < 0 || horizon < 1 || gap.filter(value -> value.positionsAt().orElse(0) > horizon || value.wearAt().orElse(0) > horizon).isPresent()
                    || targets.values().stream().anyMatch(value -> value < 0 || value > horizon))
                throw new IllegalArgumentException("invalid recovery window");
            Math.addExact(capturedAt, horizon);
        }
        public long at(long offset) {
            if (offset < 0 || offset > horizon) throw new IllegalArgumentException("time outside captured service window");
            return Math.addExact(capturedAt, offset);
        }
    }
    public ProductionServiceDemand(String key, Map<String, Long> optionLimits, List<Metric> metrics, Set<String> localOnlyOptions) {
        this(key, optionLimits, metrics, localOnlyOptions, Optional.empty());
    }
    public ProductionServiceDemand(String key, Map<String, Long> optionLimits, List<Metric> metrics) {
        this(key, optionLimits, metrics, Set.of());
    }
    public record Contribution(long unitsPerItem, long expensePerUnit) {
        public Contribution {
            if (unitsPerItem < 1 || expensePerUnit < 0) throw new IllegalArgumentException("invalid service contribution");
        }
    }
    public enum Minimum { NONE, AVAILABILITY, CONTINUITY }
    public record Metric(String key, long maximum, ProductionPortfolioChoice.ServiceValue value,
            Map<String, Contribution> contributions, boolean independentBenefit, Minimum minimum) {
        public Metric(String key, long maximum, ProductionPortfolioChoice.ServiceValue value, Map<String, Contribution> contributions) {
            this(key, maximum, value, contributions, false, Minimum.NONE);
        }
        public Metric {
            Objects.requireNonNull(value);
            Objects.requireNonNull(minimum);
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
        public long coverage(Map<String, Long> assigned) { return credited(assigned, false); }
        /** Charge productive use of the selected service, not the unused life
         * of every manufactured option. Cheapest assigned capacity is used first. */
        public long useExpense(Map<String, Long> assigned) { return credited(assigned, true); }
        public long maximumValue(Map<String, Long> values) {
            return Math.multiplyExact(maximum, value.value(values));
        }
    }
    public ProductionServiceDemand {
        // Version-local choice files captured before recovery dates have only the original roots.
        if (recovery == null) recovery = Optional.empty();
        optionLimits = Map.copyOf(optionLimits); metrics = List.copyOf(metrics); localOnlyOptions = Set.copyOf(localOnlyOptions);
        var options = optionLimits.keySet();
        if (key.isBlank() || optionLimits.isEmpty() || optionLimits.size() > 256 || metrics.isEmpty() || metrics.size() > 256
                || optionLimits.entrySet().stream().anyMatch(entry -> entry.getKey().isBlank() || entry.getValue() < 1)
                || metrics.stream().map(Metric::key).distinct().count() != metrics.size()
                || metrics.stream().anyMatch(metric -> !options.containsAll(metric.contributions().keySet()))
                || !options.containsAll(localOnlyOptions)
                || recovery.isPresent() && !options.containsAll(recovery.orElseThrow().targets().keySet()))
            throw new IllegalArgumentException("invalid bounded production service");
    }
    public long value(Map<String, Long> assigned, Map<String, Long> values) {
        if (!optionLimits.keySet().containsAll(assigned.keySet()) || assigned.entrySet().stream()
                .anyMatch(entry -> entry.getValue() < 0 || entry.getValue() > optionLimits.get(entry.getKey())))
            throw new IllegalArgumentException("service assignment exceeds its captured options");
        long capital = metrics.stream().filter(metric -> !metric.independentBenefit()).mapToLong(metric -> metric.value(assigned, values)).max().orElse(0);
        return Math.addExact(capital, metrics.stream().filter(Metric::independentBenefit).mapToLong(metric -> metric.value(assigned, values)).reduce(0L, Math::addExact));
    }
    public long maximumValue(Map<String, Long> values) {
        long capital = metrics.stream().filter(metric -> !metric.independentBenefit()).mapToLong(metric -> metric.maximumValue(values)).max().orElse(0);
        return Math.addExact(capital, metrics.stream().filter(Metric::independentBenefit).mapToLong(metric -> metric.maximumValue(values)).reduce(0L, Math::addExact));
    }
    public long useExpense(Map<String, Long> assigned) {
        return metrics.stream().mapToLong(metric -> metric.useExpense(assigned)).reduce(0L, Math::addExact);
    }
    /** Remaining acquisition inquiry after one actual selected witness. This
     * never creates another grant for an already selected repair or tool. */
    public Optional<ProductionServiceDemand> remaining(Map<String, Long> assigned) {
        var pending = metrics.stream().filter(metric -> metric.maximum() > metric.coverage(assigned))
                .map(metric -> new Metric(metric.key(), metric.maximum() - metric.coverage(assigned), metric.value(),
                        metric.contributions(), metric.independentBenefit(), metric.minimum())).toList();
        var limits = new TreeMap<String, Long>();
        for (var option : optionLimits.entrySet()) {
            long wanted = pending.stream().filter(metric -> metric.contributions().containsKey(option.getKey()))
                    .mapToLong(metric -> Math.ceilDiv(metric.maximum(), metric.contributions().get(option.getKey()).unitsPerItem())).max().orElse(0);
            long quantity = Math.min(wanted, option.getValue() - assigned.getOrDefault(option.getKey(), 0L));
            if (quantity > 0) limits.put(option.getKey(), quantity);
        }
        if (limits.isEmpty()) return Optional.empty();
        var retained = new ArrayList<Metric>();
        for (var metric : pending) {
            var contributions = new TreeMap<>(metric.contributions()); contributions.keySet().retainAll(limits.keySet());
            if (!contributions.isEmpty()) retained.add(new Metric(metric.key(), metric.maximum(), metric.value(), contributions, metric.independentBenefit(), metric.minimum()));
        }
        var local = new HashSet<>(localOnlyOptions); local.retainAll(limits.keySet());
        var remainingWindow = recovery.map(window -> {
            var goals = new TreeMap<>(window.targets());
            goals.keySet().retainAll(limits.keySet());
            return new Recovery(window.capturedAt(), window.horizon(), window.gap(), goals);
        });
        return retained.isEmpty() ? Optional.empty() : Optional.of(new ProductionServiceDemand(key, limits, retained, local, remainingWindow));
    }
}
