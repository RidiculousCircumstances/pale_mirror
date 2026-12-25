package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PedestrianWarmCorridorTest {
    @Test void neighbouringDiningContactsUseProvenEndpointGraphsWithoutSurveyingTheTrunkAgain() {
        var revision = PedestrianGeometryRevision.initial(); var reads = new AtomicInteger();
        var geometry = ground(revision, reads, false); var regions = new PedestrianRegionCache();
        var corridors = new PedestrianCorridorCache(); var start = SurfaceAnchor.at(1, 63, 1);
        var trunk = java.util.stream.IntStream.rangeClosed(1, 80).mapToObj(x -> SurfaceAnchor.at(x, 63, 1)).toList();
        var proof = new LinkedHashMap<PedestrianRegion.Tile, Object>();
        for (var point : trunk) {
            var tile = PedestrianRegion.Tile.at(point); proof.put(tile, revision.at(tile.x(), tile.z()));
        }
        corridors.remember(geometry, new PedestrianRouteResult(PedestrianRouteResult.Status.FOUND, trunk, 0, 0, "prior delivery"),
                new PedestrianRegionDependencies(geometry.bounds(), revision.scope(), revision.geometryScope(), proof));
        warm(regions, geometry, PedestrianRegion.Tile.at(start));
        warm(regions, geometry, PedestrianRegion.Tile.at(trunk.getLast()));
        reads.set(0);
        for (int z = 2; z < 10; z++) {
            var target = SurfaceAnchor.at(82, 63, z);
            var result = finish(new HierarchicalPedestrianSearch(geometry, start, target, regions, corridors));
            assertEquals(PedestrianRouteResult.Status.FOUND, result.status());
            assertEquals(start, result.route().getFirst()); assertEquals(target, result.route().getLast());
        }
        assertTrue(reads.get() <= 8 * 4, "only bounded endpoint checks remain; diners must not survey the hundred-cell trunk again: " + reads.get());

        // Same warm endpoints, but the previously proven middle passage changed.
        var changed = revision.changed(Set.of(new PedestrianGeometryRevision.Region(2, 0)));
        var blocked = ground(changed, reads, true);
        var result = finish(new HierarchicalPedestrianSearch(blocked, start, SurfaceAnchor.at(82, 63, 2), regions, corridors));
        assertEquals(PedestrianRouteResult.Status.NO_PATH, result.status(), "a retained trunk is not authority through a changed wall");
    }
    private static void warm(PedestrianRegionCache regions, PedestrianRouteGeometry geometry, PedestrianRegion.Tile tile) {
        for (int i = 0; i < 128; i++)
            if (regions.region(geometry, tile, HierarchicalPedestrianSearch.MIN_SLICE_WORK, () -> true).region() != null) return;
        fail("finite endpoint region did not finish");
    }
    private static PedestrianRouteResult finish(HierarchicalPedestrianSearch search) {
        for (int i = 0; i < 512; i++) {
            search.prepareReuse(); var result = search.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK);
            if (!result.awaitable()) return result;
        }
        throw new AssertionError("finite known passage did not finish");
    }
    private static PedestrianRouteGeometry ground(PedestrianGeometryRevision revision, AtomicInteger reads, boolean wall) {
        return new PedestrianRouteGeometry() {
            public Object version() { return revision; }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            public WorldBounds bounds() { return new WorldBounds(0, 0, 96, 16); }
            public SurfaceAnchor supportAt(int x, int z) { reads.incrementAndGet(); return SurfaceAnchor.at(x, 63, z); }
            public boolean blocked(SurfaceAnchor surface) { return wall && surface.x() == 40; }
        };
    }
}
