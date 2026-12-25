package io.farfrontier.palemirror.frontier.v3.simulation;

/** The current turn is [now, now+1). Only the driver may close it.
 * A receipt not ready in this turn cannot advance the observed world tick. */
final class VirtualClock {
    private long current;
    private final long exclusive;
    VirtualClock(long start, long endExclusive) {
        if (start < 0 || endExclusive < start) throw new IllegalArgumentException("invalid interval");
        current = start;
        exclusive = endExclusive;
    }
    boolean ready() { return current < exclusive; }
    long now() { return current; }
    long end() { return exclusive; }
    void advanceTo(long boundary) {
        if (boundary <= current || boundary > exclusive) throw new IllegalArgumentException("clock skipped its barrier");
        current = boundary;
    }

    void finishTick() {
        if (!ready()) throw new IllegalStateException("interval is already closed");
        current = Math.incrementExact(current);
    }
}
