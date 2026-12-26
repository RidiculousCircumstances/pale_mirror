package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PedestrianPlaceConnectionsTest {
    private static SurfaceAnchor at(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
    private static PedestrianRouteGeometry ground(PedestrianGeometryRevision revision, Set<SurfaceAnchor> blocked) {
        return new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(-128, -128, 256, 256); }
            public SurfaceAnchor supportAt(int x, int z) { return at(x, z); }
            public boolean blocked(SurfaceAnchor at) { return blocked.contains(at); }
            public boolean clearanceKnown(SurfaceAnchor at) { return true; }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
        };
    }
    private static List<SurfaceAnchor> line(int first, int last, int z) {
        var path = new ArrayList<SurfaceAnchor>();
        for (int x = first; x <= last; x++) path.add(at(x, z));
        return path;
    }
    private static List<SurfaceAnchor> finish(PedestrianPlaceConnections.Search query) {
        if (query == null) return null;
        try {
            for (int i = 0; i < 50_000; i++) {
                long before = query.work(); query.advance(3, () -> true);
                assertTrue(query.work() >= before && query.work() - before <= 3);
                if (query.finished()) return query.result();
            }
            fail("a finite learned connection must complete or fall back"); return null;
        } finally { query.close(); }
    }
    @Test void directedConnectionsJoinAcrossActivitiesWithoutInventingReverseAccess() {
        var geometry = ground(PedestrianGeometryRevision.initial(), Set.of());
        PedestrianPlaceConnections.remember(geometry, line(0, 30, 0));
        var turn = new ArrayList<SurfaceAnchor>();
        for (int z = 0; z <= 20; z++) turn.add(at(30, z));
        PedestrianPlaceConnections.remember(geometry, turn);
        var path = finish(PedestrianPlaceConnections.search(geometry, at(2, 0), List.of(at(30, 18)), ignored -> { }));
        assertNotNull(path); assertEquals(at(2, 0), path.getFirst()); assertEquals(at(30, 18), path.getLast());
        assertEquals(47, path.size()); KnownPedestrianNavigation.requireRoute(geometry, path);
        assertNull(finish(PedestrianPlaceConnections.search(geometry, at(30, 18), List.of(at(2, 0)), ignored -> { })));
    }
    @Test void crossingCertifiedLegsDoNotMakeTheWorkerWalkAnInteriorCycle() {
        var geometry = ground(PedestrianGeometryRevision.initial(), Set.of());
        PedestrianPlaceConnections.remember(geometry, line(0, 20, 0));
        var detour = new ArrayList<SurfaceAnchor>();
        for (int z = 0; z <= 10; z++) detour.add(at(20, z));
        for (int x = 19; x >= 10; x--) detour.add(at(x, 10));
        for (int z = 9; z >= -5; z--) detour.add(at(10, z));
        PedestrianPlaceConnections.remember(geometry, detour);
        var path = finish(PedestrianPlaceConnections.search(geometry, at(2, 0), List.of(at(10, -5)), ignored -> { }));
        assertNotNull(path); assertEquals(at(2, 0), path.getFirst()); assertEquals(at(10, -5), path.getLast());
        assertEquals(new HashSet<>(path).size(), path.size(), "interior intersections are not mandatory work stops");
        assertEquals(13, path.size() - 1, "the certified outgoing tail already starts at the first crossing");
        KnownPedestrianNavigation.requireRoute(geometry, path);
        var journey = new TimedKnownRoute(new MovementOrder(new io.farfrontier.palemirror.frontier.v3.api.SubjectId("work:route"),
                new io.farfrontier.palemirror.frontier.v3.api.SubjectId("resident:route"), 1, 1, List.of(path.getLast()),
                TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.EXACT_STATION), path, 100, 10, 1);
        assertEquals(230, journey.arrivalTick(), "execution consumes the same finalized physical path");
    }
    private static List<SurfaceAnchor> around() {
        var path = new ArrayList<SurfaceAnchor>();
        for (int z = 0; z <= 20; z++) path.add(at(0, z));
        for (int x = 1; x <= 5; x++) path.add(at(x, 20));
        for (int z = 19; z >= 0; z--) path.add(at(5, z));
        return path;
    }
    @Test void neighbouringPlacesAreNotReachedAlongADistantTroddenPath() {
        var open = ground(PedestrianGeometryRevision.initial(), Set.of());
        PedestrianPlaceConnections.remember(open, around());
        var path = finish(PedestrianPlaceConnections.search(open, at(0, 0), List.of(at(5, 0)), ignored -> { }));
        assertEquals(line(0, 5, 0), path, "the open ground between two learned legs is the shorter way");
        // A real barrier between them leaves the learned way around it in use.
        var wall = new HashSet<SurfaceAnchor>(); for (int z = -127; z < 20; z++) wall.add(at(3, z));
        var walled = ground(PedestrianGeometryRevision.initial(), wall);
        PedestrianPlaceConnections.remember(walled, around());
        assertEquals(around(), finish(PedestrianPlaceConnections.search(walled, at(0, 0), List.of(at(5, 0)), ignored -> { })));
    }
    @Test void learnedDetourIsNotKeptWhenItsGroundChangesDuringTheShortcutSearch() {
        var revision = PedestrianGeometryRevision.initial();
        var wall = new HashSet<SurfaceAnchor>(); for (int z = -127; z < 20; z++) wall.add(at(3, z));
        PedestrianPlaceConnections.remember(ground(revision, wall), around());
        var changed = revision.changed(Set.of(new PedestrianGeometryRevision.Region(0, 1)));
        var closed = new HashSet<>(wall); closed.add(at(3, 20));
        for (int steps = 1; steps < 400; steps += 7) {
            var search = PedestrianPlaceConnections.search(ground(revision, wall), at(0, 0), List.of(at(5, 0)), ignored -> { });
            for (int i = 0; i < steps && !search.finished(); i++) search.advance(1, () -> true);
            if (search.finished()) { search.close(); break; }
            search.rebase(ground(changed, closed));
            assertNull(finish(search), "after " + steps);
        }
    }
    @Test void changedPassageAndForeignAccessCannotReusePositiveConnection() {
        var revision = PedestrianGeometryRevision.initial(); var geometry = ground(revision, Set.of());
        PedestrianPlaceConnections.remember(geometry, line(0, 40, 0));
        var changed = revision.changed(Set.of(new PedestrianGeometryRevision.Region(1, 0)));
        var closed = ground(changed, Set.of(at(20, 0)));
        assertNull(finish(PedestrianPlaceConnections.search(closed, at(0, 0), List.of(at(40, 0)), ignored -> { })));
        assertNull(PedestrianPlaceConnections.search(ground(PedestrianGeometryRevision.initial(), Set.of()), at(0, 0), List.of(at(40, 0)), ignored -> { }));
        // A remote observation does not invalidate the local positive witness.
        var remote = ground(revision.changed(Set.of(new PedestrianGeometryRevision.Region(5, 5))), Set.of());
        assertNotNull(finish(PedestrianPlaceConnections.search(remote, at(0, 0), List.of(at(40, 0)), ignored -> { })));
        // Different tasks may share exactly equal local facts. A changed local
        // permission still changes the regional token and refuses that reuse.
        var otherTask = ground(revision.inScope(new Object()), Set.of());
        assertNotNull(finish(PedestrianPlaceConnections.search(otherTask, at(0, 0), List.of(at(40, 0)), ignored -> { })));
        var denied = ground(changed.inScope(new Object()), Set.of(at(20, 0)));
        assertNull(finish(PedestrianPlaceConnections.search(denied, at(0, 0), List.of(at(40, 0)), ignored -> { })));
    }
    @Test void privateDepartureAttachesWithoutGrantingTheExceptionToAnotherActor() {
        var base = ground(PedestrianGeometryRevision.initial(), Set.of(at(0, 0)));
        var privateDeparture = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return base.bounds(); }
            public SurfaceAnchor supportAt(int x, int z) { return at(x, z); }
            public boolean blocked(SurfaceAnchor point) { return false; }
            public boolean clearanceKnown(SurfaceAnchor point) { return true; }
            public PedestrianRouteGeometry sharedGeometry() { return base; }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return base.regionalRevision(); }
        };
        var expected = line(0, 40, 0);
        PedestrianPlaceConnections.remember(privateDeparture, expected);
        var path = finish(PedestrianPlaceConnections.search(privateDeparture, at(0, 0), List.of(at(40, 0)), ignored -> { }));
        assertNotNull(path); assertEquals(expected, path);
        assertNull(finish(PedestrianPlaceConnections.search(base, at(0, 0), List.of(at(40, 0)), ignored -> { })));
    }
    @Test void compatibleRefreshWhileYieldedDoesNotLoseProgressOrPublishBrokenRoute() {
        var revision = PedestrianGeometryRevision.initial(); var geometry = ground(revision, Set.of());
        PedestrianPlaceConnections.remember(geometry, line(0, 100, 0));
        var search = PedestrianPlaceConnections.search(geometry, at(0, 0), List.of(at(100, 0)), ignored -> { });
        assertNotNull(search);
        for (int i = 0; i < 20_000 && !search.finished(); i++) {
            long before = search.work(); search.advance(1, () -> true);
            assertTrue(search.work() >= before);
            search.rebase(ground(revision, Set.of()));
        }
        assertTrue(search.finished()); assertNotNull(search.result()); search.close();
        var stale = PedestrianPlaceConnections.search(geometry, at(0, 0), List.of(at(100, 0)), ignored -> { });
        stale.advance(3, () -> true);
        stale.rebase(ground(revision.changed(Set.of(new PedestrianGeometryRevision.Region(3, 0))), Set.of(at(50, 0))));
        assertNull(finish(stale));
    }
}
