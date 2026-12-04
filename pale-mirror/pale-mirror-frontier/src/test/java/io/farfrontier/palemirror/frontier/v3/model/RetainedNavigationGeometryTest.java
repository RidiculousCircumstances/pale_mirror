package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RetainedNavigationGeometryTest {
    private static NavigationBlockState block(String kind) { return new NavigationBlockState(kind, Map.of()); }
    private static NavigationCell cell(NavigationBlockState block, boolean dry) {
        return new NavigationCell(NavigationShape.FULL, dry, Optional.of(block));
    }
    private static long builds() { return ((Number) RetainedNavigationGeometry.diagnostic().get("builds")).longValue(); }

    @Test void alternatingImagesAndAnotherWorkerReuseCompletedFactsWithoutResurrectingAColdRemoval() throws Exception {
        var point = new BlockPosition(123_455, 64, 654_320); var region = Region.at(point); var stone = block("minecraft:stone");
        var known = cell(stone, true); var observed = new NavigationGeometryState(1, Map.of(point, NavigationObservation.known(known)));
        var sources = Map.of(point, stone);
        var first = RetainedNavigationGeometry.facts(observed, sources);
        assertEquals(Optional.of(known), first.get(point));
        var removed = RetainedNavigationGeometry.facts(observed, Map.of(point, block("minecraft:air")));
        assertNull(removed.get(point), "the retained native stone must not override the newer COLD removal");
        long completed = builds();
        try (var executor = Executors.newSingleThreadExecutor()) {
            var reused = executor.submit(() -> RetainedNavigationGeometry.facts(observed, sources)).get(5, TimeUnit.SECONDS);
            assertEquals(first.in(region), reused.in(region));
            assertEquals(completed, builds(), "A→B→A on another worker must reuse A's completed regional producer, not rebuild and re-intern it");
        }
    }
    @Test void contextualDependenciesAcrossARegionEdgeIncludeAbsenceAndChangedSourceBlocks() {
        var point = new BlockPosition(-123_457, 64, -654_320); // x mod16=15
        var neighbor = point.offset(1, 0, 0); var door = block("test:contextual-door"); var stone = block("minecraft:stone");
        var sample = cell(door, true);
        var observed = new NavigationGeometryState(1, Map.of(point, NavigationObservation.known(sample, Map.of(neighbor, Optional.of(stone)))));
        var first = RetainedNavigationGeometry.facts(observed, Map.of(point, door, neighbor, stone));
        assertEquals(Optional.of(sample), first.get(point));
        var changed = RetainedNavigationGeometry.facts(observed, Map.of(point, door, neighbor, block("minecraft:air")));
        assertEquals(Optional.empty(), changed.get(point), "a changed COLD neighbor invalidates the captured collision shape");
        var noOwnedNeighbor = RetainedNavigationGeometry.facts(observed, Map.of(point, door));
        assertEquals(Optional.of(sample), noOwnedNeighbor.get(point), "an absent owner override preserves the native sample's own neighbor proof");
        assertEquals(Optional.empty(), RetainedNavigationGeometry.facts(observed, Map.of(point, door, neighbor, block("minecraft:air"))).get(point));
    }
    @Test void sourceDefinitionAbsenceExplicitUnknownAndKnownCollisionRemainDistinctAcrossReplays() {
        var point = new BlockPosition(300_001, 70, -300_001); var fluid = block("test:unsafe-fluid"); var sources = Map.of(point, fluid);
        var sample = cell(fluid, false);
        var known = new NavigationGeometryState(1, Map.of(), Map.of(fluid, NavigationObservation.known(sample)));
        var unknown = new NavigationGeometryState(2, Map.of(), Map.of(fluid, NavigationObservation.unavailable(NavigationObservation.Kind.NOT_OBSERVED)));
        assertEquals(Optional.of(sample), RetainedNavigationGeometry.facts(known, sources).get(point));
        assertEquals(Optional.empty(), RetainedNavigationGeometry.facts(unknown, sources).get(point));
        assertNull(RetainedNavigationGeometry.facts(NavigationGeometryState.empty(), sources).get(point));
        assertEquals(Optional.of(sample), RetainedNavigationGeometry.facts(known, sources).get(point));
        assertEquals(Optional.empty(), RetainedNavigationGeometry.facts(unknown, sources).get(point));
    }
}
