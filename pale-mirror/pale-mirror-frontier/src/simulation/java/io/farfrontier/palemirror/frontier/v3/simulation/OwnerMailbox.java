package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId;
import java.util.*;
import java.util.function.*;

/** One canonical actor, one retained publication until its detached acknowledgment.
 * Rejections and successful deliveries are sequenced; a duplicate never reruns review.
 * A sender must retain one consecutive sequence per receiver. */
final class OwnerMailbox<S, E> {
    enum Outcome { APPLIED, DECLINED, STALE, ALREADY_RECEIVED }
    record Key(CanonicalOwnerId producer, long sequence) {
        Key {
            Objects.requireNonNull(producer);
            if (sequence < 1) throw new IllegalArgumentException("operation needs a positive sequence");
        }
    }
    record Receipt<E>(Key command, long expected, long before, long after, Outcome outcome, Optional<E> event) { }
    interface Revision<S> extends ToLongFunction<S>, java.io.Serializable { }
    interface Transition<S, E> extends BiFunction<S, E, S>, java.io.Serializable { }
    private final Revision<S> revision;
    private final Transition<S, E> transition;
    private final Map<CanonicalOwnerId, Receipt<E>> published = new HashMap<>();
    private S journal;
    private S visible;
    private Receipt<E> pending;

    OwnerMailbox(S initial, Revision<S> revision, Transition<S, E> transition) {
        this.revision = revision;
        this.transition = transition;
        journal = visible = Objects.requireNonNull(initial);
    }

    S view() { return visible; }

    Optional<Receipt<E>> pending() { return Optional.ofNullable(pending); }

    Receipt<E> decide(Key key, long expected, Function<S, Optional<E>> review) {
        if (pending != null) {
            if (pending.command().equals(key)) return pending;
            throw new IllegalStateException("await publication of " + pending.command());
        }
        var prior = published.get(key.producer());
        long last = prior == null ? 0 : prior.command().sequence();
        long before = revision.applyAsLong(journal);
        if (key.sequence() == last) return prior;
        if (key.sequence() < last)
            return new Receipt<>(key, expected, before, before, Outcome.ALREADY_RECEIVED, Optional.empty());
        if (key.sequence() != Math.incrementExact(last)) throw new IllegalStateException("missing predecessor of " + key);
        Optional<E> event = expected == before ? review.apply(journal) : Optional.empty();
        var next = event.map(change -> transition.apply(journal, change)).orElse(journal);
        long after = revision.applyAsLong(next);
        if (event.isPresent() && after <= before) throw new IllegalStateException("effect lacks owner revision");
        var status = expected != before ? Outcome.STALE : event.isPresent() ? Outcome.APPLIED : Outcome.DECLINED;
        pending = new Receipt<>(key, expected, before, after, status, event);
        journal = next;
        return pending;
    }

    void publish(Receipt<E> receipt) {
        if (receipt.equals(published.get(receipt.command().producer()))) return;
        if (!receipt.equals(pending)) throw new IllegalStateException("foreign publication " + receipt.command());
        visible = journal;
        published.put(receipt.command().producer(), receipt);
    }

    void acknowledge(Receipt<E> receipt) {
        if (!receipt.equals(published.get(receipt.command().producer()))) throw new IllegalStateException("receipt before publication");
        if (receipt.equals(pending)) pending = null;
    }
}
