package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(30)
class PedestrianComponentBoundaryTest {
    @Test void aClosedIncidentBoundaryDoesNotRequireItsNeighborsInterior() {
        for (boolean alongZ : List.of(false, true)) {
            var revision = PedestrianGeometryRevision.initial();
            var geometry = new PedestrianRouteGeometry() {
                public WorldBounds bounds() { return new WorldBounds(0, 0, alongZ ? 32 : 1040, alongZ ? 1040 : 32); }
                public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
                public SurfaceAnchor supportAt(int x, int z) {
                    if ((alongZ ? x : z) >= 17) throw new AssertionError("closed boundary prepared unrelated interior");
                    return at(x, 63, z);
                }
                public boolean supportColumnKnown(int x, int z) { return true; }
                public boolean blocked(SurfaceAnchor p) {
                    int forward = alongZ ? p.z() : p.x(), side = alongZ ? p.x() : p.z();
                    return side >= 16 || forward < 1 || forward > 1027;
                }
            };
            var start = at(1, 63, 1); var goal = alongZ ? at(1, 63, 1025) : at(1025, 63, 1);
            try (var query = new HierarchicalPedestrianSearch(geometry, start, goal)) {
                var result = finish(query);
                assertEquals(PedestrianRouteResult.Status.FOUND, result.status(), result::reason);
                assertEquals(goal, result.route().getLast());
                KnownPedestrianNavigation.requireRoute(geometry, result.route());
            }
        }
    }

    @Test void anUnknownSecondLevelRemainsAWaitWithoutPreparingTheWholeNeighbor() {
        var revision = PedestrianGeometryRevision.initial();
        var geometry = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(0, 0, 1040, 16); }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            public SurfaceAnchor supportAt(int x, int z) {
                if (x >= 17 && x < 32) throw new AssertionError("unknown entry read beyond its incident boundary");
                return at(x, 63, z);
            }
            public boolean supportColumnKnown(int x, int z) { return x != 16; }
            public boolean blocked(SurfaceAnchor p) { return p.x() == 16; }
            public Set<BlockPosition> missingColumnGeometry(SurfaceAnchor from, int x, int z, boolean reverse) {
                return x == 16 ? Set.of(new BlockPosition(x, 64, z)) : Set.of();
            }
        };
        try (var query = new HierarchicalPedestrianSearch(geometry, at(1, 63, 1), at(1025, 63, 1))) {
            var result = finish(query);
            assertEquals(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY, result.status(), result::reason);
            assertTrue(result.missingGeometry().stream().anyMatch(p -> p.x() == 16 && p.y() == 64));
            assertTrue(result.route().isEmpty());
        }
    }

    @Test void incomingAndOutgoingProofsKeepAOneWayDropAcrossNegativeCoordinates() {
        var revision = PedestrianGeometryRevision.initial();
        var geometry = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(0, -16, 16, 32); }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            public SurfaceAnchor supportAt(int x, int z) { return at(x, z < 0 ? 67 : 63, z); }
            public boolean supportColumnKnown(int x, int z) { return true; }
            public boolean blocked(SurfaceAnchor p) { return false; }
            public SupportRange potentialSupportRange(SurfaceAnchor p, boolean reverse) {
                return new SupportRange(p.y() - (reverse ? 1 : 4), p.y() + (reverse ? 4 : 1));
            }
            public boolean canTraverse(SurfaceAnchor from, SurfaceAnchor to) { return potentialTransition(from, to); }
        };
        var cache = new PedestrianRegionCache();
        var north = graph(cache, geometry, new PedestrianRegion.Tile(0, -1));
        var south = graph(cache, geometry, new PedestrianRegion.Tile(0, 0));
        var outbound = frontier(cache, geometry, north, false);
        var inbound = frontier(cache, geometry, south, true);
        assertEquals(16, outbound.crossings().get(1).size());
        assertEquals(16, inbound.crossings().get(3).size());
        assertTrue(frontier(cache, geometry, north, true).crossings().get(1).isEmpty());
        assertTrue(frontier(cache, geometry, south, false).crossings().get(3).isEmpty());
        for (var hop : inbound.crossings().get(3)) {
            assertTrue(geometry.canTraverse(hop.neighbor(), hop.reached()));
            assertFalse(geometry.canTraverse(hop.reached(), hop.neighbor()));
        }
    }

    @Test void anAnalyticalPlaneCannotPublishCrossingsOutsideItsWorld() {
        var revision = PedestrianGeometryRevision.initial();
        var geometry = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(0, 0, 32, 16); }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            public OptionalInt uniformSupport(WorldBounds area) { return OptionalInt.of(63); }
            public SurfaceAnchor supportAt(int x, int z) { throw new AssertionError("positive plane proof reopened terrain"); }
            public boolean blocked(SurfaceAnchor p) { return false; }
        };
        var cache = new PedestrianRegionCache(); var region = graph(cache, geometry, new PedestrianRegion.Tile(0, 0));
        for (boolean reverse : List.of(false, true)) {
            var proof = frontier(cache, geometry, region, reverse);
            assertTrue(proof.complete()); assertEquals(16, proof.crossings().getFirst().size());
            for (int d = 1; d < 4; d++) assertTrue(proof.crossings().get(d).isEmpty());
            for (var hop : proof.crossings().getFirst()) assertTrue(geometry.bounds().contains(hop.neighbor().support()));
        }
    }

    @Test void aTruncatedUnknownCatalogueCannotCertifyClosedSides() {
        var revision = PedestrianGeometryRevision.initial();
        var geometry = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(-16, -16, 48, 48); }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            private boolean inside(int x, int z) { return x >= 0 && x < 16 && z >= 0 && z < 16; }
            public SurfaceAnchor supportAt(int x, int z) { return at(x, 0, z); }
            public List<SurfaceAnchor> surfacesAt(int x, int z) {
                var values = new ArrayList<SurfaceAnchor>();
                for (int y = 0; y < (inside(x, z) ? 16 : 64); y++) values.add(at(x, y * 4, z));
                return List.copyOf(values);
            }
            public boolean supportColumnKnown(int x, int z) { return true; }
            public boolean clearanceKnown(SurfaceAnchor p) { return inside(p.x(), p.z()); }
            public boolean blocked(SurfaceAnchor p) { return false; }
            public SupportRange potentialSupportRange(SurfaceAnchor p, boolean reverse) { return new SupportRange(-256, 256); }
            public boolean canTraverse(SurfaceAnchor from, SurfaceAnchor to) {
                return from.y() == to.y() || from.z() == 0 && to.z() == 0 && Math.min(from.x(), to.x()) == 0 && Math.abs(from.y() - to.y()) == 4;
            }
        };
        var cache = new PedestrianRegionCache(); var region = graph(cache, geometry, new PedestrianRegion.Tile(0, 0));
        assertEquals(1, region.componentCount());
        var proof = frontier(cache, geometry, region, false);
        assertEquals(4096, proof.gaps().size());
        assertFalse(proof.complete(), "absence of later crossings cannot become a negative proof after truncation");
    }

    private static SurfaceAnchor at(int x, int y, int z) { return SurfaceAnchor.at(x, y, z); }
    private static PedestrianRegion graph(PedestrianRegionCache cache, PedestrianRouteGeometry geometry, PedestrianRegion.Tile tile) {
        for (int n = 0; n < 100_000; n++) {
            var next = cache.topology(geometry, tile, 4096, () -> true);
            assertFalse(next.limited(), "fixture must fit the real regional capacity");
            if (next.region() != null) return next.region();
        }
        throw new AssertionError("graph did not finish");
    }
    private static PedestrianRegionFrontiers.Result frontier(PedestrianRegionCache cache, PedestrianRouteGeometry geometry,
            PedestrianRegion region, boolean reverse) {
        var cursor = cache.frontiers.cursor(geometry, region, region.component(region.surface(0)), reverse);
        for (int n = 0; n < 100_000; n++) {
            var next = cursor.advance(257, () -> true);
            assertTrue(next.work() <= 257); assertFalse(next.limited());
            if (next.result() != null) return next.result();
        }
        throw new AssertionError("incident proof did not finish");
    }
    private static PedestrianRouteResult finish(HierarchicalPedestrianSearch query) {
        for (int n = 0; n < 100_000; n++) {
            long before = query.workUnits(); var next = query.advance(257);
            assertTrue(query.workUnits() - before <= 257);
            if (next.status() != PedestrianRouteResult.Status.PLANNING) return next;
        }
        throw new AssertionError("route did not finish");
    }
}
