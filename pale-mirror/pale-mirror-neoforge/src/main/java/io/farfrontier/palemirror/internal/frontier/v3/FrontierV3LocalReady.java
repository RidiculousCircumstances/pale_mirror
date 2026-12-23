package io.farfrontier.palemirror.internal.frontier.v3;

import java.util.*;
import java.util.function.Function;
import java.util.function.Supplier;

/** Server-thread routing of acknowledged-later signals. Only areas with a
 * retained local signal are in the active map. FIFO across areas is retained
 * until the separate service-order change. */
final class FrontierV3LocalReady<Key, Area> {
    private static final int MAX_ROUTE_BATCH = 64;
    private record Routed<Key>(long order, FrontierV3ReadySignalQueue.Signal<Key> signal) { }
    private final Map<Area, ArrayDeque<Routed<Key>>> local = new HashMap<>();
    private final NavigableMap<Long, Area> heads = new TreeMap<>();
    private long sequence;
    private int retained;

    void routeBatch(Supplier<FrontierV3ReadySignalQueue.Signal<Key>> ingress, Function<Key, Area> area) {
        for (int i = 0; i < MAX_ROUTE_BATCH; i++) {
            var signal = ingress.get();
            if (signal == null) break;
            Area owner = Objects.requireNonNull(area.apply(signal.key()), "unregistered economic signal");
            sequence = Math.incrementExact(sequence);
            var queue = local.computeIfAbsent(owner, ignored -> new ArrayDeque<>());
            if (queue.isEmpty()) heads.put(sequence, owner);
            queue.addLast(new Routed<>(sequence, signal));
            retained++;
        }
    }
    FrontierV3ReadySignalQueue.Signal<Key> pollFirst(Supplier<FrontierV3ReadySignalQueue.Signal<Key>> ingress, Function<Key, Area> area) {
        if (local.isEmpty()) routeBatch(ingress, area);
        var first = heads.firstEntry();
        return first == null ? null : poll(first.getValue());
    }
    FrontierV3ReadySignalQueue.Signal<Key> poll(Area area) {
        var queue = local.get(area);
        if (queue == null) return null;
        var entry = queue.removeFirst();
        heads.remove(entry.order());
        retained--;
        if (queue.isEmpty()) local.remove(area);
        else heads.put(queue.getFirst().order(), area);
        return entry.signal();
    }
    boolean ready(Area area) { return local.containsKey(area); }
    Set<Area> activeAreas() { return Set.copyOf(local.keySet()); }
    int size() { return retained; }
}
