package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.WorldBounds;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCollisionView;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationObstacleView;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named = "pale_mirror.navigation.recastLibrary", matches = ".+")
class RecastRoutePublicationTest {
    private static final int GRANT = HierarchicalPedestrianSearch.MIN_SLICE_WORK * 4;
    private static final WorldBounds BOUNDS = new WorldBounds(-4, -4, 40, 24);

    @Test void completedNativeWorkerCannotPublishAcrossAChangedTileBoundary() {
        var scope = new Object();
        var baseline = new Object();
        var open = geometry(scope, baseline, false);
        var sealed = geometry(scope, baseline, true);
        var worker = new ArrayDeque<Runnable>();
        try (var planner = CooperativePedestrianPlanner.withNativeLocalRoutes(worker::addLast,
                new CooperativePedestrianPlanner.Observer() { },
                Path.of(System.getProperty("pale_mirror.navigation.recastLibrary")))) {
            var goal = SurfaceAnchor.at(24, 0, 6);
            var before = PedestrianRouteRequest.toAny(open, SurfaceAnchor.at(4, 0, 6),
                    List.of(goal, SurfaceAnchor.at(28, 0, 8)));
            planner.retainDemands(List.of(before));
            planner.query(before, PedestrianPlanningService.ORDINARY);
            var initial = finish(planner, worker, before);
            assertEquals("RECAST_LOCAL_ROUTE", initial.reason());
            assertEquals(before.start(), initial.route().getFirst());
            assertEquals(goal, initial.route().getLast());
            assertTrue(PedestrianPathValidation.supportsRoute(open, initial.route()));

            var javaOnly = PedestrianRouteRequest.of(open, SurfaceAnchor.at(4, 0, 8), SurfaceAnchor.at(24, 0, 8));
            planner.setRecastEnabled(false);
            planner.retainDemands(List.of(javaOnly));
            planner.query(javaOnly, PedestrianPlanningService.ORDINARY);
            var fromJava = finish(planner, worker, javaOnly);
            assertEquals(0L, planner.recastDiagnostics().get("enabled"));
            assertNotEquals("RECAST_LOCAL_ROUTE", fromJava.reason());
            assertFalse(fromJava.route().isEmpty());
            assertTrue(PedestrianPathValidation.supportsRoute(open, fromJava.route()));

            planner.setRecastEnabled(true);
            var inFlight = PedestrianRouteRequest.of(open, SurfaceAnchor.at(4, 0, 7), SurfaceAnchor.at(24, 0, 7));
            planner.retainDemands(List.of(inFlight));
            planner.query(inFlight, PedestrianPlanningService.ORDINARY);
            planner.advance(GRANT);
            worker.removeFirst().run();

            var after = inFlight.readdress(sealed);
            planner.retainDemands(List.of(after));
            planner.query(after, PedestrianPlanningService.ORDINARY);
            assertTrue(finish(planner, worker, after).route().isEmpty(), "The changed passage cannot publish an old route");
            assertFalse(PedestrianPathValidation.supportsRoute(sealed, initial.route()));
        }
    }

    private static PedestrianRouteResult finish(CooperativePedestrianPlanner planner, ArrayDeque<Runnable> worker,
                                                 PedestrianRouteRequest request) {
        for (int turn = 0; turn < 40; turn++) {
            planner.advance(GRANT);
            var result = planner.peek(request);
            if (result.isPresent() && result.orElseThrow().status() != PedestrianRouteResult.Status.PLANNING)
                return result.orElseThrow();
            while (!worker.isEmpty()) worker.removeFirst().run();
        }
        throw new AssertionError("Navigation never published a terminal result");
    }

    private static PedestrianRouteGeometry geometry(Object scope, Object baseline, boolean sealed) {
        var token = new Object();
        var revisions = new java.util.HashMap<PedestrianGeometryRevision.Region, Object>();
        if (sealed) for (int z = -1; z <= 1; z++) revisions.put(new PedestrianGeometryRevision.Region(1, z), token);
        var revision = new PedestrianGeometryRevision(scope, baseline, revisions).publishedAt(sealed ? 2 : 1);
        var terrain = new PedestrianRouteGeometry() {
            @Override public WorldBounds bounds() { return BOUNDS; }
            @Override public Object version() { return revision; }
            @Override public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            @Override public Optional<NavigationCollisionView> collisions() {
                return Optional.of(p -> BOUNDS.contains(p) ? Optional.of(p.y() <= 0 || sealed && p.x() == 16 && p.y() <= 6
                        ? NavigationCell.SOLID : NavigationCell.AIR) : Optional.empty());
            }
            @Override public SurfaceAnchor supportAt(int x, int z) {
                var support = SurfaceAnchor.at(x, 0, z);
                return BOUNDS.contains(support.support()) ? support : null;
            }
            @Override public boolean supportColumnKnown(int x, int z) { return supportAt(x, z) != null; }
            @Override public boolean blocked(SurfaceAnchor surface) { return sealed && surface.x() == 16; }
            @Override public boolean supportAvailable(SurfaceAnchor surface) { return knowsSupport(surface); }
        };
        return new ProfiledPedestrianGeometry(terrain, UnitNavigationProfile.VILLAGER, NavigationObstacleView.indexed(java.util.Set.of()));
    }
}
