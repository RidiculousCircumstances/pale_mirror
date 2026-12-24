package io.farfrontier.palemirror.internal.frontier.v3;

import java.util.*;
import java.util.function.Predicate;

/** Main-thread game-time deadlines shared by owner and activity adapters. Not a CPU scheduler.
 * At most one entry per key; only taking it starts a new waiting interval. */
final class FrontierV3DueQueue<K> {
    private record Entry<K>(K key, long tick) { }
    private final NavigableSet<Entry<K>> due;
    private final Map<K, Entry<K>> scheduled = new HashMap<>();
    FrontierV3DueQueue(Comparator<? super K> order) {
        due = new TreeSet<>(Comparator.comparingLong((Entry<K> entry) -> entry.tick()).thenComparing(Entry::key, Objects.requireNonNull(order)));
    }
    void schedule(K key, long tick) {
        if (tick < 0) throw new IllegalArgumentException("negative adapter due time");
        var previous = scheduled.get(key);
        if (previous != null && previous.tick() <= tick) return;
        var next = new Entry<>(key, tick); scheduled.put(key, next);
        if (previous != null) due.remove(previous);
        due.add(next);
    }
    OptionalLong deadline(K key) {
        var entry = scheduled.get(key); return entry == null ? OptionalLong.empty() : OptionalLong.of(entry.tick());
    }
    OptionalLong firstDeadline() { return due.isEmpty() ? OptionalLong.empty() : OptionalLong.of(due.first().tick()); }
    void cancel(K key) {
        var entry = scheduled.remove(key);
        if (entry != null) due.remove(entry);
    }
    boolean ready(long tick) { return !due.isEmpty() && due.first().tick() <= tick; }
    Optional<K> poll(long tick) { return ready(tick) ? Optional.of(take(due.first())) : Optional.empty(); }
    Optional<K> poll(long tick, Predicate<K> preferred) {
        if (!ready(tick)) return Optional.empty();
        var selected = due.stream().takeWhile(entry -> entry.tick() <= tick).filter(entry -> preferred.test(entry.key())).findFirst().orElse(due.first());
        return Optional.of(take(selected));
    }
    Optional<K> poll(long tick, Predicate<K> preferred, Predicate<K> eligible) {
        Entry<K> fallback = null;
        for (var entry : due) {
            if (entry.tick() > tick) break;
            if (!eligible.test(entry.key())) continue;
            if (preferred.test(entry.key())) return Optional.of(take(entry));
            if (fallback == null) fallback = entry;
        }
        return fallback == null ? Optional.empty() : Optional.of(take(fallback));
    }
    /** Transfer one actual due deadline to the ready lane without dropping its date. */
    Optional<ReadyDeadline<K>> pollDeadline(long tick) {
        if (!ready(tick)) return Optional.empty();
        var entry = due.first();
        return Optional.of(new ReadyDeadline<>(take(entry), entry.tick()));
    }
    record ReadyDeadline<K>(K key, long tick) { }
    java.util.List<ReadyDeadline<K>> expired(long tick) {
        return due.stream().takeWhile(entry -> entry.tick() <= tick)
                .map(entry -> new ReadyDeadline<>(entry.key(), entry.tick())).toList();
    }
    private K take(Entry<K> entry) { due.remove(entry); scheduled.remove(entry.key()); return entry.key(); }
}
