package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PedestrianWorkerBatchTest {
    @Test void workerContinuationReturnsItsAdmissionSlotWhenCompetitionArrives() {
        var queue = new ArrayDeque<Runnable>(); var ready = new AtomicInteger(); var task = task();
        var uncontested = new java.util.concurrent.atomic.AtomicBoolean(true);
        task.submit(queue::addLast, HierarchicalPedestrianSearch.MIN_SLICE_WORK, ready::incrementAndGet,
                true, uncontested::get);
        for (int n = 0; n < 8; n++) cpuGrant(queue.removeFirst());
        assertEquals(0, ready.get(), "uncontested pure work must not repeatedly await owner adoption");
        var peerRan = new java.util.concurrent.atomic.AtomicBoolean();
        queue.addLast(() -> peerRan.set(true));
        uncontested.set(false);
        cpuGrant(queue.removeFirst());
        assertEquals(1, ready.get(), "a new waiting demand must reclaim the admission checkpoint");
        queue.removeFirst().run();
        assertTrue(peerRan.get()); assertTrue(queue.isEmpty()); assertNotNull(task.poll());
    }

    @Test void anUncontestedSearchStillPublishesFiniteProgressBeforeCompleting() {
        var queue = new ArrayDeque<Runnable>(); var ready = new AtomicInteger(); var task = task();
        task.submit(queue::addLast, HierarchicalPedestrianSearch.MIN_SLICE_WORK, ready::incrementAndGet,
                true, () -> true);
        int grants = 0;
        while (ready.get() == 0 && grants++ < 64) cpuGrant(queue.removeFirst());
        assertEquals(1, ready.get()); assertTrue(queue.isEmpty());
        assertTrue(task.poll().result().awaitable(), "a checkpoint publishes its saved unfinished cursor");
    }

    private static final PedestrianRouteGeometry GROUND = new PedestrianRouteGeometry() {
        public WorldBounds bounds() { return new WorldBounds(0, 0, 64, 4); }
        public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
        public boolean blocked(SurfaceAnchor point) { return false; }
    };
    private static final SurfaceAnchor START = SurfaceAnchor.at(1, 63, 1), TARGET = SurfaceAnchor.at(40, 63, 1);
    private static PedestrianSearchTask task() {
        return new PedestrianSearchTask(PedestrianRouteRequest.of(GROUND, START, TARGET), request ->
                new HierarchicalPedestrianSearch(request.geometry(), START, TARGET, new PedestrianRegionCache()));
    }
    private static void cpuGrant(Runnable action) {
        try (var grant = PreparationSliceBudget.bind(() -> false)) { action.run(); }
    }
    @Test void aWorkerBatchContinuesBeforeOwnerPollingAndYieldsTheQueueToItsPeers() {
        var queue = new ArrayDeque<Runnable>(); var ready = new AtomicInteger(); var peer = new AtomicInteger(); var task = task();
        task.submit(queue::addLast, HierarchicalPedestrianSearch.MIN_SLICE_WORK, ready::incrementAndGet);
        queue.addLast(peer::incrementAndGet);
        cpuGrant(queue.removeFirst());
        assertEquals(0, ready.get(), "a short CPU grant must not require an owner turn before its next chunk");
        assertNull(task.poll());
        queue.removeFirst().run();
        assertEquals(1, peer.get(), "continuation joins behind the existing executor peer");
        int chunks = 1;
        while (!queue.isEmpty() && chunks++ < 8) cpuGrant(queue.removeFirst());
        assertTrue(queue.isEmpty(), "a single flight has a finite CPU batch");
        assertEquals(1, ready.get());
        assertEquals(0, task.workUnits(), "worker continuations do not publish/adopt owner state");
        var step = task.poll();
        assertNotNull(step); assertTrue(step.spent() > 1 && step.spent() <= HierarchicalPedestrianSearch.MIN_SLICE_WORK);
        assertTrue(step.cpuYielded());
        assertEquals(step.spent(), task.workUnits()); assertNull(task.poll());
    }
    @Test void cancellationBetweenChunksCompletesItsFlightWithoutAnotherContinuation() {
        var queue = new ArrayDeque<Runnable>(); var ready = new AtomicInteger(); var task = task();
        task.submit(queue::addLast, HierarchicalPedestrianSearch.MIN_SLICE_WORK, ready::incrementAndGet);
        cpuGrant(queue.removeFirst()); assertEquals(0, ready.get());
        task.cancel(); cpuGrant(queue.removeFirst());
        assertTrue(queue.isEmpty()); assertEquals(1, ready.get()); assertNotNull(task.poll());
    }
    @Test void rejectingAContinuationCompletesTheFlightExceptionallyAndNotifiesItsOwner() {
        var queue = new ArrayDeque<Runnable>(); var ready = new AtomicInteger(); var submissions = new AtomicInteger(); var task = task();
        task.submit(action -> {
            if (submissions.getAndIncrement() > 0) throw new RejectedExecutionException("closed after first chunk");
            queue.addLast(action);
        }, HierarchicalPedestrianSearch.MIN_SLICE_WORK, ready::incrementAndGet);
        cpuGrant(queue.removeFirst());
        assertEquals(1, ready.get()); assertTrue(queue.isEmpty());
        assertThrows(CompletionException.class, task::poll);
    }
    @Test void retainedCellAndRegionalSearchesRespectSmallRemaindersAndStillFinish() {
        for (var extent : List.of(PedestrianRouteExtent.COMPLETE, PedestrianRouteExtent.ESTIMATE)) {
            var search = new HierarchicalPedestrianSearch(GROUND, START, TARGET, new PedestrianRegionCache(), null, extent);
            PedestrianRouteResult result = null;
            for (int turn = 0; turn < 20_000; turn++) {
                int budget = 1 + turn % 17; long before = search.workUnits();
                result = search.advance(budget);
                assertTrue(result.workUnits() - before >= 0 && result.workUnits() - before <= budget,
                        "a nested search cannot spend beyond its remaining flight reservation");
                if (result.status() != PedestrianRouteResult.Status.PLANNING) break;
            }
            assertEquals(extent.estimateOnly() ? PedestrianRouteResult.Status.ESTIMATED : PedestrianRouteResult.Status.FOUND, result.status());
        }
    }
}
