package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.WorldBounds;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import java.util.ArrayDeque;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3PreparationPumpTest {
    @Test void calculationContinuationsFinishWithoutNativeTicksAndParkWhenWorkersAreOutstanding() {
        var owners = new ArrayDeque<Runnable>(); var workers = new ArrayDeque<Runnable>();
        try (var planner = new CooperativePedestrianPlanner(workers::addLast)) {
            var adopted = new AtomicInteger();
            try (var pump = new FrontierV3PreparationPump(portion -> {
                var future = new CompletableFuture<Boolean>();
                owners.addLast(() -> future.complete(portion.get().orElseThrow()));
                return Optional.of(future);
            }, () -> {
                long before = planner.progressRevision();
                planner.advanceReady(() -> true);
                return before != planner.progressRevision() && planner.hasReadyCalculation();
            }, () -> { if (planner.completedCount() > 0) adopted.incrementAndGet(); })) {
                planner.onReady(pump::signal);
                var geometry = new PedestrianRouteGeometry() {
                    public WorldBounds bounds() { return new WorldBounds(0, 0, 32, 4); }
                    public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
                    public boolean blocked(SurfaceAnchor at) { return false; }
                };
                for (int x = 2; x < 26; x++) planner.query(geometry, SurfaceAnchor.at(1, 63, 1), SurfaceAnchor.at(x, 63, 1));
                int visits = 0;
                while (!owners.isEmpty() && visits++ < 16) owners.removeFirst().run();
                assertTrue(owners.isEmpty(), "in-flight searches must not spin the owner preparation pool");
                assertFalse(workers.isEmpty());
                for (int step = 0; step < 4096 && (!owners.isEmpty() || !workers.isEmpty()); step++) {
                    if (!workers.isEmpty()) workers.removeFirst().run();
                    if (!owners.isEmpty()) owners.removeFirst().run();
                }
                assertEquals(24, planner.completedCount());
                assertTrue(adopted.get() > 0, "native readiness must follow adoption, not only worker completion");
                assertTrue(owners.isEmpty() && workers.isEmpty());
            }
        }
    }
    @Test void deliveringProtectedResultsWakesParkedPublicationsWithoutAnotherQuery() {
        var owners = new ArrayDeque<Runnable>(); var workers = new ArrayDeque<Runnable>();
        try (var planner = new CooperativePedestrianPlanner(workers::addLast)) {
            try (var pump = new FrontierV3PreparationPump(portion -> {
                var future = new CompletableFuture<Boolean>();
                owners.addLast(() -> future.complete(portion.get().orElseThrow()));
                return Optional.of(future);
            }, () -> {
                long before = planner.progressRevision(); planner.advanceReady(() -> true);
                return before != planner.progressRevision() && planner.hasReadyCalculation();
            }, () -> { })) {
                planner.onReady(pump::signal);
                var geometry = new PedestrianRouteGeometry() {
                    public WorldBounds bounds() { return new WorldBounds(0, 0, 512, 4); }
                    public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
                    public boolean blocked(SurfaceAnchor at) { return false; }
                };
                var requests = new java.util.ArrayList<PedestrianRouteRequest>();
                for (int x = 0; x < 140; x++) {
                    var request = PedestrianRouteRequest.of(geometry, SurfaceAnchor.at(x * 3, 63, 1), SurfaceAnchor.at(x * 3 + 1, 63, 1));
                    requests.add(request); planner.query(request, PedestrianPlanningService.ORDINARY);
                }
                planner.retainDemands(requests);
                for (int step = 0; step < 10000 && (!owners.isEmpty() || !workers.isEmpty()); step++) {
                    if (!workers.isEmpty()) workers.removeFirst().run();
                    if (!owners.isEmpty()) owners.removeFirst().run();
                }
                assertEquals(128, planner.completedCount());
                assertTrue(planner.awaitingPublicationCount() > 0);
                assertTrue(owners.isEmpty() && workers.isEmpty(), "protected capacity waits must park");
                planner.retainDemands(requests.subList(128, requests.size()));
                assertFalse(owners.isEmpty(), "consumer release must wake publication without producer polling");
                for (int step = 0; step < 10000 && (!owners.isEmpty() || !workers.isEmpty()); step++) {
                    if (!workers.isEmpty()) workers.removeFirst().run();
                    if (!owners.isEmpty()) owners.removeFirst().run();
                }
                assertEquals(140, planner.completedCount());
                assertEquals(0, planner.awaitingPublicationCount());
            }
        }
    }
    @Test void refusedAdmissionAndConcurrentSignalAreRetainedButClosedEpochNeverResubmits() {
        var accepted = new AtomicBoolean(); var nativeWakes = new AtomicInteger();
        var portion = new java.util.concurrent.atomic.AtomicReference<java.util.function.Supplier<Optional<Boolean>>>();
        var future = new CompletableFuture<Boolean>();
        var pump = new FrontierV3PreparationPump(work -> {
            if (!accepted.get()) return Optional.empty();
            portion.set(work); return Optional.of(future);
        }, () -> false, nativeWakes::incrementAndGet);
        pump.signal(); assertEquals(0, nativeWakes.get(), "refusal must not create an immediate retry loop on the native queue");
        accepted.set(true); pump.retry(); assertNotNull(portion.get());
        pump.signal(); // Arrives while an admitted portion has not completed.
        pump.close(); future.complete(true);
        assertEquals(0, nativeWakes.get(), "late completion must not wake or restart a closed epoch");
        assertFalse((Boolean) pump.diagnostic().get("active"));
    }
    @Test void aFailedPortionSurfacesInsteadOfBeingRetriedAsOrdinaryReadiness() {
        var future = new CompletableFuture<Boolean>(); var wakes = new AtomicInteger();
        try (var pump = new FrontierV3PreparationPump(work -> Optional.of(future), () -> false, wakes::incrementAndGet)) {
            pump.signal(); future.completeExceptionally(new IllegalStateException("calculation failed"));
            assertThrows(CompletionException.class, pump::checkFailure);
            pump.retry(); pump.signal();
            assertEquals(1, wakes.get()); assertEquals(1L, pump.diagnostic().get("submitted"));
        }
    }
}
