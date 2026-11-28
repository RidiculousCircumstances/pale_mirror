package io.farfrontier.palemirror.frontier.v3.model.navigation;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationBodyGeometry;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCollisionView;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

/** Bounded tiled compute. Approximate or missing evidence returns control to the exact planner. */
final class RecastLocalRoutes implements AutoCloseable {
    private static final int PAD = 2, SIDE = PedestrianRegion.SIDE;
    private static final int ATLAS_SIDE = 256, MAX_TILES = 16;
    private static final long CACHE_BYTES = 16 * 1024 * 1024;
    private record TileKey(BlockPosition origin, int x, int z, UnitNavigationProfile profile, Object scope,
                           List<Object> revisions) { }
    record Step(boolean pending, List<SurfaceAnchor> path, int work) {
        private static final Step YIELD = new Step(true, List.of(), 0);
        private static final Step DECLINED = new Step(false, List.of(), 0);
    }

    private final Cache<TileKey, Optional<NativeRecastMesh.Tile>> tiles = CacheBuilder.newBuilder()
            .maximumWeight(CACHE_BYTES)
            .<TileKey, Optional<NativeRecastMesh.Tile>>weigher((key, tile) -> tile.map(NativeRecastMesh.Tile::bytes).orElse(0) + 2048)
            .build();
    private final Cache<List<TileKey>, NativeRecastMesh> meshes = CacheBuilder.newBuilder()
            .maximumWeight(CACHE_BYTES)
            .<List<TileKey>, NativeRecastMesh>weigher((key, mesh) -> mesh.tileBytes() + 2048)
            .<List<TileKey>, NativeRecastMesh>removalListener(removal -> removal.getValue().close())
            .build();
    private final Set<TileKey> building = ConcurrentHashMap.newKeySet();
    private final ConcurrentHashMap<String, LongAdder> counters = new ConcurrentHashMap<>();

    private volatile boolean enabled = true;
    private boolean closed;

    void enabled(boolean enabled) { this.enabled = enabled; }

    private void count(String name) { add(name, 1); }
    private void add(String name, long value) {
        counters.computeIfAbsent(name, ignored -> new LongAdder()).add(value);
    }
    Map<String, Long> diagnostics() {
        var snapshot = new java.util.TreeMap<String, Long>();
        counters.forEach((name, value) -> snapshot.put(name, value.sum()));
        snapshot.put("enabled", enabled ? 1L : 0L);
        return Map.copyOf(snapshot);
    }
    private Optional<Attempt> unsupported(String reason) {
        count(reason);
        return Optional.empty();
    }
    private Step declined(String reason) {
        count(reason);
        return Step.DECLINED;
    }

    RecastLocalRoutes(Path library) {
        if (library == null) NativeRecastMesh.loadBundled();
        else NativeRecastMesh.load(library);
    }

    Optional<Attempt> attempt(PedestrianRouteGeometry geometry, SurfaceAnchor start, List<SurfaceAnchor> targets) {
        if (!enabled) return Optional.empty();
        count("attempts");
        var meshGeometry = geometry.meshGeometry();
        var profile = geometry.navigationProfile();
        var revision = meshGeometry.regionalRevision();
        var collisions = meshGeometry.collisions();
        if (profile.isEmpty() || revision.isEmpty() || collisions.isEmpty()) return unsupported("noProfileOrGeometry");
        var body = profile.orElseThrow();
        if (body.width() / 2 + 3d / 8 > PAD) return unsupported("bodyWidth");
        var footprint = new java.util.LinkedHashSet<PedestrianRegion.Tile>();
        var first = PedestrianRegion.Tile.at(start);
        footprint.add(first);
        for (var target : targets) {
            if (!extendFootprint(footprint, first, PedestrianRegion.Tile.at(target))) return unsupported("tileSpan");
        }
        var origin = new BlockPosition(Math.floorDiv(start.x(), ATLAS_SIDE) * ATLAS_SIDE, 0,
                Math.floorDiv(start.z(), ATLAS_SIDE) * ATLAS_SIDE);
        var image = new ArrayList<TileKey>();
        var facts = revision.orElseThrow();
        for (var tile : footprint.stream().sorted(java.util.Comparator.comparingInt(PedestrianRegion.Tile::x)
                .thenComparingInt(PedestrianRegion.Tile::z)).toList()) {
            var halo = new BlockPosition(tile.x() * SIDE - PAD, 0, tile.z() * SIDE - PAD);
            if (!geometry.bounds().contains(halo) || !geometry.bounds().contains(halo.offset(SIDE + 2 * PAD - 1, 0, SIDE + 2 * PAD - 1)))
                return unsupported("scopeBoundary");
            image.add(key(origin, halo, body, facts));
        }
        return Optional.of(new Attempt(origin, start, targets, body, meshGeometry, transit(collisions.orElseThrow(), body), List.copyOf(image)));
    }

    /** A compact, cardinally joined speculative footprint; the exact planner still owns all other detours. */
    private static boolean extendFootprint(Set<PedestrianRegion.Tile> tiles, PedestrianRegion.Tile from,
                                           PedestrianRegion.Tile to) {
        int x = from.x(), z = from.z();
        int dx = Math.abs(to.x() - x), dz = Math.abs(to.z() - z);
        if (dx + dz >= MAX_TILES) return false;
        int progressedX = 0, progressedZ = 0;
        while (x != to.x() || z != to.z()) {
            if (x != to.x() && (z == to.z() || (2 * progressedX + 1) * dz <= (2 * progressedZ + 1) * dx)) {
                progressedX++;
                x += Integer.compare(to.x(), x);
            } else {
                progressedZ++;
                z += Integer.compare(to.z(), z);
            }
            tiles.add(new PedestrianRegion.Tile(x, z));
            if (tiles.size() > MAX_TILES) return false;
        }
        return true;
    }

    final class Attempt {
        private final BlockPosition origin;
        private final SurfaceAnchor start;
        private final List<SurfaceAnchor> targets;
        private final UnitNavigationProfile body;
        private final PedestrianRouteGeometry geometry;
        private final NavigationCollisionView snapshot;
        private final List<TileKey> keys;
        private final List<NativeRecastMesh.Tile> prepared = new ArrayList<>();
        private int next;
        private PedestrianLocalSearch refinement;

        private Attempt(BlockPosition origin, SurfaceAnchor start, List<SurfaceAnchor> targets, UnitNavigationProfile body,
                        PedestrianRouteGeometry geometry, NavigationCollisionView snapshot, List<TileKey> keys) {
            this.origin = origin;
            this.start = start;
            this.targets = targets;
            this.body = body;
            this.geometry = geometry;
            this.snapshot = snapshot;
            this.keys = keys;
        }

        boolean tilesReady() {
            return keys.stream().allMatch(key -> {
                var tile = tiles.getIfPresent(key);
                return tile != null && tile.isPresent();
            });
        }

        Step advance(PedestrianRouteGeometry current, int budget, java.util.function.BooleanSupplier mayContinue) {
            if (!enabled) return Step.DECLINED;
            if (refinement != null) {
                int spent = refinement.advance(budget, mayContinue);
                if (!refinement.finished()) return new Step(true, List.of(), spent);
                var result = refinement.result();
                if (result == null || !PedestrianPathValidation.supportsRoute(current, result)) {
                    count("refinementDeclined");
                    return new Step(false, List.of(), spent);
                }
                count("accepted");
                count("refined");
                return new Step(false, result, spent);
            }
            var mesh = meshes.getIfPresent(keys);
            if (mesh == null) {
                while (next < keys.size()) {
                    var key = keys.get(next);
                    var tile = tiles.getIfPresent(key);
                    if (tile != null) {
                        count("tileHits");
                        tile.ifPresent(prepared::add);
                        next++;
                        continue;
                    }
                    // At most one cold tile per advance. The planner services other work between tiles.
                    tile = build(key, geometry, snapshot);
                    if (tile == null) return declined("tileBusy");
                    tile.ifPresent(prepared::add);
                    next++;
                    return Step.YIELD;
                }
                if (prepared.isEmpty()) return declined("noPreparedTiles");
                mesh = assemble(keys, prepared);
                if (mesh == null) return declined("meshUnavailable");
            } else count("meshHits");
            var liveFacts = current.collisions().map(view -> transit(view, body));
            if (liveFacts.isEmpty()) return declined("noCurrentGeometry");
            var view = liveFacts.orElseThrow();
            var from = current.departureContact(start).or(() -> centreContact(view, start, body));
            if (from.isEmpty()) return declined("originContact");
            var contacts = new ArrayList<NavigationContact>();
            for (var target : targets) {
                if (current.knowsSupport(target) && !current.blocked(target))
                    centreContact(view, target, body).ifPresent(contacts::add);
            }
            if (contacts.isEmpty()) return declined("targetContact");
            long started = System.nanoTime();
            NativeRecastMesh.PathResult path;
            try {
                path = mesh.query(endpoints(origin, from.orElseThrow(), contacts));
            } catch (IllegalStateException failure) {
                nativeFailure(failure);
                return Step.DECLINED;
            }
            add("queryNanos", System.nanoTime() - started);
            count("native" + path.status().name());
            if (path.status() != NativeRecastMesh.Status.FOUND) return Step.DECLINED;
            var end = contacts.get(path.target()).support();
            started = System.nanoTime();
            var projected = RecastRouteProjection.toAnchors(current, view, body, origin, start, end, path.coordinates());
            add("projectionNanos", System.nanoTime() - started);
            if (projected.isPresent()) {
                count("accepted");
                return new Step(false, projected.orElseThrow(), 0);
            }
            count("projectionDeclined");
            var corridor = RecastRouteProjection.refinementColumns(origin, path.coordinates());
            if (corridor.isEmpty()) return declined("corridorUnavailable");
            refinement = new PedestrianLocalSearch(current, start, List.of(end), ignored -> { }, false,
                    HierarchicalPedestrianSearch.MIN_SLICE_WORK, corridor::contains);
            return Step.YIELD;
        }
    }

    private static NavigationCollisionView transit(NavigationCollisionView raw, UnitNavigationProfile body) {
        if (!body.operatesPassages()) return raw;
        return new NavigationCollisionView() {
            @Override public Optional<NavigationCell> cell(BlockPosition position) {
                return raw.cell(position).map(NavigationCell::passageTransit);
            }
            @Override public boolean detailedAt(int x, int z) { return raw.detailedAt(x, z); }
        };
    }

    private static Optional<NavigationContact> centreContact(NavigationCollisionView view, SurfaceAnchor at,
                                                              UnitNavigationProfile profile) {
        return NavigationBodyGeometry.contacts(view, at, profile, .5, .5).stream().findFirst();
    }

    private static float[] endpoints(BlockPosition origin, NavigationContact from, List<NavigationContact> targets) {
        float[] input = new float[6 + targets.size() * 3];
        writeContact(input, 0, origin, from);
        input[3] = .30f;
        input[4] = .22f;
        input[5] = .30f;
        for (int i = 0; i < targets.size(); i++) writeContact(input, 6 + i * 3, origin, targets.get(i));
        return input;
    }

    private static void writeContact(float[] input, int offset, BlockPosition origin, NavigationContact contact) {
        input[offset] = (float) (contact.x() - origin.x());
        input[offset + 1] = (float) (contact.feetY() - origin.y());
        input[offset + 2] = (float) (contact.z() - origin.z());
    }

    private static TileKey key(BlockPosition atlas, BlockPosition halo, UnitNavigationProfile profile,
                               PedestrianGeometryRevision revision) {
        var versions = new ArrayList<Object>();
        var first = PedestrianGeometryRevision.Region.at(halo);
        var last = PedestrianGeometryRevision.Region.at(halo.offset(SIDE + 2 * PAD - 1, 0, SIDE + 2 * PAD - 1));
        for (int x = first.x(); x <= last.x(); x++) {
            for (int z = first.z(); z <= last.z(); z++) versions.add(revision.at(x, z));
        }
        return new TileKey(halo, (halo.x() + PAD - atlas.x()) / SIDE, (halo.z() + PAD - atlas.z()) / SIDE,
                profile, revision.geometryScope(), List.copyOf(versions));
    }

    /** Null signals a concurrent producer or a closed backend. */
    private Optional<NativeRecastMesh.Tile> build(TileKey key, PedestrianRouteGeometry geometry, NavigationCollisionView view) {
        if (!building.add(key)) return null;
        try {
            var cached = tiles.getIfPresent(key);
            if (cached != null) return cached;
            long started = System.nanoTime();
            var captured = RecastCollisionMesh.capture(geometry, view, key.origin(), SIDE + 2 * PAD, key.profile());
            add("captureNanos", System.nanoTime() - started);
            if (captured.isEmpty()) count("uncapturedTiles");
            started = System.nanoTime();
            Optional<NativeRecastMesh.Tile> baked;
            try {
                baked = captured.flatMap(input -> input.bake(key.x(), key.z(), key.profile()));
            } catch (IllegalStateException failure) {
                nativeFailure(failure);
                baked = Optional.empty();
            }
            add("bakeNanos", System.nanoTime() - started);
            if (baked.isPresent()) count("bakedTiles");
            synchronized (this) {
                if (closed) return null;
                tiles.put(key, baked);
            }
            return baked;
        } finally {
            building.remove(key);
        }
    }

    private NativeRecastMesh assemble(List<TileKey> keys, List<NativeRecastMesh.Tile> prepared) {
        NativeRecastMesh built;
        try {
            built = NativeRecastMesh.assemble(prepared);
        } catch (IllegalStateException failure) {
            nativeFailure(failure);
            return null;
        }
        synchronized (this) {
            if (closed) {
                built.close();
                return null;
            }
            var existing = meshes.getIfPresent(keys);
            if (existing != null) {
                built.close();
                return existing;
            }
            meshes.put(keys, built);
            return built;
        }
    }

    private void nativeFailure(IllegalStateException failure) {
        var failures = counters.computeIfAbsent("nativeFailures", ignored -> {
            System.getLogger(RecastLocalRoutes.class.getName()).log(System.Logger.Level.WARNING,
                    "Recast cannot prepare one navigation input", failure);
            return new LongAdder();
        });
        failures.increment();
    }

    @Override public synchronized void close() {
        closed = true;
        meshes.invalidateAll();
        meshes.cleanUp();
        tiles.invalidateAll();
    }
}
