package io.farfrontier.palemirror.internal.frontier.v3;

import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

/** How long one planning visit goes on after it has caught up with its own finished results.
 * Catching up can take longer than the whole CPU slice, so a slice check alone would allow a single step each time.
 * The visit works forward for as long as catching up took, and never beyond the cap: it at most doubles. */
final class FrontierV3PlanningVisit implements BooleanSupplier {
    static final long MAX_FORWARD_NANOS = 8_000_000;
    private final LongSupplier clock;
    private final long began;
    private long until;
    private boolean caughtUp;

    FrontierV3PlanningVisit() { this(FrontierV3CpuTime::read); }
    FrontierV3PlanningVisit(LongSupplier clock) { this.clock = clock; began = clock.getAsLong(); }

    /** First asked when the first step of the visit is done. */
    @Override public boolean getAsBoolean() {
        long now = clock.getAsLong();
        if (!caughtUp) { caughtUp = true; until = now + Math.min(MAX_FORWARD_NANOS, Math.max(0, now - began)); }
        return now < until;
    }
}
