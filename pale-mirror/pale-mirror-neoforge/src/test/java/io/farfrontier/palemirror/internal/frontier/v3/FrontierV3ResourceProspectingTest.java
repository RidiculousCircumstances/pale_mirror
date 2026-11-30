package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.WorldBounds;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3ResourceProspectingTest {
    @Test void sourceDiscoveryExpandsAfterItsInitialSurveyAndRetiresAtTheWorldBoundary() {
        var bounds = new WorldBounds(-35, -35, 90, 90);
        var original = new Region(0, 0);
        var cursor = new FrontierV3ResourceProspecting.Columns(bounds, new BlockPosition(0, 63, 0), 0, 16, List.of(original));
        assertEquals(Optional.of(original), cursor.current());
        assertEquals(Optional.of(original), cursor.current(), "failed admission cannot spend an unobserved column");
        cursor.observed(original);
        var next = cursor.current().orElseThrow();
        assertNotEquals(original, next, "a completed local sweep must not repeat the same interior forever");
        assertThrows(IllegalArgumentException.class, () -> cursor.observed(original));
        var observed = new HashSet<Region>();
        observed.add(original);
        for (int requests = 0; requests < 100 && cursor.current().isPresent(); requests++) {
            var column = cursor.current().orElseThrow();
            assertTrue(observed.add(column), "successive annuli may not resurvey their interiors");
            assertTrue(bounds.contains(new BlockPosition(column.x() * 16, 0, column.z() * 16)));
            assertTrue(bounds.contains(new BlockPosition(column.x() * 16 + 15, 0, column.z() * 16 + 15)));
            cursor.observed(column);
        }
        assertTrue(observed.contains(new Region(2, 2)), "the far accepted corner must remain discoverable");
        assertTrue(cursor.current().isEmpty());
        assertTrue(cursor.current().isEmpty(), "exhaustion must not restart at the first column");
    }
}
