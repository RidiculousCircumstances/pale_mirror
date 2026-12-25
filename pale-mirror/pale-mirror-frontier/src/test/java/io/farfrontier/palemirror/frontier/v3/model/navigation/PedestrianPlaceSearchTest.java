package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PedestrianPlaceSearchTest {
    @Test void anUnknownSideBranchCannotHideAKnownDetourOutsideThePlaceRectangle() {
        var version = PedestrianGeometryRevision.initial();
        var unknown = at(4, 0);
        PedestrianRouteGeometry terrain = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(-32, -32, 80, 80); }
            public SurfaceAnchor supportAt(int x, int z) { return at(x, z); }
            public boolean blocked(SurfaceAnchor point) { return point.x() == 5 && point.z() < 25; }
            public boolean clearanceKnown(SurfaceAnchor point) { return !point.equals(unknown); }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(version); }
        };
        try (var query = search(terrain, List.of(at(40, 40)), at(0, 0), List.of(at(10, 0)), PedestrianRouteExtent.COMPLETE)) {
            var result = finish(query);
            assertEquals(PedestrianRouteResult.Status.FOUND, result.status());
            assertTrue(result.route().stream().anyMatch(point -> point.z() >= 25));
            assertFalse(result.route().contains(unknown));
            KnownPedestrianNavigation.requireRoute(terrain, result.route());
        }
    }
    @Test void anOffNetworkDepartureDoesNotProbeEveryRemoteDestinationBeforeLocalMovement() {
        var terrain = ground(Set.of(), Set.of());
        var remoteReads = new java.util.concurrent.atomic.AtomicInteger();
        PedestrianRouteGeometry counted = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return terrain.bounds(); }
            public SurfaceAnchor supportAt(int x, int z) { return terrain.supportAt(x, z); }
            public boolean blocked(SurfaceAnchor point) { return terrain.blocked(point); }
            public boolean clearanceKnown(SurfaceAnchor point) {
                if (point.x() >= 50) remoteReads.incrementAndGet();
                return terrain.clearanceKnown(point);
            }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return terrain.regionalRevision(); }
        };
        var geometry = new PedestrianPlaceGeometry(counted, new PedestrianPlaceNetwork(List.of(at(100, 0), at(101, 0))));
        var query = new PedestrianPlaceSearch(geometry, at(0, 0), List.of(at(4, 0), at(100, 2)),
                PedestrianRouteExtent.ACTIVITY_SEGMENT, ignored -> { });
        try {
            PedestrianRouteResult result;
            do { result = query.advance(17, () -> true, true); }
            while (result.status() == PedestrianRouteResult.Status.PLANNING);
            assertEquals(PedestrianRouteResult.Status.FOUND, result.status());
            assertEquals(at(4, 0), result.route().getLast());
            KnownPedestrianNavigation.requireRoute(terrain, result.route());
            assertEquals(0, remoteReads.get(), "unreachable hint-network attachments must not delay the ready local destination");
        } finally { query.close(); }
    }
    @Test void coldDepartureUsesAReadyPrefixUntilAWholeConnectionIsCertified() {
        var terrain = ground(Set.of(), Set.of()); var supports = new ArrayList<SurfaceAnchor>();
        for (int x = 0; x <= 1000; x++) supports.add(at(x, 0));
        var geometry = new PedestrianPlaceGeometry(terrain, new PedestrianPlaceNetwork(supports));
        var cold = PedestrianRouteRequest.toAny(geometry, at(0, 0), List.of(at(1000, 0)), PedestrianRouteExtent.COLD_CONNECTION);
        try (var first = new HierarchicalPedestrianSearch(cold, new PedestrianRegionCache(), null, null)) {
            var prefix = finish(first);
            assertEquals(PedestrianRouteResult.Status.SEGMENT_READY, prefix.status()); assertEquals(64, prefix.route().size());
        }
        try (var discovery = new HierarchicalPedestrianSearch(PedestrianRouteRequest.toAny(geometry, at(0, 0), List.of(at(1000, 0)), PedestrianRouteExtent.COMPLETE),
                new PedestrianRegionCache(), null, null)) {
            assertEquals(PedestrianRouteResult.Status.FOUND, finish(discovery).status());
        }
        try (var next = new HierarchicalPedestrianSearch(cold, new PedestrianRegionCache(), null, null)) {
            var result = finish(next);
            assertEquals(PedestrianRouteResult.Status.FOUND, result.status()); assertEquals(1001, result.route().size());
            KnownPedestrianNavigation.requireRoute(terrain, result.route());
        }
    }
    @Test void learnedConnectionSurvivesYieldAndKeepsItsPublicationDependencies() {
        var terrain = ground(Set.of(), Set.of()); var supports = new ArrayList<SurfaceAnchor>();
        for (int x = 0; x <= 100; x++) supports.add(at(x, 0));
        var geometry = new PedestrianPlaceGeometry(terrain, new PedestrianPlaceNetwork(supports));
        var first = new HierarchicalPedestrianSearch(PedestrianRouteRequest.toAny(geometry, at(0, 0), List.of(at(100, 0)), PedestrianRouteExtent.COMPLETE),
                new PedestrianRegionCache(), null, null);
        assertEquals(PedestrianRouteResult.Status.FOUND, finish(first).status()); first.close();
        var query = PedestrianRouteRequest.toAny(geometry, at(5, 0), List.of(at(95, 0)), PedestrianRouteExtent.COMPLETE);
        try (var next = new HierarchicalPedestrianSearch(query, new PedestrianRegionCache(), null, null)) {
            PedestrianRouteResult result = null;
            for (int i = 0; i < 10_000; i++) {
                long before = next.workUnits(); result = next.advance(3);
                assertTrue(next.workUnits() >= before && next.workUnits() - before <= 3);
                if (result.status() != PedestrianRouteResult.Status.PLANNING) break;
                assertTrue(next.rebase(geometry));
            }
            assertEquals(PedestrianRouteResult.Status.FOUND, result.status());
            assertEquals(at(5, 0), result.route().getFirst()); assertEquals(at(95, 0), result.route().getLast());
            KnownPedestrianNavigation.requireRoute(terrain, result.route());
            next.preparePublication();
            assertTrue(next.preparedRead().orElseThrow().matches(query));
        }
    }
    private static SurfaceAnchor at(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
    private static PedestrianRouteGeometry ground(Set<SurfaceAnchor> blocked, Set<SurfaceAnchor> unknown) {
        var revision = PedestrianGeometryRevision.initial();
        return new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(-10000, -10000, 20000, 20000); }
            public SurfaceAnchor supportAt(int x, int z) { return at(x, z); }
            public boolean blocked(SurfaceAnchor point) { return blocked.contains(point); }
            public boolean clearanceKnown(SurfaceAnchor point) { return !unknown.contains(point); }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
        };
    }
    private static PedestrianRouteResult finish(HierarchicalPedestrianSearch search) {
        for (int i = 0; i < 200_000; i++) {
            long before = search.workUnits();
            var result = search.advance(17);
            assertTrue(search.workUnits() - before <= 17, "every preparation stage must fit the same granted slice");
            if (result.status() != PedestrianRouteResult.Status.PLANNING) return result;
        }
        throw new AssertionError("local query failed to finish within its intrinsic work bound");
    }
    private static HierarchicalPedestrianSearch search(PedestrianRouteGeometry terrain, Collection<SurfaceAnchor> supports,
            SurfaceAnchor from, List<SurfaceAnchor> targets, PedestrianRouteExtent extent) {
        var geometry = new PedestrianPlaceGeometry(terrain, new PedestrianPlaceNetwork(supports));
        return new HierarchicalPedestrianSearch(PedestrianRouteRequest.toAny(geometry, from, targets, extent), new PedestrianRegionCache(), null, null);
    }
    @Test void longDeclaredStreetDoesNotCompileSurroundingWorldRegions() {
        var supports = new ArrayList<SurfaceAnchor>();
        for (int x = 0; x <= 1500; x++) supports.add(at(x, 0));
        var terrain = ground(Set.of(), Set.of());
        var result = finish(search(terrain, supports, at(0, 0), List.of(at(1500, 0)), PedestrianRouteExtent.ACTIVITY_SEGMENT));
        assertEquals(PedestrianRouteResult.Status.SEGMENT_READY, result.status());
        assertEquals(64, result.route().size()); assertEquals(Optional.of(at(1500, 0)), result.destination());
        assertEquals(0, result.regions());
        KnownPedestrianNavigation.requireRoute(terrain, result.route());
    }
    @Test void blockedStreetRepairsLocallyAndRespectsTheMovementHorizon() {
        var supports = new ArrayList<SurfaceAnchor>();
        for (int x = 0; x <= 12; x++) supports.add(at(x, 0));
        var terrain = ground(Set.of(at(2, 0)), Set.of());
        var query = new PedestrianPlaceSearch(new PedestrianPlaceGeometry(terrain, new PedestrianPlaceNetwork(supports)),
                at(0, 0), List.of(at(12, 0)), new PedestrianRouteExtent(5), ignored -> { });
        PedestrianRouteResult result;
        do { result = query.advance(17, () -> true, true); } while (result.status() == PedestrianRouteResult.Status.PLANNING);
        assertEquals(PedestrianRouteResult.Status.SEGMENT_READY, result.status());
        assertEquals(5, result.route().size()); assertFalse(result.route().contains(at(2, 0)));
        KnownPedestrianNavigation.requireRoute(terrain, result.route());
    }
    @Test void missingGeometryNeverBecomesAGlobalNoPathOrAnInventedStreet() {
        var declared = List.of(at(0, 0), at(1, 0), at(2, 0));
        var unknown = new HashSet<SurfaceAnchor>();
        for (int x = -8; x <= 8; x++) for (int z = -8; z <= 8; z++) if (x != 0 || z != 0) unknown.add(at(x, z));
        var result = finish(search(ground(Set.of(), unknown), declared, at(0, 0), List.of(at(2, 0)), PedestrianRouteExtent.COMPLETE));
        assertEquals(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY, result.status());
        assertFalse(result.missingGeometry().isEmpty()); assertTrue(result.route().isEmpty());
    }
    @Test void undeclaredConnectionUsesBoundedExactRepair() {
        var terrain = ground(Set.of(), Set.of());
        var result = finish(search(terrain, List.of(at(0, 0), at(100, 0)), at(0, 0), List.of(at(100, 0)), PedestrianRouteExtent.COMPLETE));
        assertEquals(PedestrianRouteResult.Status.FOUND, result.status());
        assertEquals(0, result.regions()); KnownPedestrianNavigation.requireRoute(terrain, result.route());
    }
    @Test void offStreetEndpointsAttachUsingActualDirectedGeometry() {
        var supports = new ArrayList<SurfaceAnchor>();
        for (int x = 0; x <= 40; x++) supports.add(at(x, 0));
        var terrain = ground(Set.of(at(0, 1)), Set.of());
        var result = finish(search(terrain, supports, at(0, 2), List.of(at(40, 2)), PedestrianRouteExtent.COMPLETE));
        assertEquals(PedestrianRouteResult.Status.FOUND, result.status());
        assertEquals(at(0, 2), result.route().getFirst()); assertEquals(at(40, 2), result.route().getLast());
        KnownPedestrianNavigation.requireRoute(terrain, result.route());
    }
    @Test void zeroLengthCandidateStillRequiresAnActualSupport() {
        var point = at(0, 0);
        var result = finish(search(ground(Set.of(point), Set.of()), List.of(point), point, List.of(point), PedestrianRouteExtent.COMPLETE));
        assertEquals(PedestrianRouteResult.Status.NO_PATH, result.status());
    }
    @Test void anEstimatePublishesItsOwnWitnessWithoutARegionalItinerary() {
        var terrain = ground(Set.of(), Set.of()); var declared = new ArrayList<SurfaceAnchor>();
        for (int x = 0; x <= 1600; x++) declared.add(at(x, 0));
        var geometry = new PedestrianPlaceGeometry(terrain, new PedestrianPlaceNetwork(declared));
        var request = PedestrianRouteRequest.toAny(geometry, at(0, 0), List.of(at(1500, 0), at(1600, 0)), PedestrianRouteExtent.ESTIMATE);
        try (var planner = new CooperativePedestrianPlanner()) {
            planner.retainDemandKeys(Set.of(PedestrianDemandKey.of(request))); PedestrianRouteResult result = null;
            for (int i = 0; i < 256; i++) {
                result = planner.query(request, PedestrianPlanningService.ORDINARY);
                if (result.status() != PedestrianRouteResult.Status.PLANNING) break;
                planner.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK);
            }
            assertEquals(PedestrianRouteResult.Status.ESTIMATED, result.status());
            assertEquals(at(1500, 0), result.estimate().orElseThrow().destination());
            assertEquals(1500, result.estimate().orElseThrow().estimatedEdges());
            assertTrue(result.route().isEmpty(), "an estimate is not a movement receipt");
            assertEquals(0, result.regions());
        }
    }

    @Test void missingStreetAndAnInsufficientLocalEnvelopeContinueTheSameQuery() {
        var revision = PedestrianGeometryRevision.initial();
        var terrain = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(0, 0, 128, 48); }
            public SurfaceAnchor supportAt(int x, int z) { return at(x, z); }
            public boolean blocked(SurfaceAnchor point) { return point.x() == 40 && point.z() <= 32; }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
        };
        var from = at(1, 1); var to = at(80, 1);
        var geometry = new PedestrianPlaceGeometry(terrain, new PedestrianPlaceNetwork(List.of(from, to)));
        var query = PedestrianRouteRequest.of(geometry, from, to);
        var search = new HierarchicalPedestrianSearch(query, new PedestrianRegionCache(), null, null);
        boolean refined = false;
        PedestrianRouteResult result = null;
        for (int i = 0; i < 10000; i++) {
            result = search.advance(1024);
            if (search.progress().phase().contains("PLACE_REFINED")) {
                refined = true;
                assertTrue(search.rebase(new PedestrianPlaceGeometry(terrain, geometry.places)));
            }
            if (result.status() != PedestrianRouteResult.Status.PLANNING) break;
        }
        assertTrue(refined, "insufficient metadata must have an actual continuation, not pin the job");
        assertEquals(PedestrianRouteResult.Status.FOUND, result.status());
        assertEquals(from, result.route().getFirst()); assertEquals(to, result.route().getLast());
        assertTrue(result.route().stream().anyMatch(point -> point.z() > 32));
        KnownPedestrianNavigation.requireRoute(terrain, result.route());
        search.preparePublication();
        assertTrue(search.preparedRead().orElseThrow().matches(query), "precision refinement retains the caller's original query identity");
        try (var planner = new CooperativePedestrianPlanner()) {
            planner.retainDemandKeys(Set.of(PedestrianDemandKey.of(query)));
            PedestrianRouteResult scheduled = null;
            for (int i = 0; i < 256; i++) {
                scheduled = planner.query(query, PedestrianPlanningService.ORDINARY);
                if (scheduled.status() != PedestrianRouteResult.Status.PLANNING) break;
                planner.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK);
            }
            assertEquals(PedestrianRouteResult.Status.FOUND, scheduled.status(), "refinement must still acquire the shared scheduler's heavy slot");
            KnownPedestrianNavigation.requireRoute(terrain, scheduled.route());
        }
    }
}
