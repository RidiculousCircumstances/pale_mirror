package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.WorldBounds;
import java.util.*;
import io.farfrontier.palemirror.frontier.v3.kernel.SharedPreparationLease;
import java.util.function.BooleanSupplier;

/** Shared directed connectivity between exact regional images. No goal-dependent
 * winner, actor occupancy, geometry mutation or domain execution authority. */
final class PedestrianBoundaryCache {
    // Compact topology retains more than 6,000 tiles in the geographic workload.
    // Seams must cover that working set, rather than the smaller full-cell graph
    // cache (2,048 single-level tiles). Both ceilings remain finite; neither
    // truncates the completeness of an individual directed boundary.
    private static final int MAX_ENTRIES = 8_192 * 4, MAX_BUILDERS = 64;
    private static final int MAX_PORTALS = MAX_ENTRIES * PedestrianRegion.SIDE;
    private enum Eviction { ENTRIES, PORTALS, BUILDERS, RETIRED_SCOPE }
    private final EnumMap<Eviction, Long> evictionReasons = new EnumMap<>(Eviction.class);
    record Key(Object scope, WorldBounds bounds, PedestrianRegion.Tile from, PedestrianRegion.Tile to,
               Object baseline, Object originVersion, Object targetVersion) {
        @Override public boolean equals(Object other) {
            return this == other || other instanceof Key value && scope == value.scope && baseline == value.baseline
                    && bounds.equals(value.bounds) && from.equals(value.from) && to.equals(value.to)
                    && Objects.equals(originVersion, value.originVersion) && Objects.equals(targetVersion, value.targetVersion);
        }
        // Complete regional facts can include large collision images. Address by
        // scope and spatial pair; equality still checks BOTH complete versions.
        @Override public int hashCode() {
            return 31 * (31 * (31 * System.identityHashCode(scope) + bounds.hashCode()) + from.hashCode()) + to.hashCode();
        }
    }
    record Lookup(List<PedestrianItineraryCache.Portal> portals, int work) { }
    private record Advance(List<PedestrianItineraryCache.Portal> portals, int work, int checks) { }
    private final Map<Key, Entry> entries = new HashMap<>();
    private final Map<Object, Set<Key>> scopes = new HashMap<>();
    private final LinkedHashSet<Entry> probation = new LinkedHashSet<>(), reused = new LinkedHashSet<>(), building = new LinkedHashSet<>();
    private int retainedPortals, reusedPortals;
    private long generation, lookups, hits, buildsStarted, buildsCompleted, traversalChecks, certifiedPlanes, evictions;
    private final java.util.concurrent.atomic.LongAdder busy = new java.util.concurrent.atomic.LongAdder();
    long busyLookups() { return busy.sum(); }
    private final class Entry {
        final Key key;
        final long generation;
        final SharedPreparationLease lock = new SharedPreparationLease();
        volatile List<PedestrianItineraryCache.Portal> portals;
        Build build;
        boolean accounted;
        Entry(Key key, long generation, PedestrianRouteGeometry geometry, PedestrianRegion from, PedestrianRegion to) {
            this.key = key; this.generation = generation; build = new Build(geometry, from, to);
        }
        Advance advance(int budget, BooleanSupplier mayContinue) {
            if (portals != null) return new Advance(portals, 1, 0);
            if (!lock.tryAcquire()) { busy.increment(); throw lock.pending(); }
            try {
                if (portals != null) return new Advance(portals, 1, 0);
                var next = build.advance(budget, mayContinue);
                if (next.portals() != null) { portals = next.portals(); build = null; }
                return next;
            } finally { lock.release(); }
        }
    }
    record Inspection(String state, List<PedestrianItineraryCache.Portal> portals) { }
    synchronized Inspection inspect(Key key) {
        var entry = entries.get(key);
        return entry == null ? new Inspection("NOT_RETAINED", List.of())
                : entry.portals == null ? new Inspection("BUILDING", List.of())
                : new Inspection("COMPLETE", entry.portals);
    }
    synchronized List<PedestrianItineraryCache.Portal> completed(Key key) {
        var entry = entries.get(key);
        if (entry == null || entry.portals == null) return null;
        lookups++; hits++; if (entry.accounted) touch(entry);
        return entry.portals;
    }
    Lookup lookup(Key key, PedestrianRouteGeometry geometry, PedestrianRegion from, PedestrianRegion to,
                  int budget, BooleanSupplier mayContinue, BooleanSupplier liveScope) {
        if (budget <= 0) return new Lookup(null, 0);
        Entry entry;
        synchronized (this) {
            lookups++; entry = entries.get(key);
            if (entry != null && entry.portals != null) {
                hits++;
                if (entry.accounted) touch(entry);
            }
        }
        int proofWork = 0;
        if (entry == null) {
            proofWork = 1;
            // Cheap certified traffic cannot evict expensive layered boundaries.
            var plane = plane(geometry, from, to);
            if (plane != null) {
                synchronized (this) { certifiedPlanes++; }
                return new Lookup(plane, 1);
            }
            synchronized (this) {
                entry = entries.get(key);
                if (entry == null) {
                    buildsStarted++; entry = new Entry(key, generation, geometry, from, to);
                    if (liveScope.getAsBoolean()) {
                        entries.put(key, entry); scopes.computeIfAbsent(key.scope(), ignored -> new HashSet<>()).add(key);
                        building.add(entry); trim();
                    }
                }
            }
        }
        if (budget == proofWork) return new Lookup(null, proofWork);
        var result = entry.advance(budget - proofWork, mayContinue);
        synchronized (this) {
            if (entry.generation == generation) traversalChecks += result.checks();
            if (entries.get(key) == entry && !entry.accounted && result.portals() != null) {
                buildsCompleted++;
                entry.accounted = true; building.remove(entry); probation.add(entry);
                retainedPortals += result.portals().size(); trim();
            }
        }
        return new Lookup(result.portals(), result.work() + proofWork);
    }
    // Long surveys should not displace every well-used seam on local routes.
    // Reuse is counted only for complete boundaries, never partial polls.
    private void touch(Entry entry) {
        probation.remove(entry);
        if (!reused.remove(entry)) reusedPortals += entry.portals.size();
        reused.add(entry);
        while (reused.size() > MAX_ENTRIES / 2 || reusedPortals > MAX_PORTALS / 2) {
            var oldest = reused.getFirst();
            reused.remove(oldest);
            reusedPortals -= oldest.portals.size();
            probation.add(oldest);
        }
    }
    private void trim() {
        while (entries.size() > MAX_ENTRIES || retainedPortals > MAX_PORTALS || building.size() > MAX_BUILDERS) {
            var reason = building.size() > MAX_BUILDERS ? Eviction.BUILDERS
                    : entries.size() > MAX_ENTRIES ? Eviction.ENTRIES : Eviction.PORTALS;
            remove(building.size() > MAX_BUILDERS ? building.getFirst()
                    : !probation.isEmpty() ? probation.getFirst() : reused.getFirst(), reason);
        }
    }
    private void remove(Entry entry, Eviction reason) {
        if (!entries.remove(entry.key, entry)) throw new IllegalStateException("boundary cache lost its exact entry");
        building.remove(entry); probation.remove(entry);
        if (reused.remove(entry)) reusedPortals -= entry.portals.size();
        if (entry.accounted) retainedPortals -= entry.portals.size();
        var keys = scopes.get(entry.key.scope()); keys.remove(entry.key);
        if (keys.isEmpty()) scopes.remove(entry.key.scope());
        evictionReasons.merge(reason, 1L, Long::sum);
        evictions++;
    }
    synchronized void forget(Object scope) {
        var keys = scopes.get(scope);
        if (keys != null) for (var key : List.copyOf(keys)) remove(entries.get(key), Eviction.RETIRED_SCOPE);
    }
    synchronized void clear() {
        busy.reset();
        generation++; entries.clear(); scopes.clear(); probation.clear(); reused.clear(); building.clear(); retainedPortals = reusedPortals = 0;
        lookups = hits = buildsStarted = buildsCompleted = traversalChecks = certifiedPlanes = evictions = 0;
        evictionReasons.clear();
    }
    synchronized PedestrianBoundaryCacheDiagnostic diagnostic() {
        var reasons = new LinkedHashMap<String, Long>();
        for (var reason : Eviction.values()) reasons.put(reason.name(), evictionReasons.getOrDefault(reason, 0L));
        return new PedestrianBoundaryCacheDiagnostic(lookups, hits, buildsStarted, buildsCompleted, traversalChecks,
                certifiedPlanes, evictions, entries.size(), building.size(), retainedPortals, MAX_ENTRIES, MAX_PORTALS, Map.copyOf(reasons));
    }
    /** A positive certificate covers the whole union and therefore its seam,
     * including the profile's body halo. Two separate plane flags alone do not. */
    private static List<PedestrianItineraryCache.Portal> plane(PedestrianRouteGeometry geometry,
            PedestrianRegion from, PedestrianRegion to) {
        int dx = to.tile.x() - from.tile.x(), dz = to.tile.z() - from.tile.z();
        if (Math.abs((long) dx) + Math.abs((long) dz) != 1)
            throw new IllegalArgumentException("regional boundary requires adjacent tiles");
        if (!from.certifiedPlane() || !to.certifiedPlane() || from.surface(0).y() != to.surface(0).y()) return null;
        int minX = Math.min(from.tile.x(), to.tile.x()) * PedestrianRegion.SIDE;
        int minZ = Math.min(from.tile.z(), to.tile.z()) * PedestrianRegion.SIDE;
        var union = new WorldBounds(minX, minZ, (Math.abs(dx) + 1) * PedestrianRegion.SIDE,
                (Math.abs(dz) + 1) * PedestrianRegion.SIDE);
        var proof = geometry.uniformSupport(union);
        return proof.isPresent() && proof.orElseThrow() == from.surface(0).y()
                ? new PlaneLinks(from.tile, dx, dz, proof.orElseThrow()) : null;
    }
    /** Constant-size analytical list; it retains neither geometry nor regional graphs. */
    private static final class PlaneLinks extends AbstractList<PedestrianItineraryCache.Portal> implements RandomAccess {
        private final PedestrianRegion.Tile from;
        private final int dx, dz, y;
        PlaneLinks(PedestrianRegion.Tile from, int dx, int dz, int y) { this.from = from; this.dx = dx; this.dz = dz; this.y = y; }
        @Override public int size() { return PedestrianRegion.SIDE; }
        @Override public PedestrianItineraryCache.Portal get(int index) {
            Objects.checkIndex(index, size());
            int x = dx > 0 ? PedestrianRegion.SIDE - 1 : dx < 0 ? 0 : index;
            int z = dz > 0 ? PedestrianRegion.SIDE - 1 : dz < 0 ? 0 : index;
            var a = SurfaceAnchor.at(from.x() * PedestrianRegion.SIDE + x, y, from.z() * PedestrianRegion.SIDE + z);
            return new PedestrianItineraryCache.Portal(a, new SurfaceAnchor(a.support().offset(dx, 0, dz)), 0, 0);
        }
    }
    /** Private cooperative producer. Only a complete list is shared with readers;
     * an unfinished or empty result never becomes an invented positive passage. */
    private static final class Build {
        final PedestrianRouteGeometry geometry;
        final PedestrianRegion from, to;
        final int dx, dz;
        final List<PedestrianItineraryCache.Portal> portals = new ArrayList<>();
        List<SurfaceAnchor> exits, entrances;
        int offset, exit, entrance;
        Build(PedestrianRouteGeometry geometry, PedestrianRegion from, PedestrianRegion to) {
            this.geometry = geometry; this.from = from; this.to = to;
            dx = to.tile.x() - from.tile.x(); dz = to.tile.z() - from.tile.z();
            if (Math.abs((long) dx) + Math.abs((long) dz) != 1)
                throw new IllegalArgumentException("regional boundary requires adjacent tiles");
        }
        Advance advance(int budget, BooleanSupplier mayContinue) {
            int work = 0, checks = 0;
            while (work < budget && mayContinue.getAsBoolean()) {
                work++;
                if (offset == PedestrianRegion.SIDE) return new Advance(List.copyOf(portals), work, checks);
                int x = dx > 0 ? PedestrianRegion.SIDE - 1 : dx < 0 ? 0 : offset;
                int z = dz > 0 ? PedestrianRegion.SIDE - 1 : dz < 0 ? 0 : offset;
                int otherX = dx > 0 ? 0 : dx < 0 ? PedestrianRegion.SIDE - 1 : x;
                int otherZ = dz > 0 ? 0 : dz < 0 ? PedestrianRegion.SIDE - 1 : z;
                if (exits == null) {
                    exits = from.surfaces(x, z); entrances = to.surfaces(otherX, otherZ);
                    if (exits.size() > PedestrianRegionBuild.MAX_LEVELS || entrances.size() > PedestrianRegionBuild.MAX_LEVELS)
                        throw new IllegalArgumentException("boundary column exceeds the regional level invariant");
                    continue;
                }
                if (exit == exits.size()) { offset++; exit = entrance = 0; exits = entrances = null; continue; }
                if (entrance == entrances.size()) { exit++; entrance = 0; continue; }
                var a = exits.get(exit); var b = entrances.get(entrance++); checks++;
                if (geometry.canTraverse(a, b))
                    portals.add(new PedestrianItineraryCache.Portal(a, b, from.component(a), to.component(b)));
            }
            return new Advance(null, work, checks);
        }
    }
}
