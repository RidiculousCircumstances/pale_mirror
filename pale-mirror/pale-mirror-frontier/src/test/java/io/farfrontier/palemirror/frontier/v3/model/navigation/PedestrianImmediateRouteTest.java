package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PedestrianImmediateRouteTest {
    private final SurfaceAnchor start = SurfaceAnchor.at(1, 63, 1), target = SurfaceAnchor.at(2, 63, 1);

    @Test void knownNeighbourCanAdvanceWhileOtherSearchesHaveNotReturned() throws Exception {
        var work = new ArrayDeque<Runnable>(); var geometry = ground(new Object(), "guarded");
        try (var planner = new CooperativePedestrianPlanner(work::addLast); var binding = PedestrianRoutePlanning.bind(planner)) {
            for (int n = 0; n < 16; n++) planner.query(geometry, start, SurfaceAnchor.at(100 + n, 63, 1));
            planner.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK * 16);
            assertFalse(work.isEmpty(), "the unrelated searches have not completed");
            var view = planner.readView();
            assertEquals(PedestrianRouteResult.Status.PLANNING, PedestrianRoutePlanning.prepare(view,
                    () -> PedestrianRoutePlanning.query(geometry, start, target)).observation().result().status(),
                    "owner-side replay cannot start new geometry work");
            var prepared = onWorker(view, geometry);
            assertEquals(PedestrianRouteResult.Status.FOUND, prepared.observation().result().status());
            assertEquals(List.of(start, target), prepared.observation().result().route());
            var proof = prepared.reads().completedReads().getFirst();
            assertTrue(proof.matches(PedestrianRouteRequest.of(geometry, start, target)));
            assertFalse(proof.matches(PedestrianRouteRequest.of(ground(new Object(), "blocked"), start, target)),
                    "a completed local read must not authorize changed geometry");
        }
    }

    @Test void unknownBlockedOrForbiddenNeighboursNeverBecomePositiveRoutes() throws Exception {
        try (var planner = new CooperativePedestrianPlanner(); var binding = PedestrianRoutePlanning.bind(planner)) {
            for (var condition : List.of("unknown", "blocked", "forbidden")) {
                var geometry = ground(new Object(), condition);
                var result = onWorker(planner.readView(), geometry);
                assertNotEquals(PedestrianRouteResult.Status.FOUND, result.observation().result().status(), condition);
            }
        }
    }

    @Test void expensiveAdjacentEdgeStillAllowsTheCheaperDetour() throws Exception {
        var geometry = ground(new Object(), "weighted");
        try (var planner = new CooperativePedestrianPlanner(); var binding = PedestrianRoutePlanning.bind(planner)) {
            assertEquals(PedestrianRouteResult.Status.PLANNING, onWorker(planner.readView(), geometry).observation().result().status());
            assertEquals(PedestrianRouteResult.Status.PLANNING, PedestrianRoutePlanning.query(geometry, start, target).status());
            for (int n = 0; n < 20 && (planner.pendingCount() + planner.deferredCount()) > 0; n++) planner.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK);
            var result = PedestrianRoutePlanning.query(geometry, start, target);
            assertEquals(PedestrianRouteResult.Status.FOUND, result.status());
            assertTrue(result.route().size() > 2, "legal does not justify replacing the cheaper route with an expensive direct step");
        }
    }

    private PedestrianRouteGeometry ground(Object version, String condition) {
        var ownerThread = Thread.currentThread();
        return new PedestrianRouteGeometry() {
            public Object version() { return version; }
            public WorldBounds bounds() { return new WorldBounds(0, 0, 256, 4); }
            public SurfaceAnchor supportAt(int x, int z) {
                if (condition.equals("guarded")) assertNotSame(ownerThread, Thread.currentThread(), "owner cannot survey geometry");
                return SurfaceAnchor.at(x, 63, z);
            }
            public boolean blocked(SurfaceAnchor p) { return condition.equals("blocked") && p.equals(target); }
            public boolean clearanceKnown(SurfaceAnchor p) { return !condition.equals("unknown") || !p.equals(target); }
            public boolean canTraverse(SurfaceAnchor a, SurfaceAnchor b) {
                return !condition.equals("forbidden") && PedestrianRouteGeometry.super.canTraverse(a, b);
            }
            public int traversalCost(SurfaceAnchor a, SurfaceAnchor b) {
                return condition.equals("weighted") && a.equals(start) && b.equals(target) ? 100 : 1;
            }
        };
    }
    private PedestrianRoutePlanning.Prepared<PedestrianRouteResult> onWorker(PedestrianRoutePlanner view, PedestrianRouteGeometry geometry) {
        return java.util.concurrent.CompletableFuture.supplyAsync(() -> {
            try (var grant = io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget.bind(() -> true)) {
                return PedestrianRoutePlanning.prepare(view, () -> PedestrianRoutePlanning.query(geometry, start, target));
            }
        }).join();
    }
}
