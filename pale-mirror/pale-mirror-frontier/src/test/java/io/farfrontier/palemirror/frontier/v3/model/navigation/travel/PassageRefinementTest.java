package io.farfrontier.palemirror.frontier.v3.model.navigation.travel;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.persistence.NavigationGeometryCodec;
import java.io.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PassageRefinementTest {
    @Test void aCoarseLegEndingInsideLearnedTerrainMustLeaveItInsteadOfRepeatedlyArrivingAtItsOwnOrigin() {
        var from = SurfaceAnchor.at(0, 64, 0); var to = SurfaceAnchor.at(1, 64, 0);
        var marker = new PassageRefinementArea("test:geography", new WorldBounds(-4, -4, 9, 9), UnitNavigationProfile.VILLAGER, from, to, 100);
        var corridor = new TravelCorridor("test:geography", List.of(new TravelCorridor.Point(.5, 65, .5), new TravelCorridor.Point(1.5, 65, .5)), List.of(1.0));
        PedestrianRouteGeometry world = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(-32, -32, 64, 64); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 64, z); }
            public boolean blocked(SurfaceAnchor at) { return false; }
        };
        var prepared = GeographicRouteRefinement.prepare(Set.of(marker), world, from, corridor);
        assertTrue(prepared.corridor().isEmpty());
        assertEquals(from, prepared.local().getFirst());
        assertTrue(prepared.local().size() > 1);
        assertFalse(marker.area().contains(prepared.local().getLast().support()), "an internal coarse endpoint is not an exit from the learned local problem");
        for (int n = 1; n < prepared.local().size(); n++) assertTrue(world.canTraverse(prepared.local().get(n - 1), prepared.local().get(n)));
        PedestrianRouteGeometry unknown = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return world.bounds(); }
            public SurfaceAnchor supportAt(int x, int z) { return marker.area().contains(new BlockPosition(x, 64, z)) ? world.supportAt(x, z) : null; }
            public boolean supportColumnKnown(int x, int z) { return supportAt(x, z) != null; }
            public boolean blocked(SurfaceAnchor at) { return false; }
        };
        assertTrue(assertThrows(KnownPedestrianNavigation.RouteUnavailable.class,
                () -> GeographicRouteRefinement.prepare(Set.of(marker), unknown, from, corridor)).awaitable());
        PedestrianRouteGeometry closed = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return world.bounds(); }
            public SurfaceAnchor supportAt(int x, int z) { return world.supportAt(x, z); }
            public boolean blocked(SurfaceAnchor at) { return !marker.area().contains(at.support()); }
        };
        assertFalse(assertThrows(KnownPedestrianNavigation.RouteUnavailable.class,
                () -> GeographicRouteRefinement.prepare(Set.of(marker), closed, from, corridor)).awaitable(), "known blocked exits cannot be turned into an unproduced wait or abstract crossing");
    }
    @Test void successiveRefinementLeavesNestedAndOverlappingAreasWithoutReturningToTheSameContact() {
        var from = SurfaceAnchor.at(0, 64, 0); var to = SurfaceAnchor.at(1, 64, 0);
        var outer = new PassageRefinementArea("test:geography", new WorldBounds(-4, -4, 9, 9), UnitNavigationProfile.VILLAGER, from, to, 100);
        var inner = new PassageRefinementArea("test:geography", new WorldBounds(-2, -2, 5, 5), UnitNavigationProfile.VILLAGER, from, to, 100);
        var overlap = new PassageRefinementArea("test:geography", new WorldBounds(0, -3, 8, 7), UnitNavigationProfile.VILLAGER, from, to, 100);
        PedestrianRouteGeometry world = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(-32, -32, 64, 64); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 64, z); }
            public boolean blocked(SurfaceAnchor at) { return false; }
        };
        var markers = new LinkedHashSet<>(List.of(inner, overlap, outer));
        var visited = new HashSet<SurfaceAnchor>();
        var at = from;
        for (int step = 0; step < 8; step++) {
            assertTrue(visited.add(at), "overlapping local areas must not bounce the traveller between old contacts");
            var end = step == 0 ? new TravelCorridor.Point(1.5, 65, .5) : new TravelCorridor.Point(24.5, 65, .5);
            var corridor = new TravelCorridor("test:geography", List.of(new TravelCorridor.Point(at.x() + .5, 65, at.z() + .5), end), List.of(32.0));
            var prepared = GeographicRouteRefinement.prepare(markers, world, at, corridor);
            if (prepared.corridor().isPresent()) {
                var point = prepared.corridor().orElseThrow().points().getLast();
                at = SurfaceAnchor.at((int) Math.floor(point.x()), 64, (int) Math.floor(point.z()));
            } else {
                assertTrue(prepared.local().size() > 1);
                for (int n = 1; n < prepared.local().size(); n++) assertTrue(world.canTraverse(prepared.local().get(n - 1), prepared.local().get(n)));
                at = prepared.local().getLast();
            }
            if (at.x() >= 8) return;
        }
        fail("successive local and macro segments never passed the overlapping areas");
    }
    @Test void localAttachmentUsesTheAdaptiveAtlasNeighbourhoodAndReturnsOnlyAFirstMovementSegment() {
        PedestrianRouteGeometry world = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(-16, -16, 176, 32); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 64, z); }
            public boolean blocked(SurfaceAnchor at) { return false; }
        };
        var from = SurfaceAnchor.at(0, 64, 0); var neighbour = SurfaceAnchor.at(128, 64, 0);
        var path = GeographicRouteRefinement.attach(world, from, List.of(neighbour));
        assertEquals(from, path.getFirst());
        assertTrue(path.size() > 1 && path.size() <= 64);
        assertTrue(path.getLast().manhattanDistance(neighbour) < from.manhattanDistance(neighbour));
        assertNotEquals(neighbour, path.getLast(), "a first segment cannot acknowledge the distant attachment contact");
        for (int n = 1; n < path.size(); n++) assertTrue(world.canTraverse(path.get(n - 1), path.get(n)));
        PedestrianRouteGeometry unknown = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return world.bounds(); }
            public SurfaceAnchor supportAt(int x, int z) { return x == 64 ? null : world.supportAt(x, z); }
            public boolean supportColumnKnown(int x, int z) { return x != 64; }
            public boolean blocked(SurfaceAnchor at) { return false; }
        };
        var missing = assertThrows(KnownPedestrianNavigation.RouteUnavailable.class, () -> GeographicRouteRefinement.attach(unknown, from, List.of(neighbour)));
        assertTrue(missing.awaitable(), "expanding a local attachment cannot turn missing terrain into a final refusal");
    }
    @Test void failedPreferredConnectorFindsAnotherLocalExitInUnchangedGeometry() {
        PedestrianRouteGeometry world = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(-64, -64, 128, 128); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 64, z); }
            public boolean blocked(SurfaceAnchor at) { return at.x() == 2 && Math.abs(at.z()) <= 30; }
        };
        var from = SurfaceAnchor.at(0, 64, 0); var to = SurfaceAnchor.at(5, 64, 0);
        var marker = new PassageRefinementArea("test:geography", new WorldBounds(-1, -1, 7, 3), UnitNavigationProfile.VILLAGER, from, to, 100);
        var corridor = new TravelCorridor("test:geography", List.of(new TravelCorridor.Point(.5, 65, .5), new TravelCorridor.Point(20.5, 65, .5)), List.of(20.0));
        var prepared = GeographicRouteRefinement.prepare(Set.of(marker), world, from, corridor);
        assertTrue(prepared.corridor().isEmpty(), "known local uncertainty cannot become an abstract COLD crossing");
        assertFalse(prepared.local().isEmpty(), "failed preferred connector must select another exit, rather than wait without a producer");
        assertEquals(from, prepared.local().getFirst());
        assertFalse(marker.area().contains(prepared.local().getLast().support()));
        assertTrue(prepared.local().stream().noneMatch(world::blocked));
    }
    @Test void nearbySteeringChoosesAConnectedSurfaceInsteadOfTheClosestIsolatedLayer() {
        var from = SurfaceAnchor.at(0, 64, 0);
        PedestrianRouteGeometry world = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(-32, -32, 64, 64); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, x == 20 && z == 0 ? 28 : 64, z); }
            public boolean supportColumnKnown(int x, int z) { return true; }
            public boolean blocked(SurfaceAnchor at) { return false; }
        };
        var target = new TravelCorridor.Point(20.5, 29, .5);
        var route = GeographicRouteRefinement.toward(world, from, target);
        assertEquals(from, route.getFirst());
        assertNotEquals(SurfaceAnchor.at(20, 28, 0), route.getLast());
        assertTrue(route.getLast().x() >= 17, "a valid nearby contact must advance toward the geographic leg");
        for (int n = 1; n < route.size(); n++) assertTrue(world.canTraverse(route.get(n - 1), route.get(n)));
        var onward = GeographicRouteRefinement.toward(world, route.getLast(), new TravelCorridor.Point(29.5, 65, .5));
        assertTrue(onward.getLast().x() > route.getLast().x(), "the next segment continues rather than reselecting the isolated target");
    }
    @Test void rejectedStraightAttachmentsUseOneConnectedLocalDetourWithoutOpeningTheBarrier() {
        var from = SurfaceAnchor.at(0, 64, 0); var blocked = SurfaceAnchor.at(4, 64, 0); var reachable = SurfaceAnchor.at(8, 64, 0);
        PedestrianRouteGeometry world = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(-8, -8, 32, 32); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 64, z); }
            public boolean supportColumnKnown(int x, int z) { return true; }
            public boolean blocked(SurfaceAnchor at) { return at.x() == 4 && Math.abs(at.z()) <= 2; }
        };
        var path = GeographicRouteRefinement.attach(world, from, List.of(blocked, reachable));
        assertEquals(from, path.getFirst()); assertEquals(reachable, path.getLast());
        assertTrue(path.stream().anyMatch(at -> Math.abs(at.z()) >= 3), "a refused straight connector needs an actual local detour");
        assertTrue(path.stream().noneMatch(world::blocked));
        for (int n = 1; n < path.size(); n++) assertTrue(world.canTraverse(path.get(n - 1), path.get(n)));
        var refusal = new PedestrianRouteResult(PedestrianRouteResult.Status.FORECAST_EXHAUSTED, List.of(), 0, 0, "coarse candidates exhausted");
        assertFalse(refusal.awaitable(), "a completed forecast failure has no unknown-geometry producer to wait for");
        assertNotEquals(PedestrianRouteResult.Status.NO_PATH, refusal.status(), "coarse exhaustion is not a physical disconnection proof");
    }
    @Test void learnedLocalFailureSurvivesCheckpointWithoutClaimingGlobalDisconnection() throws IOException {
        var from = SurfaceAnchor.at(0, 64, 0); var to = SurfaceAnchor.at(5, 64, 0);
        PedestrianRouteGeometry world = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(-4, -4, 16, 16); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 64, z); }
            public boolean blocked(SurfaceAnchor at) { return at.x() == 2 && at.z() >= -1 && at.z() <= 1; }
        };
        var bounded = new BoundedPedestrianGeometry(world, new WorldBounds(0, -1, 6, 3));
        assertEquals(PedestrianRouteResult.Status.NO_PATH, PedestrianRoutePlanning.calculate(bounded, from, to).status());
        var wider = PedestrianRoutePlanning.calculate(world, from, to);
        assertEquals(PedestrianRouteResult.Status.FOUND, wider.status(), "a failed local envelope cannot close the whole sector");
        assertTrue(wider.route().stream().anyMatch(at -> Math.abs(at.z()) >= 2));
        var marker = new PassageRefinementArea("test:geography", bounded.bounds(), UnitNavigationProfile.VILLAGER, from, to, 100);
        var learned = NavigationGeometryState.empty().learn(marker);
        var refreshed = learned.observe(learned.revision(), Map.of(new BlockPosition(1, 64, 0), NavigationObservation.known(NavigationCell.AIR)));
        var bytes = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(bytes)) { NavigationGeometryCodec.writeCheckpoint(out, refreshed); }
        NavigationGeometryState restored;
        try (var in = new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()))) { restored = NavigationGeometryCodec.readCheckpoint(in, world.bounds()); }
        assertEquals(Set.of(marker), restored.passages(), "unrelated observations/restart cannot permit COLD to bypass a known local problem");
        assertEquals(refreshed, restored);
        var corridor = new TravelCorridor("test:geography", List.of(new TravelCorridor.Point(-2.5, 65, .5), new TravelCorridor.Point(8.5, 65, .5)), List.of(22.0));
        var crossing = marker.crossing(corridor).orElseThrow();
        assertEquals(5, crossing.enter(), 1e-9); assertEquals(17, crossing.exit(), 1e-9);
        var prefix = corridor.prefix(crossing.enter() - 1);
        assertEquals(-.5, prefix.points().getLast().x(), 1e-9);
        assertEquals(corridor.points().getFirst(), prefix.points().getFirst());
        var elsewhere = new TravelCorridor("test:geography", List.of(new TravelCorridor.Point(-2.5, 65, 8.5), new TravelCorridor.Point(8.5, 65, 8.5)), List.of(22.0));
        assertTrue(marker.crossing(elsewhere).isEmpty(), "the learned area must not fence independent traffic");
    }
}
