package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PedestrianGoalFieldsTest {
    @Test void localRegionalAndSharedSearchAllPreferTheClearDetourOverFurniture() {
        var geometry = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(0, 0, 16, 16); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
            public boolean blocked(SurfaceAnchor p) { return false; }
            public int traversalPenalty(SurfaceAnchor p) { return p.z() == 5 && p.x() >= 5 && p.x() <= 10 ? 12 : 0; }
        };
        var start = SurfaceAnchor.at(1, 63, 5); var goal = SurfaceAnchor.at(12, 63, 5);
        var cache = new PedestrianRegionCache(); var region = region(cache, geometry);
        var direct = region.refine(start, goal); settle(direct);
        var shared = cache.refine(geometry, region, start, goal); settle(shared);
        var local = new PedestrianLocalSearch(geometry, start, goal, ignored -> {});
        for (int turn = 0; turn < 1000 && !local.finished(); turn++) local.advance(64, () -> true);
        for (var path : List.of(direct.result(), shared.result(), local.result())) {
            assertEquals(goal, path.getLast());
            assertTrue(path.stream().allMatch(p -> geometry.traversalPenalty(p) == 0));
            KnownPedestrianNavigation.requireRoute(geometry, path);
        }
    }
    @Test void manyOriginsShareOneExactFieldAndChangedImageRepairsWithoutMutatingTheOldPath() {
        var revision = PedestrianGeometryRevision.initial(); var cache = new PedestrianRegionCache();
        var geometry = geometry(revision, false); var region = region(cache, geometry);
        var target = SurfaceAnchor.at(12, 63, 5); var source = SurfaceAnchor.at(1, 63, 5);
        var first = cache.refine(geometry, region, source, target); settle(first);
        KnownPedestrianNavigation.requireRoute(geometry, first.result());
        var warm = cache.refine(geometry, region, SurfaceAnchor.at(0, 63, 0), target); settle(warm);
        for (int z = 0; z < 12; z++) {
            var next = cache.refine(geometry, region, SurfaceAnchor.at(0, 63, z), target); settle(next);
            KnownPedestrianNavigation.requireRoute(geometry, next.result());
        }
        long work = cache.goalFieldDiagnostic().get("work");
        for (int z = 0; z < 12; z++) {
            var repeated = cache.refine(geometry, region, SurfaceAnchor.at(0, 63, z), target); settle(repeated);
        }
        assertEquals(work, cache.goalFieldDiagnostic().get("work"), "different origins consume already settled labels without repeating search");
        assertTrue(cache.sharedLocal(geometry, source, target) != null);
        var changed = geometry(revision.changed(Set.of(new PedestrianGeometryRevision.Region(0, 0))), true);
        assertNull(cache.sharedLocal(changed, source, target), "a stale field cannot bypass current geometry");
        var repaired = cache.refine(changed, region(cache, changed), source, target); settle(repaired);
        KnownPedestrianNavigation.requireRoute(changed, repaired.result());
        assertTrue(repaired.result().stream().noneMatch(p -> p.y() == 63 && p.x() == 5 && p.z() < 10));
        assertEquals(1, cache.goalFieldDiagnostic().get("repairs"));
        assertTrue(cache.goalFieldDiagnostic().get("seededLabels") > 0);
        assertEquals(12, first.result().size(), "another image cannot mutate an accepted path");
        var upper = cache.refine(changed, region(cache, changed), SurfaceAnchor.at(1, 67, 5), SurfaceAnchor.at(12, 67, 5));
        settle(upper); assertTrue(upper.result().stream().allMatch(p -> p.y() == 67));
        cache.clear(); assertEquals(0, cache.goalFieldDiagnostic().get("fields"));
    }
    @Test void alternativeApproachesShareOneLocalFieldAndAClosedApproachIsReconsidered() {
        var revision = PedestrianGeometryRevision.initial();
        var cache = new PedestrianRegionCache();
        var open = geometry(revision, false);
        var near = SurfaceAnchor.at(5, 63, 5);
        var far = SurfaceAnchor.at(12, 63, 11);
        var approaches = List.of(near, far);
        region(cache, open);
        search(cache, open, SurfaceAnchor.at(0, 63, 5), approaches);
        assertEquals(0, cache.goalFieldDiagnostic().get("builds"), "the first demand uses the normal local search");
        var west = search(cache, open, SurfaceAnchor.at(1, 63, 5), approaches);
        var east = search(cache, open, SurfaceAnchor.at(14, 63, 11), approaches);
        assertEquals("SHARED_LOCAL_GOAL_FIELD", west.reason());
        assertEquals("SHARED_LOCAL_GOAL_FIELD", east.reason());
        assertEquals(near, west.route().getLast());
        assertEquals(far, east.route().getLast());
        assertEquals(1, cache.goalFieldDiagnostic().get("builds"));

        var closed = geometry(revision.changed(Set.of(new PedestrianGeometryRevision.Region(0, 0))), true);
        region(cache, closed);
        var detour = search(cache, closed, SurfaceAnchor.at(1, 63, 5), approaches);
        assertEquals(far, detour.route().getLast());
        assertTrue(detour.route().stream().noneMatch(p -> p.x() == 5 && p.z() < 10));
    }
    private static PedestrianRouteResult search(PedestrianRegionCache cache, PedestrianRouteGeometry geometry,
            SurfaceAnchor start, List<SurfaceAnchor> targets) {
        var search = new HierarchicalPedestrianSearch(PedestrianRouteRequest.toAny(geometry, start, targets), cache, null, null);
        search.prepareReuse();
        var result = search.advance(128);
        for (int i = 0; i < 1_000 && result.status() == PedestrianRouteResult.Status.PLANNING; i++) result = search.advance(128);
        assertEquals(PedestrianRouteResult.Status.FOUND, result.status());
        KnownPedestrianNavigation.requireRoute(geometry, result.route());
        return result;
    }
    private static PedestrianRegion region(PedestrianRegionCache cache, PedestrianRouteGeometry geometry) {
        PedestrianRegion found = null;
        for (int turn = 0; turn < 100 && found == null; turn++) found = cache.region(geometry, new PedestrianRegion.Tile(0, 0), 1024).region();
        return Objects.requireNonNull(found);
    }
    private static void settle(PedestrianRegion.Refinement refinement) {
        for (int turn = 0; turn < 20_000 && refinement.result() == null; turn++) assertTrue(refinement.advance(17) <= 17);
        assertNotNull(refinement.result());
    }
    private static PedestrianRouteGeometry geometry(PedestrianGeometryRevision revision, boolean wall) {
        return new PedestrianRouteGeometry() {
            public Object version() { return revision; }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            public WorldBounds bounds() { return new WorldBounds(0, 0, 16, 16); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
            public List<SurfaceAnchor> surfacesAt(int x, int z) { return List.of(SurfaceAnchor.at(x, 63, z), SurfaceAnchor.at(x, 67, z)); }
            public boolean blocked(SurfaceAnchor p) { return wall && p.y() == 63 && p.x() == 5 && p.z() < 10; }
        };
    }
}
