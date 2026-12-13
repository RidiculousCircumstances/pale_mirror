package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.ToLongFunction;

/** One retained review condition backed by the caller's existing due queue.
 * Arm/consume run on its native owner; publishers only read the immutable wait. */
final class FrontierV3ReviewContinuation<K> {
    private final K consumer;
    private final java.util.List<FrontierV3DueQueue<K>> due;
    private record Registration(OwnerWait condition, BooleanSupplier resultReady) { }
    private volatile Registration waiting;
    private final java.util.function.BiConsumer<OwnerWait, String> observer;
    private final java.util.concurrent.atomic.AtomicBoolean observerFailed = new java.util.concurrent.atomic.AtomicBoolean();
    FrontierV3ReviewContinuation(K consumer, java.util.List<FrontierV3DueQueue<K>> due) { this(consumer, due, (condition, phase) -> {}); }
    FrontierV3ReviewContinuation(K consumer, java.util.List<FrontierV3DueQueue<K>> due, java.util.function.BiConsumer<OwnerWait, String> observer) {
        this.consumer = consumer; this.due = java.util.List.copyOf(due); this.observer = observer;
    }
    private void observe(Registration registration, String phase) {
        if (observerFailed.get()) return;
        try { observer.accept(registration.condition(), phase); }
        catch (RuntimeException diagnosticFailure) {
            if (observerFailed.compareAndSet(false, true)) org.slf4j.LoggerFactory.getLogger(FrontierV3ReviewContinuation.class).warn(
                    "PMV3_CONTINUATION_OBSERVER_FAILED consumer={} executionContinues=true", consumer, diagnosticFailure);
        }
    }
    Optional<OwnerWait> observation() { return Optional.ofNullable(waiting).map(Registration::condition); }
    void arm(OwnerWait condition) {
        if (!(condition.dependency() instanceof OwnerReviewDependency)) throw new IllegalArgumentException("exact result predicate required");
        arm(condition, () -> false);
    }
    void arm(OwnerWait condition, BooleanSupplier resultReady) {
        if (!(condition.dependency() instanceof OwnerReviewDependency || condition.dependency() instanceof OwnerResultDependency))
            throw new IllegalArgumentException("review condition required");
        var previous = waiting;
        waiting = previous != null && previous.condition().sameCondition(condition) ? previous : new Registration(condition, resultReady);
        // schedule retains an earlier key; replacement must remove the former
        // overdue clock when the new condition is publication/result-only.
        due.forEach(queue -> queue.cancel(consumer));
        schedule();
        if (waiting != previous) observe(waiting, "ARMED");
    }
    void schedule() {
        var current = waiting;
        if (current != null && current.condition().dependency() instanceof OwnerReviewDependency review)
            review.deadline().ifPresent(tick -> due.forEach(queue -> queue.schedule(consumer, tick)));
    }
    boolean ready(long tick, ToLongFunction<CanonicalOwnerId> versions) {
        var current = waiting;
        if (current == null) return true;
        boolean ready; String phase;
        if (current.condition().dependency() instanceof OwnerReviewDependency review) {
            ready = review.ready(tick, versions);
            phase = review.deadline().isPresent() && tick >= review.deadline().getAsLong() ? "DEADLINE_READY" : "PUBLICATION_READY";
        } else {
            boolean reconsider = ((OwnerResultDependency) current.condition().dependency()).reconsideration().changed(versions);
            ready = reconsider || current.resultReady().getAsBoolean();
            phase = reconsider ? "RECONSIDERATION_READY" : "RESULT_READY";
        }
        if (ready) observe(current, phase);
        return ready;
    }
    boolean publicationChanged(CanonicalOwnerId producer, ToLongFunction<CanonicalOwnerId> versions) {
        var current = waiting;
        if (current == null || !current.condition().dependency().observes(producer)) return false;
        boolean ready; String phase;
        if (current.condition().dependency() instanceof OwnerReviewDependency review) {
            ready = review.publications().changed(versions); phase = "PUBLICATION_READY";
        } else {
            boolean reconsider = ((OwnerResultDependency) current.condition().dependency()).reconsideration().changed(versions);
            ready = reconsider || current.resultReady().getAsBoolean(); phase = reconsider ? "RECONSIDERATION_READY" : "RESULT_READY";
        }
        if (ready) observe(current, phase);
        return ready;
    }
    void consume() { consume("CLEARED"); }
    void consume(String phase) {
        var previous = waiting; waiting = null; due.forEach(queue -> queue.cancel(consumer));
        if (previous != null) observe(previous, phase);
    }
}
