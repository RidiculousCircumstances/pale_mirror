package io.farfrontier.palemirror.internal.frontier.v3;

import java.util.Collection;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.LongSupplier;

/** Concurrent publication and main-thread routing, with one outstanding level-triggered
 * signal per key. Routing does not acknowledge the signal or reset its age. */
final class FrontierV3ReadySignalQueue<Key> {
    static final class Signal<Key> {
        private final Key key;
        private final long enqueuedNanos;
        Signal(Key key, long enqueuedNanos) { this.key = key; this.enqueuedNanos = enqueuedNanos; }
        Key key() { return key; }
        long enqueuedNanos() { return enqueuedNanos; }
    }
    private final ConcurrentHashMap<Key, Signal<Key>> pending = new ConcurrentHashMap<>();
    private final ConcurrentLinkedQueue<Signal<Key>> ingress = new ConcurrentLinkedQueue<>();
    private final LongSupplier clock;

    FrontierV3ReadySignalQueue(LongSupplier clock) { this.clock = Objects.requireNonNull(clock); }

    boolean offer(Key key) {
        Objects.requireNonNull(key);
        if (pending.containsKey(key)) return false;
        var signal = new Signal<>(key, clock.getAsLong());
        if (pending.putIfAbsent(key, signal) != null) return false;
        ingress.offer(signal);
        return true;
    }

    /** The caller must retain this exact ticket until the callback can start. */
    Signal<Key> route() { return ingress.poll(); }

    /** Mark the old signal serviced immediately before reading the current owner.
     * A concurrent wake after this boundary creates a new retained ticket. */
    Key begin(Signal<Key> signal) {
        if (!pending.remove(signal.key(), signal)) throw new IllegalStateException("ready signal already served: " + signal.key());
        return signal.key();
    }

    int pending() { return pending.size(); }
    Collection<Signal<Key>> outstanding() { return pending.values(); }
    long oldest(long now) {
        return pending.values().stream().mapToLong(value -> Math.max(0L, now - value.enqueuedNanos())).max().orElse(0L);
    }
}
