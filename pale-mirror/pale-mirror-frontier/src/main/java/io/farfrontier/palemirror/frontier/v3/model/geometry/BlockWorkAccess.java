package io.farfrontier.palemirror.frontier.v3.model.geometry;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteGeometry;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import java.util.*;

/** Common multi-level work access candidates. Does not select work, reserve space or calculate a route. */
public final class BlockWorkAccess {
    private BlockWorkAccess() { }
    public record Assessment(List<SurfaceAnchor> candidates, Map<Region, Set<BlockPosition>> missingGeometry) {
        public Assessment {
            candidates = List.copyOf(candidates);
            var copy = new HashMap<Region, Set<BlockPosition>>();
            missingGeometry.forEach((region, points) -> copy.put(region, Set.copyOf(points)));
            missingGeometry = Map.copyOf(copy);
        }
        public boolean coverageComplete() { return missingGeometry.isEmpty(); }
    }
    public static List<SurfaceAnchor> candidates(PedestrianRouteGeometry geometry, BlockPosition target, BlockInteractionReach reach) {
        return assess(geometry, target, reach).candidates();
    }
    /** An empty known set is not a proof that unknown terrain has no work contact. */
    public static Assessment assess(PedestrianRouteGeometry geometry, BlockPosition target, BlockInteractionReach reach) {
        var result = new ArrayList<SurfaceAnchor>(); int radius = Math.ceilDiv(reach.radiusMilli(), 1000);
        var missing = new HashMap<Region, Set<BlockPosition>>();
        for (int x = target.x() - radius; x <= target.x() + radius; x++)
            for (int z = target.z() - radius; z <= target.z() + radius; z++) {
                if (!geometry.bounds().contains(new BlockPosition(x, target.y(), z))) continue;
                if (!reachableSectionKnown(geometry, x, z, target, reach))
                    missing.computeIfAbsent(new Region(x >> 4, z >> 4), ignored -> new HashSet<>());
                for (var surface : geometry.surfacesAt(x, z)) if (reach.contains(surface, target)) {
                    if (!geometry.clearanceKnown(surface)) {
                        missing.computeIfAbsent(Region.at(surface.support()), ignored -> new HashSet<>());
                        for (var point : geometry.missingGeometry(surface))
                            missing.computeIfAbsent(Region.at(point), ignored -> new HashSet<>()).add(point);
                    } else if (geometry.clearStation(surface)) result.add(surface);
                }
            }
        return new Assessment(result, missing);
    }
    /** A survey may start above the world's floor. Only the part of a column from
     * which this block can be reached, with room for the body, decides the answer. */
    private static boolean reachableSectionKnown(PedestrianRouteGeometry geometry, int x, int z, BlockPosition target, BlockInteractionReach reach) {
        if (geometry.supportColumnKnown(x, z)) return true;
        var view = geometry.collisions().orElse(null);
        if (view == null) return false;
        int radius = Math.ceilDiv(reach.radiusMilli() + reach.eyeAboveSupportMilli(), 1000);
        for (int y = target.y() - radius; y <= target.y() + radius; y++) {
            if (!reach.contains(SurfaceAnchor.at(x, y, z), target)) continue;
            for (int part = 0; part <= 2; part++) if (view.cell(new BlockPosition(x, y + part, z)).isEmpty()) return false;
        }
        return true;
    }
}
