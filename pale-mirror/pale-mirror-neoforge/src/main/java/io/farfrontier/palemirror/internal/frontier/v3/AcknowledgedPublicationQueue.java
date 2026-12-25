package io.farfrontier.palemirror.internal.frontier.v3;

import java.util.*;
import java.util.function.BinaryOperator;

/** Actor-confined latest-value delivery. A receiver's ordered read barrier
 * acknowledges a batch; timeouts replay it, preserving intervening updates.
 * Keys are the owning directory's live peer catalogue, not arbitrary jobs. */
final class AcknowledgedPublicationQueue<K, V> {
    record Batch<K, V>(long token, Map<K, V> values) { }
    private final LinkedHashMap<K, V> pending = new LinkedHashMap<>();
    private final Map<K, V> offered = new HashMap<>();
    private final BinaryOperator<V> merge;
    private Batch<K, V> flight;
    private long sequence;
    private boolean probeRequested;

    AcknowledgedPublicationQueue(BinaryOperator<V> merge) { this.merge = Objects.requireNonNull(merge); }
    void offer(K key, V value) {
        Objects.requireNonNull(key); Objects.requireNonNull(value);
        if (value.equals(offered.put(key, value))) return;
        pending.merge(key, value, merge);
    }
    Optional<Batch<K, V>> begin(int maximum) { return begin(maximum, false); }
    Optional<Batch<K, V>> begin(int maximum, boolean probe) {
        if (maximum < 1) throw new IllegalArgumentException("empty publication batch");
        probeRequested |= probe;
        if (flight != null || pending.isEmpty() && !probeRequested) return Optional.empty();
        probeRequested = false;
        var values = new LinkedHashMap<K, V>();
        var iterator = pending.entrySet().iterator();
        while (iterator.hasNext() && values.size() < maximum) {
            var entry = iterator.next(); values.put(entry.getKey(), entry.getValue()); iterator.remove();
        }
        flight = new Batch<>(++sequence, Collections.unmodifiableMap(values));
        return Optional.of(flight);
    }
    void replay() { offered.forEach((key, value) -> pending.merge(key, value, merge)); }
    boolean complete(long token, boolean success) {
        if (flight == null || flight.token() != token) return false;
        if (!success) {
            probeRequested = true;
            var retry = new LinkedHashMap<K, V>(flight.values());
            pending.forEach((key, value) -> retry.merge(key, value, merge));
            pending.clear(); pending.putAll(retry);
        }
        flight = null;
        return true;
    }
}
