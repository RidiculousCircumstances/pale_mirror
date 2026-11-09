package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import java.util.function.LongFunction;
import java.util.function.LongUnaryOperator;

/** Ephemeral work queue, never a physical receipt. Settled facts leave; revisions re-enter locally. */
final class FrontierV3PendingProjection {
    private static final class Slice {
        List<WorksiteBlock> version = List.of();
        List<WorksiteBlock> desired = List.of();
        final Map<BlockPosition, WorksiteBlock> cells = new HashMap<>();
        final LinkedHashMap<BlockPosition, WorksiteBlock> pending = new LinkedHashMap<>();
        Object availability;
        void refresh() {
            var next = desired;
            if (version == next) return;
            var retained = new HashSet<BlockPosition>();
            for (var block : next) {
                retained.add(block.position());
                if (!block.equals(cells.put(block.position(), block))) pending.put(block.position(), block);
            }
            cells.keySet().retainAll(retained); pending.keySet().retainAll(retained); version = next;
        }
    }
    private final LinkedHashMap<Long, Slice> slices = new LinkedHashMap<>();
    private Map<Long, List<WorksiteBlock>> version;
    private boolean priorityTurn;
    private Long focus;
    void update(Map<Long, List<WorksiteBlock>> current) {
        if (version == current) return;
        slices.keySet().retainAll(current.keySet());
        // Retain immutable declarations without building per-cell queues for unloaded chunks.
        current.forEach((key, cells) -> slices.computeIfAbsent(key, ignored -> new Slice()).desired = cells);
        version = current;
    }
    void invalidate(long chunk, BlockPosition position) {
        var slice = slices.get(chunk);
        if (slice != null) {
            slice.refresh();
            if (slice.cells.containsKey(position)) slice.pending.put(position, slice.cells.get(position));
        }
    }
    void complete(long chunk, WorksiteBlock block) {
        var slice = slices.get(chunk);
        if (slice != null) { slice.refresh(); slice.pending.remove(block.position(), block); }
    }
    int pending(long chunk) {
        var slice = slices.get(chunk);
        if (slice == null) return 0;
        slice.refresh(); return slice.pending.size();
    }
    /** A bounded offer; only consuming a probe advances cell/chunk fairness. */
    Iterator<WorksiteBlock> batch(LongFunction<Object> availability, LongUnaryOperator priority, int limit) {
        return batch(availability, priority, limit, java.util.Set.of());
    }
    /** In-flight preparation owns its cells until completion; it does not hide chunk availability. */
    Iterator<WorksiteBlock> batch(LongFunction<Object> availability, LongUnaryOperator priority, int limit,
            java.util.Set<BlockPosition> preparing) {
        if (limit < 1) throw new IllegalArgumentException("positive projection budget required");
        for (var entry : slices.entrySet()) {
            var slice = entry.getValue(); var token = availability.apply(entry.getKey());
            if (token != null) slice.refresh();
            if (!Objects.equals(token, slice.availability)) {
                slice.availability = token;
                if (token != null) for (var block : slice.version) slice.pending.put(block.position(), block);
            }
        }
        boolean preferred = !priorityTurn;
        var keys = new ArrayList<>(slices.keySet());
        if (focus != null && (!slices.containsKey(focus) || slices.get(focus).pending.isEmpty()
                || slices.get(focus).availability == null || priority.applyAsLong(focus) == Long.MAX_VALUE)) focus = null;
        var nearest = keys.stream().filter(key -> priority.applyAsLong(key) != Long.MAX_VALUE
                && slices.get(key).availability != null && !slices.get(key).pending.isEmpty())
                .min(Comparator.comparingLong(priority::applyAsLong)).orElse(null);
        if (focus == null || nearest != null && priority.applyAsLong(nearest) < priority.applyAsLong(focus)) focus = nearest;
        if (preferred) keys.sort(Comparator.<Long>comparingInt(key -> key.equals(focus) ? 0 : 1)
                .thenComparingLong(priority::applyAsLong));
        record Probe(long chunk, WorksiteBlock block) { }
        var result = new ArrayList<Probe>();
        for (long key : keys) {
            var slice = slices.get(key);
            if (slice.availability == null || slice.pending.isEmpty()) continue;
            var chosen = slice.pending.values().stream().filter(block -> !preparing.contains(block.position()))
                    .limit(limit - result.size()).toList();
            for (var block : chosen) result.add(new Probe(key, block));
            if (result.size() == limit) break;
        }
        return new Iterator<>() {
            private int next;
            private boolean started;
            @Override public boolean hasNext() {
                while (next < result.size()) {
                    var probe = result.get(next); var slice = slices.get(probe.chunk());
                    if (slice != null && slice.availability != null
                            && probe.block().equals(slice.pending.get(probe.block().position()))) return true;
                    next++; // A completion/removal/revision since the offer is never revived.
                }
                return false;
            }
            @Override public WorksiteBlock next() {
                if (!hasNext()) throw new NoSuchElementException();
                var probe = result.get(next++); var slice = slices.get(probe.chunk());
                if (!started) { priorityTurn = preferred; started = true; }
                // The consumer checks its time/write allowance BEFORE next(). An
                // offered but unconsumed suffix retains its place across that yield.
                slice.pending.remove(probe.block().position());
                slice.pending.put(probe.block().position(), probe.block());
                slices.remove(probe.chunk()); slices.put(probe.chunk(), slice);
                return probe.block();
            }
        };
    }
}
