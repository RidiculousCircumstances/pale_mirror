package io.farfrontier.palemirror.frontier.v3.model.navigation;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import io.farfrontier.palemirror.frontier.v3.kernel.SharedPreparationLease;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Known crossings and unknown edges incident to one component, shared by geometry facts.
 * Finished entries retain endpoints only, never a world view or raw column graph. */
final class PedestrianRegionFrontiers {
    record Gap(SurfaceAnchor reached, SurfaceAnchor candidate, boolean column) {
        Set<BlockPosition> missing(PedestrianRouteGeometry geometry, boolean reverse) {
            return column ? PedestrianTransitionKnowledge.missingColumn(geometry, reached, candidate.x(), candidate.z(), reverse)
                    : (reverse ? geometry.transitionKnowledge(candidate, reached) : geometry.transitionKnowledge(reached, candidate)).missing();
        }
    }
    record Result(List<Gap> gaps, List<List<PedestrianBoundaryCrossings.Hop>> crossings, boolean complete) {
        Result { gaps = List.copyOf(gaps); crossings = List.copyOf(crossings); }
        int weight() { return 256 + 128 * gaps.size() + crossings.stream().mapToInt(PedestrianBoundaryCrossings::retainedBytes).sum(); }
    }
    private record Key(Object scope, PedestrianRegionCache.RegionalKey region, int component, boolean reverse, List<Object> halo) {
        // Exact equality retains the nine facts; hashing need not rescan their
        // payload on every cooperative lookup.
        @Override public int hashCode() { return Objects.hash(scope, region, component, reverse); }
    }
    record Lookup(Result result, int work, boolean limited) { }
    // Metadata allowance, not a deep heap measurement of shared revision facts.
    private static final int MAX_BUILDERS = 64, MAX_GAPS = 4_096, MAX_WEIGHT = 16 << 20, KEY_WEIGHT = 1024;
    private final java.util.concurrent.atomic.LongAdder evictions = new java.util.concurrent.atomic.LongAdder();
    private final java.util.concurrent.atomic.LongAdder preparationWork = new java.util.concurrent.atomic.LongAdder();
    // Regions have separate outgoing/incoming component proofs. Charge their
    // actual bounded payload, not a full fixed slot for each small proof; the
    // same byte allowance must serve both directions of the regional working set.
    private final Cache<Key, Result> ready = CacheBuilder.newBuilder().maximumWeight(MAX_WEIGHT)
            .weigher((Key key, Result value) -> KEY_WEIGHT + value.weight())
            .removalListener((com.google.common.cache.RemovalNotification<Key, Result> removal) -> {
                if (removal.getCause() == com.google.common.cache.RemovalCause.SIZE) evictions.increment();
            }).build();
    private final LinkedHashMap<Key, Entry> building = new LinkedHashMap<>();
    private long hits, builds, waits;
    private final java.util.concurrent.atomic.LongAdder knownInteriorSkips = new java.util.concurrent.atomic.LongAdder();

    final class Cursor {
        private final Key key;
        private final PedestrianRouteGeometry geometry;
        private final PedestrianRegion region;
        private final int component;
        private final boolean reverse;
        private final Map<PedestrianRegion.Tile, Object> facts;
        private Entry privateEntry;
        Cursor(PedestrianRouteGeometry geometry, PedestrianRegion region, int component, boolean reverse) {
            this.geometry = geometry; this.region = region; this.component = component; this.reverse = reverse;
            var revision = geometry.regionalRevision(); var collected = new LinkedHashMap<PedestrianRegion.Tile, Object>();
            // One adjacent hop, partial contacts and the maximum declared body
            // halo all stay in the central tile's immediate 3x3 neighborhood.
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
                var tile = new PedestrianRegion.Tile(region.tile.x() + dx, region.tile.z() + dz);
                collected.put(tile, revision.map(r -> r.at(tile.x(), tile.z())).orElse(geometry.version()));
            }
            facts = Collections.unmodifiableMap(collected);
            key = revision.map(r -> new Key(r.geometryScope(), new PedestrianRegionCache.RegionalKey(region.tile,
                    r.baseline(), r.at(region.tile.x(), region.tile.z()), geometry.bounds()), component, reverse,
                    List.copyOf(collected.values()))).orElse(null);
        }
        Map<PedestrianRegion.Tile, Object> dependencies() { return facts; }
        /** Passive exact lookup for optional upper compilation. */
        Result completed() { return key == null ? null : ready.getIfPresent(key); }
        Lookup advance(int budget, BooleanSupplier mayContinue) {
            if (budget < 1) return new Lookup(null, 0, false);
            if (key == null) {
                if (privateEntry == null) privateEntry = new Entry(geometry, region, component, reverse);
                return privateEntry.advance(budget, mayContinue);
            }
            Entry entry; boolean helping = false;
            synchronized (PedestrianRegionFrontiers.this) {
                var completed = ready.getIfPresent(key);
                if (completed != null) { hits++; return new Lookup(completed, 1, false); }
                entry = building.get(key);
                if (entry == null) {
                    if (building.size() >= MAX_BUILDERS) { entry = building.values().iterator().next(); helping = true; }
                    else { entry = new Entry(geometry, region, component, reverse); building.put(key, entry); builds++; }
                }
            }
            var lookup = entry.advance(budget, mayContinue);
            synchronized (PedestrianRegionFrontiers.this) {
                if (helping) {
                    var iterator = building.entrySet().iterator();
                    while (iterator.hasNext()) {
                        var other = iterator.next();
                        if (other.getValue() == entry && (lookup.result() != null || lookup.limited())) {
                            if (lookup.result() != null) ready.put(other.getKey(), lookup.result());
                            iterator.remove(); break;
                        }
                    }
                } else if ((lookup.result() != null || lookup.limited()) && building.remove(key, entry)) {
                    if (lookup.result() != null) ready.put(key, lookup.result());
                }
            }
            return helping ? new Lookup(null, lookup.work(), false) : lookup;
        }
    }
    private final class Entry {
        private final SharedPreparationLease lease = new SharedPreparationLease();
        private Build build;
        private Result result;
        private boolean limited;
        Entry(PedestrianRouteGeometry geometry, PedestrianRegion region, int component, boolean reverse) {
            build = new Build(geometry, region, component, reverse);
        }
        Lookup advance(int budget, BooleanSupplier mayContinue) {
            if (!lease.tryAcquire()) { synchronized (PedestrianRegionFrontiers.this) { waits++; } throw lease.pending(); }
            try {
                if (result != null || limited) return new Lookup(result, 1, limited);
                long priorSkips = build.knownInteriorSkips;
                int spent = build.advance(budget, mayContinue); result = build.result; limited = build.limited;
                preparationWork.add(spent);
                knownInteriorSkips.add(build.knownInteriorSkips - priorSkips);
                if (result != null || limited) build = null;
                return new Lookup(result, spent, limited);
            } finally { lease.release(); }
        }
    }
    Cursor cursor(PedestrianRouteGeometry geometry, PedestrianRegion region, int component, boolean reverse) {
        return new Cursor(geometry, region, component, reverse);
    }
    synchronized void forget(Object scope) {
        ready.asMap().keySet().removeIf(key -> key.scope().equals(scope));
        building.keySet().removeIf(key -> key.scope().equals(scope));
    }
    synchronized void clear() { ready.invalidateAll(); building.clear(); hits = builds = waits = 0; knownInteriorSkips.reset(); evictions.reset(); preparationWork.reset(); }
    synchronized Map<String, Long> diagnostic() {
        return Map.of("frontierHits", hits, "frontierBuilds", builds, "frontierWaits", waits,
                "frontierEntries", ready.size(), "frontierEntryUpperBound", (long) MAX_WEIGHT / (KEY_WEIGHT + 256), "frontierBuilders", (long) building.size(),
                "frontierKnownInteriorSkips", knownInteriorSkips.sum(), "frontierMaximumBytes", (long) MAX_WEIGHT,
                "frontierEvictions", evictions.sum(), "frontierPreparationWork", preparationWork.sum());
    }

    /** Reads candidate heights only within one physical hop of a reached
     * support. Buried/other-floor uncertainty cannot poison this component. */
    private static final class Build {
        private final PedestrianRouteGeometry geometry;
        private final PedestrianRegion region;
        private final int component;
        private final boolean reverse;
        private final Map<Long, List<SurfaceAnchor>> columns = new HashMap<>();
        private final LinkedHashSet<Gap> gaps = new LinkedHashSet<>();
        private final PedestrianBoundaryCrossings crossings = new PedestrianBoundaryCrossings();
        private int node = -1, direction, level, end;
        private boolean checkedPlane;
        private SurfaceAnchor reached;
        private List<SurfaceAnchor> candidates;
        private Result result;
        private boolean limited;
        private long knownInteriorSkips;
        Build(PedestrianRouteGeometry geometry, PedestrianRegion region, int component, boolean reverse) {
            this.geometry = geometry; this.region = region; this.component = component; this.reverse = reverse;
        }
        int advance(int budget, BooleanSupplier mayContinue) {
            int spent = 0;
            while (spent < budget && result == null && !limited && mayContinue.getAsBoolean()) {
                spent++;
                if (!checkedPlane) {
                    checkedPlane = true;
                    if (region.certifiedPlane()) {
                        var bounds = geometry.bounds();
                        int x = Math.max(bounds.minX(), region.tile.x() * PedestrianRegion.SIDE - 1);
                        int z = Math.max(bounds.minZ(), region.tile.z() * PedestrianRegion.SIDE - 1);
                        int right = Math.min(bounds.maxXExclusive(), (region.tile.x() + 1) * PedestrianRegion.SIDE + 1);
                        int bottom = Math.min(bounds.maxZExclusive(), (region.tile.z() + 1) * PedestrianRegion.SIDE + 1);
                        var plane = geometry.uniformSupport(new WorldBounds(x, z, right - x, bottom - z));
                        if (plane.isPresent() && plane.getAsInt() == region.surface(0).y()) {
                            result = new Result(List.of(), PedestrianBoundaryCrossings.plane(region.tile, plane.getAsInt(), bounds), true); continue;
                        }
                    }
                }
                if (gaps.size() == MAX_GAPS) { result = new Result(List.copyOf(gaps), List.of(List.of(), List.of(), List.of(), List.of()), false); continue; }
                if (reached == null) {
                    node = region.nextComponentCandidate(node, component);
                    if (node < 0) { result = new Result(List.copyOf(gaps), crossings.freeze(region.tile), true); continue; }
                    if (region.componentAt(node) != component) continue;
                    reached = region.surface(node); direction = 0; candidates = null;
                }
                if (direction == 4) { reached = null; continue; }
                int x = reached.x() + (direction == 0 ? 1 : direction == 2 ? -1 : 0);
                int z = reached.z() + (direction == 1 ? 1 : direction == 3 ? -1 : 0);
                if (!geometry.bounds().contains(new BlockPosition(x, reached.y(), z))) { direction++; candidates = null; continue; }
                if (region.interiorKnown(node, direction, reverse)
                        && Math.floorDiv(x, PedestrianRegion.SIDE) == region.tile.x()
                        && Math.floorDiv(z, PedestrianRegion.SIDE) == region.tile.z()) {
                    knownInteriorSkips++; direction++; candidates = null; continue;
                }
                if (candidates == null) {
                    long key = ((long) x << 32) | (z & 0xffffffffL);
                    candidates = columns.get(key);
                    if (candidates == null) {
                        var raw = geometry.surfacesAt(x, z);
                        if (raw.size() > PedestrianRegionBuild.MAX_SURFACES) { limited = true; continue; }
                        candidates = raw.stream().sorted(Comparator.comparingInt(SurfaceAnchor::y)).toList();
                        for (int i = 0; i < candidates.size(); i++) {
                            var item = candidates.get(i);
                            if (item.x() != x || item.z() != z || i > 0 && candidates.get(i - 1).equals(item))
                                throw new IllegalArgumentException("invalid frontier support catalogue");
                        }
                        columns.put(key, candidates);
                    }
                    var range = geometry.potentialSupportRange(reached, reverse);
                    level = lower(candidates, range.minY()); end = upper(candidates, range.maxY());
                    if (!PedestrianTransitionKnowledge.missingColumn(geometry, reached, x, z, reverse).isEmpty())
                        gaps.add(new Gap(reached, SurfaceAnchor.at(x, reached.y(), z), true));
                    continue;
                }
                if (level == end) { direction++; candidates = null; continue; }
                var target = candidates.get(level++);
                if (target.x() != x || target.z() != z) throw new IllegalArgumentException("frontier catalogue contains a foreign column");
                int other = region.topologyIndex(target);
                var known = reverse ? region.incoming(node) : region.outgoing(node);
                if (other >= 0 && known != null && known.contains(other)) continue;
                var edge = reverse ? geometry.transitionKnowledge(target, reached) : geometry.transitionKnowledge(reached, target);
                if (edge.state() == PedestrianTransitionKnowledge.State.UNKNOWN) gaps.add(new Gap(reached, target, false));
                else if (edge.state() == PedestrianTransitionKnowledge.State.OPEN
                        && !PedestrianRegion.Tile.at(target).equals(region.tile) && !crossings.add(direction, reached, target)) limited = true;
            }
            return spent;
        }
        private static int lower(List<SurfaceAnchor> points, int y) {
            int a = 0, b = points.size();
            while (a < b) { int m = (a + b) >>> 1; if (points.get(m).y() < y) a = m + 1; else b = m; } return a;
        }
        private static int upper(List<SurfaceAnchor> points, int y) {
            int a = 0, b = points.size();
            while (a < b) { int m = (a + b) >>> 1; if (points.get(m).y() <= y) a = m + 1; else b = m; } return a;
        }
    }
}
