package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3ReceivingContinuationTest {
    @Test void completedPreparationAndAnEarlyLocalWakeAreVisibleWithoutStartingAnotherSearch() {
        var choice = new FrontierV3OwnedCargo.Choice();
        choice.preparing = new CompletableFuture<>();
        assertFalse(choice.preparationReady());
        choice.preparing.completeExceptionally(new IllegalStateException("preparation failed"));
        assertTrue(choice.preparationReady(), "a completed failure must reach its normal consumer, not disappear as a wait");
        choice.preparing = null;
        var forecast = new CompletableFuture<Void>();
        choice.forecastWait = new FrontierV3GeographicTravel.Waiting(Optional.of(forecast));
        assertFalse(choice.preparationReady());
        choice.localReady();
        assertTrue(choice.preparationReady(), "a ready local receiver cannot wait for the distant forecast");
        assertFalse(forecast.isDone());
        assertFalse(choice.waitsForForecast());
        assertFalse(choice.preparationReady(), "consumed readiness cannot turn into an ordinary polling loop");
    }
    @Test void anExternalWaitWithoutNativeReadsPublishesItsContinuationAndParksUntilReady() {
        PedestrianRoutePlanner unused = (geometry, from, target) -> { throw new AssertionError("no native route is needed"); };
        var future = new CompletableFuture<Void>();
        var reply = FrontierV3ResidentNavigation.captureStep(unused, PedestrianCalculationMemory.empty(),
                () -> Optional.empty(), () -> !future.isDone());
        assertTrue(reply.isPresent(), "a retained geographic wait must leave the calculation worker");
        assertTrue(reply.orElseThrow().observation().requests().isEmpty());
        var choice = new FrontierV3OwnedCargo.Choice();
        choice.forecastWait = new FrontierV3GeographicTravel.Waiting(Optional.of(future));
        assertTrue(choice.waitsForForecast());
        future.complete(null);
        assertFalse(choice.waitsForForecast());
    }
    @Test void aLocalCompletionIsConsumedWhileTheFarForecastIsStillPendingIncludingAnEarlyWake() {
        var start = SurfaceAnchor.at(0, 63, 0); var local = start.offset(2, 0, 0); var far = start.offset(14, 0, 0);
        var ready = new AtomicBoolean(); var forecast = new CompletableFuture<Void>();
        PedestrianRouteGeometry ground = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(-1, -1, 20, 20); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
            public boolean blocked(SurfaceAnchor at) { return false; }
        };
        java.util.function.Supplier<PedestrianRouteResult> answer = () -> ready.get()
                ? new PedestrianRouteResult(PedestrianRouteResult.Status.FOUND, List.of(start, start.offset(1, 0, 0), local), 2, 1, "ready")
                : new PedestrianRouteResult(PedestrianRouteResult.Status.PLANNING, List.of(), 0, 0, "pending");
        PedestrianRoutePlanner view = new PedestrianRoutePlanner() {
            public PedestrianRouteResult query(PedestrianRouteGeometry geometry, SurfaceAnchor from, SurfaceAnchor target) { return answer.get(); }
            public PedestrianRouteResult query(PedestrianRouteRequest request, PedestrianPlanningService service) {
                assertEquals(List.of(local), request.targets(), "a pending far forecast must not enter the cell solver");
                return answer.get();
            }
            public Optional<PedestrianRouteResult> peek(PedestrianRouteRequest request) { return Optional.of(answer.get()); }
        };
        var routes = PedestrianAlternativeRoutes.sharedSearch(List.of("local", "far"),
                value -> List.of(value.equals("local") ? local : far), 8, at -> at.equals(far) ? 1 : 0);
        java.util.function.Supplier<Optional<Optional<PedestrianRouteCandidates.Selected<String>>>> select = () -> {
            try { return routes.advance((from, targets) -> PedestrianRouteRequest.toAny(ground, from, targets), start, ignored -> true,
                    PreparationSliceBudget.bounded(64), (from, targets) -> {
                        if (targets.contains(far)) throw new KnownPedestrianNavigation.RouteUnavailable(PedestrianRouteResult.Status.PLANNING, "external forecast");
                        return Optional.empty();
                    });
            } catch (KnownPedestrianNavigation.RouteUnavailable wait) { assertTrue(wait.awaitable()); return Optional.empty(); }
        };
        var before = FrontierV3ResidentNavigation.captureStep(view, PedestrianCalculationMemory.empty(), select, () -> true).orElseThrow();
        assertTrue(before.observation().result().isEmpty());
        assertFalse(before.observation().requests().isEmpty(), "the mixed pass retains its native dependency as well");
        var choice = new FrontierV3OwnedCargo.Choice();
        choice.localReady(); // completion can race the main-thread parking step
        choice.forecastWait = new FrontierV3GeographicTravel.Waiting(Optional.of(forecast));
        ready.set(true);
        assertFalse(choice.waitsForForecast(), "local readiness wins without waiting for the far future");
        var after = FrontierV3ResidentNavigation.captureStep(view, PedestrianCalculationMemory.empty(), select).orElseThrow();
        var selected = after.observation().result().orElseThrow().orElseThrow();
        assertEquals("local", selected.value()); assertEquals(local, selected.route().destination().orElseThrow());
        assertFalse(forecast.isDone(), "resuming a local alternative must neither finish nor cancel the shared forecast");
        choice.forecastWait = new FrontierV3GeographicTravel.Waiting(Optional.of(forecast));
        assertTrue(choice.waitsForForecast(), "an already-consumed wake must not create polling");
    }
}
