package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.WorldBounds;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Search preference only: outside candidates remain pending, never blocked.
 * Geometry bounds, component proofs and physical movement permissions are unchanged. */
final class PedestrianSearchWindow {
    private final int minX, minZ, maxX, maxZ, maximumMargin;
    private int margin = 1, expansions;
    private Set<PedestrianRegion.Tile> preferred;
    void guide(Set<PedestrianRegion.Tile> corridor) { if (!corridor.isEmpty()) preferred = corridor; }
    long retainedBytes() { return preferred == null ? 0 : 64L * preferred.size(); }

    PedestrianSearchWindow(WorldBounds world, SurfaceAnchor start, List<SurfaceAnchor> targets) {
        int left = Math.floorDiv(start.x(), 16), right = left;
        int top = Math.floorDiv(start.z(), 16), bottom = top;
        for (var target : targets) {
            int x = Math.floorDiv(target.x(), 16), z = Math.floorDiv(target.z(), 16);
            left = Math.min(left, x); right = Math.max(right, x);
            top = Math.min(top, z); bottom = Math.max(bottom, z);
        }
        minX = left; maxX = right; minZ = top; maxZ = bottom;
        maximumMargin = Math.max(1, Math.max(Math.max(left - Math.floorDiv(world.minX(), 16),
                Math.floorDiv(world.maxXExclusive() - 1, 16) - right),
                Math.max(top - Math.floorDiv(world.minZ(), 16), Math.floorDiv(world.maxZExclusive() - 1, 16) - bottom)));
    }
    boolean contains(PedestrianRegion.Tile tile) {
        if (preferred != null) return preferred.contains(tile);
        return tile.x() >= (long) minX - margin && tile.x() <= (long) maxX + margin
                && tile.z() >= (long) minZ - margin && tile.z() <= (long) maxZ + margin;
    }
    void widen() {
        if (preferred != null) preferred = null;
        else margin = (int) Math.min(maximumMargin, 2L * margin);
        expansions++;
    }
    Map<String, Object> diagnostic(int forwardDeferred, int reverseDeferred) {
        // Rectangle bounds describe the ordinary fallback even while guided.
        return Map.of("marginTiles", margin, "expansions", expansions,
                "forwardDeferred", forwardDeferred, "reverseDeferred", reverseDeferred,
                "guided", preferred != null, "preferredTiles", preferred == null ? 0 : preferred.size(),
                "minTileX", (long) minX - margin, "maxTileX", (long) maxX + margin,
                "minTileZ", (long) minZ - margin, "maxTileZ", (long) maxZ + margin);
    }
}
