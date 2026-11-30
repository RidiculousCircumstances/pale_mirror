package io.farfrontier.palemirror.frontier.v3.model.navigation;

import java.util.*;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BooleanSupplier;
import java.util.function.IntFunction;

/** Shared versioned cold topology. Cell graph eviction does not erase the
 * component/portal facts already built for regional estimates. */
final class PedestrianRegionTopologyCache {
    private static final int MAX_ENTRIES = 16_384, MAX_BUILDERS = 64;
    private static final long MAX_BYTES = 64L << 20;
    record Key(Object scope, PedestrianRegionCache.RegionalKey region) { }
    private final LinkedHashMap<Key, PedestrianRegion> completed = new LinkedHashMap<>(16, .75f, true);
    private final LinkedHashMap<Key, Entry> building = new LinkedHashMap<>(16, .75f, true);
    private long retainedBytes, hits, builds, evictions, partialEvictions;
    private static final class Entry {
        final ReentrantLock lock = new ReentrantLock();
        final PedestrianRegionTopology.Build build;
        Entry(PedestrianRegion graph) { build = new PedestrianRegionTopology.Build(graph); }
        PedestrianRegionCache.Lookup advance(int budget, BooleanSupplier mayContinue) {
            if (!lock.tryLock()) return new PedestrianRegionCache.Lookup(null, 1, false);
            try {
                int spent = build.advance(budget, mayContinue);
                return new PedestrianRegionCache.Lookup(build.result(), spent, false);
            } finally { lock.unlock(); }
        }
    }
    PedestrianRegionCache.Lookup lookup(Key key, int budget, BooleanSupplier mayContinue,
            IntFunction<PedestrianRegionCache.Lookup> detailed) {
        if (budget <= 0) return new PedestrianRegionCache.Lookup(null, 0, false);
        Entry entry;
        synchronized (this) {
            var summary = completed.get(key);
            if (summary != null) { hits++; return new PedestrianRegionCache.Lookup(summary, 1, false); }
            entry = building.get(key);
        }
        int spent = 0;
        if (entry == null) {
            var graph = detailed.apply(budget); spent = graph.work();
            if (graph.region() == null || graph.limited()) return graph;
            if (graph.region().certifiedPlane()) return graph; // Already analytical; no cell graph to pin.
            if (spent == budget || !mayContinue.getAsBoolean()) return new PedestrianRegionCache.Lookup(null, spent, false);
            synchronized (this) {
                var summary = completed.get(key);
                if (summary != null) { hits++; return new PedestrianRegionCache.Lookup(summary, spent, false); }
                entry = building.get(key);
                if (entry == null) {
                    // A withdrawn query may never poll its derived projection
                    // again. Bound these builders without permanently closing
                    // admission behind abandoned work; cell graphs and route
                    // cursors retain their independent existing ownership.
                    if (building.size() == MAX_BUILDERS) { building.pollFirstEntry(); partialEvictions++; }
                    entry = new Entry(graph.region()); building.put(key, entry); builds++;
                }
            }
        }
        var result = entry.advance(budget - spent, mayContinue);
        if (result.region() != null) synchronized (this) {
            // A retired scope/clear cannot be republished by its old producer.
            if (building.remove(key, entry)) {
                completed.put(key, result.region()); retainedBytes += weight(result.region()); trim();
            }
        }
        return new PedestrianRegionCache.Lookup(result.region(), spent + result.work(), false);
    }
    private static long weight(PedestrianRegion region) { return region.routingSummaryBytes() + 128; }
    private void trim() {
        while (completed.size() > MAX_ENTRIES || retainedBytes > MAX_BYTES) {
            var oldest = completed.pollFirstEntry(); retainedBytes -= weight(oldest.getValue()); evictions++;
        }
    }
    synchronized void forget(Object scope) {
        for (var entries = completed.entrySet().iterator(); entries.hasNext();) {
            var entry = entries.next();
            if (entry.getKey().scope().equals(scope)) { retainedBytes -= weight(entry.getValue()); entries.remove(); }
        }
        building.keySet().removeIf(key -> key.scope().equals(scope));
    }
    synchronized void clear() { completed.clear(); building.clear(); retainedBytes = hits = builds = evictions = partialEvictions = 0; }
    synchronized Map<String, Long> diagnostic() {
        return Map.of("entries", (long) completed.size(), "builders", (long) building.size(), "retainedBytes", retainedBytes,
                "hits", hits, "builds", builds, "evictions", evictions, "partialEvictions", partialEvictions, "maximumBytes", MAX_BYTES);
    }
}
