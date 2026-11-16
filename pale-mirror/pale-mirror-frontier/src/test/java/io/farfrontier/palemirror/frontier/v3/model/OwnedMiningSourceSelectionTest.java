package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import static org.junit.jupiter.api.Assertions.*;

/** Real source selector with a controlled route-result port. These checks grant
 * no native movement, land, extracted stock or manufactured equipment. */
@Timeout(15)
class OwnedMiningSourceSelectionTest {
    private static final FrontierWorldState WORLD = NativeResourceParityTest.world();
    private static OwnedMiningSourceSelection selection() {
        var home = WORLD.bootstrap().settlements().getFirst().id();
        var owner = ExtractionOwnerState.fresh(new CanonicalOwnerId(WORLD.bootstrap().worldId(), CanonicalOwnerId.Kind.EXTRACTION, home));
        return new OwnedMiningSourceSelection(new OwnedMiningSourceSelection.Input(WORLD, owner, WORLD.siteUses(), Map.of(), Map.of("minecraft:cobblestone", 1L)));
    }
    private static PedestrianRouteResult waiting() { return new PedestrianRouteResult(PedestrianRouteResult.Status.PLANNING, List.of(), 0, 0, "test:pending"); }
    private static PedestrianRouteResult denied() { return new PedestrianRouteResult(PedestrianRouteResult.Status.NO_PATH, List.of(), 1, 1, "test:disconnected-origin"); }
    private static PedestrianRouteResult found(SurfaceAnchor from, SurfaceAnchor to) {
        var path = new ArrayList<SurfaceAnchor>(); var point = from; path.add(point);
        while (!point.equals(to)) {
            int x = Integer.compare(to.x(), point.x()), z = x == 0 ? Integer.compare(to.z(), point.z()) : 0;
            int y = x == 0 && z == 0 ? Integer.compare(to.y(), point.y()) : 0;
            point = new SurfaceAnchor(point.support().offset(x, y, z)); path.add(point);
        }
        return new PedestrianRouteResult(PedestrianRouteResult.Status.FOUND, path, 1, 1, "test:route-port-result");
    }
    private static PedestrianRoutePlanning.Observation<Optional<Optional<ExtractionOwnerState.Pending>>> step(
            OwnedMiningSourceSelection selection, FrontierWorldState current, PedestrianRoutePlanner routes) {
        return PedestrianRoutePlanning.prepare(routes, () -> selection.advance(current)).observation();
    }
    private static void park(OwnedMiningSourceSelection selection, PedestrianRoutePlanner routes) {
        for (;;) {
            var observed = step(selection, WORLD, routes);
            assertFalse(observed.result().isPresent(), "fixture must reach an actual pending route, not manufacture a selected source");
            if (!observed.requests().isEmpty()) return;
        }
    }
    @Test void completedNegativeOriginDoesNotDelayAnotherAlreadyReadyOrigin() {
        var selection = selection(); park(selection, (geometry, from, to) -> waiting());
        var calls = new AtomicInteger();
        var observed = step(selection, WORLD, (geometry, from, to) -> calls.incrementAndGet() == 1 ? denied() : found(from, to));
        assertTrue(observed.result().orElseThrow().isPresent(), "ready access after a completed rejection must finish without another host pass");
        assertEquals(2, calls.get());
        assertTrue(observed.requests().isEmpty(), "a completed negative is not an external dependency");
    }
    @Test void remoteGeometryChangeKeepsTheOriginCursorAndChecksSelectedAccessAgainstCurrentFacts() {
        var selection = selection(); var deniedOrigin = new AtomicReference<SurfaceAnchor>(); var retainedOrigin = new AtomicReference<SurfaceAnchor>();
        park(selection, (geometry, from, to) -> {
            if (deniedOrigin.compareAndSet(null, from)) return denied();
            retainedOrigin.compareAndSet(null, from); return waiting();
        });
        assertNotEquals(deniedOrigin.get(), retainedOrigin.get());
        var remote = WORLD.bootstrap().settlements().getLast().anchor().offset(0, 16, 0);
        var changed = WORLD.withChanges(FrontierWorldStateUpdate.begin().navigationGeometry(new NavigationGeometryState(1,
                Map.of(remote, NavigationObservation.unavailable(NavigationObservation.Kind.NOT_OBSERVED)))));
        var checked = new ArrayList<SurfaceAnchor>();
        var currentKnowledge = KnownPedestrianRouteKnowledge.forSettlement(changed, changed.bootstrap().settlements().getFirst().id(), List.of());
        var observed = step(selection, changed, (geometry, from, to) -> {
            assertEquals(currentKnowledge.routeRequest(from, to, PedestrianRouteExtent.COMPLETE).version(), geometry.version());
            checked.add(from); return found(from, to);
        });
        assertTrue(observed.result().orElseThrow().isPresent());
        assertEquals(List.of(retainedOrigin.get()), checked, "use the current route without rewinding a rejected unrelated origin");
    }
    @Test void onePendingOriginCannotHideAnotherReadyOriginOrBecomeItsDependency() {
        var selection = selection(); var first = new AtomicReference<SurfaceAnchor>();
        park(selection, (geometry, from, to) -> { first.compareAndSet(null, from); return waiting(); });
        var observed = step(selection, WORLD, (geometry, from, to) -> from.equals(first.get()) ? waiting() : found(from, to));
        assertTrue(observed.result().orElseThrow().isPresent(), "one pending alternative cannot block a ready supported alternative");
        assertTrue(observed.requests().isEmpty(), "unused speculative waits cannot suspend an accepted selection");
    }
    @Test void aChangedSelectedEntranceCannotBorrowTheOldPositivePlan() {
        var selection = selection(); var entrance = new AtomicReference<SurfaceAnchor>();
        park(selection, (geometry, from, to) -> { entrance.set(to); return waiting(); });
        var changed = WORLD.withChanges(FrontierWorldStateUpdate.begin().navigationGeometry(new NavigationGeometryState(1,
                Map.of(entrance.get().support(), NavigationObservation.unavailable(NavigationObservation.Kind.NOT_OBSERVED)))));
        var observed = step(selection, changed, (geometry, from, to) -> found(from, to));
        assertTrue(observed.result().isEmpty(), "an old route cannot authorize a source whose current entrance is unknown");
        assertTrue(observed.requests().isEmpty(), "invalid advice is local reconsideration, not an invented route wait");
        assertEquals("SELECTED_BLUEPRINT_CHANGED", selection.gate());
    }
}
