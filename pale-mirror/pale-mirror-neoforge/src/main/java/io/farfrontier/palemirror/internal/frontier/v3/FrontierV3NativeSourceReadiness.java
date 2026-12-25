package io.farfrontier.palemirror.internal.frontier.v3;

import java.util.*;
import java.util.function.Predicate;
import net.minecraft.world.level.ChunkPos;

/** Ephemeral notifications for admitted native footprints, not source authority.
 * Load events may precede FULL. Only pending columns are rechecked on native
 * turns; callers still validate their current operation and source preimage. */
final class FrontierV3NativeSourceReadiness {
    private record Waiting(Set<ChunkPos> remaining, Runnable ready) { }
    private final Map<Object, Waiting> waiting = new HashMap<>();
    private final LinkedHashMap<ChunkPos, Set<Object>> columns = new LinkedHashMap<>();

    void await(Object key, Set<ChunkPos> missing, Runnable ready) {
        var retained = waiting.get(key);
        if (retained != null && retained.remaining().equals(missing)) {
            waiting.put(key, new Waiting(retained.remaining(), Objects.requireNonNull(ready)));
            return;
        }
        cancel(key);
        if (missing.isEmpty()) return;
        waiting.put(key, new Waiting(new HashSet<>(missing), Objects.requireNonNull(ready)));
        missing.forEach(column -> columns.computeIfAbsent(column, ignored -> new HashSet<>()).add(key));
    }

    void cancel(Object key) {
        var prior = waiting.remove(key);
        if (prior == null) return;
        for (var column : prior.remaining()) {
            var clients = columns.get(column);
            if (clients != null && clients.remove(key) && clients.isEmpty()) columns.remove(column);
        }
    }

    void advance(Predicate<ChunkPos> full, FrontierV3PhysicalTransitionBudget budget) {
        int available = columns.size();
        while (available-- > 0 && !columns.isEmpty() && budget.tryStart()) {
            var iterator = columns.entrySet().iterator();
            var entry = iterator.next(); iterator.remove();
            if (!full.test(entry.getKey())) {
                columns.put(entry.getKey(), entry.getValue());
                continue;
            }
            var ready = new ArrayList<Runnable>();
            for (var key : entry.getValue()) {
                var client = waiting.get(key);
                if (client != null && client.remaining().remove(entry.getKey()) && client.remaining().isEmpty()) {
                    waiting.remove(key);
                    ready.add(client.ready());
                }
            }
            ready.forEach(Runnable::run);
        }
    }

    int pendingColumns() { return columns.size(); }
    void clear() { waiting.clear(); columns.clear(); }
}
