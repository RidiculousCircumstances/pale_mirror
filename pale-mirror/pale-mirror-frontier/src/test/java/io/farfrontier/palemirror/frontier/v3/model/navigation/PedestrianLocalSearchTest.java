package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.EvasionDestinations;
import io.farfrontier.palemirror.frontier.v3.model.combat.EvasionRouteGeometry;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PedestrianLocalSearchTest {
    @Test void escapingFindsAnAlternativePathToTheSameExitWithoutCrossingTheAttacker() {
        var terrain = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(0, 0, 8, 8); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
            public boolean blocked(SurfaceAnchor point) { return false; }
        };
        var start = SurfaceAnchor.at(1, 63, 3);
        var exit = SurfaceAnchor.at(6, 63, 3);
        var attacker = SurfaceAnchor.at(3, 63, 3);
        var ordinary = new PedestrianLocalSearch(terrain, start, exit, ignored -> { });
        ordinary.advance(1_000, () -> true);
        assertTrue(ordinary.result().contains(attacker));
        var request = EvasionRouteGeometry.apply(PedestrianRouteRequest.of(terrain, start, exit), attacker, terrain.bounds());
        var escape = new PedestrianLocalSearch(request.geometry(), start, exit, ignored -> { });
        escape.advance(1_000, () -> true);
        assertEquals(exit, escape.result().getLast());
        assertTrue(escape.result().stream().allMatch(step -> EvasionDestinations.avoidsAttacker(start, step, attacker)));
    }
    @Test void anOptimisticCostCutoffSurvivesYieldsAndRebaseWithoutInventingANegativeProof() {
        var ground = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(0, 0, 128, 4); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
            public boolean blocked(SurfaceAnchor point) { return false; }
        };
        var probe = new PedestrianLocalSearch(ground, SurfaceAnchor.at(1, 63, 1), SurfaceAnchor.at(100, 63, 1), ignored -> { }, false, 10);
        probe.advance(4, () -> true); assertFalse(probe.finished());
        probe.rebase(ground); probe.advance(4, () -> true); assertFalse(probe.finished());
        assertEquals(2, probe.advance(4, () -> true));
        assertTrue(probe.finished()); assertNull(probe.result());
        assertFalse(probe.disconnected()); assertFalse(probe.knowledgeBlocked());
        assertEquals(0, probe.advance(1000, () -> true), "a yielded shortcut cannot repeatedly recharge its cost bound");
    }
    @Test void aWarmRegionalDetourRemainsExecutableWithoutWaitingForBothLocalFloods() {
        var revision = PedestrianGeometryRevision.initial();
        var ground = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(0, 0, 64, 64); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
            public boolean blocked(SurfaceAnchor point) { return point.x() == 11 && point.z() < 48; }
            public Object version() { return revision; }
            public java.util.Optional<PedestrianGeometryRevision> regionalRevision() { return java.util.Optional.of(revision); }
        };
        var start = SurfaceAnchor.at(5, 63, 1); var target = SurfaceAnchor.at(20, 63, 1);
        var regions = new PedestrianRegionCache(); var itineraries = new PedestrianItineraryCache();
        var estimate = new HierarchicalPedestrianSearch(ground, start, target, regions, null, PedestrianRouteExtent.ESTIMATE, itineraries);
        PedestrianRouteResult known = null;
        for (int i = 0; i < 128; i++) {
            estimate.prepareReuse(); known = estimate.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK);
            estimate.preparePublication(); estimate.publishReuse();
            if (!known.awaitable()) break;
        }
        assertEquals(PedestrianRouteResult.Status.ESTIMATED, known.status());
        var search = new HierarchicalPedestrianSearch(ground, start, target, regions, null, PedestrianRouteExtent.COMPLETE, itineraries);
        search.prepareReuse(); var route = search.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK);
        assertEquals(PedestrianRouteResult.Status.FOUND, route.status(), "the already known detour must not wait behind fresh optimistic floods");
        assertEquals(start, route.route().getFirst()); assertEquals(target, route.route().getLast());
        assertTrue(route.route().stream().anyMatch(point -> point.z() >= 48));
        KnownPedestrianNavigation.requireRoute(ground, route.route());
    }
    @Test void settlementLengthJourneyUsesBoundedExactSearchWithoutSkippingSlopeOrClosedPassage() {
        java.util.function.Function<Boolean, PedestrianRouteGeometry> terrain = open -> new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(0, 0, 192, 5); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63 + x / 20, z); }
            public boolean blocked(SurfaceAnchor point) { return point.x() == 80 && (!open || point.z() != 3); }
        };
        var start = SurfaceAnchor.at(1, 63, 1); var target = SurfaceAnchor.at(160, 71, 1);
        var ground = terrain.apply(true);
        var search = new HierarchicalPedestrianSearch(ground, start, target);
        var result = search.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK);
        assertEquals(PedestrianRouteResult.Status.FOUND, result.status());
        assertEquals(0, result.regions(), "a feasible bounded cell path need not build layered regions for a 160-block trip");
        assertEquals(start, result.route().getFirst()); assertEquals(target, result.route().getLast());
        assertTrue(result.route().contains(SurfaceAnchor.at(80, 67, 3)));
        KnownPedestrianNavigation.requireRoute(ground, result.route());
        var closed = new HierarchicalPedestrianSearch(terrain.apply(false), start, target)
                .advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK * 2);
        assertEquals(PedestrianRouteResult.Status.NO_PATH, closed.status(), "longer optimism cannot walk through the sealed wall");
    }
    private static PedestrianRouteGeometry pocket(boolean observed, PedestrianGeometryRevision revision) {
        return new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(0, 0, 1024, 1024); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 0, z); }
            public Object version() { return revision; }
            public java.util.Optional<PedestrianGeometryRevision> regionalRevision() { return java.util.Optional.of(revision); }
            public boolean clearanceKnown(SurfaceAnchor surface) { return observed || surface.x() != 3 || surface.z() != 1; }
            public boolean blocked(SurfaceAnchor surface) {
                return !clearanceKnown(surface) || surface.x() == 3 && surface.z() <= 3 && surface.z() != 1
                        || surface.z() == 3 && surface.x() <= 3;
            }
        };
    }
    @Test void unknownEntranceToSmallPocketWaitsLocallyAndWakesWhenThatFactArrives() {
        var revision = PedestrianGeometryRevision.initial(); var geometry = pocket(false, revision);
        var start = SurfaceAnchor.at(5, 0, 1); var target = SurfaceAnchor.at(1, 0, 1);
        var missing = new BlockPosition(3, 0, 1);
        try (var planner = new CooperativePedestrianPlanner()) {
            planner.query(geometry, start, target);
            for (int i = 0; i < 10 && (planner.pendingCount() + planner.deferredCount()) > 0; i++) planner.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK);
            var result = planner.peek(geometry, start, target).orElseThrow();
            assertEquals(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY, result.status());
            assertEquals("TARGET_COMPONENT_NEEDS_GEOMETRY", result.reason());
            assertTrue(result.missingGeometry().contains(missing));
            assertEquals(0, result.regions(), "a finite exhausted local component must not flood 4096 regions");
            assertTrue(result.workUnits() < 40_000); assertEquals(0, (planner.pendingCount() + planner.deferredCount()));
            long spent = planner.workUnits();
            for (int i = 0; i < 20; i++) { planner.query(geometry, start, target); planner.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK); }
            assertEquals(spent, planner.workUnits(), "unchanged unknown geometry is not recurring search work");
            planner.drainChanges(); planner.geometryObserved(java.util.Set.of(missing));
            assertTrue(planner.drainChanges().stream().anyMatch(change -> change.kind() == PedestrianPlanningChange.Kind.INVALIDATED));
            var current = pocket(true, revision.changed(java.util.Set.of(new PedestrianGeometryRevision.Region(0, 0))));
            planner.query(current, start, target);
            for (int i = 0; i < 10 && (planner.pendingCount() + planner.deferredCount()) > 0; i++) planner.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK);
            assertEquals(PedestrianRouteResult.Status.FOUND, planner.peek(current, start, target).orElseThrow().status());
        }
    }
    @Test void reverseSearchTraversesIncomingEdgesAndReturnsTheOriginalTravelDirection() {
        var geometry = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(0, 0, 5, 1); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 0, z); }
            public boolean blocked(SurfaceAnchor surface) { return false; }
            public Object version() { return this; }
            public boolean canTraverse(SurfaceAnchor from, SurfaceAnchor to) {
                return to.x() == from.x() + 1 && to.z() == from.z();
            }
        };
        var start = SurfaceAnchor.at(0, 0, 0); var target = SurfaceAnchor.at(4, 0, 0);
        var reverse = new PedestrianLocalSearch(geometry, target, start, ignored -> { }, true);
        reverse.advance(1000, () -> true);
        assertEquals(start, reverse.result().getFirst()); assertEquals(target, reverse.result().getLast());
        for (int i = 1; i < reverse.result().size(); i++)
            assertTrue(geometry.canTraverse(reverse.result().get(i - 1), reverse.result().get(i)));
        var forbidden = new PedestrianLocalSearch(geometry, start, target, ignored -> { }, true);
        forbidden.advance(1000, () -> true);
        assertTrue(forbidden.disconnected()); assertNull(forbidden.result());
    }

    @Test void unknownNeighbourIsNotAProofOfDisconnectedness() {
        var geometry = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(0, 0, 5, 1); }
            public SurfaceAnchor supportAt(int x, int z) { return x == 2 ? null : SurfaceAnchor.at(x, 0, z); }
            public boolean blocked(SurfaceAnchor surface) { return false; }
            public Object version() { return this; }
        };
        var search = new PedestrianLocalSearch(geometry, SurfaceAnchor.at(0, 0, 0), SurfaceAnchor.at(4, 0, 0), ignored -> { });
        search.advance(1000, () -> true);
        assertTrue(search.finished()); assertFalse(search.disconnected()); assertNull(search.result());
    }
}
