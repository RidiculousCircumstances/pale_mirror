package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class PedestrianDepartureTopologyTest {
    private static final SurfaceAnchor ORIGIN = SurfaceAnchor.at(8, 63, 8), EAST = ORIGIN.offset(1, 0, 0), WEST = ORIGIN.offset(-1, 0, 0);
    private static PedestrianRouteGeometry base(AtomicInteger reads) {
        var revision = PedestrianGeometryRevision.initial();
        return new PedestrianRouteGeometry() {
            public Object version() { return revision; }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            public WorldBounds bounds() { return new WorldBounds(0, 0, 32, 16); }
            public SurfaceAnchor supportAt(int x, int z) {
                reads.incrementAndGet(); var at = SurfaceAnchor.at(x, 63, z);
                return Set.of(ORIGIN, EAST, WEST).contains(at) ? at : null;
            }
            public boolean supportColumnKnown(int x, int z) { return true; }
            public boolean blocked(SurfaceAnchor at) { return false; }
        };
    }
    private static PedestrianRouteGeometry departure(PedestrianRouteGeometry base, SurfaceAnchor outward, boolean known) {
        var revision = base.regionalRevision().orElseThrow().changed(Set.of(PedestrianGeometryRevision.Region.at(ORIGIN.support())));
        return new PedestrianRouteGeometry() {
            public PedestrianRouteGeometry sharedGeometry() { return base; }
            public Optional<SurfaceAnchor> departureSupport() { return Optional.of(ORIGIN); }
            public Object version() { return revision; }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            public WorldBounds bounds() { return base.bounds(); }
            public SurfaceAnchor supportAt(int x, int z) { return base.supportAt(x, z); }
            public boolean supportColumnKnown(int x, int z) { return true; }
            public boolean blocked(SurfaceAnchor at) { return at.equals(ORIGIN) && !known; }
            public boolean clearanceKnown(SurfaceAnchor at) { return !at.equals(ORIGIN) || known; }
            public boolean canTraverse(SurfaceAnchor from, SurfaceAnchor to) {
                if (to.equals(ORIGIN)) return false;
                return from.equals(ORIGIN) ? known && to.equals(outward) : base.canTraverse(from, to);
            }
        };
    }
    private static PedestrianRegion compile(PedestrianRegionCache cache, PedestrianRouteGeometry geometry) {
        PedestrianRegion region = null;
        for (int n = 0; n < 4096 && region == null; n++) {
            var next = cache.topology(geometry, new PedestrianRegion.Tile(0, 0), 32, () -> true);
            assertTrue(next.work() <= 32); region = next.region();
        }
        assertNotNull(region); return region;
    }
    private static PedestrianRouteResult search(PedestrianRegionCache cache, PedestrianRouteGeometry geometry, SurfaceAnchor target) {
        var query = new HierarchicalPedestrianSearch(PedestrianRouteRequest.of(geometry, ORIGIN, target), cache, null, null);
        PedestrianRouteResult result = null;
        for (int n = 0; n < 4096; n++) {
            result = query.advance(128);
            if (result.status() != PedestrianRouteResult.Status.PLANNING) break;
        }
        return result;
    }
    @Test void aWarmSharedPathCannotReturnThroughTheIndividualOriginAndInventAnotherExit() {
        var cache = new PedestrianRegionCache(); var base = base(new AtomicInteger());
        var shared = compile(cache, base);
        var prior = cache.refine(base, shared, EAST, WEST);
        while (prior.result() == null) prior.advance(128);
        assertEquals(List.of(EAST, ORIGIN, WEST), prior.result());
        var eastOnly = departure(base, EAST, true); compile(cache, eastOnly);
        assertEquals(PedestrianRouteResult.Status.NO_PATH, search(cache, eastOnly, WEST).status());
        assertEquals(List.of(ORIGIN, EAST), search(cache, eastOnly, EAST).route());
        var westOnly = departure(base, WEST, true); compile(cache, westOnly);
        assertEquals(List.of(ORIGIN, WEST), search(cache, westOnly, WEST).route());
        assertEquals(PedestrianRouteResult.Status.NO_PATH, search(cache, westOnly, EAST).status());
        assertEquals(List.of(EAST, ORIGIN, WEST), prior.result(), "individual connectors cannot mutate the shared map");
    }
    @Test void missingActualFootprintCannotBorrowTheClearSharedCentre() {
        var cache = new PedestrianRegionCache(); var base = base(new AtomicInteger()); compile(cache, base);
        var unknown = departure(base, EAST, false); compile(cache, unknown);
        var result = search(cache, unknown, EAST);
        assertEquals(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY, result.status());
        assertTrue(result.missingGeometry().contains(ORIGIN.support()));
    }
}
