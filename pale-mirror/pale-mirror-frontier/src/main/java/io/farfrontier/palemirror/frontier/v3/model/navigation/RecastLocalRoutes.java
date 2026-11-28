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
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Opt-in local route compute. Approximate or missing evidence returns control to the exact planner. */
final class RecastLocalRoutes implements AutoCloseable {
    private static final int PAD = 2, SIDE = PedestrianRegion.SIDE + 2 * PAD, HEIGHT = 16, SLICE_HEIGHT = 8;
    private static final long MAX_RETAINED_BYTES = 32 * 1024 * 1024;
    private record MeshKey(BlockPosition origin, UnitNavigationProfile profile, Object scope, List<Object> revisions) { }

    private final Cache<MeshKey, Optional<NativeRecastMesh>> meshes = CacheBuilder.newBuilder()
            .maximumWeight(MAX_RETAINED_BYTES)
            .<MeshKey, Optional<NativeRecastMesh>>weigher((key, mesh) -> mesh.map(NativeRecastMesh::tileBytes).orElse(0) + 2048)
            .<MeshKey, Optional<NativeRecastMesh>>removalListener(
                    removal -> removal.getValue().ifPresent(NativeRecastMesh::close))
            .build();
    private final Set<MeshKey> building = ConcurrentHashMap.newKeySet();
    private boolean closed;

    RecastLocalRoutes(Path library) {
        NativeRecastMesh.load(library);
    }

    Optional<List<SurfaceAnchor>> query(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor end) {
        var origin = window(start, end);
        var profile = geometry.navigationProfile();
        var revision = geometry.regionalRevision();
        var collisions = geometry.collisions();
        if (origin == null || profile.isEmpty() || revision.isEmpty() || collisions.isEmpty()) return Optional.empty();
        var body = profile.orElseThrow();
        var raw = collisions.orElseThrow();
        NavigationCollisionView transit = body.operatesPassages() ? p -> raw.cell(p).map(NavigationCell::passageTransit) : raw;
        var from = centreContact(transit, start, body);
        var to = centreContact(transit, end, body);
        if (from.isEmpty() || to.isEmpty()) return Optional.empty();
        var mesh = mesh(geometry, transit, origin, body, revision.orElseThrow());
        if (mesh.isEmpty()) return Optional.empty();
        var request = endpoints(origin, from.orElseThrow(), to.orElseThrow());
        var path = mesh.orElseThrow().query(request);
        if (path.status() != NativeRecastMesh.Status.FOUND) return Optional.empty();
        return RecastRouteProjection.toAnchors(geometry, transit, body, origin, start, end, path.coordinates());
    }

    private static BlockPosition window(SurfaceAnchor start, SurfaceAnchor end) {
        var tile = PedestrianRegion.Tile.at(start);
        int x = tile.x() * PedestrianRegion.SIDE - PAD, z = tile.z() * PedestrianRegion.SIDE - PAD;
        int y = Math.floorDiv(start.y() - 2, SLICE_HEIGHT) * SLICE_HEIGHT;
        if (end.x() < x + 1 || end.x() >= x + SIDE - 1 || end.z() < z + 1 || end.z() >= z + SIDE - 1
                || end.y() < y + 1 || end.y() >= y + HEIGHT - 4 || start.y() >= y + HEIGHT - 4) return null;
        return new BlockPosition(x, y, z);
    }

    private static Optional<NavigationContact> centreContact(NavigationCollisionView view, SurfaceAnchor at,
                                                              UnitNavigationProfile profile) {
        return NavigationBodyGeometry.contacts(view, at, profile, .5, .5).stream().findFirst();
    }

    private static float[] endpoints(BlockPosition origin, NavigationContact from, NavigationContact to) {
        return new float[]{(float) (from.x() - origin.x()), (float) (from.feetY() - origin.y()),
                (float) (from.z() - origin.z()), (float) (to.x() - origin.x()), (float) (to.feetY() - origin.y()),
                (float) (to.z() - origin.z()), .30f, .22f, .30f};
    }

    private static MeshKey key(BlockPosition origin, UnitNavigationProfile profile, PedestrianGeometryRevision revision) {
        var versions = new ArrayList<Object>();
        var first = PedestrianGeometryRevision.Region.at(origin);
        var last = PedestrianGeometryRevision.Region.at(origin.offset(SIDE - 1, 0, SIDE - 1));
        for (int x = first.x(); x <= last.x(); x++) {
            for (int z = first.z(); z <= last.z(); z++) versions.add(revision.at(x, z));
        }
        return new MeshKey(origin, profile, revision.geometryScope(), List.copyOf(versions));
    }

    private Optional<NativeRecastMesh> mesh(PedestrianRouteGeometry geometry, NavigationCollisionView view, BlockPosition origin,
                                          UnitNavigationProfile profile, PedestrianGeometryRevision revision) {
        if (!geometry.bounds().contains(origin)
                || !geometry.bounds().contains(origin.offset(SIDE - 1, 0, SIDE - 1))) return Optional.empty();
        var key = key(origin, profile, revision);
        var cached = meshes.getIfPresent(key);
        if (cached != null) return cached;
        // Peer workers keep providing exact routes during a local mesh build.
        if (!building.add(key)) return Optional.empty();
        try {
            cached = meshes.getIfPresent(key);
            if (cached != null) return cached;
            var built = RecastCollisionMesh.capture(view, origin, SIDE, HEIGHT, SIDE).flatMap(input -> input.bake(profile));
            synchronized (this) {
                if (closed) {
                    built.ifPresent(NativeRecastMesh::close);
                    return Optional.empty();
                }
                meshes.put(key, built);
            }
            return built;
        } finally {
            building.remove(key);
        }
    }

    @Override public synchronized void close() {
        closed = true;
        meshes.invalidateAll();
        meshes.cleanUp();
    }
}
