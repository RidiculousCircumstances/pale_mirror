package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PedestrianKnowledgeContinuationTest {
    @Test void anUnsupportedObservationReleasesItsKnowledgeWaitWithoutClaimingDisconnection() {
        var revision = PedestrianGeometryRevision.initial();
        var geometry = corridor(revision, Set.of(), false);
        try (var planner = new CooperativePedestrianPlanner()) {
            var pending = finish(planner, geometry);
            assertEquals(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY, pending.status());
            var point = pending.missingGeometry().iterator().next();
            planner.drainChanges();
            planner.geometryUnavailable(Map.of(point,
                    io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationObservation.Kind.CHUNK_UNAVAILABLE));
            assertEquals(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY, finish(planner, geometry).status());
            planner.geometryUnavailable(Map.of(point,
                    io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationObservation.Kind.DYNAMIC_SHAPE_UNSUPPORTED));
            planner.geometryObserved(Set.of(point));
            var limited = finish(planner, geometry);
            assertEquals(PedestrianRouteResult.Status.SAFETY_LIMIT, limited.status());
            assertFalse(limited.awaitable());
            assertTrue(limited.reason().contains("DYNAMIC_SHAPE_UNSUPPORTED"));
            assertTrue(planner.knowledgeDemands().isEmpty(), "reloading an unchanged unsupported block cannot resolve a capability limit");
            assertTrue(planner.drainChanges().stream().anyMatch(change -> change.kind() == PedestrianPlanningChange.Kind.RESULT_AVAILABLE));
            var query = PedestrianRouteRequest.of(geometry, START, TARGET, PedestrianRouteExtent.ESTIMATE);
            assertTrue(planner.readFact(query).isPresent(), "the waiting operation receives a completed limitation, not a lost wakeup");
            var changed = Set.of(new PedestrianGeometryRevision.Region(40, 0), new PedestrianGeometryRevision.Region(64, 0));
            planner.coverageObserved(changed);
            assertEquals(PedestrianRouteResult.Status.ESTIMATED,
                    finish(planner, corridor(revision.changed(changed), Set.of(40, 64), false)).status(),
                    "new collision facts must retire the old capability limit");
        }
    }
    private static final SurfaceAnchor START = SurfaceAnchor.at(1, 70, 0), TARGET = SurfaceAnchor.at(1400, 70, 0);
    private static final int BUDGET = HierarchicalPedestrianSearch.MIN_SLICE_WORK * 2;
    private static PedestrianRouteGeometry corridor(PedestrianGeometryRevision revision, Set<Integer> known, boolean wall) {
        return new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(0, 0, 1408, 2); }
            public Object version() { return revision; }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            public boolean supportColumnKnown(int x, int z) { return x / 16 != 40 && x / 16 != 64 || known.contains(x / 16); }
            public SurfaceAnchor supportAt(int x, int z) { return supportColumnKnown(x, z) ? SurfaceAnchor.at(x, 70, z) : null; }
            public boolean blocked(SurfaceAnchor at) { return wall && at.x() == 32; }
        };
    }
    private static PedestrianRouteResult finish(CooperativePedestrianPlanner planner, PedestrianRouteGeometry geometry) {
        PedestrianRouteResult answer = null;
        for (int i = 0; i < 512; i++) {
            answer = planner.query(geometry, START, TARGET, PedestrianRouteExtent.ESTIMATE);
            if (answer.status() != PedestrianRouteResult.Status.PLANNING) return answer;
            planner.advance(BUDGET);
        }
        fail("finite corridor did not finish: " + answer); return answer;
    }
    @Test void successiveObservationsResumeTheKnownPrefixAndReleaseTheNextKnowledgeWait() {
        var revision = PedestrianGeometryRevision.initial(); var known = new HashSet<Integer>();
        try (var planner = new CooperativePedestrianPlanner()) {
            var geometry = corridor(revision, known, false);
            for (int attempt = 0; attempt < 4; attempt++) {
                var answer = finish(planner, geometry);
                if (answer.status() == PedestrianRouteResult.Status.ESTIMATED) {
                    assertEquals(1399, answer.estimate().orElseThrow().estimatedEdges());
                    assertTrue(known.containsAll(Set.of(40, 64))); return;
                }
                assertEquals(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY, answer.status(), answer.reason());
                assertFalse(answer.missingGeometry().isEmpty());
                var observed = answer.missingGeometry().stream().map(PedestrianGeometryRevision.Region::at).collect(java.util.stream.Collectors.toSet());
                known = new HashSet<>(known); for (var region : observed) known.add(region.x());
                revision = revision.changed(observed); geometry = corridor(revision, Set.copyOf(known), false);
                planner.coverageObserved(observed);
            }
            fail("receiving two missing chunks must finish, rather than repeat the first wait");
        }
    }
    @Test void observingMissingTerrainDoesNotReplayTheSameJourneysCompletedRegionalWork() {
        retainedJourney(0);
    }
    @Test void independentSurveyWaitsDoNotEvictOneAnothersSmallRetainedSearches() {
        var revisions = new ArrayList<PedestrianGeometryRevision>();
        try (var planner = new CooperativePedestrianPlanner()) {
            for (int i = 0; i < 6; i++) {
                var revision = PedestrianGeometryRevision.initial(); revisions.add(revision);
                assertEquals(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY,
                        finish(planner, corridor(revision, Set.of(), false)).status());
            }
            var before = planner.searchRetentionDiagnostic();
            assertEquals(6L, before.get("knowledgeWaits"));
            assertEquals(0L, before.get("knowledgeDiscardedWorkUnits"));
            var changed = Set.of(new PedestrianGeometryRevision.Region(40, 0), new PedestrianGeometryRevision.Region(64, 0));
            var observed = corridor(revisions.getFirst().changed(changed), Set.of(40, 64), false);
            planner.coverageObserved(changed);
            assertEquals(PedestrianRouteResult.Status.ESTIMATED, finish(planner, observed).status());
            assertEquals(1L, planner.searchRetentionDiagnostic().get("knowledgeResumptions"),
                    "the first journey must resume its parked cursor, not start another task after five peers");
            assertTrue(planner.searchRetentionDiagnostic().get("knowledgeEstimatedBytes")
                    <= planner.searchRetentionDiagnostic().get("maximumKnowledgeBytes"));
        }
    }
    @Test void aChangedComponentKeepsUnaffectedWitnessesAndStillRejectsAClosedPassage() {
        retainedJourney(1);
    }
    @Test void repairingAClosedEdgeFindsTheStillOpenParallelPassage() {
        retainedJourney(2);
    }
    @Test void multiGoalRepairKeepsTheReachableAlternativeAcrossAChangedDirectedGraph() {
        retainedJourney(2, true);
    }
    @Test void multiGoalRepairDoesNotInventAConnectionThroughAClosedPassage() {
        retainedJourney(1, true);
    }
    @Test void aClosedGoalIsRemovedFromTheReboundTargetIndex() {
        retainedJourney(3, true);
    }
    private void retainedJourney(int change) { retainedJourney(change, false); }
    private static PedestrianRouteRequest journey(PedestrianRouteGeometry geometry, boolean multiple) {
        return multiple ? PedestrianRouteRequest.toAny(geometry, START,
                List.of(TARGET, SurfaceAnchor.at(1400, 70, 1)), PedestrianRouteExtent.ESTIMATE)
                : PedestrianRouteRequest.of(geometry, START, TARGET, PedestrianRouteExtent.ESTIMATE);
    }
    private void retainedJourney(int change, boolean multiple) {
        boolean closePassage = change == 1 || change == 2;
        var revision = PedestrianGeometryRevision.initial();
        var geometry = corridor(revision, Set.of(), false);
        var task = new PedestrianSearchTask(journey(geometry, multiple),
                request -> new HierarchicalPedestrianSearch(request, new PedestrianRegionCache(), new PedestrianCorridorCache(), new PedestrianItineraryCache()));
        try {
            PedestrianRouteResult result = null;
            for (int i = 0; i < 512; i++) {
                result = task.advance(BUDGET, () -> true).result();
                if (result.status() != PedestrianRouteResult.Status.PLANNING) break;
            }
            assertEquals(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY, result.status());
            long completedWork = task.progress().workSinceReset();
            assertTrue(completedWork > 0);
            var changed = new HashSet<>(Set.of(new PedestrianGeometryRevision.Region(40, 0), new PedestrianGeometryRevision.Region(64, 0)));
            if (closePassage) changed.add(new PedestrianGeometryRevision.Region(2, 0));
            if (change == 3) changed.add(new PedestrianGeometryRevision.Region(87, 0));
            var current = revision.changed(changed);
            var observed = change < 2 ? corridor(current, Set.of(40, 64), closePassage) : new PedestrianRouteGeometry() {
                public WorldBounds bounds() { return geometry.bounds(); }
                public Object version() { return current; }
                public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(current); }
                public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 70, z); }
                public boolean blocked(SurfaceAnchor at) { return change == 3 ? at.equals(TARGET) : at.x() == 32 && at.z() == 0; }
            };
            assertTrue(task.rebase(journey(observed, multiple)),
                    "the same journey retains its frontier when only its missing terrain was learned");
            for (int i = 0; i < 512; i++) {
                result = task.advance(BUDGET, () -> true).result();
                assertTrue(task.progress().workSinceReset() >= completedWork, "regional progress cannot return to zero after enrichment");
                if (result.status() != PedestrianRouteResult.Status.PLANNING) break;
            }
            assertEquals(change == 1 ? PedestrianRouteResult.Status.NO_PATH : PedestrianRouteResult.Status.ESTIMATED, result.status());
            assertEquals(0, task.restarts(), "a local graph repair must preserve unaffected regional progress");
            if (change == 3) assertEquals(SurfaceAnchor.at(1400, 70, 1), result.estimate().orElseThrow().destination(),
                    "the old goal's component label must not authorize a newly blocked target");
        } finally { task.cancel(); }
    }

    @Test void closingAnAlreadyProvedPassageDuringObservationCannotPublishTheOldPath() {
        var revision = PedestrianGeometryRevision.initial();
        try (var planner = new CooperativePedestrianPlanner()) {
            var answer = finish(planner, corridor(revision, Set.of(), false));
            assertEquals(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY, answer.status());
            var changes = new HashSet<>(answer.missingGeometry().stream().map(PedestrianGeometryRevision.Region::at).toList());
            changes.add(new PedestrianGeometryRevision.Region(2, 0));
            var current = corridor(revision.changed(changes), Set.of(40, 64), true);
            planner.coverageObserved(changes);
            assertEquals(PedestrianRouteResult.Status.NO_PATH, finish(planner, current).status());
        }
    }
}
