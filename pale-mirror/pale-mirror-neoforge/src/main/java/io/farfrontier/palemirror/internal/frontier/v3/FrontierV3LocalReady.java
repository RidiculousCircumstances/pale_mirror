package io.farfrontier.palemirror.internal.frontier.v3;

import java.util.*;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/** Server-thread routing of acknowledged-later signals. Only areas with a
 * retained local signal are in the active map. The scheduler owns area order;
 * each area's own ingress order is preserved. */
final class FrontierV3LocalReady<Key, Area> {
    static final int MAX_ROUTE_BATCH = 64;
    private final Map<Area, ArrayDeque<FrontierV3ReadySignalQueue.Signal<Key>>> local = new HashMap<>();
    private int retained;

    int routeBatch(Supplier<FrontierV3ReadySignalQueue.Signal<Key>> ingress, Function<Key, Area> area,
            Consumer<Area> activate, int remaining) {
        int moved = 0;
        while (moved < Math.min(MAX_ROUTE_BATCH, remaining)) {
            var signal = ingress.get();
            if (signal == null) break;
            Area owner = Objects.requireNonNull(area.apply(signal.key()), "unregistered economic signal");
            var queue = local.computeIfAbsent(owner, ignored -> new ArrayDeque<>());
            if (queue.isEmpty()) activate.accept(owner);
            queue.addLast(signal);
            retained++; moved++;
        }
        return moved;
    }
    FrontierV3ReadySignalQueue.Signal<Key> poll(Area area) {
        var queue = local.get(area);
        if (queue == null) return null;
        var signal = queue.removeFirst();
        retained--;
        if (queue.isEmpty()) local.remove(area);
        return signal;
    }
    boolean ready(Area area) { return local.containsKey(area); }
    Set<Area> activeAreas() { return Set.copyOf(local.keySet()); }
    int size() { return retained; }
}
