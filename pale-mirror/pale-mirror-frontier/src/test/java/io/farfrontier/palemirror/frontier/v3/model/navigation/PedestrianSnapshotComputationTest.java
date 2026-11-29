package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.WorldBounds;
import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import java.util.*;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PedestrianSnapshotComputationTest {
    private static final int BUDGET = HierarchicalPedestrianSearch.MIN_SLICE_WORK * 2;
    private static final class Workers implements Executor {
        final ArrayDeque<Runnable> queue = new ArrayDeque<>();
        public void execute(Runnable work) { queue.addLast(work); }
        void drain() {
            while (!queue.isEmpty()) {
                int[] checks = {512};
                try (var grant = PreparationSliceBudget.bind(() -> --checks[0] > 0)) { queue.removeFirst().run(); }
            }
        }
    }
    @Test void anUnchangedJourneyFinishesDespiteContinuousEditsInAnExploredAlternative() {
        for (boolean asynchronous : List.of(false, true)) {
            var workers = new Workers(); var alternativeRead = new AtomicBoolean();
            var revision = PedestrianGeometryRevision.initial();
            var current = terrain(revision, false, alternativeRead);
            var start = SurfaceAnchor.at(1, 63, 1); var target = SurfaceAnchor.at(2048, 63, 1);
            try (var planner = asynchronous ? new CooperativePedestrianPlanner(workers) : new CooperativePedestrianPlanner()) {
                PedestrianRouteResult result = null;
                for (int turn = 0; turn < 4096; turn++) {
                    result = planner.query(current, start, target);
                    if (result.status() != PedestrianRouteResult.Status.PLANNING) break;
                    int[] checks = {512};
                    try (var grant = PreparationSliceBudget.bind(() -> --checks[0] > 0)) { planner.advance(BUDGET); }
                    workers.drain();
                    if (alternativeRead.get()) {
                        revision = revision.changed(Set.of(new PedestrianGeometryRevision.Region(0, 1)));
                        current = terrain(revision, turn % 2 == 0, alternativeRead);
                    }
                }
                assertTrue(alternativeRead.get(), "the search must actually consult the edited alternative");
                assertEquals(PedestrianRouteResult.Status.FOUND, result.status(),
                        "an unrelated evolving alternative cannot prevent a stable journey from finishing, async=" + asynchronous
                                + ", work=" + planner.workUnits() + ", invalidations=" + planner.scopeSearchInvalidations() + ", waiting=" + planner.waitingDiagnostics(1));
                assertEquals(start, result.route().getFirst()); assertEquals(target, result.route().getLast());
                assertTrue(result.route().stream().noneMatch(s -> s.x() == 2 && s.z() == 25));
            }
            workers.drain();
        }
    }
    @Test void aNewCoverageBridgeInvalidatesAnOldUnknownEvenOutsideItsRegionalSamples() {
        var workers = new Workers(); var revision = PedestrianGeometryRevision.initial();
        var start = SurfaceAnchor.at(1, 63, 1); var target = SurfaceAnchor.at(40, 63, 1);
        var before = coverage(revision, false); var after = coverage(revision, true);
        var task = new PedestrianSearchTask(PedestrianRouteRequest.of(before, start, target), request ->
                new HierarchicalPedestrianSearch(request.geometry(), start, target, new PedestrianRegionCache()));
        task.submit(workers, BUDGET, () -> {}); workers.drain();
        assertTrue(task.rebase(PedestrianRouteRequest.of(after, start, target)));
        assertEquals(PedestrianRouteResult.Status.PLANNING, task.poll().result().status(),
                "the completed old UNKNOWN cannot be published against a newly connected coverage envelope");
        assertEquals("KNOWLEDGE_COVERAGE", task.dependencyChange().get("condition"));
        PedestrianRouteResult result = null;
        for (int n = 0; n < 64; n++) {
            result = task.advance(BUDGET, () -> true).result();
            if (result.status() != PedestrianRouteResult.Status.PLANNING) break;
        }
        assertEquals(PedestrianRouteResult.Status.FOUND, result.status());
    }
    @Test void anAlreadyTerminalNegativeWaitingForPublicationStillRejectsChangedCoverage() {
        var revision = PedestrianGeometryRevision.initial(); var before = coverage(revision, false);
        var start = SurfaceAnchor.at(1, 63, 1); var target = SurfaceAnchor.at(40, 63, 1);
        var task = new PedestrianSearchTask(PedestrianRouteRequest.of(before, start, target), request ->
                new HierarchicalPedestrianSearch(request.geometry(), start, target, new PedestrianRegionCache()));
        assertEquals(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY, task.advance(BUDGET, () -> true).result().status());
        assertFalse(task.rebase(PedestrianRouteRequest.of(coverage(revision, true), start, target)),
                "a terminal result held by result-capacity backpressure cannot inherit a newer request without validation");
    }
    @Test void discardedRouteAnswerStillSurveysItsUnchangedMissingRegionForTheWaitingConsumer() {
        var workers = new Workers(); var revision = PedestrianGeometryRevision.initial();
        var start = SurfaceAnchor.at(1, 63, 1); var target = SurfaceAnchor.at(40, 63, 1);
        var before = coverage(revision, false);
        var after = coverage(revision.changed(Set.of(new PedestrianGeometryRevision.Region(0, 0))), false);
        var demand = PedestrianDemandKey.of(PedestrianRouteRequest.of(before, start, target, PedestrianRouteExtent.ESTIMATE));
        try (var planner = new CooperativePedestrianPlanner(workers)) {
            planner.query(before, start, target, PedestrianRouteExtent.ESTIMATE);
            planner.advance(BUDGET);
            workers.drain();
            planner.query(after, start, target, PedestrianRouteExtent.ESTIMATE);
            planner.advance(BUDGET);

            assertEquals(PedestrianRouteResult.Status.PLANNING, planner.peek(after, start, target, PedestrianRouteExtent.ESTIMATE).orElseThrow().status());
            var region = new PedestrianGeometryRevision.Region(1, 0);
            assertEquals(Set.of(new BlockPosition(24, 63, 8)), planner.knowledgeDemands(Set.of(demand)));
            assertEquals(Set.of(demand), planner.knowledgeConsumers(region, Set.of(demand)));
            assertTrue(planner.knowledgeDemands(Set.of()).isEmpty());
            planner.drainChanges();
            planner.coverageObserved(Set.of(region));
            assertTrue(planner.knowledgeDemands(Set.of(demand)).isEmpty());
            var change = planner.drainChanges().getFirst();
            assertEquals(demand, PedestrianDemandKey.of(change.request()));
            assertEquals(PedestrianPlanningChange.Kind.INVALIDATED, change.kind());
        } finally { workers.drain(); }
    }
    private static PedestrianRouteGeometry terrain(PedestrianGeometryRevision revision, boolean obstruction, AtomicBoolean alternativeRead) {
        return new PedestrianRouteGeometry() {
            public Object version() { return revision; }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            public WorldBounds bounds() { return new WorldBounds(0, 0, 2080, 32); }
            public SurfaceAnchor supportAt(int x, int z) {
                if (x < 16 && z >= 16) alternativeRead.set(true);
                return SurfaceAnchor.at(x, 63 + x / 8 % 2, z);
            }
            public boolean blocked(SurfaceAnchor s) { return obstruction && s.x() == 2 && s.z() == 25; }
        };
    }
    private static PedestrianRouteGeometry coverage(PedestrianGeometryRevision revision, boolean bridge) {
        var cells = new HashSet<>(Set.of(new PedestrianGeometryRevision.Region(0, 0), new PedestrianGeometryRevision.Region(2, 0)));
        if (bridge) cells.add(new PedestrianGeometryRevision.Region(1, 0));
        var envelope = new PedestrianKnownRegionCoverage(cells);
        return new PedestrianRouteGeometry() {
            public Object version() { return revision; }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            public Optional<PedestrianKnownRegionCoverage> knownRegionCoverage() { return Optional.of(envelope); }
            public WorldBounds bounds() { return new WorldBounds(0, 0, 48, 4); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
            public boolean blocked(SurfaceAnchor s) { return false; }
        };
    }
}
