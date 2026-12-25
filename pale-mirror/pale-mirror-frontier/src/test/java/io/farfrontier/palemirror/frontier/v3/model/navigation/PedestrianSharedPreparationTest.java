package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.WorldBounds;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PedestrianSharedPreparationTest {
    @Test void waitingForTheSameBuilderParksAndLeavesAWorkerForOtherRoutesWithoutRevivingCancelledDemand() throws Exception {
        var revision = PedestrianGeometryRevision.initial();
        var entered = new CountDownLatch(1); var release = new CountDownLatch(1);
        var pause = new AtomicBoolean(true); var submissions = new AtomicInteger();
        var readiness = new Semaphore(0);
        var geometry = new PedestrianRouteGeometry() {
            public Object version() { return revision; }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            public WorldBounds bounds() { return new WorldBounds(0, 0, 3008, 16); }
            public OptionalInt uniformSupport(WorldBounds area) {
                return area.minX() >= 16 ? OptionalInt.of(63) : OptionalInt.empty();
            }
            public SurfaceAnchor supportAt(int x, int z) {
                if (x < 16 && pause.compareAndSet(true, false)) {
                    entered.countDown();
                    try { assertTrue(release.await(10, TimeUnit.SECONDS), "test producer was not released"); }
                    catch (InterruptedException error) { Thread.currentThread().interrupt(); throw new AssertionError(error); }
                }
                return SurfaceAnchor.at(x, 63, z);
            }
            public boolean blocked(SurfaceAnchor at) { return false; }
        };
        try (var pool = Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Executor executor = action -> { submissions.incrementAndGet(); pool.execute(action); };
            try (var planner = new CooperativePedestrianPlanner(executor)) {
                planner.onReady(readiness::release);
                var producer = PedestrianRouteRequest.of(geometry, SurfaceAnchor.at(1, 63, 1), SurfaceAnchor.at(1298, 63, 1));
                var waiter = PedestrianRouteRequest.of(geometry, SurfaceAnchor.at(2, 63, 1), SurfaceAnchor.at(1299, 63, 1));
                var cancelled = PedestrianRouteRequest.of(geometry, SurfaceAnchor.at(3, 63, 1), SurfaceAnchor.at(1300, 63, 1));
                var other = PedestrianRouteRequest.of(geometry, SurfaceAnchor.at(2000, 63, 1), SurfaceAnchor.at(2001, 63, 1));
                planner.query(producer, PedestrianPlanningService.ORDINARY); planner.advanceReady(() -> true);
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                planner.query(waiter, PedestrianPlanningService.ORDINARY); planner.query(cancelled, PedestrianPlanningService.ORDINARY); planner.query(other, PedestrianPlanningService.ORDINARY);
                try {
                    drive(planner, readiness, () -> planner.inFlightCount() == 1 && planner.completedCount() == 1);
                    assertEquals(PedestrianRouteResult.Status.FOUND, planner.peek(other).orElseThrow().status(),
                            "the unrelated route must finish while the shared producer is still busy");
                    assertFalse(planner.hasReadyCalculation(), "waiting on a builder is not runnable work");
                    int before = submissions.get();
                    for (int n = 0; n < 32; n++) planner.advanceReady(() -> true);
                    assertEquals(before, submissions.get(), "no worker flights may poll the busy builder");
                    // The original consumer withdraws before finishing its shared
                    // build. A released slice must let the remaining waiter help.
                    planner.discardUnobserved(producer); planner.discardUnobserved(cancelled); planner.drainChanges();
                } finally { release.countDown(); }
                drive(planner, readiness, () -> planner.peek(waiter).map(r -> !r.awaitable()).orElse(false));
                var answer = planner.peek(waiter).orElseThrow();
                assertEquals(PedestrianRouteResult.Status.FOUND, answer.status());
                assertEquals(waiter.start(), answer.route().getFirst());
                assertEquals(waiter.target(), answer.route().getLast());
                KnownPedestrianNavigation.requireRoute(geometry, answer.route());
                assertTrue(planner.peek(producer).isEmpty(), "withdrawing a builder's original consumer must not recreate it");
                assertTrue(planner.peek(cancelled).isEmpty(), "late readiness cannot recreate a cancelled calculation");
                assertTrue(planner.drainChanges().stream().noneMatch(c -> c.request().sameDemand(cancelled)
                        && c.kind() == PedestrianPlanningChange.Kind.RESULT_AVAILABLE));
            } finally { release.countDown(); }
        }
    }
    private static void drive(CooperativePedestrianPlanner planner, Semaphore readiness, java.util.function.BooleanSupplier done) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (!done.getAsBoolean()) {
            assertTrue(System.nanoTime() < deadline, "shared preparation did not make progress");
            planner.advanceReady(() -> true);
            if (done.getAsBoolean() || planner.hasReadyCalculation()) continue;
            long remaining = deadline - System.nanoTime();
            assertTrue(remaining > 0 && readiness.tryAcquire(remaining, TimeUnit.NANOSECONDS),
                    "shared preparation produced no readiness signal before its deadline");
        }
    }
}
