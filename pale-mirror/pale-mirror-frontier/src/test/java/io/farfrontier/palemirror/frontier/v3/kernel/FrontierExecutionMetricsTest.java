package io.farfrontier.palemirror.frontier.v3.kernel;

import io.farfrontier.palemirror.frontier.v3.api.SimInstant;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The observational span boundary used by V3 host turns, ticks and native saves. */
class FrontierExecutionMetricsTest {
    @Test
    void forwardsHostAttributionAndClosesTheSpanAfterWork() {
        var observed = new ArrayList<String>();
        var metrics = new Metrics() {
            @Override public Span begin(Stage stage, String kind, String owner) {
                observed.add(stage + ":" + kind + ":" + owner);
                return () -> observed.add("closed");
            }
        };
        try (var ignored = FrontierExecutionMetrics.safelyBegin(metrics,
                FrontierExecutionMetrics.Stage.PHYSICAL, "native-save-level", "world:test")) {
            observed.add("saved");
        }
        assertEquals(List.of("PHYSICAL:native-save-level:world:test", "saved", "closed"), observed);
    }

    @Test
    void failedObserverCannotInterruptWorkOrEscapeSpanClose() {
        // Opening and closing are separate failure boundaries. Both must be exercised;
        // an opening failure cannot accidentally stand in for a closing failure.
        for (boolean failOnOpen : List.of(true, false)) {
            var attempted = new ArrayList<String>();
            var metrics = new Metrics() {
                @Override public Span begin(Stage stage, String kind, String owner) {
                    attempted.add("open");
                    if (failOnOpen) throw new IllegalStateException("collector unavailable");
                    return () -> {
                        attempted.add("close");
                        throw new IllegalStateException("collector close failed");
                    };
                }
            };
            try (var ignored = FrontierExecutionMetrics.safelyBegin(metrics,
                    FrontierExecutionMetrics.Stage.HOST_TURN, "ready-turn", "world:test")) {
                attempted.add("work completed");
            }
            assertEquals(failOnOpen ? List.of("open", "work completed")
                    : List.of("open", "work completed", "close"), attempted);
        }
    }

    private abstract static class Metrics implements FrontierExecutionMetrics {
        @Override public void observeQueue(SimInstant instant, int queueDepth, Optional<ScheduledAction> deferred) { }
        @Override public Snapshot snapshot() { return Snapshot.empty(); }
    }
}
