package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PedestrianSoftCostScaleTest {
    @Test void aSmallCellPenaltyDoesNotSendRegionalMovementAroundAHundredBlockDetour() {
        var revision = PedestrianGeometryRevision.initial();
        var geometry = new PedestrianRouteGeometry() {
            public Object version() { return revision; }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            public WorldBounds bounds() { return new WorldBounds(0, 0, 1056, 80); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
            public boolean blocked(SurfaceAnchor at) {
                return at.z() != 1 && at.z() != 65 && at.x() != 1 && at.x() != 1050;
            }
            public int traversalPenalty(SurfaceAnchor at) {
                return at.z() == 1 && (at.x() == 511 || at.x() == 512) ? 12 : 0;
            }
        };
        var start = SurfaceAnchor.at(1, 63, 1); var target = SurfaceAnchor.at(1050, 63, 1);
        // This route exceeds the bounded local probe, so the result exercises
        // regional choice and subsequent exact refinement, not just local A*.
        var search = new HierarchicalPedestrianSearch(geometry, start, target);
        PedestrianRouteResult result = null;
        for (int n = 0; n < 4096; n++) {
            result = search.advance(65_536);
            if (result.status() != PedestrianRouteResult.Status.PLANNING) break;
        }
        assertEquals(PedestrianRouteResult.Status.FOUND, result.status());
        assertEquals(start, result.route().getFirst()); assertEquals(target, result.route().getLast());
        assertTrue(result.route().stream().allMatch(at -> at.z() == 1),
                "24 cell steps of soft cost are cheaper than128 extra walking steps");
        for (int n = 1; n < result.route().size(); n++)
            assertTrue(geometry.canTraverse(result.route().get(n - 1), result.route().get(n)));
    }
}
