package io.farfrontier.palemirror.visuals.genesis;

import io.farfrontier.palemirror.api.LinearFeatureKind;
import io.farfrontier.palemirror.api.LinearFeaturePlan;
import io.farfrontier.palemirror.api.VisualBounds;
import io.farfrontier.palemirror.api.VisualPoint;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SettlementLayoutGeometryTest {
    @Test void horizontalContactIncludesDiagonalNeighboursButNotAnEmptyColumn() {
        var bounds = new VisualBounds(new VisualPoint(-4, 2, -4), new VisualPoint(-2, 3, -2));
        for (var point : List.of(new VisualPoint(-3, 100, -3), new VisualPoint(-2, 100, -2),
                new VisualPoint(-1, 100, -1), new VisualPoint(-5, -100, -5))) {
            var other = new VisualBounds(point, point);
            assertTrue(bounds.touchesOrOverlaps(other));
            assertTrue(other.touchesOrOverlaps(bounds));
        }
        var gap = new VisualBounds(new VisualPoint(0, 2, -3), new VisualPoint(0, 3, -3));
        assertFalse(bounds.touchesOrOverlaps(gap));
        assertFalse(gap.touchesOrOverlaps(bounds));
        assertEquals(0, SettlementLayoutGeometry.distanceFrom(bounds, -3, -3));
        assertEquals(1, SettlementLayoutGeometry.distanceFrom(bounds, -1, -1));
        assertEquals(3, SettlementLayoutGeometry.distanceFrom(bounds, 1, -6));
    }

    @Test void localCoordinatesRotateForAllDirectionsIncludingNegativeTurns() {
        var anchor = new VisualPoint(-10, 50, 20);
        var expected = List.of(new VisualPoint(-7, 54, 22), new VisualPoint(-12, 54, 23),
                new VisualPoint(-13, 54, 18), new VisualPoint(-8, 54, 17));
        for (int turn = -4; turn < 8; turn++)
            assertEquals(expected.get(Math.floorMod(turn, 4)), SettlementLayoutGeometry.local(anchor, 2, 3, 4, turn));
    }

    @Test void rasterPreservesDirectionalRoundingAndDegenerateSegmentDuplicates() {
        var from = new VisualPoint(-3, 4, 2); var to = new VisualPoint(0, 2, 1);
        assertEquals(List.of(from, new VisualPoint(-2, 4, 2), new VisualPoint(-1, 3, 2), to),
                SettlementLayoutGeometry.raster(from, to));
        assertEquals(List.of(to, new VisualPoint(-1, 2, 1), new VisualPoint(-2, 3, 1), from),
                SettlementLayoutGeometry.raster(to, from));
        assertEquals(List.of(from, from), SettlementLayoutGeometry.raster(from, from));
        var above = new VisualPoint(-3, 9, 2);
        assertEquals(List.of(from, above), SettlementLayoutGeometry.raster(from, above));
        var feature = new LinearFeaturePlan("repeated", LinearFeatureKind.FREIGHT_ROAD,
                List.of(from, from, above), 1, true);
        assertEquals(List.of(from, from, above), SettlementLayoutGeometry.raster(feature));
    }
}
