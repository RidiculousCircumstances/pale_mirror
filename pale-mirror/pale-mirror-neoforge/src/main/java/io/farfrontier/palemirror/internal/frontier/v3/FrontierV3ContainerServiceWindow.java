package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.LinkedHashMap;

/** Bounded, disposable hints about an exact store, alternating with ordinary discovery. */
final class FrontierV3ContainerServiceWindow {
    private static final int MAX_STORES = 64;
    private static final long MAX_AGE_TICKS = 40L;
    private final LinkedHashMap<SubjectId, Long> requested = new LinkedHashMap<>();
    private boolean ordinaryTurn;

    void request(SubjectId store, long tick) {
        // Repeated requests refresh the same store without jumping the line.
        if (requested.size() < MAX_STORES || requested.containsKey(store)) requested.put(store, tick);
    }

    SubjectId next(long tick) {
        expire(tick);
        // Keep at least every other invocation for presentation, discovery and drain.
        if (ordinaryTurn) {
            ordinaryTurn = false;
            return null;
        }
        var first = requested.keySet().iterator();
        if (!first.hasNext()) return null;
        var store = first.next();
        first.remove();
        ordinaryTurn = true;
        return store;
    }

    private void expire(long tick) {
        requested.values().removeIf(requestedAt -> tick - requestedAt > MAX_AGE_TICKS);
    }
}
