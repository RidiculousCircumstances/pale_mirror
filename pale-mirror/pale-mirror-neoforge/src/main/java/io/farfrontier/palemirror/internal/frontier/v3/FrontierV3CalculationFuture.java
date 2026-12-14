package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.ownership.OwnerCalculationDependency;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

/** The existing executor future with its immutable result address. */
class FrontierV3CalculationFuture<T> extends CompletableFuture<T> {
    private final OwnerCalculationDependency identity;
    private final java.util.concurrent.atomic.AtomicBoolean terminalClaim = new java.util.concurrent.atomic.AtomicBoolean();
    private io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.Scope traceScope;
    private java.util.Map<String, Object> traceCause = java.util.Map.of();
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

    }
    final OwnerCalculationDependency identity() { return identity; }
    // Stamp readiness before callbacks can observe the result; do not invoke
    // CompletableFuture callbacks while holding this metrics monitor.
    @Override public boolean complete(T value) {
        if (!terminalClaim.compareAndSet(false, true)) return false;
        terminal("RESULT_READY"); return super.complete(value);
    }
    @Override public boolean completeExceptionally(Throwable failure) {
        Objects.requireNonNull(failure);
        if (!terminalClaim.compareAndSet(false, true)) return false;
        terminal("FAILED"); return super.completeExceptionally(failure);
    }
    @Override public boolean cancel(boolean interrupt) {
        if (!terminalClaim.compareAndSet(false, true)) return isCancelled();
        terminal("CANCELLED"); return super.cancel(interrupt);
    }
    final synchronized void trace(io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.Scope scope, java.util.Map<String, Object> cause) {
        traceScope = scope; traceCause = java.util.Map.copyOf(cause); mark("QUEUED");
    }
    final synchronized void traceStage(String stage) { mark(stage); }
    private void mark(String stage) {
        if (!io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.enabled(traceScope)) return;
        try {
        var facts = new java.util.TreeMap<String, Object>(traceCause);
        facts.put("resultKey", identity.resultKey()); facts.put("service", service());
        facts.put("clock", "MONOTONIC_PROCESS_NANOS"); facts.put("atNanos", System.nanoTime());
        io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.record(traceScope, null, "calculation-lifecycle",
                io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.Kind.EVENT, stage, "ACTUAL_FUTURE", identity.resultKey(), -1, -1, "", facts);
        } catch (RuntimeException observerFailure) { /* Optional tracing cannot strand a result. */ }
    }
    private synchronized void terminal(String outcome) {
        long now = System.nanoTime();
        if (!running && phase.equals("QUEUED")) queued += Math.max(0, now - changed);
        phase = outcome; readyAt = now; changed = now; mark(outcome);
    }
    final synchronized void sliceStarted() {
        long now = System.nanoTime(); queued += Math.max(0, now - changed);
        runStart = now; cpuStart = FrontierV3CpuTime.read(); running = true; slices++;
        if (!terminalClaim.get()) phase = "RUNNING";
        mark("RUNNING");
    }
    final void sliceEnded() { sliceEnded(!isDone()); }
    final synchronized void sliceEnded(boolean yielded) {
        long now = System.nanoTime(); runningWall += Math.max(0, now - runStart);
        cpu += Math.max(0, FrontierV3CpuTime.read() - cpuStart); running = false; changed = now;
        if (!terminalClaim.get() && yielded) { phase = "QUEUED"; yields++; mark("YIELDED"); }
        else { if (!terminalClaim.get()) phase = "COMPUTED"; mark("SLICE_FINISHED"); }
    }
    final synchronized void observed() { if (isDone() && observedAt == 0) { observedAt = System.nanoTime(); mark("OBSERVED"); } }
    final synchronized Service service() {
        long now = System.nanoTime();
        return new Service(phase, slices, yields,
                queued + (!running && !terminalClaim.get() ? Math.max(0, now - changed) : 0),
                runningWall + (running ? Math.max(0, now - runStart) : 0), cpu,
                readyAt == 0 ? 0 : Math.max(0, (observedAt == 0 ? now : observedAt) - readyAt), observedAt != 0);
    }
}
