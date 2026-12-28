package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell;
import java.util.OptionalInt;

/** Heights around a founding place, with sums that answer for any rectangle at once. */
final class VillageLand {
    static final int REACH = 176, SIDE = 2 * REACH + 1;
    final int originX, originZ;
    private final int[][] height = new int[SIDE][SIDE];
    /** No ground to stand on, or water above it. */
    private final boolean[][] closed = new boolean[SIDE][SIDE];
    private final long[][] sum = new long[SIDE + 1][SIDE + 1], squares = new long[SIDE + 1][SIDE + 1];
    private final int[][] shut = new int[SIDE + 1][SIDE + 1];

    record Ground(double mean, double spread, int cells) { }

    VillageLand(TerrainSurfacePlan terrain, BlockPosition centre) {
        originX = centre.x() - REACH; originZ = centre.z() - REACH;
        var survey = terrain.surveyedTerrain().orElseThrow();
        for (int x = 0; x < SIDE; x++) for (int z = 0; z < SIDE; z++) {
            OptionalInt ground = survey.groundAt(originX + x, originZ + z);
            closed[x][z] = ground.isEmpty() || survey.cellAt(new BlockPosition(originX + x, ground.getAsInt() + 1, originZ + z))
                    .filter(NavigationCell::dry).isEmpty();
            height[x][z] = ground.orElse(0);
            sum[x + 1][z + 1] = sum[x][z + 1] + sum[x + 1][z] - sum[x][z] + height[x][z];
            squares[x + 1][z + 1] = squares[x][z + 1] + squares[x + 1][z] - squares[x][z] + (long) height[x][z] * height[x][z];
            shut[x + 1][z + 1] = shut[x][z + 1] + shut[x + 1][z] - shut[x][z] + (closed[x][z] ? 1 : 0);
        }
    }
    static boolean inside(int x, int z) { return x >= 0 && z >= 0 && x < SIDE && z < SIDE; }
    int height(int x, int z) { return height[x][z]; }
    boolean closed(int x, int z) { return closed[x][z]; }
    /** Null where the rectangle leaves the land or touches closed ground. */
    Ground ground(int x0, int z0, int x1, int z1) {
        if (!inside(x0, z0) || !inside(x1, z1) || box(shut, x0, z0, x1, z1) > 0) return null;
        int cells = (x1 - x0 + 1) * (z1 - z0 + 1);
        double mean = (double) box(sum, x0, z0, x1, z1) / cells;
        return new Ground(mean, Math.sqrt(Math.max(0, (double) box(squares, x0, z0, x1, z1) / cells - mean * mean)), cells);
    }
    private static long box(long[][] s, int x0, int z0, int x1, int z1) { return s[x1 + 1][z1 + 1] - s[x0][z1 + 1] - s[x1 + 1][z0] + s[x0][z0]; }
    private static int box(int[][] s, int x0, int z0, int x1, int z1) { return s[x1 + 1][z1 + 1] - s[x0][z1 + 1] - s[x1 + 1][z0] + s[x0][z0]; }
}
