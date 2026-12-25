package io.farfrontier.palemirror.internal.frontier.v3;

import java.util.*;
import java.util.function.*;

/** Disposable readiness hints, never action authority. Workers enqueue; only the host executes.
 * The same bounded allowance covers native ticks and completion callbacks. Refused work stays
 * with its exact owner, and recovery remains in the canonical/native journals. */
final class FrontierV3ResponsiveWork {
    static final int MAX_PENDING = 256, MAX_PER_TICK = 32;
    private final LinkedHashMap<Object, BooleanSupplier> pending = new LinkedHashMap<>();
    private boolean closed;
    private long tick = Long.MIN_VALUE, spent;
    private int used;

    synchronized boolean offer(Object key, BooleanSupplier work) {
        Objects.requireNonNull(key); Objects.requireNonNull(work);
        if (closed || pending.containsKey(key) || pending.size() >= MAX_PENDING) return false;
        pending.put(key, work); return true;
    }
    synchronized int size() { return pending.size(); }
    synchronized void close() { closed = true; pending.clear(); }

    void drain(long nativeTick, long allowanceNanos, LongSupplier clock, BooleanSupplier admitted) {
        if (tick != nativeTick) { tick = nativeTick; spent = 0; used = 0; }
        int candidates = Math.min(size(), MAX_PER_TICK - used);
        for (int i = 0; i < candidates && (used == 0 || spent < allowanceNanos); i++) {
            if (!admitted.getAsBoolean()) return;
            Object key; BooleanSupplier work;
            synchronized (this) {
                if (closed || pending.isEmpty()) return;
                var first = pending.entrySet().iterator();
                var entry = first.next(); key = entry.getKey(); work = entry.getValue(); first.remove();
            }
            long start = clock.getAsLong(); used++;
            boolean finished = work.getAsBoolean();
            spent += Math.max(0, clock.getAsLong() - start);
            if (!finished) offer(key, work);
        }
    }
}
