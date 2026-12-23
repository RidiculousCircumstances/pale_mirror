package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.Map;
import java.util.OptionalLong;
import java.util.TreeMap;

/** Counts actual economic reads, excluding inspection and publisher self-checks. */
final class FrontierV3ForecastUse {
    enum Kind { GROUP_RATIONS, GROUP_SOURCE, TRADE_SOURCE, MINING_HEAT, FORESTRY_HEAT }
    private final boolean enabled;
    FrontierV3ForecastUse() { this(Boolean.parseBoolean(System.getProperty("pale_mirror.economicProfiling", "true"))); }
    FrontierV3ForecastUse(boolean enabled) { this.enabled = enabled; }
    private final Map<Kind, Usage> kinds = new EnumMap<>(Kind.class);
    private long forecastOnlyRations;
    private static final class Usage {
        long reads, current, nonempty, totalAge, maximumAge;
        final HashSet<SubjectId> consumers = new HashSet<>();
        final HashSet<SubjectId> supportedConsumers = new HashSet<>();
    }
    boolean enabled() { return enabled; }
    void read(Kind kind, SubjectId consumer, long tick, OptionalLong asOfTick, boolean nonempty) {
        if (!enabled) return;
        synchronized (this) {
            var usage = kinds.computeIfAbsent(kind, ignored -> new Usage());
            usage.reads++; usage.consumers.add(consumer);
            if (asOfTick.isPresent()) {
                usage.current++;
                long age = Math.max(0L, tick - asOfTick.getAsLong());
                usage.totalAge += age; usage.maximumAge = Math.max(usage.maximumAge, age);
                if (nonempty) { usage.nonempty++; usage.supportedConsumers.add(consumer); }
            }
        }
    }
    void forecastOnlyRation() { if (enabled) synchronized (this) { forecastOnlyRations++; } }
    synchronized Map<String, Object> diagnostic() {
        var rows = new TreeMap<String, Object>();
        kinds.forEach((kind, usage) -> rows.put(kind.name(), Map.of("reads", usage.reads, "current", usage.current,
                "nonempty", usage.nonempty, "totalAgeTicks", usage.totalAge, "maximumAgeTicks", usage.maximumAge,
                "distinctConsumers", usage.consumers.size(), "distinctSupportedConsumers", usage.supportedConsumers.size())));
        return Map.of("enabled", enabled, "consumers", rows, "forecastOnlyRationFilters", forecastOnlyRations);
    }
}
