package io.farfrontier.palemirror.frontier.v3.simulation;

import java.util.*;

/** Virtual transport only. A late lane cannot retroactively execute an earlier
 * lane. Duplicate commands are not coalesced here: the owner checks its receipt. */
final class TurnQueue {
    /** A command of the queue. A paused run stores the ones it has not delivered yet. */
    interface Delivery extends Runnable, java.io.Serializable { }
    enum Lane { INPUT, PUBLISH, RECEIPT, COMPLETION, RESUME, CONTINUATION, REVIEW, OBSERVE }
    record Entry(long tick, int turn, Lane lane, String endpoint, long sequence, long parent, Delivery effect) {
        Wake wake() { return new Wake(tick, turn, lane, endpoint, sequence, parent); }
    }
    private static final Comparator<Entry> ORDER = Comparator.comparingLong(Entry::tick)
            .thenComparingInt(Entry::turn).thenComparing(Entry::lane).thenComparingLong(Entry::sequence);
    private final PriorityQueue<Entry> queue = new PriorityQueue<>(ORDER);
    private final int limit;
    private long insertions;
    private Entry running;
    private long committed;
    private int peak;
    /** Bounded preparation slices one calculation receives in one tick. This is host time, never a game rule. */
    private final int slices;
    private final Map<String, long[]> resumed = new HashMap<>();

    TurnQueue(long origin, int limit) { this(origin, limit, 1); }
    TurnQueue(long origin, int limit, int slices) {
        if (slices < 1) throw new IllegalArgumentException("invalid preparation grant");
        this.slices = slices;
        if (origin < 0 || limit < 1) throw new IllegalArgumentException("invalid queue limits");
        this.limit = limit;
        committed = origin;
    }

    record Wake(long tick, int turn, Lane lane, String endpoint, long sequence, long parent) { }
    record Frontier(long committed, long insertions, List<Wake> pending) { }

    Frontier frontier() {
        if (running != null) throw new IllegalStateException("checkpoint inside command");
        return new Frontier(committed, insertions, queue.stream().sorted(ORDER).map(Entry::wake).toList());
    }

    Wake dispatch() {
        if (running == null) throw new IllegalStateException("publication outside a transport turn");
        return running.wake();
    }

    void expectWake(String endpoint, long due, String ownerKey) {
        for (var pending : queue)
            if (pending.endpoint().equals(endpoint) && pending.tick() <= due) return;
        throw new IllegalStateException("uncovered deadline " + due + " owner=" + ownerKey + " endpoint=" + endpoint);
    }

    /** Between ticks with no calculation left half-way or waiting for publication: only scheduled commands remain. */
    boolean quiet() {
        return running == null && queue.stream().noneMatch(entry -> entry.lane() == Lane.CONTINUATION || entry.lane() == Lane.PUBLISH);
    }

    int peak() { return peak; }
    long due() { return queue.isEmpty() ? Long.MAX_VALUE : queue.element().tick(); }
    int size() { return queue.size(); }
    void post(long at, Lane lane, String endpoint, Delivery delivery) {
        if (at < committed || endpoint.isBlank()) throw new IllegalArgumentException("late or anonymous command");
        if (queue.size() >= limit) throw new Limit("queue", at, endpoint);
        int round = 0;
        if (running != null && running.tick() == at)
            round = running.turn() + (lane.compareTo(running.lane()) < 0 ? 1 : 0);
        insertions = Math.incrementExact(insertions);
        queue.add(new Entry(at, round, lane, endpoint, insertions, running == null ? 0 : running.sequence(),
                Objects.requireNonNull(delivery)));
        peak = Math.max(peak, queue.size());
    }

    /** Continues a yielded calculation: in this tick while its grant lasts, otherwise in the next one. */
    void resume(String calculation, Delivery delivery) {
        long tick = dispatch().tick();
        var used = resumed.computeIfAbsent(calculation, ignored -> new long[] {-1, 0});
        if (used[0] != tick) { used[0] = tick; used[1] = 0; }
        post(++used[1] < slices ? tick : tick + 1, Lane.CONTINUATION, calculation, delivery);
    }

    void skipEmptyUntil(long target) {
        if (running != null || target <= committed || target > due())
            throw new IllegalArgumentException("skipped a runnable command");
        committed = target;
    }

    int closeTurn(long tick, int maxCommands) {
        if (running != null || tick != committed || maxCommands < 1)
            throw new IllegalArgumentException("tick owner may only drain its current turn");
        int sent = 0;
        while (due() == tick) {
            if (sent == maxCommands) throw new Limit("same-tick work", tick, queue.element().endpoint());
            running = queue.remove();
            try { running.effect().run(); }
            finally { running = null; }
            sent++;
        }
        committed = Math.incrementExact(committed);
        return sent;
    }

    static final class Limit extends IllegalStateException {
        Limit(String reason, long tick, String key) { super(reason + " at " + tick + " for " + key); }
    }
}
