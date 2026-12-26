package io.farfrontier.palemirror.frontier.v3.model.geometry;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BlockWorkAccessTest {
    private static final BlockPosition LOG = new BlockPosition(10, 64, 10);

    /** Flat ground at 63 surveyed from {@code floor} upward; the crown covers everything within three blocks at head height. */
    private static PedestrianRouteGeometry ground(int floor, boolean crown) {
        return new PedestrianRouteGeometry() {
            private boolean leaf(BlockPosition at) {
                return crown && at.y() == 65 && Math.abs(at.x() - LOG.x()) <= 3 && Math.abs(at.z() - LOG.z()) <= 3;
            }
            @Override public WorldBounds bounds() { return new WorldBounds(0, 0, 32, 32); }
            @Override public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
            @Override public boolean supportColumnKnown(int x, int z) { return false; }
            @Override public boolean clearanceKnown(SurfaceAnchor surface) { return true; }
            @Override public boolean blocked(SurfaceAnchor surface) {
                return leaf(surface.support().offset(0, 2, 0)) || surface.x() == LOG.x() && surface.z() == LOG.z();
            }
            @Override public Optional<NavigationCollisionView> collisions() {
                return Optional.of(at -> at.y() < floor ? Optional.empty()
                        : Optional.of(at.y() < 64 || leaf(at) ? NavigationCell.SOLID : NavigationCell.AIR));
            }
        };
    }

    private static BlockWorkAccess.Assessment assess(PedestrianRouteGeometry geometry) {
        return BlockWorkAccess.assess(geometry, LOG, BlockInteractionReach.VANILLA_ADULT_PEDESTRIAN);
    }

    @Test void aLowCrownLeavesNoFootingAndASurveyFromPartialHeightProvesIt() {
        assertFalse(assess(ground(40, false)).candidates().isEmpty());
        var covered = assess(ground(40, true));
        assertTrue(covered.candidates().isEmpty());
        assertTrue(covered.coverageComplete(), "rock far below the reach cannot hide a work place");
    }

    @Test void aSectionInsideTheReachThatIsNotSurveyedStaysUnknown() {
        assertFalse(assess(ground(62, true)).coverageComplete());
    }
}
