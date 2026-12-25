package io.farfrontier.palemirror.frontier.v3.simulation;

import java.util.*;

/** Retained jobs that had no admissible step. The next stock or field publication reviews them again,
 * as an owner publication does on the server. An unchanged job cannot wait here silently for a whole day. */
final class SettlementWaits {
    private record Waiting(Object job, long since, TurnQueue.Delivery resume) { }
    private final Map<String, Waiting> waiting = new LinkedHashMap<>();
    private final Map<String, Waiting> reviewed = new HashMap<>();

    void await(String worker, Object job, long now, TurnQueue.Delivery resume) {
        var prior = reviewed.remove(worker);
        waiting.put(worker, new Waiting(job, prior != null && prior.job().equals(job) ? prior.since() : now, resume));
    }

    void published(TurnQueue queue) {
        if (waiting.isEmpty()) return;
        var due = List.copyOf(waiting.entrySet());
        waiting.clear();
        for (var entry : due) {
            reviewed.put(entry.getKey(), entry.getValue());
            queue.post(queue.dispatch().tick(), TurnQueue.Lane.RESUME, "waiting/" + entry.getKey(), entry.getValue().resume());
        }
    }

    int size() { return waiting.size(); }

    void requireProgress(long now, long limit) {
        waiting.forEach((worker, entry) -> {
            if (now - entry.since() > limit)
                throw new IllegalStateException("work stalled since " + entry.since() + ": " + worker);
        });
    }
}
