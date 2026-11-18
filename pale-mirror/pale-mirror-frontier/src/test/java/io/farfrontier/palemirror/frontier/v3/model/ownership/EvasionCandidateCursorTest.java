package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EvasionCandidateCursorTest {
    @Test void aReachableSaferSurfaceCanBeTriedBeforeTheWholeTerrainAreaHasBeenRead() {
        var origin = SurfaceAnchor.at(0, 70, 0); var threat = Optional.of(SurfaceAnchor.at(2, 70, 0));
        var cursor = new EvasionCandidateCursor(origin, threat, 16); var probed = new ArrayList<TerrainColumn>();
        var candidates = new ArrayList<SurfaceAnchor>();
        for (int i = 0; i < 8; i++) candidates.addAll(cursor.next(column -> {
            probed.add(column); return List.of(SurfaceAnchor.at(column.x(), 72, column.z()));
        }));
        assertFalse(EvasionDestinations.rank(origin, threat, candidates, List.of(), EvasionRules.initial()).isEmpty());
        assertTrue(probed.size() < cursor.total()); assertFalse(cursor.exhausted());
        assertTrue(candidates.stream().allMatch(point -> point.y() == 72), "height comes from the known surface, never the origin floor");
    }
    @Test void aDelayedColumnKeepsItsContinuationAndTheFiniteFallbackNeverRepeatsACompletedProbe() {
        var cursor = new EvasionCandidateCursor(SurfaceAnchor.at(-5, 63, -8), Optional.empty(), 16);
        var waiting = new ArrayList<TerrainColumn>();
        assertThrows(IllegalStateException.class, () -> cursor.next(column -> { waiting.add(column); throw new IllegalStateException("observation pending"); }));
        assertEquals(0, cursor.visited()); var visited = new LinkedHashSet<TerrainColumn>();
        cursor.next(column -> { assertEquals(waiting.getFirst(), column); assertTrue(visited.add(column)); return List.of(); });
        while (!cursor.exhausted()) cursor.next(column -> { assertTrue(visited.add(column), "completed columns are not replayed after an empty/blocked result"); return List.of(); });
        assertEquals(cursor.total(), visited.size()); assertTrue(cursor.next(column -> fail("exhausted cursor cannot read again")).isEmpty());
    }
}
