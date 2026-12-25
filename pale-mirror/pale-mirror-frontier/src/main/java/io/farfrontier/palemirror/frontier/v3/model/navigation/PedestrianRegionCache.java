package io.farfrontier.palemirror.frontier.v3.model.navigation;

import java.util.*;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;

/** Bounded reusable layered regions, including cooperative construction; no world/task authority. */
final class PedestrianRegionCache {
    private static final int MAX_REGIONS = 2_048, MAX_SURFACES = MAX_REGIONS * PedestrianRegion.CELLS;
    private static final int MAX_BUILDERS = 64;
    private final java.util.concurrent.atomic.LongAdder busyLookups = new java.util.concurrent.atomic.LongAdder();
    private final PedestrianBoundaryCache boundaries = new PedestrianBoundaryCache();
    final PedestrianSectorCache sectors = new PedestrianSectorCache(this);
    final PedestrianReachability reachability = new PedestrianReachability();
    final PedestrianRegionFrontiers frontiers = new PedestrianRegionFrontiers();
    private final PedestrianGoalFields goalFields = new PedestrianGoalFields();
    private final PedestrianRegionTopologyCache topologies = new PedestrianRegionTopologyCache();
    private final java.util.concurrent.atomic.LongAdder closedBoundarySkips = new java.util.concurrent.atomic.LongAdder();
    private final java.util.concurrent.atomic.LongAdder componentCrossings = new java.util.concurrent.atomic.LongAdder();
    void closedBoundarySkipped() { closedBoundarySkips.increment(); }
    void componentCrossingUsed() { componentCrossings.increment(); }
    private final java.util.concurrent.atomic.LongAdder localGraphEdges = new java.util.concurrent.atomic.LongAdder();
    private final java.util.concurrent.atomic.LongAdder localGeometryEdges = new java.util.concurrent.atomic.LongAdder();
    private final java.util.concurrent.atomic.LongAdder localDepartureEdges = new java.util.concurrent.atomic.LongAdder();
    private final java.util.concurrent.atomic.LongAdder compiledRefinements = new java.util.concurrent.atomic.LongAdder();
    private final java.util.concurrent.atomic.LongAdder departureBuilds = new java.util.concurrent.atomic.LongAdder();
    void localGraphEdge() { localGraphEdges.increment(); }
    void localGeometryEdge() { localGeometryEdges.increment(); }
    void localDepartureEdge() { localDepartureEdges.increment(); }
    // A complete finite component can reject many start/contact variants. Keep
    // only positive closure proofs: a probe stopped by its budget or missing
    // geometry is never a negative-connectivity fact. Each probe has <=1024 nodes.
    record ClosedComponent(Set<io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor> vertices,
                           boolean reverse, PedestrianRegionDependencies dependencies) { }
    private final ArrayDeque<ClosedComponent> closedComponents = new ArrayDeque<>();
    synchronized void rememberClosedComponent(PedestrianLocalSearch probe, PedestrianRegionDependencies dependencies) {
        if (!probe.disconnected()) return;
        var proof = new ClosedComponent(probe.reached(), probe.reverseEdges(), dependencies);
        if (closedComponents.size() == 64) closedComponents.removeFirst();
        closedComponents.addLast(proof);
    }
    synchronized Optional<ClosedComponent> blockingComponent(PedestrianRouteGeometry geometry,
            io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor start,
            List<io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor> targets) {
        for (var proof : closedComponents) {
            boolean blocks = proof.reverse()
                    ? !proof.vertices().contains(start) && targets.stream().allMatch(proof.vertices()::contains)
                    : proof.vertices().contains(start) && targets.stream().noneMatch(proof.vertices()::contains);
            if (blocks && proof.dependencies().matches(geometry)) return Optional.of(proof);
        }
        return Optional.empty();
    }
    private long lookups, buildsStarted, evictions, certifiedPlanes, layeredGraphs;
    private long completedHits, layeredCacheMisses, newVersionMisses, recentEvictedRebuilds, weakGraphHits;
    // Four strong-cache turnovers of metadata can still name graphs held by
    // other admitted searches. Values remain weak: this adds no graph pin or
    // strong surface capacity, and retired scope cleanup severs every key.
    private static final int MAX_RECENT_EVICTIONS = MAX_REGIONS * 4;
    private record Evicted(Object bucket, Object key) { }
    // Share completed graphs still held by admitted searches after strong-cache
    // eviction. Weak references add no strong graph retention; exact keys and the
    // bounded directory keep the ordinary version/retirement boundary intact.
    private final Cache<Evicted, PedestrianRegion> recentEvictions = CacheBuilder.newBuilder()
            .maximumSize(MAX_RECENT_EVICTIONS).weakValues().build();
    /** Approximate reuse policy, never geometry evidence. A hash collision may
     * promote a rebuilt graph but cannot return an old graph or permit movement.
     * Cleared weak values must release their heavy exact revision keys. */
    private record EvictionHint(Object bucket, PedestrianRegion.Tile tile,
            io.farfrontier.palemirror.frontier.v3.model.WorldBounds bounds, int versionHash) { }
    private final Cache<EvictionHint, Boolean> recentDemand = CacheBuilder.newBuilder()
            .maximumSize(MAX_RECENT_EVICTIONS).build();
    private static EvictionHint hint(Object bucket, Object key, PedestrianRegion.Tile tile) {
        return key instanceof RegionalKey regional
                ? new EvictionHint(bucket, tile, regional.bounds(), 31 * System.identityHashCode(regional.baseline()) + Objects.hashCode(regional.revision()))
                : new EvictionHint(bucket, tile, null, Objects.hashCode(key));
    }
    private final Map<PedestrianRouteGeometry, Bucket<PedestrianRegion.Tile>> views = new WeakHashMap<>();
    record RegionalKey(PedestrianRegion.Tile tile, Object baseline, Object revision, io.farfrontier.palemirror.frontier.v3.model.WorldBounds bounds) {
        @Override public int hashCode() { return 31 * tile.hashCode() + bounds.hashCode(); }
        @Override public boolean equals(Object other) {
            return this == other || other instanceof RegionalKey value && baseline == value.baseline
                    && tile.equals(value.tile) && bounds.equals(value.bounds) && Objects.equals(revision, value.revision);
        }
    }
    // Reconstructible terrain/profile value keys must not disappear while an equal
    // current view is in use. Scope and every graph queue remain explicitly bounded.
    private final Map<Object, Bucket<RegionalKey>> scoped = new LinkedHashMap<>(16, 0.75f, true);
    // One-use surveys enter probation. Completed hits and exact repeat demand
    // after eviction prove reuse; cooperative polls of one builder do not. Each half can borrow unused capacity,
    // while the reused half cannot pin all graph slots against new geography.
    private final LinkedHashSet<Entry> probation = new LinkedHashSet<>(), reused = new LinkedHashSet<>(), building = new LinkedHashSet<>();
    private int slots, reusedSlots;
    private final Set<Bucket<PedestrianRegion.Tile>> unversionedBuckets = new HashSet<>();
    private final class Entry {
        private final io.farfrontier.palemirror.frontier.v3.kernel.SharedPreparationLease builderLock = new io.farfrontier.palemirror.frontier.v3.kernel.SharedPreparationLease();
        private PedestrianRouteGeometry initialGeometry;
        private final PedestrianRegion.Tile tile;
        private final Bucket<?> bucket;
        private final Object key;
        private PedestrianRegionBuild build;
        private PedestrianDepartureTopology.Build departureBuild;
        private volatile PedestrianRegion region;
        private volatile boolean limited;
        // A worker publishes the allocated capacity after a slice. Its private
        // growth between slices is bounded by MAX_SURFACES and the worker pool.
        private volatile int buildingSize = PedestrianRegion.CELLS;
        private int accountedSize = PedestrianRegion.CELLS;
        private boolean accountedBuilding = true;
        private boolean countedCompletion, reuseObserved;
        Entry(PedestrianRouteGeometry geometry, PedestrianRegion.Tile tile, Bucket<?> bucket, Object key) {
            initialGeometry = geometry; this.tile = tile; this.bucket = bucket; this.key = key;
        }
        Lookup advance(int budget, java.util.function.BooleanSupplier mayContinue) {
            if (region != null || limited) return new Lookup(region, 1, limited);
            if (!builderLock.tryAcquire()) { busyLookups.increment(); throw builderLock.pending(); }
            try {
                if (region != null || limited) return new Lookup(region, 1, limited);
                if (build == null && departureBuild == null) {
                    if (initialGeometry.regionalRevision().isPresent() && initialGeometry.sharedGeometry() != initialGeometry
                            && initialGeometry.departureSupport().filter(at -> PedestrianRegion.Tile.at(at).equals(tile)).isPresent())
                        { departureBuilds.increment(); departureBuild = new PedestrianDepartureTopology.Build(PedestrianRegionCache.this, initialGeometry, tile); }
                    else build = new PedestrianRegionBuild(initialGeometry, tile, OptionalInt.empty());
                    initialGeometry = null;
                }
                int work;
                if (departureBuild != null) {
                    work = departureBuild.advance(budget, mayContinue); buildingSize = departureBuild.surfaceCapacity();
                    region = departureBuild.result(); limited = departureBuild.limited();
                } else {
                    work = build.advance(budget, mayContinue); buildingSize = build.surfaceCapacity();
                    region = build.result(); limited = build.limited();
                }
                if (region != null || limited) { build = null; departureBuild = null; }
                return new Lookup(region, work, limited);
            } finally { builderLock.release(); }
        }
    }
    /** Key lookup and tile counts share the entry's lifetime with the bounded retention queues. */
    private final class Bucket<K> {
        private final Map<K, Entry> entries = new LinkedHashMap<>();
        private final Map<PedestrianRegion.Tile, Integer> tiles = new HashMap<>();
        private int slots, builders;
        private volatile boolean retired;
        Entry acquire(K key, PedestrianRouteGeometry geometry, PedestrianRegion.Tile tile) {
            var entry = new Entry(geometry, tile, this, key); entries.put(key, entry);
            tiles.merge(tile, 1, Integer::sum); slots += entry.accountedSize; builders++;
            return entry;
        }
        void remove(Entry entry) {
            if (!entries.remove(entry.key, entry)) throw new IllegalStateException("region cache eviction lost its counted entry");
            slots -= entry.accountedSize; if (entry.accountedBuilding) builders--;
            int versions = tiles.get(entry.tile);
            if (versions == 1) tiles.remove(entry.tile); else tiles.put(entry.tile, versions - 1);
        }
    }
    record Lookup(PedestrianRegion region, int work, boolean limited) { }
    private static PedestrianRegionTopologyCache.Key topologyKey(PedestrianRouteGeometry geometry, PedestrianRegion.Tile tile) {
        var revision = geometry.regionalRevision().orElseThrow();
        return new PedestrianRegionTopologyCache.Key(revision.geometryScope(),
                new RegionalKey(tile, revision.baseline(), revision.at(tile.x(), tile.z()), geometry.bounds()));
    }
    Lookup topology(PedestrianRouteGeometry geometry, PedestrianRegion.Tile tile, int budget,
            java.util.function.BooleanSupplier mayContinue) {
        return topologies.lookup(topologyKey(geometry, tile), budget, mayContinue, remaining -> region(geometry, tile, remaining, mayContinue));
    }
    Lookup region(PedestrianRouteGeometry geometry, PedestrianRegion.Tile tile, int budget) {
        return region(geometry, tile, budget, () -> true);
    }
    Lookup region(PedestrianRouteGeometry geometry, PedestrianRegion.Tile tile, int budget,
            java.util.function.BooleanSupplier mayContinue) {
        if (budget <= 0) return new Lookup(null, 0, false);
        if (geometry.regionalRevision().isPresent()) {
            var compiled = topologies.completed(topologyKey(geometry, tile));
            if (compiled != null) {
                synchronized (this) { lookups++; completedHits++; }
                return new Lookup(compiled, 1, false);
            }
            var revision = geometry.regionalRevision().orElseThrow();
            var regions = regionalScope(revision);
            var key = new RegionalKey(tile, revision.baseline(), revision.at(tile.x(), tile.z()), geometry.bounds());
            return advance(regions, key, geometry, tile, budget, mayContinue);
        } else {
            var regions = viewScope(geometry);
            return advance(regions, tile, geometry, tile, budget, mayContinue);
        }
    }
    PedestrianRegion.Refinement refine(PedestrianRouteGeometry geometry, PedestrianRegion region,
                                       io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor from,
                                       io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor to) {
        if (region.compiled()) compiledRefinements.increment();
        return region.certifiedPlane() || from.equals(to) ? region.refine(from, to)
                : region.refine(from, to, goalFields.acquire(geometry, region, to));
    }
    /** Pure warm-field lookup. No terrain reads, graph construction or queue acquisition. */
    synchronized PedestrianRegion completed(PedestrianRouteGeometry geometry, PedestrianRegion.Tile tile) {
        if (geometry.regionalRevision().isEmpty()) return null;
        var compiled = topologies.completed(topologyKey(geometry, tile));
        if (compiled != null) return compiled;
        var revision = geometry.regionalRevision().orElseThrow(); var bucket = scoped.get(revision.geometryScope());
        if (bucket == null) return null;
        var entry = bucket.entries.get(new RegionalKey(tile, revision.baseline(), revision.at(tile.x(), tile.z()), geometry.bounds()));
        return entry == null ? null : entry.region;
    }
    boolean compiled(PedestrianRouteGeometry geometry, PedestrianRegion.Tile tile) {
        var region = completed(geometry, tile);
        return region != null && region.compiled();
    }
    /** One shared field for interchangeable local contacts. Only positive,
     * already compiled components enter this bounded warm path. */
    PedestrianRegion.Refinement compiledLocal(PedestrianRouteGeometry geometry,
            io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor from,
            List<io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor> goals) {
        if (goals.size() > PedestrianRegion.SIDE) return null;
        var region = completed(geometry, PedestrianRegion.Tile.at(from));
        if (region == null || !region.compiled() || region.component(from) < 0) return null;
        int component = region.component(from);
        var reachable = goals.stream().filter(goal -> region.component(goal) == component).toList();
        if (reachable.isEmpty()) return null;
        compiledRefinements.increment();
        if (region.certifiedPlane()) return region.refine(from, reachable.stream().min(Comparator.comparingLong(from::manhattanDistance)).orElseThrow());
        return region.refine(from, reachable.getFirst(), goalFields.acquire(geometry, region, reachable));
    }
    synchronized PedestrianRegion.Refinement sharedLocal(PedestrianRouteGeometry geometry,
            io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor from,
            io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor to) {
        var tile = PedestrianRegion.Tile.at(from);
        if (!tile.equals(PedestrianRegion.Tile.at(to)) || geometry.regionalRevision().isEmpty()) return null;
        var region = completed(geometry, tile);
        if (region == null || region.certifiedPlane() || region.component(from) < 0 || region.component(from) != region.component(to)) return null;
        var field = goalFields.completed(region, to, from);
        return field == null ? null : region.refine(from, to, field);
    }
    synchronized PedestrianRegion.Refinement recurringLocal(PedestrianRouteGeometry geometry,
            io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor from,
            List<io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor> goals) {
        // The host only checks a small approach set on an already published
        // graph. Knowledge acquisition and large sets keep the normal search.
        if (goals.size() > PedestrianRegion.SIDE) return null;
        var region = completed(geometry, PedestrianRegion.Tile.at(from));
        if (region == null || region.unknown() || region.certifiedPlane()) return null;
        int component = region.component(from);
        if (component < 0 || goals.stream().anyMatch(goal -> region.component(goal) != component)) return null;
        var field = goalFields.recurring(geometry, region, from, goals);
        return field == null ? null : region.refine(from, goals.getFirst(), field);
    }
    private record Component(Object scope, Object geometryScope, PedestrianRegion region, int index) { }
    /** Completed immutable graph only: no build, terrain read or search acquisition. */
    synchronized Optional<Object> knownComponent(PedestrianRouteGeometry geometry,
            io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor at) {
        if (geometry.regionalRevision().isEmpty()) return Optional.empty();
        var revision = geometry.regionalRevision().orElseThrow();
        var tile = PedestrianRegion.Tile.at(at);
        var region = completed(geometry, tile);
        int component = region == null ? -1 : region.component(at);
        return component < 0 ? Optional.empty() : Optional.of(new Component(revision.scope(), revision.geometryScope(), region, component));
    }
    Map<String, Long> goalFieldDiagnostic() { var result = new LinkedHashMap<>(goalFields.diagnostic()); result.putAll(sectors.diagnostic()); return Map.copyOf(result); }
    private synchronized Bucket<RegionalKey> regionalScope(PedestrianGeometryRevision revision) {
        if (scoped.size() >= 64 && !scoped.containsKey(revision.geometryScope())) {
            var retired = scoped.keySet().iterator().next();
            forget(scoped.remove(retired)); topologies.forget(retired); sectors.forget(retired); reachability.forget(retired); frontiers.forget(retired);
        }
        return scoped.computeIfAbsent(revision.geometryScope(), ignored -> new Bucket<>());
    }
    private synchronized Bucket<PedestrianRegion.Tile> viewScope(PedestrianRouteGeometry geometry) {
        retireCollectedViews();
        if (views.size() >= 64 && !views.containsKey(geometry)) {
            for (var bucket : views.values()) forget(bucket);
            views.clear(); unversionedBuckets.clear();
        }
        var result = views.computeIfAbsent(geometry, ignored -> new Bucket<>());
        unversionedBuckets.add(result); return result;
    }
    PedestrianBoundaryCache.Lookup boundary(PedestrianRouteGeometry geometry, PedestrianRegion from, PedestrianRegion to,
            int budget, java.util.function.BooleanSupplier mayContinue) {
        var key = boundaryKey(geometry, from, to);
        return boundaries.lookup(key, geometry, from, to, budget, mayContinue, () -> !((Bucket<?>) key.scope()).retired);
    }
    List<PedestrianItineraryCache.Portal> completedBoundary(PedestrianRouteGeometry geometry, PedestrianRegion from, PedestrianRegion to) {
        return boundaries.completed(boundaryKey(geometry, from, to));
    }
    /** Observational lookup: no scope admission, builder, LRU touch or counters. */
    synchronized PedestrianBoundaryCache.Inspection inspectBoundary(PedestrianRouteGeometry geometry, PedestrianRegion from, PedestrianRegion to) {
        var revision = geometry.regionalRevision();
        Bucket<?> scope = revision.isPresent() ? scoped.get(revision.orElseThrow().geometryScope()) : views.get(geometry);
        if (scope == null) return new PedestrianBoundaryCache.Inspection("NOT_RETAINED", List.of());
        Object origin = revision.map(value -> value.at(from.tile.x(), from.tile.z())).orElse(geometry.version());
        Object target = revision.map(value -> value.at(to.tile.x(), to.tile.z())).orElse(geometry.version());
        Object baseline = revision.map(PedestrianGeometryRevision::baseline).orElse(geometry.version());
        return boundaries.inspect(new PedestrianBoundaryCache.Key(scope, geometry.bounds(), from.tile, to.tile, baseline, origin, target));
    }
    private PedestrianBoundaryCache.Key boundaryKey(PedestrianRouteGeometry geometry, PedestrianRegion from, PedestrianRegion to) {
        var revision = geometry.regionalRevision();
        Bucket<?> scope = revision.isPresent() ? regionalScope(revision.orElseThrow()) : viewScope(geometry);
        Object origin = revision.map(value -> value.at(from.tile.x(), from.tile.z())).orElse(geometry.version());
        Object target = revision.map(value -> value.at(to.tile.x(), to.tile.z())).orElse(geometry.version());
        Object baseline = revision.map(PedestrianGeometryRevision::baseline).orElse(geometry.version());
        return new PedestrianBoundaryCache.Key(scope, geometry.bounds(), from.tile, to.tile, baseline, origin, target);
    }
    private <K> Lookup advance(Bucket<K> bucket, K key, PedestrianRouteGeometry geometry, PedestrianRegion.Tile tile,
                                int budget, java.util.function.BooleanSupplier mayContinue) {
        Entry entry;
        synchronized (this) {
            lookups++; entry = bucket.entries.get(key);
            if (entry != null) { if (entry.region != null) completedHits++; touch(entry); }
            else {
                var shared = recentEvictions.getIfPresent(new Evicted(bucket, key));
                if (shared != null) {
                    completedHits++; weakGraphHits++;
                    if (!bucket.retired) {
                        recentEvictions.invalidate(new Evicted(bucket, key));
                        var restored = bucket.acquire(key, geometry, tile);
                        restored.initialGeometry = null; restored.region = shared; restored.countedCompletion = true;
                        bucket.slots += shared.size() - restored.accountedSize; bucket.builders--;
                        restored.accountedSize = shared.size(); restored.accountedBuilding = false;
                        slots += restored.accountedSize; probation.add(restored); touch(restored); trim();
                    }
                    return new Lookup(shared, 1, false);
                }
            }
        }
        if (entry == null) {
            var plane = PedestrianRegionBuild.uniformSupport(geometry, tile);
            if (plane.isPresent()) {
                synchronized (this) { buildsStarted++; certifiedPlanes++; }
                return new Lookup(PedestrianRegion.certifiedPlane(tile, plane.orElseThrow()), 1, false);
            }
            synchronized (this) {
                entry = bucket.entries.get(key);
                if (entry == null) {
                    buildsStarted++;
                    layeredCacheMisses++;
                    if (bucket.tiles.containsKey(tile)) newVersionMisses++;
                    boolean repeated = recentDemand.asMap().remove(hint(bucket, key, tile)) != null;
                    recentEvictions.invalidate(new Evicted(bucket, key));
                    if (repeated) recentEvictedRebuilds++;
                    if (bucket.retired) entry = new Entry(geometry, tile, bucket, key);
                    else {
                        entry = bucket.acquire(key, geometry, tile);
                        slots += entry.accountedSize; building.add(entry); trim();
                    }
                    entry.reuseObserved = repeated;
                } else touch(entry);
            }
        }
        // A worker owns one builder lock, never the cache lock while surveying.
        var result = entry.advance(budget, mayContinue);
        synchronized (this) {
            if (result.region() != null && !entry.countedCompletion) {
                if (result.region().certifiedPlane()) certifiedPlanes++; else layeredGraphs++;
                entry.countedCompletion = true;
            }
            if (bucket.entries.get(key) == entry && entry.accountedBuilding) {
                var graph = entry.region;
                boolean finished = graph != null || entry.limited;
                int size = finished ? (graph == null ? 0 : graph.size()) : entry.buildingSize;
                slots += size - entry.accountedSize; bucket.slots += size - entry.accountedSize;
                entry.accountedSize = size;
                if (finished) {
                    entry.accountedBuilding = false; bucket.builders--;
                    building.remove(entry); probation.add(entry);
                    if (entry.reuseObserved) touch(entry);
                }
            }
            trim();
        }
        return result;
    }
    private void touch(Entry entry) {
        if (entry.accountedBuilding) return;
        probation.remove(entry);
        if (!reused.remove(entry)) reusedSlots += entry.accountedSize;
        reused.add(entry);
        while (reused.size() > MAX_REGIONS / 2 || reusedSlots > MAX_SURFACES / 2) {
            var oldest = reused.getFirst(); reused.remove(oldest);
            reusedSlots -= oldest.accountedSize; probation.add(oldest);
        }
    }
    private void trim() {
        while (probation.size() + reused.size() + building.size() > MAX_REGIONS || slots > MAX_SURFACES || building.size() > MAX_BUILDERS) {
            // Completed probation is the first victim. Unfinished work has its
            // own smaller ceiling and can only be displaced by builder pressure.
            var victim = building.size() > MAX_BUILDERS ? building.getFirst()
                    : !probation.isEmpty() ? probation.getFirst() : reused.getFirst();
            evict(victim);
        }
    }
    private void evict(Entry entry) {
        recentDemand.put(hint(entry.bucket, entry.key, entry.tile), Boolean.TRUE);
        if (entry.region != null) recentEvictions.put(new Evicted(entry.bucket, entry.key), entry.region);
        entry.bucket.remove(entry); slots -= entry.accountedSize;
        probation.remove(entry); building.remove(entry);
        if (reused.remove(entry)) reusedSlots -= entry.accountedSize;
        evictions++;
    }
    private void forget(Bucket<?> bucket) {
        bucket.retired = true; boundaries.forget(bucket);
        for (var entry : new ArrayList<>(bucket.entries.values())) evict(entry);
        recentEvictions.asMap().keySet().removeIf(history -> history.bucket() == bucket);
        recentDemand.asMap().keySet().removeIf(history -> history.bucket() == bucket);
    }
    private void retireCollectedViews() {
        var live = new HashSet<>(views.values());
        // At most 64 view buckets, never a scan of retained graph entries.
        var iterator = unversionedBuckets.iterator();
        while (iterator.hasNext()) {
            var bucket = iterator.next();
            if (!live.contains(bucket)) { forget(bucket); iterator.remove(); }
        }
    }
    synchronized PedestrianRegionCacheDiagnostic diagnostic() {
        long entries = 0, distinct = 0, builders = 0;
        for (var bucket : scoped.values()) {
            entries += bucket.entries.size(); distinct += bucket.tiles.size(); builders += bucket.builders;
        }
        for (var bucket : views.values()) {
            entries += bucket.entries.size(); distinct += bucket.tiles.size(); builders += bucket.builders;
        }
        var compilation = new LinkedHashMap<>(topologies.diagnostic());
        compilation.putAll(reachability.diagnostic()); compilation.putAll(frontiers.diagnostic());
        compilation.put("closedBoundaryPreparationsAvoided", closedBoundarySkips.sum());
        compilation.put("componentCrossingsUsed", componentCrossings.sum());
        compilation.put("regionBusyLookups", busyLookups.sum());
        compilation.put("boundaryBusyLookups", boundaries.busyLookups());
        compilation.put("localGraphEdges", localGraphEdges.sum()); compilation.put("localGeometryEdges", localGeometryEdges.sum());
        compilation.put("localDepartureEdges", localDepartureEdges.sum()); compilation.put("compiledRefinements", compiledRefinements.sum());
        compilation.put("departureBuilds", departureBuilds.sum());
        return new PedestrianRegionCacheDiagnostic(lookups, buildsStarted, evictions, certifiedPlanes, layeredGraphs,
                scoped.size() + views.size(), entries, distinct, builders,
                completedHits, layeredCacheMisses, newVersionMisses, recentEvictedRebuilds, weakGraphHits, boundaries.diagnostic(), Map.copyOf(compilation));
    }
    /** Bounded scope counters; neither ordinary diagnostics nor inspection scan regional graphs. */
    synchronized Map<String, Long> retentionDiagnostic() {
        recentEvictions.cleanUp(); recentDemand.cleanUp();
        var counts = diagnostic(); long reserved = 0;
        for (var bucket : scoped.values()) reserved += bucket.slots;
        for (var bucket : views.values()) reserved += bucket.slots;
        return Map.of("scopes", counts.retainedScopes(), "entries", counts.retainedEntries(),
                "distinctScopedTiles", counts.distinctScopedTiles(), "reservedSurfaceSlots", reserved, "builders", counts.retainedBuilders(),
                "weakEntries", recentEvictions.size(), "reuseHints", recentDemand.size());
    }
    synchronized void clear() {
        sectors.clear();
        for (var bucket : scoped.values()) forget(bucket);
        for (var bucket : unversionedBuckets) forget(bucket);
        views.clear(); unversionedBuckets.clear(); scoped.clear(); probation.clear(); reused.clear(); building.clear(); slots = reusedSlots = 0;
        closedBoundarySkips.reset(); componentCrossings.reset();
        boundaries.clear(); reachability.clear(); frontiers.clear(); goalFields.clear(); topologies.clear(); closedComponents.clear();
        lookups = buildsStarted = evictions = certifiedPlanes = layeredGraphs = 0;
        completedHits = layeredCacheMisses = newVersionMisses = recentEvictedRebuilds = weakGraphHits = 0; recentEvictions.invalidateAll(); recentDemand.invalidateAll();
        busyLookups.reset();
        localGraphEdges.reset(); localGeometryEdges.reset(); localDepartureEdges.reset(); compiledRefinements.reset(); departureBuilds.reset();
    }
}
