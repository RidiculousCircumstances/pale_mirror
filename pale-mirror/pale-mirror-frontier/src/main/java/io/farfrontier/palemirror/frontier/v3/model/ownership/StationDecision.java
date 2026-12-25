package io.farfrontier.palemirror.frontier.v3.model.ownership;

import java.util.Map;

/** Optional synchronous observation of a single physical projection. Quantities
 * are snapshots of the deciding budgets, never fresh reads at publication. */
public record StationDecision(String station, String recipe, String reason, Map<String, Object> facts) {
    public StationDecision { facts = Map.copyOf(facts); }
    @FunctionalInterface public interface Sink {
        void accept(StationDecision decision);
    }
}
