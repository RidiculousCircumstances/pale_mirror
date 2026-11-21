package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PedestrianAlternativeRoutesTest {
    private static final SurfaceAnchor START = SurfaceAnchor.at(0, 63, 0), READY = SurfaceAnchor.at(10, 63, 0);
    private static final PedestrianRouteGeometry GROUND = new PedestrianRouteGeometry() {
        public WorldBounds bounds() { return new WorldBounds(-1, -1, 16, 16); }
        public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
        public boolean blocked(SurfaceAnchor point) { return false; }
    };
    private static PedestrianRouteResult result(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target) {
        return target.equals(READY) ? new PedestrianRouteResult(PedestrianRouteResult.Status.FOUND,
                java.util.stream.IntStream.rangeClosed(0, 10).mapToObj(x -> GROUND.supportAt(x, 0)).toList(), 1, 1, "ready")
                : new PedestrianRouteResult(PedestrianRouteResult.Status.PLANNING, List.of(), 0, 0, "pending");
    }
    private static Optional<PedestrianRouteRequest> request(PedestrianAlternativeRoutes.Contact<String> contact) {
        return Optional.of(PedestrianRouteRequest.of(GROUND, START, contact.station()));
    }
    @Test void aPendingWarehouseCannotHideAnotherReachableWarehouseBehindItsRemainingContacts() {
        var routes = new PedestrianAlternativeRoutes<>(List.of("pending", "ready"), key -> key.equals("ready") ? List.of(READY)
                : java.util.stream.IntStream.rangeClosed(1, 9).mapToObj(x -> GROUND.supportAt(x, 0)).toList(), 8);
        var prepared = PedestrianRoutePlanning.prepare(PedestrianAlternativeRoutesTest::result,
                () -> routes.advance(PedestrianAlternativeRoutesTest::request, PreparationSliceBudget.bounded(4)));
        var selected = prepared.observation().result().orElseThrow().orElseThrow().value();
        assertEquals("ready", selected.alternative()); assertEquals(READY, selected.station());
        assertTrue(prepared.observation().requests().isEmpty(), "unused pending warehouse routes are not acquired after a winner");
    }
    @Test void metadataYieldsAndEmptyAlternativeDoNotConsumeAnUnpreparedChoice() {
        var reads = new AtomicInteger();
        var routes = new PedestrianAlternativeRoutes<>(List.of("empty", "ready"), key -> {
            reads.incrementAndGet(); return key.equals("empty") ? List.of() : List.of(READY);
        }, 8);
        for (int turn = 0; turn < 2; turn++) {
            var pending = PedestrianRoutePlanning.prepare(PedestrianAlternativeRoutesTest::result,
                    () -> routes.advance(PedestrianAlternativeRoutesTest::request, PreparationSliceBudget.bounded(1)));
            assertTrue(pending.observation().result().isEmpty());
            assertTrue(pending.observation().requests().isEmpty());
        }
        routes.refreshDescriptions();
        var completed = PedestrianRoutePlanning.prepare(PedestrianAlternativeRoutesTest::result,
                () -> routes.advance(PedestrianAlternativeRoutesTest::request, PreparationSliceBudget.bounded(2)));
        assertEquals("ready", completed.observation().result().orElseThrow().orElseThrow().value().alternative());
        assertEquals(2, reads.get(), "metadata is prepared once and survives cursor yields and geometry refresh");
    }
    @Test void noEndpointsExhaustsWithoutInventingAContactOrRequest() {
        var routes = new PedestrianAlternativeRoutes<String>(List.of(), key -> { fail("no endpoint"); return List.of(); }, 8);
        assertTrue(routes.advance(PedestrianAlternativeRoutesTest::request, PreparationSliceBudget.bounded(1)).orElseThrow().isEmpty());
        assertTrue(routes.exhausted());
    }
}
