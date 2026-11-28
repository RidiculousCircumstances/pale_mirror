package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCollisionView;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationShape;
import java.util.Arrays;
import java.util.Optional;

/** Captures a bounded window of collision solids in local coordinates for Recast. */
final class RecastCollisionMesh {
    private static final int MAX_BOXES = 16_384;
    private static final int VALUES_PER_BOX = 7;
    private final BlockPosition origin;
    private final int width, height, depth;
    private float[] solids = new float[VALUES_PER_BOX * 256];
    private int size;

    private RecastCollisionMesh(BlockPosition origin, int width, int height, int depth) {
        this.origin = origin;
        this.width = width;
        this.height = height;
        this.depth = depth;
    }

    /** Empty means insufficient known inputs or a window outside the bounded build envelope. */
    static Optional<RecastCollisionMesh> capture(NavigationCollisionView view, BlockPosition origin,
                                                 int width, int height, int depth) {
        if (width <= 0 || width > 32 || height <= 0 || height > 24 || depth <= 0 || depth > 32)
            throw new IllegalArgumentException("Invalid collision window dimensions");
        var result = new RecastCollisionMesh(origin, width, height, depth);
        for (int y = 0; y < height; y++) {
            for (int z = 0; z < depth; z++) {
                for (int x = 0; x < width; x++) {
                    var observed = view.cell(origin.offset(x, y, z));
                    if (observed.isEmpty()) return Optional.empty();
                    var cell = observed.orElseThrow();
                    var boxes = cell.shape().boxes();
                    if (result.size + boxes.size() + (cell.dry() ? 0 : 1) > MAX_BOXES) return Optional.empty();
                    for (var box : boxes) result.append(x, y, z, box, cell.supportSafe());
                    if (!cell.dry()) {
                        // Unsafe medium is occupied even where the shape has no boxes.
                        result.append(x, y, z, NavigationShape.FULL.boxes().getFirst(), false);
                    }
                }
            }
        }
        return Optional.of(result);
    }

    Optional<NativeRecastMesh> bake(UnitNavigationProfile profile) {
        if (size == 0) return Optional.empty();
        return NativeRecastMesh.bake(Arrays.copyOf(solids, size * VALUES_PER_BOX), width, height, depth, profile);
    }

    BlockPosition origin() { return origin; }

    private void append(int x, int y, int z, NavigationShape.Box box, boolean safeTop) {
        int offset = size * VALUES_PER_BOX;
        if (offset == solids.length) solids = Arrays.copyOf(solids, solids.length * 2);
        solids[offset] = (float) (x + box.minX());
        solids[offset + 1] = (float) (y + box.minY());
        solids[offset + 2] = (float) (z + box.minZ());
        solids[offset + 3] = (float) (x + box.maxX());
        solids[offset + 4] = (float) (y + box.maxY());
        solids[offset + 5] = (float) (z + box.maxZ());
        solids[offset + 6] = safeTop ? 1 : 0;
        size++;
    }
}
