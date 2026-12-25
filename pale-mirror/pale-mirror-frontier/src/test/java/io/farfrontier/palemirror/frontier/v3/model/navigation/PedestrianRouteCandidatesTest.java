package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PedestrianRouteCandidatesTest {
    private static final SurfaceAnchor START = SurfaceAnchor.at(0, 63, 0);
    private static final PedestrianRouteGeometry GROUND = new PedestrianRouteGeometry() {
        public WorldBounds bounds() { return new WorldBounds(-4, -4, 16, 16); }
        public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, x >= 2 ? 64 : 63, z); }
        public boolean blocked(SurfaceAnchor point) { return false; }
    };
    private static Optional<PedestrianRouteCandidates.Choice<Long>> choice(long index) {
        return Optional.of(new PedestrianRouteCandidates.Choice<>(index,
                PedestrianRouteRequest.of(GROUND, START, GROUND.supportAt((int) index + 1, 0))));
    }
    private static PedestrianRouteResult pending() {
        return new PedestrianRouteResult(PedestrianRouteResult.Status.PLANNING, List.of(), 0, 0, "pending");
    }
    private static PedestrianRouteResult found(SurfaceAnchor start, SurfaceAnchor target) {
        return new PedestrianRouteResult(PedestrianRouteResult.Status.FOUND, java.util.stream.IntStream.rangeClosed(start.x(), target.x()).mapToObj(x -> GROUND.supportAt(x, 0)).toList(), 1, 1, "ready");
    }
    @Test void aPartialMultiTargetDepartureCanOnlyServeItsNamedGoal() {
        var toward = START.offset(100, 0, 0);
        var other = START.offset(0, 0, 100);
        var request = PedestrianRouteRequest.toAny(GROUND, START, List.of(toward, other), new PedestrianRouteExtent(3));
        var cells = List.of(START, START.offset(1, 0, 0), START.offset(2, 0, 0));
        var actor = new io.farfrontier.palemirror.frontier.v3.api.SubjectId("resident:walker");
        var goal = new MovementOrder(actor, actor, 0, 1, List.of(toward), TraversalCapability.PEDESTRIAN,
                MovementOrder.ArrivalPolicy.EXACT_STATION);
        var paths = new PedestrianDeparturePaths();
        paths.remember(request, new PedestrianRouteResult(PedestrianRouteResult.Status.SEGMENT_READY, cells, 2, 1, "partial"));
        assertTrue(paths.find(START, goal, (target, path) -> true).isEmpty());
        paths.remember(request, new PedestrianRouteResult(PedestrianRouteResult.Status.SEGMENT_READY, cells, 2, 1,
                "partial", Optional.empty(), Set.of(), Optional.of(toward)));
        assertEquals(cells, paths.find(START, goal, (target, path) -> true).orElseThrow());
        assertFalse(goal.arrivedAt(cells.getLast()));
        var retargeted = new MovementOrder(actor, actor, 0, 2, List.of(other), TraversalCapability.PEDESTRIAN,
                MovementOrder.ArrivalPolicy.EXACT_STATION);
        assertTrue(paths.find(START, retargeted, (target, path) -> true).isEmpty());
        var cold = PedestrianRouteRequest.toAny(GROUND, START, List.of(toward), PedestrianRouteExtent.COLD_CONNECTION);
        var ready = java.util.stream.IntStream.range(0, 64).mapToObj(x -> START.offset(x, 0, 0)).toList();
        var discovery = new PedestrianDeparturePaths();
        discovery.remember(cold, new PedestrianRouteResult(PedestrianRouteResult.Status.SEGMENT_READY, ready, 64, 1,
                "discovery", Optional.empty(), Set.of(), Optional.of(toward)));
        assertEquals(ready, discovery.find(START, goal, (target, path) -> true).orElseThrow());
        assertFalse(goal.arrivedAt(ready.getLast()));
    }
    @Test void aChosenEstimateCanAnswerItsExactDirectedLegInTheSameGeometry() {
        var selected = GROUND.supportAt(6, 0);
        var alternate = GROUND.supportAt(9, 0);
        var extent = PedestrianRouteExtent.ESTIMATE;
        var choices = PedestrianRouteRequest.toAny(GROUND, START, List.of(selected, alternate), extent);
        var estimate = new PedestrianRouteEstimate(START, selected, 6);
        var result = new PedestrianRouteResult(PedestrianRouteResult.Status.ESTIMATED, List.of(), 100, 3,
                "known route", Optional.of(estimate));
        var atlas = new PedestrianEstimateAtlas();
        atlas.remember(choices, Optional.of(PedestrianCalculationMemory.Read.conservative(choices, result)));
        assertEquals(estimate, atlas.find(PedestrianRouteRequest.of(GROUND, START, selected, extent))
                .orElseThrow().result().estimate().orElseThrow());
        assertTrue(atlas.find(PedestrianRouteRequest.of(GROUND, START, alternate, extent)).isEmpty());
        assertTrue(atlas.find(PedestrianRouteRequest.of(GROUND, selected, START, extent)).isEmpty());
        assertTrue(atlas.find(PedestrianRouteRequest.of(GROUND, START, selected)).isEmpty());
    }
    @Test void sharedSlotsCanExhaustAfterAnEarlierUnacquiredMetadataWait() {
        var candidates = new PedestrianRouteCandidates<Long>(2, 2);
        var denied = new java.util.concurrent.atomic.AtomicBoolean();
        PedestrianRoutePlanner routes = (g, from, to) -> denied.get()
                ? new PedestrianRouteResult(PedestrianRouteResult.Status.NO_PATH, List.of(), 0, 0, "blocked") : pending();
        PedestrianRoutePlanning.prepareCursor(routes, PedestrianCalculationMemory.empty(),
                () -> candidates.advance(PedestrianRouteCandidatesTest::choice, PreparationSliceBudget.bounded(8), 1, false));
        denied.set(true);
        Optional<Optional<PedestrianRouteCandidates.Selected<Long>>> result = Optional.empty();
        for (int n = 0; n < 8 && result.isEmpty(); n++) {
            result = PedestrianRoutePlanning.prepareCursor(routes, PedestrianCalculationMemory.empty(),
                    () -> candidates.advance(PedestrianRouteCandidatesTest::choice, PreparationSliceBudget.bounded(1), 1, false)).observation().result();
        }
        assertTrue(result.isPresent() && result.orElseThrow().isEmpty(), "past metadata waits cannot survive current conclusive refusals");
    }
    @Test void aLaterPublishedFamilyGetsAWindowSlotAndDeferredFallbacksRemainAvailable() throws Exception {
        var candidates = new PedestrianRouteCandidates<Long>(4, 4);
        candidates.prefer(List.of(0L)); candidates.deferFallbackAcquisition(true);
        try (var planner = new CooperativePedestrianPlanner(); var binding = PedestrianRoutePlanning.bind(planner)) {
            var first = PedestrianRoutePlanning.prepareCursor(planner.readView(), PedestrianCalculationMemory.empty(),
                    () -> candidates.advance(PedestrianRouteCandidatesTest::choice, PreparationSliceBudget.bounded(32)));
            assertEquals(1, first.observation().requests().size(), "neighbouring fallbacks must not consume unpublished families' slots");
            first.acquire();
            assertFalse(planner.hasCalculation(GROUND, START, choice(1).orElseThrow().request().target(), PedestrianRouteExtent.COMPLETE));
            candidates.extendTo(8); candidates.prefer(List.of(4L));
            var next = PedestrianRoutePlanning.prepareCursor(planner.readView(), PedestrianCalculationMemory.empty(),
                    () -> candidates.advance(PedestrianRouteCandidatesTest::choice, PreparationSliceBudget.bounded(32)));
            next.acquire();
            assertEquals(2, next.observation().requests().size());
            assertTrue(planner.hasCalculation(GROUND, START, choice(4).orElseThrow().request().target(), PedestrianRouteExtent.COMPLETE));
            assertTrue(planner.hasCalculation(GROUND, START, choice(0).orElseThrow().request().target(), PedestrianRouteExtent.COMPLETE));
            candidates.deferFallbackAcquisition(false);
            var finishedProducer = PedestrianRoutePlanning.prepareCursor(planner.readView(), PedestrianCalculationMemory.empty(),
                    () -> candidates.advance(PedestrianRouteCandidatesTest::choice, PreparationSliceBudget.bounded(32)));
            finishedProducer.acquire();
            assertTrue(planner.hasCalculation(GROUND, START, choice(1).orElseThrow().request().target(), PedestrianRouteExtent.COMPLETE),
                    "postponed fallbacks must be revisited after the producer finishes");
        }
    }
    @Test void aDifferentEndpointFamilyAcquiresAndFinishesWhileTheFirstSearchIsStillHeld() throws Exception {
        var candidates = new PedestrianRouteCandidates<Long>(10, 2);
        candidates.prefer(List.of(0L, 8L));
        var workers = new ArrayList<Runnable>();
        var geometry = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(0, 0, 32, 4); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
            public boolean blocked(SurfaceAnchor surface) { return false; }
        };
        java.util.function.LongFunction<Optional<PedestrianRouteCandidates.Choice<Long>>> describe = index ->
                Optional.of(new PedestrianRouteCandidates.Choice<>(index,
                        PedestrianRouteRequest.of(geometry, START, SurfaceAnchor.at(3 + (int) index, 63, 0))));
        try (var planner = new CooperativePedestrianPlanner(workers::add); var binding = PedestrianRoutePlanning.bind(planner)) {
            var first = PedestrianRoutePlanning.prepareCursor(planner.readView(), PedestrianCalculationMemory.empty(),
                    () -> candidates.advance(describe, PreparationSliceBudget.bounded(2)));
            assertTrue(first.observation().result().isEmpty(), "neither family starts with a cached route");
            assertEquals(2, first.observation().requests().size());
            first.acquire(); planner.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK * 8);
            assertEquals(2, workers.size());
            workers.remove(1).run(); // The original endpoint's admitted worker remains held.
            planner.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK * 8);
            candidates.prefer(List.of(0L, 8L)); // A repeated publication cannot duplicate either slot.
            var resumed = PedestrianRoutePlanning.prepareCursor(planner.readView(), PedestrianCalculationMemory.empty(),
                    () -> candidates.advance(describe, PreparationSliceBudget.bounded(2)));
            assertEquals(8L, resumed.observation().result().orElseThrow().orElseThrow().value());
            assertEquals(1, candidates.pendingCount());
            assertEquals(PedestrianRouteResult.Status.PLANNING,
                    planner.peek(geometry, START, SurfaceAnchor.at(3, 63, 0)).orElseThrow().status());
        } finally { workers.forEach(Runnable::run); }
    }
    @Test void rejectedRepresentativeContactsDoNotRemoveOrdinaryFallbacks() {
        var candidates = new PedestrianRouteCandidates<Long>(10, 2);
        candidates.prefer(List.of(0L, 8L));
        var result = PedestrianRoutePlanning.prepare(PedestrianRouteCandidatesTest::foundRoute,
                () -> candidates.advance(index -> index == 3 ? choice(index) : Optional.empty(), PreparationSliceBudget.bounded(12)));
        assertEquals(3L, result.observation().result().orElseThrow().orElseThrow().value());
    }
    @Test void aConclusiveScopeRefusalWhileDescribingAContactDoesNotFailOrHideTheNextChoice() {
        var candidates = new PedestrianRouteCandidates<Long>(2, 2);
        var selected = PedestrianRoutePlanning.prepare(PedestrianRouteCandidatesTest::foundRoute,
                () -> candidates.advance(index -> {
                    if (index == 0) throw new KnownPedestrianNavigation.RouteUnavailable("retained departure violates known hard scope");
                    return choice(index);
                }, PreparationSliceBudget.bounded(2)));
        assertEquals(1L, selected.observation().result().orElseThrow().orElseThrow().value());
        assertTrue(selected.observation().requests().isEmpty(), "a conclusive contact rejection has no route wait to retain");
        var exhausted = new PedestrianRouteCandidates<Long>(1, 1);
        var noPath = exhausted.advance(index -> { throw new KnownPedestrianNavigation.RouteUnavailable("known blocked departure"); }, PreparationSliceBudget.bounded(2));
        assertTrue(noPath.orElseThrow().isEmpty());
        assertEquals("known blocked departure", exhausted.lastResult().orElseThrow().reason());
    }
    @Test void pendingDescriptionKeepsItsIndexAndUnexpectedFailuresRemainVisible() {
        var candidates = new PedestrianRouteCandidates<Long>(1, 1);
        assertThrows(KnownPedestrianNavigation.RouteUnavailable.class,
                () -> candidates.advance(index -> { throw new KnownPedestrianNavigation.RouteUnavailable(PedestrianRouteResult.Status.PLANNING, "waiting for current facts"); }, PreparationSliceBudget.bounded(1)));
        var resumed = PedestrianRoutePlanning.prepare(PedestrianRouteCandidatesTest::foundRoute,
                () -> candidates.advance(PedestrianRouteCandidatesTest::choice, PreparationSliceBudget.bounded(1)));
        assertEquals(0L, resumed.observation().result().orElseThrow().orElseThrow().value(), "pending description cannot silently consume the last candidate");
        assertThrows(IllegalStateException.class, () -> new PedestrianRouteCandidates<Long>(1, 1)
                .advance(index -> { throw new IllegalStateException("broken calculation"); }, PreparationSliceBudget.bounded(1)));
    }
    private static PedestrianRouteResult foundRoute(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target) { return found(start, target); }
    @Test void readyAlternativeBypassesFirstPendingWithoutAcquiringUnusedWork() {
        var candidates = new PedestrianRouteCandidates<Long>(3, 2);
        PedestrianRoutePlanner results = (g, a, b) -> b.x() == 1 ? pending() : found(a, b);
        var prepared = PedestrianRoutePlanning.prepare(results,
                () -> candidates.advance(PedestrianRouteCandidatesTest::choice, PreparationSliceBudget.bounded(2)));
        assertEquals(1L, prepared.observation().result().orElseThrow().orElseThrow().value());
        assertTrue(prepared.observation().requests().isEmpty(), "probing a blocked alternative does not acquire unused route work");
    }
    @Test void aQueuedMetadataRescanKeepsItsCpuContinuationAndExistingRouteSubscriptions() {
        var candidates = new PedestrianRouteCandidates<Long>(3, 1);
        PedestrianRoutePlanning.prepareCursor((g, a, b) -> pending(), PedestrianCalculationMemory.empty(),
                () -> candidates.advance(PedestrianRouteCandidatesTest::choice, PreparationSliceBudget.bounded(1)));
        candidates.reconsiderDescriptions();
        var round = PedestrianRoutePlanning.prepareCursor((g, a, b) -> pending(), PedestrianCalculationMemory.empty(),
                () -> candidates.advance(PedestrianRouteCandidatesTest::choice, PreparationSliceBudget.bounded(2)));
        assertTrue(round.observation().result().isEmpty());
        assertFalse(round.observation().awaitsDependency(), "new metadata pass has CPU work and cannot park behind its old routes");
        assertEquals(1, round.observation().requests().size(), "the retained original query stays subscribed during rescan");
    }
    @Test void exactSliceBoundaryPublishesAllWaitsAndAnyCompletedCandidateResumesSelection() {
        var candidates = new PedestrianRouteCandidates<Long>(3, 2);
        var first = PedestrianRoutePlanning.prepare((g, a, b) -> pending(),
                () -> candidates.advance(PedestrianRouteCandidatesTest::choice, PreparationSliceBudget.bounded(2)));
        assertTrue(first.observation().result().isEmpty());
        assertTrue(first.observation().requests().isEmpty(), "discovery still has CPU work before an external wait");
        var discovered = PedestrianRoutePlanning.prepare((g, a, b) -> pending(),
                () -> candidates.advance(PedestrianRouteCandidatesTest::choice, PreparationSliceBudget.bounded(1)));
        assertEquals(2, discovered.observation().requests().size(), "the true wait keeps the original bounded searches");
        var resumed = PedestrianRoutePlanning.prepare((g, a, b) -> b.x() == 2 ? found(a, b) : pending(),
                () -> candidates.advance(PedestrianRouteCandidatesTest::choice, PreparationSliceBudget.bounded(2)));
        assertEquals(1L, resumed.observation().result().orElseThrow().orElseThrow().value());
        assertTrue(resumed.observation().requests().isEmpty());
    }
    @Test void readyChoiceBeyondTheFullSearchWindowDoesNotWaitForUnrelatedRoutes() {
        var candidates = new PedestrianRouteCandidates<Long>(10, 2);
        PedestrianRoutePlanner view = (g, a, b) -> b.x() == 9 ? found(a, b) : pending();
        Optional<Optional<PedestrianRouteCandidates.Selected<Long>>> result = Optional.empty();
        for (int turn = 0; turn < 9 && result.isEmpty(); turn++) {
            var prepared = PedestrianRoutePlanning.prepare(view,
                    () -> candidates.advance(PedestrianRouteCandidatesTest::choice, PreparationSliceBudget.bounded(1)));
            assertTrue(prepared.observation().requests().isEmpty(), "a cheap late choice must not acquire unused searches");
            result = prepared.observation().result();
        }
        assertEquals(8L, result.orElseThrow().orElseThrow().value());
        assertTrue(candidates.pendingCount() <= 2, "discovery does not enlarge retained search demand");
    }
    @Test void aLargeMetadataTailCannotDelayAcquisitionOrHideAnAlreadyDeliveredFirstRoute() throws Exception {
        var candidates = new PedestrianRouteCandidates<Long>(1_000_000, 2);
        var key = new PedestrianPreparationWaitIndex.Key(
                new io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner(
                        io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner.Kind.SETTLEMENT,
                        new io.farfrontier.palemirror.frontier.v3.api.SubjectId("settlement:cursor")),
                new io.farfrontier.palemirror.frontier.v3.api.CommandId("test:cursor"));
        var waits = new PedestrianPreparationWaitIndex();
        try (var planner = new CooperativePedestrianPlanner(); var binding = PedestrianRoutePlanning.bind(planner)) {
            var first = PedestrianRoutePlanning.prepareCursor(planner.readView(), waits.reads(key),
                    () -> candidates.advance(PedestrianRouteCandidatesTest::choice, PreparationSliceBudget.bounded(2)));
            assertEquals(2, first.observation().requests().size());
            assertFalse(first.observation().awaitsDependency(), "unvisited metadata keeps the CPU cursor runnable");
            waits.retain(key, first); first.acquire();
            assertEquals(2, (planner.pendingCount() + planner.deferredCount()), "first routes start before the million candidates are described");
            var partial = PedestrianRoutePlanning.prepareCursor(planner.readView(), waits.reads(key),
                    () -> candidates.advance(PedestrianRouteCandidatesTest::choice, PreparationSliceBudget.bounded(1)));
            assertEquals(first.observation().requests(), partial.observation().requests());
            assertTrue(waits.retain(key, partial).isEmpty(), "partial publication cannot abandon unfinished searches");
            planner.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK * 2);
            waits.changed(planner.drainChanges(), planner::readFact);
            assertTrue(waits.ready(key));
            waits.retain(key, partial).forEach(planner::discardUnobserved);
            assertFalse(waits.reads(key).completedReads().isEmpty(), "late delivery survives an older CPU slice publication");
            var result = PedestrianRoutePlanning.prepareCursor(planner.readView(), waits.reads(key),
                    () -> candidates.advance(PedestrianRouteCandidatesTest::choice, PreparationSliceBudget.bounded(2)));
            assertEquals(0L, result.observation().result().orElseThrow().orElseThrow().value());
            assertTrue(candidates.progress().discovered() < 10, "a completed first route bypasses the unvisited metadata tail");
        }
    }
    @Test void terminalUnknownAndSafetyLimitAdvanceAcrossCpuYieldsInsteadOfBecomingPermanentWaits() {
        var candidates = new PedestrianRouteCandidates<Long>(3, 2);
        PedestrianRoutePlanner results = (g, a, b) -> switch (b.x()) {
            case 1 -> new PedestrianRouteResult(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY, List.of(), 1, 1, "no recoverable source");
            case 2 -> new PedestrianRouteResult(PedestrianRouteResult.Status.SAFETY_LIMIT, List.of(), 1, 1, "bounded out");
            default -> found(a, b);
        };
        for (int i = 0; i < 2; i++) {
            var step = PedestrianRoutePlanning.prepare(results,
                    () -> candidates.advance(PedestrianRouteCandidatesTest::choice, PreparationSliceBudget.bounded(1)));
            assertTrue(step.observation().result().isEmpty()); assertTrue(step.observation().requests().isEmpty());
        }
        var ready = PedestrianRoutePlanning.prepare(results,
                () -> candidates.advance(PedestrianRouteCandidatesTest::choice, PreparationSliceBudget.bounded(1)));
        assertEquals(2L, ready.observation().result().orElseThrow().orElseThrow().value());
    }
    @Test void changingGeometryRechecksPendingChoicesWithoutReplayingTheRejectedPrefix() {
        var candidates = new PedestrianRouteCandidates<Long>(3, 2);
        var noPath = new PedestrianRouteResult(PedestrianRouteResult.Status.NO_PATH, List.of(), 1, 1, "known blocked");
        PedestrianRoutePlanner prior = (g, a, b) -> b.x() == 1 ? noPath : pending();
        for (int i = 0; i < 2; i++) PedestrianRoutePlanning.prepare(prior,
                () -> candidates.advance(PedestrianRouteCandidatesTest::choice, PreparationSliceBudget.bounded(1)));
        // A changed view makes the pending contact unavailable. The remaining
        // stable candidate is reachable, even if another refresh arrives each slice.
        PedestrianRoutePlanner fresh = (g, a, b) -> b.x() < 3 ? noPath : found(a, b);
        candidates.refreshDescriptions();
        var rejected = PedestrianRoutePlanning.prepare(fresh,
                () -> candidates.advance(PedestrianRouteCandidatesTest::choice, PreparationSliceBudget.bounded(1)));
        assertTrue(rejected.observation().result().isEmpty());
        candidates.refreshDescriptions();
        var selected = PedestrianRoutePlanning.prepare(fresh,
                () -> candidates.advance(PedestrianRouteCandidatesTest::choice, PreparationSliceBudget.bounded(1)));
        assertEquals(2L, selected.observation().result().orElseThrow().orElseThrow().value());
        assertTrue(selected.observation().requests().isEmpty(), "a discarded old-view wait cannot retain the selection");
    }
}
