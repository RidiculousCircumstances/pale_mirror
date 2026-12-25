package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.WorldBounds;
import java.lang.ref.WeakReference;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import io.farfrontier.palemirror.frontier.v3.kernel.SharedPreparationLease;
import java.util.function.BooleanSupplier;

/** Planner-owned bounded goal fields. Current graphs share work; changed images only borrow settled labels. */
final class PedestrianGoalFields {
    private static final int MAX_FIELDS = 128, MAX_NODES = 65_536;
    private record Key(PedestrianRegion region, List<SurfaceAnchor> goals) { }
    private record Scope(Object geometry, WorldBounds bounds, Object baseline, PedestrianRegion.Tile tile, List<SurfaceAnchor> goals) { }
    private record Demand(Scope scope, Object revision) {
        @Override public int hashCode() { return scope.hashCode(); }
    }
    private final Map<Key, Entry> fields = new LinkedHashMap<>(16, .75f, true);
    private final Map<Scope, WeakReference<Entry>> seeds = new LinkedHashMap<>();
    private final Map<Demand, SurfaceAnchor> seen = new LinkedHashMap<>(16, .75f, true);
    private int nodes;
    private final AtomicLong busy = new AtomicLong();
    private final AtomicLong hits = new AtomicLong(), builds = new AtomicLong(), repairs = new AtomicLong(), reused = new AtomicLong(), updates = new AtomicLong(), work = new AtomicLong();
    final class Entry {
        private final PedestrianRegion region;
        private final List<SurfaceAnchor> goals;
        private final Set<SurfaceAnchor> goalSet;
        private final WeakReference<Entry> seed;
        private final SharedPreparationLease lock = new SharedPreparationLease();
        private IncrementalGoalField<SurfaceAnchor> field;
        private volatile IncrementalGoalField.Image<SurfaceAnchor> image;
        private int snapshotMark;
        private long countedReuse, countedUpdates;
        Entry(PedestrianRegion region, List<SurfaceAnchor> goals, WeakReference<Entry> seed) {
            this.region = region; this.goals = goals; this.seed = seed;
            goalSet = Set.copyOf(goals);
        }
        private void initialize() {
            if (field != null) return;
            var parent = seed == null ? null : seed.get();
            var previous = parent == null ? null : parent.image;
            field = new IncrementalGoalField<>(region.goalGraph(), goals, previous);
            if (previous != null) repairs.incrementAndGet(); else builds.incrementAndGet();
        }
        private void publish() {
            reused.addAndGet(field.reusedLabels() - countedReuse); countedReuse = field.reusedLabels();
            updates.addAndGet(field.repairedVertices() - countedUpdates); countedUpdates = field.repairedVertices();
            // Geometric growth bounds cumulative copying. A snapshot owns exact
            // settled labels, never the live frontier or a chain of field states.
            if (image == null || field.finiteLabels() >= Math.max(1, snapshotMark * 2) || !image.complete() && field.complete()) {
                image = field.snapshot(); snapshotMark = field.finiteLabels();
            }
        }
        boolean ready(SurfaceAnchor from) {
            if (!lock.tryAcquire()) return false;
            try { return field != null && field.settled(from) && field.distance(from) <= PedestrianReuseBudget.cells(from, goals.getFirst()); }
            finally { lock.release(); }
        }
        Cursor cursor(SurfaceAnchor from) { return new Cursor(this, from); }
    }
    final class Cursor {
        private final Entry entry;
        private final SurfaceAnchor origin;
        private SurfaceAnchor at;
        private final List<SurfaceAnchor> route = new ArrayList<>();
        private List<SurfaceAnchor> result;
        Cursor(Entry entry, SurfaceAnchor from) { this.entry = entry; origin = at = from; }
        int advance(int budget, BooleanSupplier mayContinue) {
            if (budget <= 0 || result != null || !mayContinue.getAsBoolean()) return 0;
            if (!entry.lock.tryAcquire()) { busy.incrementAndGet(); throw entry.lock.pending(); }
            try {
                entry.initialize();
                int spent = entry.field.advanceUntil(origin, budget, mayContinue); work.addAndGet(spent);
                if (!entry.field.settled(origin)) return spent;
                while (spent < budget && result == null && mayContinue.getAsBoolean()) {
                    spent++; route.add(at);
                    if (entry.goalSet.contains(at)) { result = List.copyOf(route); entry.publish(); }
                    else at = Objects.requireNonNull(entry.field.next(at), "regional goal field lost its connected path");
                }
                return spent;
            } finally { entry.lock.release(); }
        }
        List<SurfaceAnchor> result() { return result; }
    }
    synchronized Entry acquire(PedestrianRouteGeometry geometry, PedestrianRegion region, SurfaceAnchor goal) {
        return acquire(geometry, new Key(region, List.of(goal)));
    }
    synchronized Entry acquire(PedestrianRouteGeometry geometry, PedestrianRegion region, List<SurfaceAnchor> goals) {
        return acquire(geometry, new Key(region, goals));
    }
    /** A distinct origin confirms demand. The first local request retains its
     * ordinary search and never pays to initialise a one-use goal field. */
    synchronized Entry recurring(PedestrianRouteGeometry geometry, PedestrianRegion region,
                                 SurfaceAnchor origin, List<SurfaceAnchor> goals) {
        var key = new Key(region, goals);
        if (fields.containsKey(key)) return acquire(geometry, key);
        var revision = geometry.regionalRevision().orElseThrow();
        var demand = new Demand(scope(geometry, revision, key), revision.at(region.tile.x(), region.tile.z()));
        var prior = seen.get(demand);
        if (prior == null) {
            if (seen.size() >= MAX_FIELDS) seen.remove(seen.keySet().iterator().next());
            seen.put(demand, origin);
            return null;
        }
        if (origin.equals(prior)) return null;
        seen.remove(demand);
        return acquire(geometry, key);
    }
    private static Scope scope(PedestrianRouteGeometry geometry, PedestrianGeometryRevision revision, Key key) {
        return new Scope(revision.geometryScope(), geometry.bounds(), revision.baseline(), key.region().tile, key.goals());
    }
    private Entry acquire(PedestrianRouteGeometry geometry, Key key) {
        var previous = fields.get(key);
        if (previous != null) { hits.incrementAndGet(); return previous; }
        var region = key.region();
        Scope scope = geometry.regionalRevision().map(revision -> scope(geometry, revision, key)).orElse(null);
        var next = new Entry(region, key.goals(), scope == null ? null : seeds.get(scope));
        while (!fields.isEmpty() && (fields.size() >= MAX_FIELDS || nodes + region.size() > MAX_NODES)) {
            var iterator = fields.entrySet().iterator(); var old = iterator.next(); iterator.remove(); nodes -= old.getKey().region().size();
        }
        fields.put(key, next); nodes += region.size();
        if (scope != null) {
            if (seeds.size() >= MAX_FIELDS * 2 && !seeds.containsKey(scope)) seeds.remove(seeds.keySet().iterator().next());
            seeds.put(scope, new WeakReference<>(next));
        }
        return next;
    }
    synchronized Entry completed(PedestrianRegion region, SurfaceAnchor goal, SurfaceAnchor from) {
        var value = fields.get(new Key(region, List.of(goal)));
        if (value != null && value.ready(from)) { hits.incrementAndGet(); return value; }
        return null;
    }
    synchronized Map<String, Long> diagnostic() {
        return Map.of("busyLookups", busy.get(), "sharedHits", hits.get(), "builds", builds.get(), "repairs", repairs.get(),
                "seededLabels", reused.get(), "updates", updates.get(), "work", work.get(), "fields", (long) fields.size(), "nodes", (long) nodes);
    }
    synchronized void clear() {
        busy.set(0);
        fields.clear(); seeds.clear(); seen.clear(); nodes = 0;
        hits.set(0); builds.set(0); repairs.set(0); reused.set(0); updates.set(0); work.set(0);
    }
}
