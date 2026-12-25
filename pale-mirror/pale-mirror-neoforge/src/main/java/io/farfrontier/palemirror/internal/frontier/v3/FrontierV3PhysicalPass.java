package io.farfrontier.palemirror.internal.frontier.v3;

import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.LongSupplier;

/** Continuous ordered rounds; each native tick admits at most one invocation of
 * each ordinary stage. Addressed continuations and ready callbacks share that tick's work count and measured cost.
 * The registry's preparation admission spends the soft budget; it must not
 * suppress safety checks or the finite contact window of an admitted effect. */
final class FrontierV3PhysicalPass {
    private final LongSupplier clock;
    private long tick = Long.MIN_VALUE, spent, activeStarted;
    private int next, visited;
    private boolean running, completedTurn;
    FrontierV3PhysicalPass(LongSupplier clock) { this.clock = java.util.Objects.requireNonNull(clock); }
    boolean begin(long nativeTick) {
        if (tick == nativeTick) return false;
        if (running) throw new IllegalStateException("physical tick changed inside its pass");
        tick = nativeTick; spent = 0; visited = 0; completedTurn = false;
        return true;
    }
    boolean current(long nativeTick) { return tick == nativeTick; }
    long elapsed() { return spent + (running ? clock.getAsLong() - activeStarted : 0); }
    /** One reserved, bounded adoption pass per native tick. It may precede the
     * ordinary round, but its cost is charged to the same tick and cannot be
     * renewed by callbacks. The caller admits published results, short due
     * contact reviews and existing activity continuations; background planning
     * and new worker admission stay in the ordinary stages. */
    void completeReady(BooleanSupplier admitted, Runnable execute) {
        if (completedTurn || !admitted.getAsBoolean()) return;
        if (running) throw new IllegalStateException("reentrant reply adoption");
        completedTurn = true; activeStarted = clock.getAsLong(); running = true;
        try { execute.run(); }
        finally { spent = elapsed(); running = false; }
    }
    /** Addressed completions may spend headroom only after every ordinary stage
     * had its visit. They share this tick's measured cost across all callbacks. */
    void continueReady(int stages, BooleanSupplier admitted, Runnable execute) {
        if (visited < stages || !admitted.getAsBoolean()) return;
        if (running) throw new IllegalStateException("reentrant physical continuation");
        activeStarted = clock.getAsLong(); running = true;
        try { execute.run(); }
        finally { spent = elapsed(); running = false; }
    }
    void run(int stages, BooleanSupplier admitted, IntConsumer execute) {
        if (visited >= stages) return;
        if (running) throw new IllegalStateException("reentrant physical pass");
        activeStarted = clock.getAsLong(); running = true;
        try {
            // Completing an older suffix must not discard this tick's remaining
            // invocations. Continue in global dependency order, stopping before
            // any executor could run twice in this native tick.
            while (visited < stages && admitted.getAsBoolean()) {
                execute.accept(next);
                next = (next + 1) % stages;
                visited++;
            }
        }
        finally { spent = elapsed(); running = false; }
    }
}
