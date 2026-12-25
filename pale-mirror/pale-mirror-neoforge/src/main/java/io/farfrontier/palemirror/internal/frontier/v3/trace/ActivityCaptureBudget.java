package io.farfrontier.palemirror.internal.frontier.v3.trace;

import java.util.Optional;

/** On-demand diagnostic lifetime. It schedules no game work and owns no economic state. */
public final class ActivityCaptureBudget {
    private final long startedNanos, durationNanos, maxEvents, maxBytes;
    private long lastTick;
    private String reason;
    public ActivityCaptureBudget(long startedNanos, long startTick, int seconds, long maxEvents, long maxBytes) {
        if (seconds < 1 || seconds > 3600 || maxEvents < 2 || maxEvents > 90000 || maxBytes < 1024 * 1024)
            throw new IllegalArgumentException("invalid bounded capture limits");
        this.startedNanos = startedNanos; this.lastTick = startTick;
        durationNanos = seconds * 1_000_000_000L; this.maxEvents = maxEvents; this.maxBytes = maxBytes;
    }
    public Optional<String> observe(long nowNanos, long tick, long events, long bytes) {
        if (reason == null) {
            if (tick < lastTick) reason = "CLOCK_REWIND";
            else if (nowNanos - startedNanos >= durationNanos) reason = "DURATION";
            else if (events >= maxEvents) reason = "EVENT_LIMIT";
            else if (bytes >= maxBytes) reason = "BYTE_LIMIT";
        }
        lastTick = tick;
        return Optional.ofNullable(reason);
    }
    public void stop(String requestedReason) { if (reason == null) reason = requestedReason; }
    public Optional<String> reason() { return Optional.ofNullable(reason); }
}
