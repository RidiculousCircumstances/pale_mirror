package io.farfrontier.palemirror.frontier.v3.model.geometry;

import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import java.util.Optional;

/** Read-only immutable facts for COLD/planners, or a bounded main-thread physical observation. */
@FunctionalInterface
public interface NavigationCollisionView {
    Optional<NavigationCell> cell(BlockPosition position);
    /** Coordinate reads let indexed immutable providers avoid an address object
     * on a cache hit. Other providers keep exactly the same observation policy. */
    default Optional<NavigationCell> cell(int x, int y, int z) {
        return cell(new BlockPosition(x, y, z));
    }
    /** Prepared ordinary-cell proof only; never reads missing source facts. CLEAR
     * covers the complete one-cell shape halo, BLOCKED requires an overlapping
     * non-passage cube. Both answers are invariant under passage operation.
     * Physical observations and wrappers with side effects keep the fallback. */
    enum PreparedVolume { CLEAR, BLOCKED, UNPREPARED }
    default PreparedVolume preparedVolume(double minX, double minY, double minZ,
                                          double maxX, double maxY, double maxZ) {
        return PreparedVolume.UNPREPARED;
    }
    /** Full-cube-only providers may retain their cheaper existing clearance path. */
    default boolean detailedAt(int x, int z) { return true; }
}
