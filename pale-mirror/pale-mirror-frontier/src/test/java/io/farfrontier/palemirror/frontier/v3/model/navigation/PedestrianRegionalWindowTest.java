package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(30)
class PedestrianRegionalWindowTest {
    @Test void aReadyJoinDoesNotPrepareTheRemainingSideOfItsRegion() {
        var observing = new AtomicBoolean();
        var revision = PedestrianGeometryRevision.initial();
        PedestrianRouteGeometry geometry = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(0, 0, 1040, 32); }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            public SurfaceAnchor supportAt(int x, int z) {
                if (observing.get() && x >= 496 && x < 512 && z >= 17)
                    throw new AssertionError("a proven join waited for an unrelated southern interior");
                return at(x, z);
            }
            public boolean supportColumnKnown(int x, int z) { return true; }
            public boolean blocked(SurfaceAnchor point) { return false; }
        };
        var cache = new PedestrianRegionCache();
        for (int x = 0; x <= 64; x++) {
            warm(cache, geometry, x, 0);
            if (x != 31) warm(cache, geometry, x, 1);
        }
        observing.set(true);
        var result = finish(new HierarchicalPedestrianSearch(geometry, at(1, 1), at(1025, 1), cache));
        assertEquals(PedestrianRouteResult.Status.FOUND, result.status(), result::reason);
        assertEquals(at(1025, 1), result.route().getLast());
        KnownPedestrianNavigation.requireRoute(geometry, result.route());
    }

    @Test void aKnownDetourOutsideTheInitialWindowRemainsReachable() {
        var geometry = wall();
        try (var query = new HierarchicalPedestrianSearch(geometry, at(0, 0), at(10, 0))) {
            var result = finish(query);
            assertEquals(PedestrianRouteResult.Status.FOUND, result.status(), result::reason);
            assertTrue(result.route().stream().anyMatch(point -> Math.abs(point.z()) > 96),
                    "the only physical connection leaves the initial preferred corridor");
            KnownPedestrianNavigation.requireRoute(geometry, result.route());
        }
    }

    @Test void exactPlaceProgressExposesTheActiveChildRatherThanEmptyOuterQueues() {
        var geometry = new PedestrianPlaceGeometry(wall(), new PedestrianPlaceNetwork(List.of(at(-30, 80))));
        try (var query = new HierarchicalPedestrianSearch(PedestrianRouteRequest.of(geometry, at(0, 0), at(10, 0)),
                new PedestrianRegionCache(), null, null)) {
            boolean inspected = false;
            for (int turn = 0; turn < 100_000; turn++) {
                var result = query.advance(97); var progress = query.progress();
                if (progress.phase().equals("PLACE_REFINED:REGIONAL_EXPANSION") && progress.regions() > 2) {
                    var image = query.inspectConnectivity();
                    if (!((Map<?, ?>) image.get("forwardHead")).isEmpty() || !((Map<?, ?>) image.get("reverseHead")).isEmpty()) {
                        assertTrue(progress.nodes() > 0, "active child has discovered components");
                        assertTrue(progress.queued() > 0, "active child retains its frontier");
                        assertEquals(query.workUnits(), progress.workSinceReset());
                        inspected = true; break;
                    }
                }
                if (result.status() != PedestrianRouteResult.Status.PLANNING) break;
            }
            assertTrue(inspected, "the scenario must reach the exact regional continuation");
        }
    }

    @Test void knowledgePublicationWhileWideningKeepsTheDeferredDetour() {
        var revision = PedestrianGeometryRevision.initial();
        var geometry = wall(revision);
        try (var query = new HierarchicalPedestrianSearch(geometry, at(0, 0), at(10, 0))) {
            boolean refreshed = false;
            for (int turn = 0; turn < 100_000; turn++) {
                var result = query.advance(17);
                if (query.progress().phase().equals("REGIONAL_WINDOW_WIDENING")) {
                    var image = query.inspectConnectivity();
                    var head = (Map<?, ?>) image.get("deferredForwardHead");
                    if (head.isEmpty()) head = (Map<?, ?>) image.get("deferredReverseHead");
                    if (!head.isEmpty()) {
                        var node = (PedestrianReachability.Node) head.get("node");
                        var tile = node.tile();
                        var next = wall(revision.changed(Set.of(new PedestrianGeometryRevision.Region(tile.x(), tile.z()))));
                        assertTrue(query.resumeKnowledge(next), "a deferred physical region can publish new knowledge");
                        var finished = finish(query);
                        assertEquals(PedestrianRouteResult.Status.FOUND, finished.status(), finished::reason);
                        KnownPedestrianNavigation.requireRoute(next, finished.route());
                        refreshed = true; break;
                    }
                }
                if (result.status() != PedestrianRouteResult.Status.PLANNING) break;
            }
            assertTrue(refreshed, "the setup must interrupt a sliced window continuation");
        }
    }

    private static PedestrianRouteGeometry wall() {
        return wall(PedestrianGeometryRevision.initial());
    }
    private static PedestrianRouteGeometry wall(PedestrianGeometryRevision revision) {
        return new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(-48, -128, 96, 256); }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            public SurfaceAnchor supportAt(int x, int z) { return at(x, z); }
            public boolean supportColumnKnown(int x, int z) { return true; }
            public boolean blocked(SurfaceAnchor point) { return point.x() == 5 && Math.abs(point.z()) <= 96; }
        };
    }
    private static SurfaceAnchor at(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
    private static void warm(PedestrianRegionCache cache, PedestrianRouteGeometry geometry, int x, int z) {
        for (int turn = 0; turn < 1000; turn++)
            if (cache.topology(geometry, new PedestrianRegion.Tile(x, z), 8192, () -> true).region() != null) return;
        fail("fixture graph did not finish");
    }
    private static PedestrianRouteResult finish(HierarchicalPedestrianSearch query) {
        for (int turn = 0; turn < 200_000; turn++) {
            long before = query.workUnits(); var result = query.advance(257);
            assertTrue(query.workUnits() >= before && query.workUnits() - before <= 257,
                    "continuing a window and moving deferred candidates must share the work grant");
            if (result.status() != PedestrianRouteResult.Status.PLANNING) return result;
        }
        throw new AssertionError("physical search did not finish: " + query.progress());
    }
}
