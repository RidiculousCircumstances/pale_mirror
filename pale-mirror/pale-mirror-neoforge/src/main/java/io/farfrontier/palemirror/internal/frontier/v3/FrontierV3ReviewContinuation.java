package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.Optional;
import java.util.function.ToLongFunction;

/** One retained review condition backed by the caller's existing due queue.
 * Arm/consume run on its native owner; publishers only read the immutable wait. */
final class FrontierV3ReviewContinuation<K> {
    private final K consumer;
    private final java.util.List<FrontierV3DueQueue<K>> due;
    private volatile OwnerWait waiting;
    FrontierV3ReviewContinuation(K consumer, java.util.List<FrontierV3DueQueue<K>> due) { this.consumer = consumer; this.due = java.util.List.copyOf(due); }
    Optional<OwnerWait> observation() { return Optional.ofNullable(waiting); }
    void arm(OwnerWait condition) {
        if (!(condition.dependency() instanceof OwnerReviewDependency)) throw new IllegalArgumentException("review condition required");
        var previous = waiting;
        waiting = previous != null && previous.sameCondition(condition) ? previous : condition;
        // schedule retains an earlier key; replacement must remove the former
        // overdue clock when the new condition is publication-only.
        due.forEach(queue -> queue.cancel(consumer));
        schedule();
    }
    void schedule() {
        var current = waiting;
        if (current != null) ((OwnerReviewDependency) current.dependency()).deadline().ifPresent(tick -> due.forEach(queue -> queue.schedule(consumer, tick)));
    }
    boolean ready(long tick, ToLongFunction<CanonicalOwnerId> versions) {
        var current = waiting;
        return current == null || ((OwnerReviewDependency) current.dependency()).ready(tick, versions);
    }
    boolean publicationChanged(CanonicalOwnerId producer, ToLongFunction<CanonicalOwnerId> versions) {
        var current = waiting;
        return current != null && current.dependency().observes(producer)
                && ((OwnerReviewDependency) current.dependency()).publications().changed(versions);
    }
    void consume() { waiting = null; due.forEach(queue -> queue.cancel(consumer)); }
}
