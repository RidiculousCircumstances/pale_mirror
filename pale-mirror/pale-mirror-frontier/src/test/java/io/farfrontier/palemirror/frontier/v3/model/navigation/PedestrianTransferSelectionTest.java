package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PedestrianTransferSelectionTest {
    private static final PedestrianRouteGeometry GROUND = new PedestrianRouteGeometry() {
        public WorldBounds bounds() { return new WorldBounds(-8, -8, 256, 16); }
        public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
        public boolean blocked(SurfaceAnchor point) { return false; }
    };
    private static SurfaceAnchor at(int x) { return SurfaceAnchor.at(x, 63, 0); }
    private static PedestrianRouteResult found(SurfaceAnchor a, SurfaceAnchor b) {
        var path = new ArrayList<SurfaceAnchor>(); int step = a.x() <= b.x() ? 1 : -1;
        for (int x = a.x(); ; x += step) { path.add(at(x)); if (x == b.x()) break; }
        return new PedestrianRouteResult(PedestrianRouteResult.Status.FOUND, path, 1, 1, "ready");
    }
    private static PedestrianRouteResult pending() { return new PedestrianRouteResult(PedestrianRouteResult.Status.PLANNING, List.of(), 0, 0, "pending"); }
    private static PedestrianRouteResult denied() { return new PedestrianRouteResult(PedestrianRouteResult.Status.NO_PATH, List.of(), 0, 0, "blocked"); }
    private static Optional<PedestrianRouteCandidates.Choice<Integer>> cargo(long index) {
        return Optional.of(new PedestrianRouteCandidates.Choice<>((int) index, PedestrianRouteRequest.of(GROUND, at(10 + (int) index), at(20))));
    }
    @Test void oneSharedCargoCalculationCanMatchALateWorkerBeyondThePendingWindow() {
        var selector = new PedestrianTransferSelection<Integer, Integer>(1, 1); var cargoQueries = new AtomicInteger();
        PedestrianRoutePlanner routes = (g, a, b) -> {
            if (b.equals(at(20))) { cargoQueries.incrementAndGet(); return found(a, b); }
            return a.equals(at(2)) ? found(a, b) : pending();
        };
        var result = PedestrianRoutePlanning.prepare(routes, () -> selector.advance(PedestrianTransferSelectionTest::cargo,
                () -> IntStream.range(0, 200).boxed().toList(), (worker, value) -> Optional.of(PedestrianRouteRequest.of(GROUND, at(worker), at(10 + value))), PreparationSliceBudget.bounded(32)));
        assertEquals(2, result.observation().result().orElseThrow().orElseThrow().worker());
        assertEquals(1, cargoQueries.get(), "shared cargo leg does not run once per worker");
        assertTrue(result.observation().requests().isEmpty(), "unused worker searches are not acquired after the ready match");
    }
    @Test void receivingContactIsTakenFromTheCurrentGroupedCargoRoute() {
        var selection = new PedestrianTransferSelection<Integer, Integer>(1, 1);
        var initial = PedestrianRouteRequest.toAny(GROUND, at(10), List.of(at(20), at(21)));
        var refreshed = PedestrianRouteRequest.toAny(GROUND, at(10), List.of(at(20), at(22)));
        var cargoQueries = new ArrayList<PedestrianRouteRequest>();
        var routes = new PedestrianRoutePlanner() {
            @Override public PedestrianRouteResult query(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target) {
                return found(start, target);
            }
            @Override public PedestrianRouteResult query(PedestrianRouteRequest request, PedestrianPlanningService service) {
                if (!request.multipleTargets()) return PedestrianRoutePlanner.super.query(request, service);
                cargoQueries.add(request);
                return found(request.start(), request.targets().getLast());
            }
            @Override public Optional<PedestrianRouteResult> peek(PedestrianRouteRequest request) {
                return request.equals(refreshed) ? Optional.of(found(request.start(), at(22))) : Optional.empty();
            }
        };

        var waiting = PedestrianRoutePlanning.prepare(routes, () -> selection.advance(
                index -> Optional.of(new PedestrianRouteCandidates.Choice<>(7, initial)),
                List::of, (worker, cargo) -> fail("no worker to approach pickup"), PreparationSliceBudget.bounded(32)));
        assertTrue(waiting.observation().result().isEmpty());
        assertTrue(selection.awaitingWorkers());

        var ready = PedestrianRoutePlanning.prepare(routes, () -> selection.advance(
                index -> Optional.of(new PedestrianRouteCandidates.Choice<>(7, refreshed)),
                () -> List.of(1), (worker, cargo) -> Optional.of(PedestrianRouteRequest.of(GROUND, at(worker), refreshed.start())),
                PreparationSliceBudget.bounded(32)));
        var selected = ready.observation().result().orElseThrow().orElseThrow();
        assertEquals(at(22), selected.destination());
        assertEquals(List.of(initial, refreshed), cargoQueries);
    }
    @Test void changingTheWorkerPoolPreservesCargoAndEvenOneUnitSlicesAdvance() throws Exception {
        var selector = new PedestrianTransferSelection<Integer, Integer>(1, 1); var cargoQueries = new AtomicInteger();
        PedestrianRoutePlanner routes = (g, a, b) -> { if (b.equals(at(20))) cargoQueries.incrementAndGet(); return found(a, b); };
        try (var binding = PedestrianRoutePlanning.bind(routes)) {
            for (int turn = 0; turn < 3; turn++) selector.advance(PedestrianTransferSelectionTest::cargo, List::of,
                    (worker, value) -> Optional.of(PedestrianRouteRequest.of(GROUND, at(worker), at(10))), PreparationSliceBudget.bounded(1));
            assertEquals("WAITING_WORKER", selector.phase());
            var ready = selector.advance(PedestrianTransferSelectionTest::cargo, () -> List.of(3),
                    (worker, value) -> Optional.of(PedestrianRouteRequest.of(GROUND, at(worker), at(10))), PreparationSliceBudget.bounded(1));
            assertEquals(3, ready.orElseThrow().orElseThrow().worker());
            assertEquals(1, cargoQueries.get(), "a meal, withdrawal or replacement of workers cannot restart the shared cargo leg");
        }
    }
    private record Walker(int x, int hash) {
        @Override public int hashCode() { return hash; }
    }
    @Test void whoTakesTheLoadDoesNotDependOnHashesOfWorkersWhoLeftTogether() throws Exception {
        PedestrianRoutePlanner routes = (g, a, b) -> b.equals(at(20)) || a.x() > 2 ? found(a, b) : pending();
        try (var binding = PedestrianRoutePlanning.bind(routes)) {
            for (int first : List.of(1, 2)) {
                var selector = new PedestrianTransferSelection<Integer, Walker>(1, 4);
                var pool = List.of(new Walker(1, first), new Walker(2, 3 - first));
                for (var workers : List.of(pool, List.<Walker>of())) assertTrue(selector.advance(PedestrianTransferSelectionTest::cargo, () -> workers,
                        (worker, value) -> Optional.of(PedestrianRouteRequest.of(GROUND, at(worker.x()), at(10))), PreparationSliceBudget.bounded(32)).isEmpty());
                var next = selector.advance(PedestrianTransferSelectionTest::cargo, () -> List.of(new Walker(3, 1), new Walker(4, 2)),
                        (worker, value) -> Optional.of(PedestrianRouteRequest.of(GROUND, at(worker.x()), at(10))), PreparationSliceBudget.bounded(32));
                assertEquals(3, next.orElseThrow().orElseThrow().worker().x());
            }
        }
    }
    @Test void anUnreachablePickupForAllWorkersDoesNotHideTheNextSource() {
        var selector = new PedestrianTransferSelection<Integer, Integer>(2, 2);
        var result = PedestrianRoutePlanning.prepare((g, a, b) -> b.equals(at(10)) ? denied() : found(a, b),
                () -> selector.advance(PedestrianTransferSelectionTest::cargo, () -> List.of(1, 2, 3),
                        (worker, value) -> Optional.of(PedestrianRouteRequest.of(GROUND, at(worker), at(10 + value))), PreparationSliceBudget.bounded(32)));
        assertEquals(1, result.observation().result().orElseThrow().orElseThrow().cargo());
    }
    @Test void aResidualTransferRefreshesItsManifestWithoutRepeatingTheCargoRoute() throws Exception {
        var selector = new PedestrianTransferSelection<Integer, Integer>(1, 2);
        var quantity = new AtomicInteger(1); var cargoQueries = new AtomicInteger();
        try (var binding = PedestrianRoutePlanning.bind((g, a, b) -> {
            if (b.equals(at(20))) cargoQueries.incrementAndGet(); return found(a, b);
        })) {
            java.util.function.LongFunction<Optional<PedestrianRouteCandidates.Choice<Integer>>> describe = index -> Optional.of(
                    new PedestrianRouteCandidates.Choice<>(quantity.get(), PedestrianRouteRequest.of(GROUND, at(10), at(20))));
            var first = selector.advance(describe, () -> List.of(1), (worker, count) -> Optional.of(PedestrianRouteRequest.of(GROUND, at(worker), at(10))), PreparationSliceBudget.bounded(32));
            assertEquals(1, first.orElseThrow().orElseThrow().cargo());
            quantity.set(30);
            var residual = selector.advance(describe, () -> List.of(2), (worker, count) -> Optional.of(PedestrianRouteRequest.of(GROUND, at(worker), at(10))), PreparationSliceBudget.bounded(32));
            assertEquals(30, residual.orElseThrow().orElseThrow().cargo());
            assertEquals(2, residual.orElseThrow().orElseThrow().worker());
            assertEquals(1, cargoQueries.get());
        }
    }
    @Test void aRemovedSourceCannotSurviveAsAnAlreadyPreparedTransfer() throws Exception {
        var selector = new PedestrianTransferSelection<Integer, Integer>(2, 2);
        try (var binding = PedestrianRoutePlanning.bind((g, a, b) -> found(a, b))) {
            selector.advance(PedestrianTransferSelectionTest::cargo, List::of,
                    (worker, value) -> Optional.of(PedestrianRouteRequest.of(GROUND, at(worker), at(10 + value))), PreparationSliceBudget.bounded(32));
            var result = selector.advance(index -> index == 0 ? Optional.empty() : cargo(index), () -> List.of(2),
                    (worker, value) -> Optional.of(PedestrianRouteRequest.of(GROUND, at(worker), at(10 + value))), PreparationSliceBudget.bounded(32));
            assertEquals(1, result.orElseThrow().orElseThrow().cargo());
        }
    }
    @Test void aNewWorkerCanRecoverAnEarlierPickupWhileALaterCargoRouteIsStillPending() {
        var selector = new PedestrianTransferSelection<Integer, Integer>(2, 1);
        var first = PedestrianRoutePlanning.prepare((g, a, b) -> b.equals(at(20)) ? a.equals(at(10)) ? found(a, b) : pending() : denied(),
                () -> selector.advance(PedestrianTransferSelectionTest::cargo, () -> List.of(1),
                        (worker, value) -> Optional.of(PedestrianRouteRequest.of(GROUND, at(worker), at(10 + value))), PreparationSliceBudget.bounded(32)));
        assertTrue(first.observation().result().isEmpty());
        var resumed = PedestrianRoutePlanning.prepare((g, a, b) -> b.equals(at(20)) && a.equals(at(11)) ? pending() : found(a, b),
                () -> selector.advance(PedestrianTransferSelectionTest::cargo, () -> List.of(2),
                        (worker, value) -> Optional.of(PedestrianRouteRequest.of(GROUND, at(worker), at(10 + value))), PreparationSliceBudget.bounded(32)));
        assertEquals(0, resumed.observation().result().orElseThrow().orElseThrow().cargo());
        assertEquals(2, resumed.observation().result().orElseThrow().orElseThrow().worker());
    }
    @Test void anAppendedSourceCanBypassAnOlderPendingCargoRoute() {
        var selector = new PedestrianTransferSelection<Integer, Integer>(1, 1);
        var pending = PedestrianRoutePlanning.prepare((g, a, b) -> pending(), () -> selector.advance(PedestrianTransferSelectionTest::cargo,
                () -> List.of(1), (worker, value) -> Optional.of(PedestrianRouteRequest.of(GROUND, at(worker), at(10 + value))), PreparationSliceBudget.bounded(32)));
        assertTrue(pending.observation().result().isEmpty());
        selector.extendChoices(2); selector.reconsiderChoices();
        var resumed = PedestrianRoutePlanning.prepare((g, a, b) -> a.equals(at(10)) ? pending() : found(a, b),
                () -> selector.advance(PedestrianTransferSelectionTest::cargo, () -> List.of(1),
                        (worker, value) -> Optional.of(PedestrianRouteRequest.of(GROUND, at(worker), at(10 + value))), PreparationSliceBudget.bounded(32)));
        assertEquals(1, resumed.observation().result().orElseThrow().orElseThrow().cargo());
    }
    @Test void reconsideringWorkersKeepsTheOtherCargoSearchSubscribed() {
        var selector = new PedestrianTransferSelection<Integer, Integer>(2, 1);
        PedestrianRoutePlanning.prepareCursor((g, a, b) -> b.equals(at(20)) ? a.equals(at(10)) ? found(a, b) : pending() : denied(),
                PedestrianCalculationMemory.empty(), () -> selector.advance(PedestrianTransferSelectionTest::cargo, () -> List.of(1),
                        (worker, value) -> Optional.of(PedestrianRouteRequest.of(GROUND, at(worker), at(10 + value))), PreparationSliceBudget.bounded(32)));
        var next = PedestrianRoutePlanning.prepareCursor((g, a, b) -> b.equals(at(20)) && a.equals(at(10)) ? found(a, b) : pending(),
                PedestrianCalculationMemory.empty(), () -> selector.advance(PedestrianTransferSelectionTest::cargo, () -> List.of(2),
                        (worker, value) -> Optional.of(PedestrianRouteRequest.of(GROUND, at(worker), at(10 + value))), PreparationSliceBudget.bounded(32)));
        assertTrue(next.observation().result().isEmpty());
        assertTrue(next.observation().requests().stream().anyMatch(request -> request.start().equals(at(11)) && request.target().equals(at(20))));
        assertTrue(next.observation().requests().stream().anyMatch(request -> request.start().equals(at(2)) && request.target().equals(at(10))));
    }
    @Test void aNewWorkerCanAcquireANewCargoQueryWithoutCancellingTheOriginalPendingRoute() {
        var selector = new PedestrianTransferSelection<Integer, Integer>(2, 1);
        PedestrianRoutePlanning.prepareCursor((g, a, b) -> b.equals(at(20)) ? a.equals(at(10)) ? found(a, b) : pending() : denied(),
                PedestrianCalculationMemory.empty(), () -> selector.advance(PedestrianTransferSelectionTest::cargo, () -> List.of(1),
                        (worker, value) -> Optional.of(PedestrianRouteRequest.of(GROUND, at(worker), at(10 + value))), PreparationSliceBudget.bounded(32)));
        var next = PedestrianRoutePlanning.prepareCursor((g, a, b) -> pending(), PedestrianCalculationMemory.empty(),
                () -> selector.advance(PedestrianTransferSelectionTest::cargo, () -> List.of(2),
                        (worker, value) -> Optional.of(PedestrianRouteRequest.of(GROUND, at(worker), at(10 + value))), PreparationSliceBudget.bounded(32)));
        assertTrue(next.observation().result().isEmpty());
        assertTrue(next.observation().requests().stream().anyMatch(request -> request.start().equals(at(10)) && request.target().equals(at(20))),
                "the reopened pickup needs an acquired query, not just a peek that returns not-requested");
        assertTrue(next.observation().requests().stream().anyMatch(request -> request.start().equals(at(11)) && request.target().equals(at(20))));
        var ready = PedestrianRoutePlanning.prepareCursor((g, a, b) -> !b.equals(at(20)) || a.equals(at(11)) ? found(a, b) : pending(), PedestrianCalculationMemory.empty(),
                () -> selector.advance(PedestrianTransferSelectionTest::cargo, () -> List.of(2),
                        (worker, value) -> Optional.of(PedestrianRouteRequest.of(GROUND, at(worker), at(10 + value))), PreparationSliceBudget.bounded(32)));
        assertEquals(1, ready.observation().result().orElseThrow().orElseThrow().cargo(), "ready original window is serviced while retry stays pending");
    }
    @Test void publicationsBetweenSingleContactGrantsCannotStarveALaterReadyTransfer() {
        var selector = new PedestrianTransferSelection<Integer, Integer>(3, 2);
        Optional<PedestrianTransferSelection.Selected<Integer, Integer>> selected = Optional.empty();
        PedestrianRoutePlanner routes = (g, a, b) -> b.equals(at(20)) && a.equals(at(10)) ? pending() : found(a, b);
        for (int turn = 0; turn < 12 && selected.isEmpty(); turn++) {
            selector.refreshDescriptions();
            var result = PedestrianRoutePlanning.prepare(routes, () -> selector.advance(PedestrianTransferSelectionTest::cargo,
                    () -> List.of(1), (worker, value) -> Optional.of(PedestrianRouteRequest.of(GROUND, at(worker), at(10 + value))), PreparationSliceBudget.bounded(1)));
            selected = result.observation().result().orElse(Optional.empty());
        }
        assertTrue(selected.isPresent(), "current publications cannot keep rewinding the first pending contact");
        assertEquals(1, selected.orElseThrow().cargo());
    }
    private record WorkerFacts(int id, int observation) { }
    @Test void freshFactsForTheSameWorkersPreserveTheApproachPassAndTheSelectedFactsAreCurrent() {
        var selector = new PedestrianTransferSelection<Integer, WorkerFacts>(1, 2, WorkerFacts::id);
        Optional<PedestrianTransferSelection.Selected<Integer, WorkerFacts>> selected = Optional.empty(); int last = -1;
        PedestrianRoutePlanner routes = (g, a, b) -> !b.equals(at(20)) && a.equals(at(0)) ? pending() : found(a, b);
        for (int turn = 0; turn < 12 && selected.isEmpty(); turn++) {
            final int observation = turn; last = turn;
            var result = PedestrianRoutePlanning.prepare(routes, () -> selector.advance(PedestrianTransferSelectionTest::cargo,
                    () -> List.of(new WorkerFacts(0, observation), new WorkerFacts(1, observation)),
                    (worker, value) -> Optional.of(PedestrianRouteRequest.of(GROUND, at(worker.id()), at(10 + value))), PreparationSliceBudget.bounded(1)));
            selected = result.observation().result().orElse(Optional.empty());
        }
        assertTrue(selected.isPresent(), "body observation updates are not new worker identities");
        assertEquals(new WorkerFacts(1, last), selected.orElseThrow().worker());
    }
    @Test void anOldWorkerWaitCannotDescribeAYieldBeforeTheNewWorkerCheck() {
        var selector = new PedestrianTransferSelection<Integer, Integer>(1, 1);
        PedestrianRoutePlanning.prepare((g, a, b) -> found(a, b), () -> selector.advance(PedestrianTransferSelectionTest::cargo,
                List::of, (worker, cargo) -> Optional.of(PedestrianRouteRequest.of(GROUND, at(worker), at(10))), PreparationSliceBudget.bounded(8)));
        assertTrue(selector.awaitingWorkers());
        assertThrows(KnownPedestrianNavigation.RouteUnavailable.class, () -> selector.advance(index -> {
                    throw new KnownPedestrianNavigation.RouteUnavailable(PedestrianRouteResult.Status.PLANNING, "new contact evidence pending");
                }, () -> List.of(2), (worker, cargo) -> Optional.of(PedestrianRouteRequest.of(GROUND, at(worker), at(10))), PreparationSliceBudget.bounded(1)));
        assertFalse(selector.awaitingWorkers(), "the new pass did not finish its worker check; the old displayed phase is no wait proof");
        var ready = PedestrianRoutePlanning.prepare((g, a, b) -> found(a, b), () -> selector.advance(PedestrianTransferSelectionTest::cargo,
                () -> List.of(2), (worker, cargo) -> Optional.of(PedestrianRouteRequest.of(GROUND, at(worker), at(10))), PreparationSliceBudget.bounded(8)));
        assertEquals(2, ready.observation().result().orElseThrow().orElseThrow().worker());
    }
    @Test void refreshingAFormerlyReadyLegDoesNotHideAnotherCurrentReadyTransfer() {
        var selector = new PedestrianTransferSelection<Integer, Integer>(2, 2);
        var initial = PedestrianRoutePlanning.prepareCursor((g, from, to) -> to.equals(at(20)) ? found(from, to) : pending(),
                PedestrianCalculationMemory.empty(), () -> selector.advance(PedestrianTransferSelectionTest::cargo,
                        () -> List.of(2), (worker, value) -> Optional.of(PedestrianRouteRequest.of(GROUND, at(worker), at(10 + value))), PreparationSliceBudget.bounded(32)));
        assertTrue(initial.observation().result().isEmpty());
        PedestrianRouteGeometry changed = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return GROUND.bounds(); }
            public SurfaceAnchor supportAt(int x, int z) { return GROUND.supportAt(x, z); }
            public boolean blocked(SurfaceAnchor point) { return false; }
        };
        java.util.function.LongFunction<Optional<PedestrianRouteCandidates.Choice<Integer>>> describe = index -> Optional.of(
                new PedestrianRouteCandidates.Choice<>((int) index, PedestrianRouteRequest.of(changed, at(10 + (int) index), at(20))));
        var waiting = PedestrianRoutePlanning.prepareCursor((g, from, to) -> to.equals(at(20)) && from.equals(at(11)) ? found(from, to) : pending(),
                PedestrianCalculationMemory.empty(), () -> selector.advance(describe, () -> List.of(2),
                        (worker, value) -> Optional.of(PedestrianRouteRequest.of(changed, at(worker), at(10 + value))), PreparationSliceBudget.bounded(32)));
        assertTrue(waiting.observation().result().isEmpty());
        assertTrue(waiting.observation().requests().stream().anyMatch(request -> request.start().equals(at(10)) && request.target().equals(at(20))),
                "retain the old leg while the alternative still awaits its worker");
        assertTrue(waiting.observation().requests().stream().anyMatch(request -> request.start().equals(at(2)) && request.target().equals(at(11))),
                "the ready alternative must reach worker selection before the old leg finishes");
        var ready = PedestrianRoutePlanning.prepareCursor((g, from, to) -> from.equals(at(10)) && to.equals(at(20)) ? pending() : found(from, to),
                PedestrianCalculationMemory.empty(), () -> selector.advance(describe, () -> List.of(2),
                        (worker, value) -> Optional.of(PedestrianRouteRequest.of(changed, at(worker), at(10 + value))), PreparationSliceBudget.bounded(32)));
        assertEquals(1, ready.observation().result().orElseThrow().orElseThrow().cargo());
    }
    @Test void refreshingAMetadataOnlyWinnerKeepsTheFullAcquiredWindowInsteadOfAddingAnotherSearch() {
        var selector = new PedestrianTransferSelection<Integer, Integer>(2, 1);
        PedestrianRoutePlanning.prepareCursor((g, from, to) -> to.equals(at(20)) && from.equals(at(11)) ? found(from, to) : pending(),
                PedestrianCalculationMemory.empty(), () -> selector.advance(PedestrianTransferSelectionTest::cargo, () -> List.of(2),
                        (worker, value) -> Optional.of(PedestrianRouteRequest.of(GROUND, at(worker), at(10 + value))), PreparationSliceBudget.bounded(32)));
        PedestrianRouteGeometry changed = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return GROUND.bounds(); }
            public SurfaceAnchor supportAt(int x, int z) { return GROUND.supportAt(x, z); }
            public boolean blocked(SurfaceAnchor point) { return false; }
        };
        var extra = new AtomicInteger();
        var ready = PedestrianRoutePlanning.prepareCursor((g, from, to) -> {
            if (from.equals(at(11)) && to.equals(at(20))) { extra.incrementAndGet(); return pending(); }
            return found(from, to);
        }, PedestrianCalculationMemory.empty(), () -> selector.advance(index -> Optional.of(new PedestrianRouteCandidates.Choice<>((int) index,
                        PedestrianRouteRequest.of(changed, at(10 + (int) index), at(20)))), () -> List.of(2),
                (worker, value) -> Optional.of(PedestrianRouteRequest.of(changed, at(worker), at(10 + value))), PreparationSliceBudget.bounded(32)));
        assertEquals(0, ready.observation().result().orElseThrow().orElseThrow().cargo());
        assertEquals(0, extra.get(), "a formerly cached metadata candidate must not acquire outside the full retained window");
    }
    @Test void aPendingApproachCannotHideACompletePairAtAnotherPickup() {
        var selector = new PedestrianTransferSelection<Integer, Integer>(2, 2);
        Optional<PedestrianTransferSelection.Selected<Integer, Integer>> selected = Optional.empty();
        PedestrianRoutePlanner routes = (g, from, to) -> to.equals(at(10)) ? pending() : found(from, to);
        for (int turn = 0; turn < 24 && selected.isEmpty(); turn++) {
            var result = PedestrianRoutePlanning.prepareCursor(routes, PedestrianCalculationMemory.empty(),
                    () -> selector.advance(PedestrianTransferSelectionTest::cargo, () -> List.of(1),
                            (worker, value) -> Optional.of(PedestrianRouteRequest.of(GROUND, at(worker), at(10 + value))),
                            PreparationSliceBudget.bounded(1)));
            selected = result.observation().result().orElse(Optional.empty());
        }
        assertEquals(1, selected.orElseThrow().cargo(), "a complete cargo/worker pair must not wait for the first pickup approach");
    }
    @Test void aFullApproachWindowStillDiscoversACompletedPairInTheMetadataTail() {
        var selector = new PedestrianTransferSelection<Integer, Integer>(5, 2);
        PedestrianRoutePlanner routes = new PedestrianRoutePlanner() {
            public PedestrianRouteResult query(PedestrianRouteGeometry geometry, SurfaceAnchor from, SurfaceAnchor to) {
                return to.equals(at(20)) || to.equals(at(14)) ? found(from, to) : pending();
            }
            public Optional<PedestrianRouteResult> peek(PedestrianRouteGeometry geometry, SurfaceAnchor from, SurfaceAnchor to) {
                return Optional.of(query(geometry, from, to));
            }
        };
        Optional<PedestrianTransferSelection.Selected<Integer, Integer>> selected = Optional.empty();
        for (int turn = 0; turn < 40 && selected.isEmpty(); turn++) {
            var result = PedestrianRoutePlanning.prepareCursor(routes, PedestrianCalculationMemory.empty(),
                    () -> selector.advance(PedestrianTransferSelectionTest::cargo, () -> List.of(1),
                            (worker, value) -> Optional.of(PedestrianRouteRequest.of(GROUND, at(worker), at(10 + value))),
                            PreparationSliceBudget.bounded(1)));
            assertTrue(result.observation().requests().stream().filter(r -> !r.target().equals(at(20))).count() <= 2,
                    "metadata discovery must not expand the acquired worker window");
            selected = result.observation().result().orElse(Optional.empty());
        }
        assertEquals(4, selected.orElseThrow().cargo());
    }
    @Test void aCompletedWorkerScanWaitsAndResumesWhenAnAcquiredApproachBecomesReady() {
        var selector = new PedestrianTransferSelection<Integer, Integer>(1, 2);
        var workers = IntStream.range(0, 9).boxed().toList();
        var readyWorker = new AtomicInteger(-1);
        PedestrianRoutePlanner routes = (g, from, to) -> to.equals(at(20)) || from.x() == readyWorker.get()
                ? found(from, to) : pending();
        Supplier<PedestrianRoutePlanning.Prepared<Optional<Optional<PedestrianTransferSelection.Selected<Integer, Integer>>>>> step =
                () -> PedestrianRoutePlanning.prepareCursor(routes, PedestrianCalculationMemory.empty(),
                        () -> selector.advance(PedestrianTransferSelectionTest::cargo, () -> workers,
                                (worker, ignored) -> Optional.of(PedestrianRouteRequest.of(GROUND, at(worker), at(10))),
                                PreparationSliceBudget.bounded(24)));
        var waiting = step.get().observation();
        assertTrue(waiting.awaitsDependency(), "once the metadata scan reaches its end, another scan cannot hide an actual route wait");
        assertFalse(waiting.requests().isEmpty());
        readyWorker.set(waiting.requests().getLast().start().x());
        Optional<PedestrianTransferSelection.Selected<Integer, Integer>> arrived = Optional.empty();
        for (int turn = 0; turn < workers.size() && arrived.isEmpty(); turn++)
            arrived = step.get().observation().result().orElse(Optional.empty());
        assertEquals(readyWorker.get(), arrived.orElseThrow().worker());
    }
    @Test void releasedWorkerCapacityReopensAnEarlierUnacquiredMetadataPickup() {
        var selector = new PedestrianTransferSelection<Integer, Integer>(2, 1);
        var stage = new AtomicInteger();
        PedestrianRoutePlanner routes = (g, from, to) -> to.equals(at(20)) ? found(from, to)
                : to.equals(at(10)) ? stage.get() == 0 ? pending() : denied()
                : stage.get() < 2 ? pending() : found(from, to);
        java.util.function.Supplier<PedestrianRoutePlanning.Prepared<Optional<Optional<PedestrianTransferSelection.Selected<Integer, Integer>>>>> step =
                () -> PedestrianRoutePlanning.prepareCursor(routes, PedestrianCalculationMemory.empty(),
                        () -> selector.advance(PedestrianTransferSelectionTest::cargo, () -> List.of(1),
                                (worker, value) -> Optional.of(PedestrianRouteRequest.of(GROUND, at(worker), at(10 + value))), PreparationSliceBudget.bounded(1)));
        for (int n = 0; n < 16; n++) step.get();
        stage.set(1); boolean acquired = false;
        for (int n = 0; n < 24 && !acquired; n++) acquired = step.get().observation().requests().stream().anyMatch(r -> r.target().equals(at(11)));
        assertTrue(acquired, "capacity released by a rejected approach must acquire the previously metadata-only pickup");
        stage.set(2); Optional<PedestrianTransferSelection.Selected<Integer, Integer>> selected = Optional.empty();
        for (int n = 0; n < 16 && selected.isEmpty(); n++) selected = step.get().observation().result().orElse(Optional.empty());
        assertEquals(1, selected.orElseThrow().cargo());
    }
    @Test void cargoVariantsSharingAPickupDoNotSpendTheWorkerWindowOnTheSameApproach() {
        var selector = new PedestrianTransferSelection<Integer, Integer>(4, 4);
        var acquired = new HashSet<SurfaceAnchor>();
        PedestrianRoutePlanner routes = (g, from, to) -> to.x() >= 20 ? found(from, to) : pending();
        for (int n = 0; n < 48; n++) {
            var step = PedestrianRoutePlanning.prepareCursor(routes, PedestrianCalculationMemory.empty(),
                    () -> selector.advance(index -> Optional.of(new PedestrianRouteCandidates.Choice<>((int) index,
                                    PedestrianRouteRequest.of(GROUND, at(10), at(20 + (int) index)))),
                            () -> List.of(0, 1, 2, 3),
                            (worker, value) -> Optional.of(PedestrianRouteRequest.of(GROUND, at(worker), at(10))), PreparationSliceBudget.bounded(1)));
            step.observation().requests().stream().filter(request -> request.target().equals(at(10)))
                    .map(PedestrianRouteRequest::start).forEach(acquired::add);
        }
        assertEquals(Set.of(at(0), at(1), at(2), at(3)), acquired,
                "different receiving contacts must share an identical worker approach instead of reserving it repeatedly");
    }
    @Test void colocatedWorkersShareOneCalculationAndLeaveRoomForAnotherOrigin() {
        var selector = new PedestrianTransferSelection<Integer, Integer>(1, 2);
        var acquired = new HashSet<SurfaceAnchor>();
        PedestrianRoutePlanner routes = (g, from, to) -> to.equals(at(20)) ? found(from, to) : pending();
        for (int n = 0; n < 24; n++) {
            var step = PedestrianRoutePlanning.prepareCursor(routes, PedestrianCalculationMemory.empty(),
                    () -> selector.advance(PedestrianTransferSelectionTest::cargo, () -> List.of(0, 1, 2, 3),
                            (worker, value) -> Optional.of(PedestrianRouteRequest.of(GROUND, at(worker < 3 ? 0 : 3), at(10))),
                            PreparationSliceBudget.bounded(1)));
            step.observation().requests().stream().filter(request -> request.target().equals(at(10)))
                    .map(PedestrianRouteRequest::start).forEach(acquired::add);
        }
        assertEquals(Set.of(at(0), at(3)), acquired);
    }
    @Test void aMovedParticipantCannotReplaceASharedRequestOutsideTheUniqueWindow() {
        var selector = new PedestrianTransferSelection<Integer, Integer>(2, 2);
        var stage = new AtomicInteger(); var acquiredAfterMove = new HashSet<SurfaceAnchor>();
        PedestrianRoutePlanner routes = (g, from, to) -> to.x() >= 20 ? found(from, to) : pending();
        for (int phase = 0; phase < 3; phase++) {
            stage.set(phase);
            for (int n = 0; n < 40; n++) {
                var step = PedestrianRoutePlanning.prepareCursor(routes, PedestrianCalculationMemory.empty(),
                        () -> selector.advance(index -> Optional.of(new PedestrianRouteCandidates.Choice<>((int) index,
                                        PedestrianRouteRequest.of(GROUND, at(10), at(20 + (int) index)))), () -> List.of(0, 1),
                                (worker, value) -> Optional.of(PedestrianRouteRequest.of(GROUND,
                                        at(worker == 1 ? 1 : stage.get() == 0 || value == 1 && stage.get() == 1 ? 0 : 2), at(10))),
                                PreparationSliceBudget.bounded(1)));
                var requests = step.observation().requests().stream().filter(request -> request.target().equals(at(10))).toList();
                assertTrue(requests.stream().map(PedestrianDemandKey::of).distinct().count() <= 2,
                        "replacement admission must include the old key still held by another cargo context");
                if (phase == 2) requests.stream().map(PedestrianRouteRequest::start).forEach(acquiredAfterMove::add);
            }
        }
        assertEquals(Set.of(at(1), at(2)), acquiredAfterMove, "the new origin acquires once its obsolete shared predecessor is released");
    }
    @Test void unrelatedWorkersJoiningAndLeavingCannotRestartAStableParticipantsApproach() {
        var selector = new PedestrianTransferSelection<Integer, Integer>(1, 2);
        PedestrianRoutePlanner routes = (g, from, to) -> to.equals(at(20)) || from.equals(at(1)) ? found(from, to) : pending();
        Optional<PedestrianTransferSelection.Selected<Integer, Integer>> selected = Optional.empty();
        for (int turn = 0; turn < 24 && selected.isEmpty(); turn++) {
            var pool = turn % 2 == 0 ? List.of(0, 1, 2) : List.of(0, 1);
            var result = PedestrianRoutePlanning.prepareCursor(routes, PedestrianCalculationMemory.empty(),
                    () -> selector.advance(PedestrianTransferSelectionTest::cargo, () -> pool,
                            (worker, value) -> Optional.of(PedestrianRouteRequest.of(GROUND, at(worker), at(10))), PreparationSliceBudget.bounded(1)));
            selected = result.observation().result().orElse(Optional.empty());
        }
        assertEquals(1, selected.orElseThrow().worker(), "unrelated membership changes must not discard another participants retained candidate position");
    }
    @Test void changedGeometryRevalidatesTheSharedLegBeforeUsingAReadyWorker() throws Exception {
        var selector = new PedestrianTransferSelection<Integer, Integer>(1, 2);
        try (var binding = PedestrianRoutePlanning.bind((g, a, b) -> found(a, b))) {
            selector.advance(PedestrianTransferSelectionTest::cargo, List::of,
                    (worker, value) -> Optional.of(PedestrianRouteRequest.of(GROUND, at(worker), at(10))), PreparationSliceBudget.bounded(32));
        }
        PedestrianRouteGeometry changed = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return GROUND.bounds(); }
            public SurfaceAnchor supportAt(int x, int z) { return GROUND.supportAt(x, z); }
            public boolean blocked(SurfaceAnchor point) { return point.equals(at(15)); }
        };
        var approaches = new AtomicInteger();
        var result = PedestrianRoutePlanning.prepare((g, a, b) -> { if (!b.equals(at(20))) approaches.incrementAndGet(); return denied(); },
                () -> selector.advance(index -> Optional.of(new PedestrianRouteCandidates.Choice<>(0, PedestrianRouteRequest.of(changed, at(10), at(20)))),
                        () -> List.of(2), (worker, value) -> Optional.of(PedestrianRouteRequest.of(changed, at(worker), at(10))), PreparationSliceBudget.bounded(32)));
        assertTrue(result.observation().result().orElseThrow().isEmpty());
        assertEquals(0, approaches.get(), "a participant cannot authorize a cargo leg invalidated by a new obstruction");
    }
}
