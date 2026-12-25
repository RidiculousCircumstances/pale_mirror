package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;

/** Missing endpoint facts must be discoverable and resume through the ordinary observation ingress. */
class PedestrianEndpointKnowledgeTest {
    @ParameterizedTest @ValueSource(ints = {4, 112})
    void endpointWaitRequestsItsExactFactAndResumesOnlyAfterObservation(int distance) {
        var start = SurfaceAnchor.at(1, 0, 1); var target = SurfaceAnchor.at(1 + distance, 0, 1);
        for (var endpoint : List.of(start, target)) {
            var revision = PedestrianGeometryRevision.initial();
            var geometry = ground(revision, endpoint, false);
            try (var planner = new CooperativePedestrianPlanner()) {
                planner.query(geometry, start, target);
                advance(planner);
                var waiting = planner.peek(geometry, start, target).orElseThrow();
                assertEquals(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY, waiting.status());
                assertEquals(Set.of(endpoint.support()), planner.knowledgeDemands(),
                        "a missing distant endpoint must reach the native observation queue too");
                long spent = planner.workUnits();
                planner.query(geometry, start, target); advance(planner);
                assertEquals(spent, planner.workUnits(), "unchanged missing facts must not consume repeated search work");
                planner.drainChanges();
                planner.geometryObserved(Set.of(new BlockPosition(127, 0, 3)));
                assertTrue(planner.drainChanges().isEmpty(), "an unrelated observation cannot complete the wait");
                planner.geometryObserved(planner.knowledgeDemands());
                assertTrue(planner.drainChanges().stream().anyMatch(value -> value.kind() == PedestrianPlanningChange.Kind.INVALIDATED));
                var current = ground(revision.changed(Set.of(PedestrianGeometryRevision.Region.at(endpoint.support()))), endpoint, true);
                planner.query(current, start, target); advance(planner);
                var completed = planner.peek(current, start, target).orElseThrow();
                assertEquals(PedestrianRouteResult.Status.FOUND, completed.status());
                assertEquals(start, completed.route().getFirst()); assertEquals(target, completed.route().getLast());
            }
        }
    }
    private static void advance(CooperativePedestrianPlanner planner) {
        for (int i = 0; i < 20 && (planner.pendingCount() + planner.deferredCount()) > 0; i++) planner.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK * 2);
        assertEquals(0, (planner.pendingCount() + planner.deferredCount()), "the finite endpoint query must settle");
    }
    private static PedestrianRouteGeometry ground(PedestrianGeometryRevision revision, SurfaceAnchor missing, boolean observed) {
        return new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(0, 0, 128, 4); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 0, z); }
            public Object version() { return revision; }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            public boolean clearanceKnown(SurfaceAnchor surface) { return observed || !surface.equals(missing); }
            public boolean blocked(SurfaceAnchor surface) { return !clearanceKnown(surface); }
        };
    }
}
