package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.ownership.OwnerCalculationDependency;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

/** The existing executor future with its immutable result address. */
class FrontierV3CalculationFuture<T> extends CompletableFuture<T> {
    private final OwnerCalculationDependency identity;
    /** Measured service of this exact attempt; no scheduler or game authority.
     * CPU covers completed slices. A live running slice has a wall duration,
     * never CPU sampled accidentally from the observing server thread. */
    record Service(String phase, long slices, long yields, long queuedNanos, long runningNanos,
            long completedSliceCpuNanos, long readyUnobservedNanos, boolean observed) { }
    private final long created = System.nanoTime();
    private long changed = created, queued, runningWall, cpu, slices, yields, cpuStart, runStart, readyAt, observedAt;
    private boolean running;
    private String phase = "QUEUED";
    FrontierV3CalculationFuture(OwnerCalculationDependency identity) {
        this.identity = Objects.requireNonNull(identity);
        whenComplete((value, failure) -> terminal(isCancelled() ? "CANCELLED" : failure == null ? "RESULT_READY" : "FAILED"));
    }
    final OwnerCalculationDependency identity() { return identity; }
    private synchronized void terminal(String outcome) {
        long now = System.nanoTime();
        if (!running) queued += Math.max(0, now - changed);
        phase = outcome; readyAt = now; changed = now;
    }
    final synchronized void sliceStarted() {
        long now = System.nanoTime(); queued += Math.max(0, now - changed);
        runStart = now; cpuStart = FrontierV3CpuTime.read(); running = true; slices++;
        if (!isDone()) phase = "RUNNING";
    }
    final synchronized void sliceEnded() {
        long now = System.nanoTime(); runningWall += Math.max(0, now - runStart);
        cpu += Math.max(0, FrontierV3CpuTime.read() - cpuStart); running = false; changed = now;
        if (!isDone()) { phase = "QUEUED"; yields++; }
    }
    final synchronized void observed() { if (isDone() && observedAt == 0) observedAt = System.nanoTime(); }
    final synchronized Service service() {
        long now = System.nanoTime();
        return new Service(phase, slices, yields,
                queued + (!running && !isDone() ? Math.max(0, now - changed) : 0),
                runningWall + (running ? Math.max(0, now - runStart) : 0), cpu,
                readyAt == 0 ? 0 : Math.max(0, (observedAt == 0 ? now : observedAt) - readyAt), observedAt != 0);
    }
}
