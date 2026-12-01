package io.farfrontier.palemirror.frontier.v3.model.navigation.travel;

import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TravelTrajectoryTest {
    @Test void remainingCorridorExcludesCompletedHistoryAndKeepsFractionalCost() {
        var path = new TravelCorridor("geography", List.of(new TravelCorridor.Point(0, 70, 0),
                new TravelCorridor.Point(100, 80, 0), new TravelCorridor.Point(200, 80, 0)), List.of(200d, 100d));
        var remaining = path.suffix(250);
        assertEquals(new TravelCorridor.Point(150, 80, 0), remaining.points().getFirst());
        assertEquals(50, remaining.totalCost());
        assertEquals(150, remaining.envelope().minX(), "changes behind this leg must not invalidate its remaining path");
        assertEquals(path.pointAt(275), remaining.pointAt(25));
        var joined = path.prefix(250).followedBy(remaining);
        assertEquals(path.totalCost(), joined.totalCost());
        assertEquals(path.pointAt(275), joined.pointAt(275));
        assertEquals(0, path.suffix(path.totalCost()).totalCost());
    }
    @Test void checkpointsAndPaceChangesPreserveSubCellPositionAcrossTerrainBoundaries() {
        var path = new TravelCorridor("geography", List.of(new TravelCorridor.Point(0.25, 70, 0.75),
                new TravelCorridor.Point(32.25, 70, 0.75), new TravelCorridor.Point(64.25, 78, 0.75)), List.of(32d, 64d));
        var direct = TravelTrajectory.depart(path, 100, .5);
        assertEquals(new TravelCorridor.Point(32.25, 70, .75), direct.pointAt(164));
        assertEquals(new TravelCorridor.Point(40.25, 72, .75), direct.pointAt(196));
        var stepped = direct;
        for (long tick = 101; tick <= 195; tick++) stepped = stepped.checkpoint(tick);
        assertEquals(direct.pointAt(196), stepped.pointAt(196));
        assertEquals(direct.arrivalTick(), stepped.arrivalTick());
        var slowed = direct.withPace(173, .25);
        assertEquals(direct.pointAt(173), slowed.pointAt(173));
        assertEquals(direct.workAt(173) + 5, slowed.workAt(193));
        assertFalse(slowed.arrivedBy(slowed.arrivalTick() - 1));
        assertEquals(path.points().getLast(), slowed.pointAt(slowed.arrivalTick()));
    }
}
