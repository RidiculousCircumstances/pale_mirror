package io.farfrontier.palemirror.frontier.v3.model.navigation;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import io.farfrontier.palemirror.frontier.v3.kernel.SharedPreparationLease;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Unknown edges incident to one confirmed component, shared by geometry facts.
 * Finished entries retain endpoints only, never a world view or raw column graph. */
final class PedestrianRegionFrontiers {
    record Gap(SurfaceAnchor reached, SurfaceAnchor candidate, boolean column) {
        Set<BlockPosition> missing(PedestrianRouteGeometry geometry, boolean reverse) {
            return column ? PedestrianTransitionKnowledge.missingColumn(geometry, reached, candidate.x(), candidate.z(), reverse)
                    : (reverse ? geometry.transitionKnowledge(candidate, reached) : geometry.transitionKnowledge(reached, candidate)).missing();
        }
    }
    record Result(List<Gap> gaps) {
        Result { gaps = List.copyOf(gaps); }
        int weight() { return 128 + 128 * gaps.size(); }
    }
    private record Key(Object scope, PedestrianRegionCache.RegionalKey region, int component, boolean reverse, List<Object> halo) {
        // Exact equality retains the nine facts; hashing need not rescan their
        // payload on every cooperative lookup.
        @Override public int hashCode() { return Objects.hash(scope, region, component, reverse); }
    }
    record Lookup(Result result, int work, boolean limited) { }
    private static final int MAX_BUILDERS = 64, MAX_GAPS = 4_096, MAX_ENTRIES = 4_096, MAX_WEIGHT = 16 << 20;
    private final Cache<Key, Result> ready = CacheBuilder.newBuilder().maximumWeight(MAX_WEIGHT)
            .weigher((Key key, Result value) -> Math.max(MAX_WEIGHT / MAX_ENTRIES, 1024 + value.weight())).build();
    private final LinkedHashMap<Key, Entry> building = new LinkedHashMap<>();
    private long hits, builds, waits;

    final class Cursor implements AutoCloseable {
        private final Key key;
        private final PedestrianRouteGeometry geometry;
        private final PedestrianRegion region;
        private final int component;
        private final boolean reverse;
        private final Map<PedestrianRegion.Tile, Object> facts;
        private Entry privateEntry;
        private boolean closed;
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
        Lookup advance(int budget, BooleanSupplier mayContinue) {
            if (closed) return new Lookup(null, 0, true);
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
        @Override public void close() {
            closed = true;
            // Shared work belongs to the bounded cache, not to one subscriber.
            if (privateEntry != null) privateEntry.retire();
        }
    }
    private final class Entry {
        private final SharedPreparationLease lease = new SharedPreparationLease();
        private Build build;
        private Result result;
        private boolean limited;
        private volatile boolean retired;
        Entry(PedestrianRouteGeometry geometry, PedestrianRegion region, int component, boolean reverse) {
            build = new Build(geometry, region, component, reverse);
        }
        Lookup advance(int budget, BooleanSupplier mayContinue) {
            if (!lease.tryAcquire()) { synchronized (PedestrianRegionFrontiers.this) { waits++; } throw lease.pending(); }
            try {
                if (retired) return new Lookup(null, 1, true);
                if (result != null || limited) return new Lookup(result, 1, limited);
                int spent = build.advance(budget, mayContinue); result = build.result; limited = build.limited;
                if (result != null || limited) releaseBuild();
                return new Lookup(result, spent, limited);
            } finally { if (retired) releaseBuild(); lease.release(); }
        }
        void retire() {
            retired = true;
            if (lease.tryAcquire()) try { releaseBuild(); } finally { lease.release(); }
        }
        private void releaseBuild() {
            if (build != null) { build.close(); build = null; }
        }
    }
    Cursor cursor(PedestrianRouteGeometry geometry, PedestrianRegion region, int component, boolean reverse) {
        return new Cursor(geometry, region, component, reverse);
    }
    synchronized void forget(Object scope) {
        ready.asMap().keySet().removeIf(key -> key.scope().equals(scope));
        building.entrySet().removeIf(entry -> {
            if (!entry.getKey().scope().equals(scope)) return false;
            entry.getValue().retire(); return true;
        });
    }
    synchronized void clear() { ready.invalidateAll(); building.values().forEach(Entry::retire); building.clear(); hits = builds = waits = 0; }
    synchronized Map<String, Long> diagnostic() {
        return Map.of("frontierHits", hits, "frontierBuilds", builds, "frontierWaits", waits,
                "frontierEntries", ready.size(), "frontierMaximumEntries", (long) MAX_ENTRIES, "frontierBuilders", (long) building.size());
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
        private int node, direction, level, end;
        private boolean checkedPlane;
        private SurfaceAnchor reached;
        private List<SurfaceAnchor> candidates;
        private Result result;
        private boolean limited;
        private NativePedestrianFrontier nativeCursor;
        Build(PedestrianRouteGeometry geometry, PedestrianRegion region, int component, boolean reverse) {
            this.geometry = geometry; this.region = region; this.component = component; this.reverse = reverse;
        }
        void close() { if (nativeCursor != null) nativeCursor.close(); }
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
                        if (plane.isPresent() && plane.getAsInt() == region.surface(0).y()) { result = new Result(List.of()); continue; }
                    }
                    if (Boolean.getBoolean("pale_mirror.navigation.frontier.rust"))
                        geometry.nativeInput().filter(input -> input.profile().isPresent())
                                .ifPresent(input -> nativeCursor = new NativePedestrianFrontier(input, region, component, reverse));
                }
                if (nativeCursor != null) {
                    spent += nativeCursor.advance(Math.max(0, budget - spent), mayContinue);
                    result = nativeCursor.result(); limited = nativeCursor.limited();
                    return spent;
                }
                if (gaps.size() == MAX_GAPS || node == region.size()) { result = new Result(List.copyOf(gaps)); continue; }
                if (reached == null) {
                    if (region.componentAt(node) != component) { node++; continue; }
                    reached = region.surface(node); direction = 0; candidates = null;
                }
                if (direction == 4) { node++; reached = null; continue; }
                int x = reached.x() + (direction == 0 ? 1 : direction == 2 ? -1 : 0);
                int z = reached.z() + (direction == 1 ? 1 : direction == 3 ? -1 : 0);
                if (!geometry.bounds().contains(new BlockPosition(x, reached.y(), z))) { direction++; candidates = null; continue; }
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
