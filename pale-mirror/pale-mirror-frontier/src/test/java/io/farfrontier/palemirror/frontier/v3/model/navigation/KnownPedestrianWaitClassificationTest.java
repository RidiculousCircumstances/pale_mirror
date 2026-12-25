package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class KnownPedestrianWaitClassificationTest {
    private static final SurfaceAnchor START = SurfaceAnchor.at(0, 63, 0), TARGET = SurfaceAnchor.at(3, 63, 0);
    private static final PedestrianRouteGeometry GROUND = new PedestrianRouteGeometry() {
        public WorldBounds bounds() { return new WorldBounds(-16, -16, 48, 48); }
        public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
        public boolean blocked(SurfaceAnchor point) { return false; }
    };
    @Test void anUnknownResultWithoutRequestedFactsCannotStrandAnAlternativeSelection() throws Exception {
        var terminal = List.of(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY, PedestrianRouteResult.Status.SAFETY_LIMIT, PedestrianRouteResult.Status.NO_PATH);
        for (var status : terminal) {
            var result = new PedestrianRouteResult(status, List.of(), 3, 1, "terminal");
            var observed = failure(result);
            assertFalse(observed.result().awaitable());
            assertTrue(observed.requests().isEmpty(), "no producer exists to wake this terminal refusal");
            assertEquals(status, observed.result().status());
        }
        var planning = failure(new PedestrianRouteResult(PedestrianRouteResult.Status.PLANNING, List.of(), 0, 0, "queued"));
        assertTrue(planning.result().awaitable()); assertEquals(1, planning.requests().size());
        var missing = failure(new PedestrianRouteResult(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY, List.of(), 3, 1, "need-facts", Optional.empty(), Set.of(TARGET.support())));
        assertTrue(missing.result().awaitable()); assertEquals(1, missing.requests().size(), "an actual missing-fact request must retain its continuation");
    }
    private static PedestrianRoutePlanning.Observation<KnownPedestrianNavigation.RouteUnavailable> failure(PedestrianRouteResult result) throws Exception {
        try (var binding = PedestrianRoutePlanning.bind((geometry, start, target) -> result)) {
            return PedestrianRoutePlanning.observe(() -> assertThrows(KnownPedestrianNavigation.RouteUnavailable.class,
                    () -> KnownPedestrianNavigation.plannedBetween(GROUND, START, TARGET)));
        }
    }
}
