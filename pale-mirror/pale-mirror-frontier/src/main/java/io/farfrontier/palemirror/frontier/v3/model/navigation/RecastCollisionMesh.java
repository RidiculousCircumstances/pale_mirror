package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCollisionView;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationShape;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/** Captures the known levels of a tile as solid spans, including solid barriers for unobserved volume. */
final class RecastCollisionMesh {
    private static final int MAX_BOXES = 16_384, MAX_HEIGHT = 96;
    private static final int VALUES_PER_BOX = 7;
    private final int minimumY, height;
    private float[] solids = new float[VALUES_PER_BOX * 256];
    private int size;

    private RecastCollisionMesh(int minimumY, int height) {
        this.minimumY = minimumY;
        this.height = height;
    }

    static Optional<RecastCollisionMesh> capture(PedestrianRouteGeometry geometry, NavigationCollisionView view,
            BlockPosition planarOrigin, int side, UnitNavigationProfile body) {
        int minimum = Integer.MAX_VALUE, maximum = Integer.MIN_VALUE;
        var columns = new ArrayList<List<SurfaceAnchor>>(side * side);
        for (int z = 0; z < side; z++) {
            for (int x = 0; x < side; x++) {
                var column = geometry.surfacesAt(planarOrigin.x() + x, planarOrigin.z() + z);
                columns.add(column);
                for (var surface : column) {
                    minimum = Math.min(minimum, surface.y());
                    maximum = Math.max(maximum, surface.y());
                }
            }
        }
        if (maximum < minimum) return Optional.empty();
        int ceiling = body.bodyLayers() + 3;
        long height = (long) maximum - minimum + ceiling + 2;
        if (height > MAX_HEIGHT) return Optional.empty();
        var result = new RecastCollisionMesh(minimum - 2, (int) height);
        for (int z = 0; z < side; z++) {
            for (int x = 0; x < side; x++) {
                if (view.detailedAt(planarOrigin.x() + x, planarOrigin.z() + z)) {
                    if (!result.captureColumn(view, planarOrigin, x, z)) return Optional.empty();
                } else if (!result.captureSurveyColumn(geometry, columns.get(z * side + x), x, z)) {
                    return Optional.empty();
                }
            }
        }
        return Optional.of(result);
    }

    /** Full-cube terrain already owns an exact height catalogue. Export those supports directly. */
    private boolean captureSurveyColumn(PedestrianRouteGeometry geometry, List<SurfaceAnchor> supports, int x, int z) {
        if (supports.isEmpty()) return append(x, 0, z, x + 1, height, z + 1, false);
        for (var support : supports) {
            int y = support.y() - minimumY;
            boolean traversable = geometry.clearanceKnown(support) && !geometry.blocked(support);
            if (!append(x, y, z, x + 1, y + 1, z + 1, traversable)) return false;
        }
        return true;
    }

    private boolean captureColumn(NavigationCollisionView view, BlockPosition planarOrigin, int x, int z) {
        int runBegin = 0;
        boolean fullRun = false, safeRun = false;
        for (int y = 0; y < height; y++) {
            var observed = view.cell(new BlockPosition(planarOrigin.x() + x, minimumY + y, planarOrigin.z() + z));
            var cell = observed.orElse(null);
            boolean full = cell == null || !cell.dry() || cell.shape().equals(NavigationShape.FULL);
            boolean safe = cell != null && cell.dry() && cell.supportSafe();
            if (fullRun && (!full || safe != safeRun)) {
                if (!append(x, runBegin, z, x + 1, y, z + 1, safeRun)) return false;
                fullRun = false;
            }
            if (full) {
                if (!fullRun) {
                    fullRun = true;
                    safeRun = safe;
                    runBegin = y;
                }
            } else if (cell != null) {
                for (var box : cell.shape().boxes()) {
                    if (!append((float) (x + box.minX()), (float) (y + box.minY()), (float) (z + box.minZ()),
                            (float) (x + box.maxX()), (float) (y + box.maxY()), (float) (z + box.maxZ()), safe)) return false;
                }
            }
        }
        return !fullRun || append(x, runBegin, z, x + 1, height, z + 1, safeRun);
    }

    Optional<NativeRecastMesh.Tile> bake(int tileX, int tileZ, UnitNavigationProfile profile) {
        if (size == 0) return Optional.empty();
        return NativeRecastMesh.bake(Arrays.copyOf(solids, size * VALUES_PER_BOX), tileX, tileZ, minimumY, height, profile);
    }

    private boolean append(float minX, float minY, float minZ, float maxX, float maxY, float maxZ, boolean safeTop) {
        if (size == MAX_BOXES) return false;
        int offset = size * VALUES_PER_BOX;
        if (offset == solids.length) solids = Arrays.copyOf(solids, solids.length * 2);
        solids[offset] = minX;
        solids[offset + 1] = minY;
        solids[offset + 2] = minZ;
        solids[offset + 3] = maxX;
        solids[offset + 4] = maxY;
        solids[offset + 5] = maxZ;
        solids[offset + 6] = safeTop ? 1 : 0;
        size++;
        return true;
    }
}
