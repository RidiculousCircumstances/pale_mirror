package io.farfrontier.palemirror.frontier.v3.model.navigation;

import java.util.*;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import io.farfrontier.palemirror.frontier.v3.kernel.SharedPreparationLease;
import java.util.function.BooleanSupplier;
import java.util.function.IntFunction;

/** Shared versioned connectivity and travel witnesses. Evicting a temporary
 * terrain build never discards the compiled paths used by COLD/HOT or estimates. */
final class PedestrianRegionTopologyCache {
    private static final int MAX_ENTRIES = 16_384, MAX_BUILDERS = 64;
    private static final long MAX_BYTES = 64L << 20;
    record Key(Object scope, PedestrianRegionCache.RegionalKey region) { }
    private final LinkedHashMap<Key, PedestrianRegion> completed = new LinkedHashMap<>(16, .75f, true);
    private final LinkedHashMap<Key, Entry> building = new LinkedHashMap<>(16, .75f, true);
    // Active search cursors/goal fields may still own an image after strong
    // eviction. Reuse that exact immutable image without pinning another byte.
    // Bounded strong keys are removed on collection/retirement, like the
    // detailed-region cache; a collected value simply takes the normal build path.
    private final Cache<Key, PedestrianRegion> recentEvictions;
    private final java.util.concurrent.atomic.LongAdder busyLookups = new java.util.concurrent.atomic.LongAdder();
    private final int maximumEntries;
    private final long maximumBytes;
    private long retainedBytes, hits, builds, evictions, helpSlices, weakHits;
    PedestrianRegionTopologyCache() { this(MAX_ENTRIES, MAX_BYTES); }
    PedestrianRegionTopologyCache(int maximumEntries, long maximumBytes) {
        if (maximumEntries <= 0 || maximumBytes <= 0) throw new IllegalArgumentException("positive topology retention required");
        this.maximumEntries = maximumEntries; this.maximumBytes = maximumBytes;
        recentEvictions = CacheBuilder.newBuilder().maximumSize(maximumEntries).weakValues().build();
    }
    synchronized PedestrianRegion completed(Key key) {
        var image = completed.get(key);
        if (image == null) {
            image = recentEvictions.getIfPresent(key);
            if (image != null) weakHits++;
        }
        return image;
    }
    private final class Entry {
        final SharedPreparationLease lock = new SharedPreparationLease();
        final PedestrianRegionTopology.Build build;
        Entry(PedestrianRegion graph) { build = new PedestrianRegionTopology.Build(graph); }
        PedestrianRegionCache.Lookup advance(int budget, BooleanSupplier mayContinue) {
            if (!lock.tryAcquire()) { busyLookups.increment(); throw lock.pending(); }
            try {
                int spent = build.advance(budget, mayContinue);
                return new PedestrianRegionCache.Lookup(build.result(), spent, false);
            } finally { lock.release(); }
        }
    }
    PedestrianRegionCache.Lookup lookup(Key key, int budget, BooleanSupplier mayContinue,
            IntFunction<PedestrianRegionCache.Lookup> detailed) {
        if (budget <= 0) return new PedestrianRegionCache.Lookup(null, 0, false);
        Entry entry;
        Map.Entry<Key, Entry> help;
        synchronized (this) {
            var summary = completed(key);
            if (summary != null) { hits++; return new PedestrianRegionCache.Lookup(summary, 1, false); }
            entry = building.get(key);
            help = entry == null && building.size() >= MAX_BUILDERS ? building.firstEntry() : null;
        }
        if (help != null) return help(help, budget, mayContinue);
        int spent = 0;
        if (entry == null) {
            var graph = detailed.apply(budget); spent = graph.work();
            if (graph.region() == null || graph.limited()) return graph;
            if (graph.region().certifiedPlane()) return graph; // Already analytical; no cell graph to pin.
            if (graph.region().compiled()) {
                // Individual first-edge policy is a bounded overlay on a shared
                // compiled image, not another geometry/adjacency projection.
                synchronized (this) {
                    var prior = completed(key);
                    if (prior == null) {
                        completed.put(key, graph.region()); retainedBytes += weight(graph.region()); builds++; trim();
                    }
                    return new PedestrianRegionCache.Lookup(prior == null ? graph.region() : prior, spent, false);
                }
            }
            if (spent == budget || !mayContinue.getAsBoolean()) return new PedestrianRegionCache.Lookup(null, spent, false);
            synchronized (this) {
                var summary = completed(key);
                if (summary != null) { hits++; return new PedestrianRegionCache.Lookup(summary, spent, false); }
                entry = building.get(key);
                if (entry == null) {
                    if (building.size() >= MAX_BUILDERS) help = building.firstEntry();
                    else { entry = new Entry(graph.region()); building.put(key, entry); builds++; }
                }
            }
            if (help != null) return help(help, budget - spent, mayContinue, spent);
        }
        var result = entry.advance(budget - spent, mayContinue);
        publish(key, entry, result.region());
        return new PedestrianRegionCache.Lookup(result.region(), spent + result.work(), false);
    }
    private PedestrianRegionCache.Lookup help(Map.Entry<Key, Entry> oldest, int budget, BooleanSupplier mayContinue) {
        return help(oldest, budget, mayContinue, 0);
    }
    private PedestrianRegionCache.Lookup help(Map.Entry<Key, Entry> oldest, int budget, BooleanSupplier mayContinue, int spent) {
        // Projection reads only its retained immutable graph. Any caller can
        // finish it within its own slice, even if the original query withdrew.
        // Never discard live partial progress or wait for its consumer to poll.
        var result = oldest.getValue().advance(budget, mayContinue);
        publish(oldest.getKey(), oldest.getValue(), result.region());
        synchronized (this) { helpSlices++; }
        return new PedestrianRegionCache.Lookup(null, spent + result.work(), false);
    }
    private void publish(Key key, Entry entry, PedestrianRegion result) {
        if (result != null) synchronized (this) {
            // A retired scope/clear cannot be republished by its old producer.
            if (building.remove(key, entry)) {
                completed.put(key, result); retainedBytes += weight(result); trim();
            }
        }
    }
    private static long weight(PedestrianRegion region) { return region.routingSummaryBytes() + 128; }
    private void trim() {
        while (completed.size() > maximumEntries || retainedBytes > maximumBytes) {
            var oldest = completed.pollFirstEntry(); retainedBytes -= weight(oldest.getValue()); evictions++;
            recentEvictions.put(oldest.getKey(), oldest.getValue());
        }
    }
    synchronized void forget(Object scope) {
        for (var entries = completed.entrySet().iterator(); entries.hasNext();) {
            var entry = entries.next();
            if (entry.getKey().scope().equals(scope)) { retainedBytes -= weight(entry.getValue()); entries.remove(); }
        }
        building.keySet().removeIf(key -> key.scope().equals(scope));
        recentEvictions.asMap().keySet().removeIf(key -> key.scope().equals(scope));
    }
    synchronized void clear() {
        completed.clear(); building.clear(); recentEvictions.invalidateAll();
        retainedBytes = hits = builds = evictions = helpSlices = weakHits = 0; busyLookups.reset();
    }
    synchronized Map<String, Long> diagnostic() {
        var result = new LinkedHashMap<String, Long>();
        result.put("entries", (long) completed.size()); result.put("builders", (long) building.size());
        result.put("retainedBytes", retainedBytes); result.put("hits", hits); result.put("builds", builds);
        result.put("evictions", evictions); result.put("helpSlices", helpSlices); result.put("maximumBytes", maximumBytes);
        result.put("weakHits", weakHits); result.put("weakEntries", recentEvictions.size());
        result.put("topologyBusyLookups", busyLookups.sum());
        return Map.copyOf(result);
    }
}
