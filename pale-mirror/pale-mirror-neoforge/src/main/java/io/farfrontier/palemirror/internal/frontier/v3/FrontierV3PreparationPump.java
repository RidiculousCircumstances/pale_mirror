package io.farfrontier.palemirror.internal.frontier.v3;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Coalesced, event-driven producer on the existing preparation service. A
 * portion completes even when it has more work: it never spins on an external
 * dependency. Contains no gameplay state or Minecraft-thread callbacks. */
final class FrontierV3PreparationPump implements AutoCloseable {
    @FunctionalInterface interface Admission {
        Optional<CompletableFuture<Boolean>> submit(Supplier<Optional<Boolean>> portion);
    }
    private final Admission admission;
    private final BooleanSupplier portion;
    private final Runnable ready;
    private CompletableFuture<Boolean> active;
    private boolean dirty, closed;
    private Throwable failure;
    private long submitted, completed, denied;

    FrontierV3PreparationPump(Admission admission, BooleanSupplier portion, Runnable ready) {
        this.admission = admission; this.portion = portion; this.ready = ready;
    }
    synchronized void signal() {
        if (closed || failure != null) return;
        dirty = true;
        schedule();
    }
    /** Native turns retry an admission refusal; they do not create new work. */
    synchronized void retry() { if (!closed && failure == null && dirty) schedule(); }
    private void schedule() {
        if (active != null || !dirty) return;
        dirty = false;
        var accepted = admission.submit(() -> Optional.of(portion.getAsBoolean()));
        if (accepted.isEmpty()) { dirty = true; denied++; return; }
        active = accepted.orElseThrow(); submitted++;
        var expected = active;
        expected.whenComplete((more, problem) -> finish(expected, more, problem));
    }
    private synchronized void finish(CompletableFuture<Boolean> expected, Boolean more, Throwable problem) {
        if (closed || active != expected) return;
        active = null; completed++;
        if (problem != null) { failure = problem; ready.run(); return; }
        dirty |= Boolean.TRUE.equals(more);
        // Adoption/early-survey publication has happened before this wake.
        ready.run();
        schedule();
    }
    synchronized void checkFailure() {
        if (failure != null) throw new CompletionException("preparation continuation failed", failure);
    }
    synchronized Map<String, Object> diagnostic() {
        return Map.of("active", active != null, "dirty", dirty, "submitted", submitted,
                "completed", completed, "denied", denied, "failed", failure != null);
    }
    @Override public synchronized void close() {
        closed = true; dirty = false;
        var prior = active; active = null;
        if (prior != null) prior.cancel(false);
    }
}
