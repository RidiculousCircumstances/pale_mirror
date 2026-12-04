package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PedestrianPlanningDemandTest {
    @Test void shortDepartureOutsideTheFifoWindowAndLongWaitingMovementBothGetService() {
        var geometry = ground(PedestrianGeometryRevision.initial());
        var start = SurfaceAnchor.at(1, 63, 1);
        var fairness = new PedestrianPlanningFairness();
        var requests = new ArrayList<PedestrianRouteRequest>();
        for (int i = 0; i < 24; i++) {
            var request = PedestrianRouteRequest.of(geometry, start, SurfaceAnchor.at(90 - i, 63, 1));
            fairness.requested(request, PedestrianPlanningService.MOVEMENT_EXECUTION);
            fairness.defer(request);
            requests.add(request);
        }
        var shortLeg = requests.getLast();
        assertEquals(shortLeg, fairness.nextAdmission(List.of()));
        fairness.rememberAdmission(shortLeg);
        fairness.admit(shortLeg);
        assertEquals(requests.getFirst(), fairness.nextAdmission(List.of(shortLeg)));
    }
    @Test void newShortEstimateAndOlderDistantEstimateBothReceiveAGrantFromTheirOwner() {
        var geometry = coverageGround(new Object(), Set.of(new PedestrianGeometryRevision.Region(0, 0)), false, false);
        var start = SurfaceAnchor.at(1, 63, 1);
        var old = PedestrianRouteRequest.of(geometry, start, SurfaceAnchor.at(1000, 63, 1), PedestrianRouteExtent.ESTIMATE);
        var near = PedestrianRouteRequest.of(geometry, start, SurfaceAnchor.at(75, 63, 1), PedestrianRouteExtent.ESTIMATE);
        var nextNear = PedestrianRouteRequest.of(geometry, start, SurfaceAnchor.at(65, 63, 1), PedestrianRouteExtent.ESTIMATE);
        var fairness = new PedestrianPlanningFairness();
        for (var request : List.of(old, near)) {
            fairness.requested(request, PedestrianPlanningService.ORDINARY);
            fairness.defer(request);
        }
        assertEquals(near, fairness.nextAdmission(List.of()));
        fairness.rememberAdmission(near);
        fairness.admit(near);
        fairness.requested(nextNear, PedestrianPlanningService.ORDINARY);
        fairness.defer(nextNear);
        assertEquals(old, fairness.nextAdmission(List.of()));
    }
    @Test void disconnectedSurveyRetainsAnAddressedKnowledgeWaitWithoutBuildingADetailedGraph() {
        var epoch = new Object(); var start = SurfaceAnchor.at(1, 63, 1); var target = SurfaceAnchor.at(40, 63, 1);
        var islands = coverageGround(epoch, Set.of(new PedestrianGeometryRevision.Region(0, 0),
                new PedestrianGeometryRevision.Region(2, 0)), false, false);
        try (var planner = new CooperativePedestrianPlanner(); var binding = PedestrianRoutePlanning.bind(planner)) {
            assertEquals(PedestrianRouteResult.Status.PLANNING, PedestrianRoutePlanning.query(islands, start, target).status());
            planner.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK);
            var denied = PedestrianRoutePlanning.query(islands, start, target);
            assertEquals(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY, denied.status());
            assertTrue(denied.awaitable());
            assertEquals(0, (planner.pendingCount() + planner.deferredCount()), "an unobserved inter-region gap needs no detailed graph");
            assertEquals(0, denied.regions());
            assertEquals(1, planner.completedCount());
            assertEquals(Set.of(new BlockPosition(24, 63, 8)), planner.knowledgeDemands());
            var demand = PedestrianDemandKey.of(PedestrianRouteRequest.of(islands, start, target));
            assertEquals(planner.knowledgeDemands(), planner.knowledgeDemands(Set.of(demand)));
            assertTrue(planner.knowledgeDemands(Set.of()).isEmpty(), "an abandoned result must not generate native chunks");
            planner.drainChanges();
            planner.geometryObserved(Set.of(new BlockPosition(1, 63, 1)));
            assertTrue(planner.drainChanges().isEmpty(), "unrelated observations cannot complete this dependency");
            planner.geometryObserved(planner.knowledgeDemands());
            assertTrue(planner.drainChanges().stream().anyMatch(change -> change.kind() == PedestrianPlanningChange.Kind.INVALIDATED));
            assertTrue(planner.knowledgeDemands().isEmpty());
            PedestrianRoutePlanning.query(islands, start, target);
            planner.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK); planner.drainChanges();
            planner.coverageObserved(Set.of(new PedestrianGeometryRevision.Region(12, 12)));
            assertTrue(planner.drainChanges().isEmpty(), "independent survey must leave this subscriber and its exact samples waiting");
            assertEquals(Set.of(new BlockPosition(24, 63, 8)), planner.knowledgeDemands(Set.of(demand)));
            planner.coverageObserved(Set.of(new PedestrianGeometryRevision.Region(0, 1)));
            assertTrue(planner.drainChanges().stream().anyMatch(change -> change.kind() == PedestrianPlanningChange.Kind.INVALIDATED),
                    "a bridge around the old samples must also wake this exact coarse dependency");
        } catch (Exception failure) { throw new AssertionError(failure); }
        var bridge = coverageGround(epoch, Set.of(new PedestrianGeometryRevision.Region(0, 0),
                new PedestrianGeometryRevision.Region(1, 0), new PedestrianGeometryRevision.Region(2, 0)), false, false);
        assertEquals(PedestrianRouteResult.Status.FOUND, PedestrianRoutePlanning.query(bridge, start, target).status(),
                "new knowledge can open the search without changing its old endpoint tokens");
        assertEquals(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY, PedestrianRoutePlanning.query(islands, start, target).status(),
                "the previous immutable knowledge still has its gap");
    }
    @Test void anArrivingSurveyDoesNotDropOtherRequestedColumnsOfALiveRoute() {
        var start = SurfaceAnchor.at(1, 63, 1);
        var target = SurfaceAnchor.at(55, 63, 1);
        var geometry = coverageGround(new Object(), Set.of(new PedestrianGeometryRevision.Region(0, 0),
                new PedestrianGeometryRevision.Region(3, 0)), false, false);
        var request = PedestrianRouteRequest.of(geometry, start, target, PedestrianRouteExtent.ESTIMATE);
        var demand = PedestrianDemandKey.of(request);
        try (var planner = new CooperativePedestrianPlanner()) {
            planner.retainDemandKeys(Set.of(demand));
            assertEquals(PedestrianRouteResult.Status.PLANNING, planner.query(request, PedestrianPlanningService.ORDINARY).status());
            planner.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK);
            var stillMissing = new BlockPosition(40, 63, 8);
            assertEquals(Set.of(new BlockPosition(24, 63, 8), stillMissing), planner.knowledgeDemands(Set.of(demand)));
            planner.drainChanges();
            planner.coverageObserved(Set.of(new PedestrianGeometryRevision.Region(1, 0)));
            assertEquals(Set.of(stillMissing), planner.knowledgeDemands(Set.of(demand)));
            assertEquals(Set.of(demand), planner.knowledgeConsumers(new PedestrianGeometryRevision.Region(2, 0), Set.of(demand)));
            assertTrue(planner.drainChanges().stream().anyMatch(change -> change.kind() == PedestrianPlanningChange.Kind.INVALIDATED));
            planner.discardUnobserved(request);
            assertTrue(planner.knowledgeDemands(Set.of(demand)).isEmpty());
        }
    }
    @Test void aDistantEstimateCanSurveyItsFrontierWhileItsKnownAlternativesKeepRunning() {
        surveyDuringEstimate(320);
    }
    @Test void aGapNearDepartureCanBeSurveyedBeforeFloodingAllKnownAlternatives() {
        surveyDuringEstimate(32);
    }
    private static void surveyDuringEstimate(int gateX) {
        var epoch = PedestrianGeometryRevision.initial();
        var start = SurfaceAnchor.at(4, 63, 65);
        var target = SurfaceAnchor.at(720, 63, 65);
        var gate = new BlockPosition(gateX, 63, 65);
        var region = PedestrianGeometryRevision.Region.at(gate);
        var request = PedestrianRouteRequest.of(surveyBasin(epoch, gate, false), start, target, PedestrianRouteExtent.ESTIMATE);
        var demand = PedestrianDemandKey.of(request);
        int budget = HierarchicalPedestrianSearch.MIN_SLICE_WORK * 2;
        try (var planner = new CooperativePedestrianPlanner()) {
            planner.retainDemandKeys(Set.of(demand));
            planner.query(request, PedestrianPlanningService.ORDINARY);
            for (int turn = 0; turn < 150 && planner.optionalSurveyDemands().isEmpty(); turn++) planner.advance(budget);
            assertEquals(Set.of(gate), planner.optionalSurveyDemands(), () -> planner.query(request, PedestrianPlanningService.ORDINARY) + " / " + planner.activeDiagnostics());
            assertTrue(planner.knowledgeDemands(Set.of(demand)).isEmpty());
            assertEquals(Set.of(demand), planner.knowledgeConsumers(region, Set.of(demand)));
            assertEquals(PedestrianRouteResult.Status.PLANNING, planner.query(request, PedestrianPlanningService.ORDINARY).status());
            planner.drainChanges();
            planner.coverageObserved(Set.of(new PedestrianGeometryRevision.Region(20, 1)));
            assertTrue(planner.drainChanges().isEmpty());
            planner.coverageObserved(Set.of(region));
            assertTrue(planner.optionalSurveyDemands().isEmpty());
            assertTrue(planner.drainChanges().stream().anyMatch(change -> change.kind() == PedestrianPlanningChange.Kind.INVALIDATED));
            var current = request.readdress(surveyBasin(epoch.changed(Set.of(region)), gate, true));
            assertEquals(PedestrianRouteResult.Status.PLANNING, planner.query(current, PedestrianPlanningService.ORDINARY).status());
            for (int turn = 0; turn < 150 && planner.completedCount() == 0; turn++) planner.advance(budget);
            assertEquals(target, planner.query(current, PedestrianPlanningService.ORDINARY).estimate().orElseThrow().destination());
        }
    }

    @Test void aRetainedJourneyCanSurveyTheNextGapAfterThePreviousObservationArrives() {
        var epoch = PedestrianGeometryRevision.initial();
        var gates = Set.of(new BlockPosition(320, 63, 65), new BlockPosition(352, 63, 65));
        var observed = new HashSet<BlockPosition>();
        var start = SurfaceAnchor.at(4, 63, 65); var target = SurfaceAnchor.at(720, 63, 65);
        var request = PedestrianRouteRequest.of(surveyBasin(epoch, gates, observed), start, target, PedestrianRouteExtent.ESTIMATE);
        var demand = PedestrianDemandKey.of(request);
        int budget = HierarchicalPedestrianSearch.MIN_SLICE_WORK * 2;
        try (var planner = new CooperativePedestrianPlanner()) {
            planner.retainDemandKeys(Set.of(demand));
            planner.query(request, PedestrianPlanningService.ORDINARY);
            for (int gap = 0; gap < 2; gap++) {
                for (int turn = 0; turn < 150 && planner.optionalSurveyDemands().isEmpty(); turn++) planner.advance(budget);
                var pending = planner.optionalSurveyDemands();
                assertEquals(1, pending.size(), "one new observation at a time, including after a completed earlier observation");
                var marker = pending.iterator().next();
                assertTrue(gates.contains(marker));
                assertTrue(observed.add(marker), "the previous completed gap is not another pending request");
                planner.advance(budget);
                assertEquals(pending, planner.optionalSurveyDemands(), "a pending observation is not replaced by another gap");
                var region = PedestrianGeometryRevision.Region.at(marker);
                epoch = epoch.changed(Set.of(region));
                planner.coverageObserved(Set.of(region));
                request = request.readdress(surveyBasin(epoch, gates, observed));
                planner.query(request, PedestrianPlanningService.ORDINARY);
            }
            for (int turn = 0; turn < 150 && planner.completedCount() == 0; turn++) planner.advance(budget);
            assertEquals(target, planner.query(request, PedestrianPlanningService.ORDINARY).estimate().orElseThrow().destination());
        }
    }

    @Test void discardedFullSearchReleasesRegionalMemoryAfterKnownTopologyChanges() {
        var epoch = PedestrianGeometryRevision.initial();
        var gate = new BlockPosition(32, 63, 65);
        var start = SurfaceAnchor.at(4, 63, 65); var target = SurfaceAnchor.at(720, 63, 65);
        var request = PedestrianRouteRequest.of(knownBarrier(epoch, gate, false), start, target, PedestrianRouteExtent.COMPLETE);
        var task = new PedestrianSearchTask(request, value -> new HierarchicalPedestrianSearch(value, new PedestrianRegionCache(), null, null));
        int budget = HierarchicalPedestrianSearch.MIN_SLICE_WORK * 2;
        for (int turn = 0; turn < 4096 && !task.holdsHeavyPermit(); turn++) task.advance(budget, () -> true);
        assertTrue(task.holdsHeavyPermit());
        var unrelated = epoch.changed(Set.of(new PedestrianGeometryRevision.Region(60, 60)));
        assertTrue(task.rebase(request.readdress(knownBarrier(unrelated, gate, false))));
        assertTrue(task.holdsHeavyPermit(), "an intact full search retains its graph and reservation");
        var learned = unrelated.changed(Set.of(PedestrianGeometryRevision.Region.at(gate)));
        assertTrue(task.rebase(request.readdress(knownBarrier(learned, gate, true))));
        long spent = task.workUnits();
        for (int turn = 0; turn < 1000 && task.restarts() == 0; turn++) task.advance(budget, () -> true);
        assertEquals(1, task.restarts(), "the old failed topology must adopt the newly observed bridge");
        assertTrue(task.workUnits() >= spent, "releasing discarded memory does not erase CPU history");
        assertFalse(task.holdsHeavyPermit(), "a discarded graph cannot keep scarce regional memory ahead of waiting peers");
        PedestrianRouteResult result = null;
        for (int turn = 0; turn < 1000; turn++) {
            result = task.advance(budget, () -> true, false).result();
            assertFalse(task.holdsHeavyPermit(), "lightweight work cannot silently reacquire a heavy reservation");
            if (result.reason().equals("PLANNING_HEAVY_CAPACITY") || result.status() == PedestrianRouteResult.Status.FOUND) break;
        }
        assertTrue(result.reason().equals("PLANNING_HEAVY_CAPACITY") || result.status() == PedestrianRouteResult.Status.FOUND);
        for (int turn = 0; turn < 1000; turn++) {
            result = task.advance(budget, () -> true, true).result();
            if (result.status() != PedestrianRouteResult.Status.PLANNING) break;
        }
        assertEquals(PedestrianRouteResult.Status.FOUND, result.status());
        assertEquals(target, result.route().getLast());
    }

    private static PedestrianRouteGeometry knownBarrier(PedestrianGeometryRevision epoch, BlockPosition gate, boolean opened) {
        var source = surveyBasin(epoch, gate, opened);
        return new PedestrianRouteGeometry() {
            public Object version() { return epoch; }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(epoch); }
            public WorldBounds bounds() { return source.bounds(); }
            public SurfaceAnchor supportAt(int x,int z) { return source.supportAt(x,z); }
            public boolean blocked(SurfaceAnchor at) { return source.blocked(at); }
            public boolean clearanceKnown(SurfaceAnchor at) { return true; }
        };
    }

    private static PedestrianRouteGeometry surveyBasin(PedestrianGeometryRevision epoch, BlockPosition gate, boolean observed) {
        return surveyBasin(epoch, Set.of(gate), observed ? Set.of(gate) : Set.of());
    }
    private static PedestrianRouteGeometry surveyBasin(PedestrianGeometryRevision epoch, Set<BlockPosition> gates, Set<BlockPosition> observed) {
        var known = Set.copyOf(observed);
        return new PedestrianRouteGeometry() {
            @Override public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(epoch); }
            @Override public Object version() { return epoch; }
            @Override public WorldBounds bounds() { return new WorldBounds(-512, 0, 1312, 256); }
            @Override public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
            @Override public boolean clearanceKnown(SurfaceAnchor surface) { return !gates.contains(surface.support()) || known.contains(surface.support()); }
            @Override public boolean blocked(SurfaceAnchor surface) { return gates.stream().anyMatch(gate -> surface.x() == gate.x() && (!known.contains(gate) || !surface.support().equals(gate))); }
        };
    }

    @Test void coarseConnectivityCannotAuthorizeAWallOrSuppressMissingEndpointObservation() {
        var all = Set.of(new PedestrianGeometryRevision.Region(0, 0), new PedestrianGeometryRevision.Region(1, 0),
                new PedestrianGeometryRevision.Region(2, 0));
        var start = SurfaceAnchor.at(1, 63, 1); var target = SurfaceAnchor.at(40, 63, 1);
        assertEquals(PedestrianRouteResult.Status.NO_PATH,
                PedestrianRoutePlanning.query(coverageGround(new Object(), all, true, false), start, target).status());
        var islands = Set.of(new PedestrianGeometryRevision.Region(0, 0), new PedestrianGeometryRevision.Region(2, 0));
        var unknown = PedestrianRoutePlanning.query(coverageGround(new Object(), islands, false, true), start, target);
        assertEquals(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY, unknown.status());
        assertTrue(unknown.awaitable(), "the existing endpoint geometry request must survive the broad check");
        assertFalse(unknown.missingGeometry().isEmpty());
        var diagonal = new PedestrianKnownRegionCoverage(Set.of(new PedestrianGeometryRevision.Region(-1, -1),
                new PedestrianGeometryRevision.Region(0, 0)));
        assertFalse(diagonal.mayConnect(SurfaceAnchor.at(-1, 63, -1), SurfaceAnchor.at(0, 63, 0)),
                "corner contact cannot certify a cardinal walking connection");
    }
    @Test void commercialCoverageConsidersAlternativeContactsAndUnknownRegionsBeforeRejectingAWholeOption() {
        var envelope = new PedestrianKnownRegionCoverage(Set.of(new PedestrianGeometryRevision.Region(0, 0),
                new PedestrianGeometryRevision.Region(1, 0), new PedestrianGeometryRevision.Region(3, 0)));
        var isolated = SurfaceAnchor.at(49, 63, 1); var accessible = SurfaceAnchor.at(1, 63, 1);
        var receiver = SurfaceAnchor.at(20, 70, 1);
        assertFalse(envelope.mayConnect(List.of(isolated), List.of(accessible, receiver)));
        assertTrue(envelope.mayConnect(List.of(isolated, accessible), List.of(receiver)),
                "one viable alternative contact prevents rejection of the whole source/destination option");
        assertTrue(envelope.mayConnect(List.of(isolated), List.of(receiver, SurfaceAnchor.at(100, 63, 1))),
                "a provider without coverage for an endpoint must get the ordinary exact search");
    }
    @Test void alternativeContactsExposeTheSharedGapWithoutConsumingARegionalGraphSlot() {
        var epoch = PedestrianGeometryRevision.initial();
        var start = SurfaceAnchor.at(1, 63, 1);
        var targets = List.of(SurfaceAnchor.at(40, 63, 1), SurfaceAnchor.at(43, 63, 1));
        var origin = new PedestrianGeometryRevision.Region(0, 0);
        var gap = new PedestrianGeometryRevision.Region(1, 0);
        var destination = new PedestrianGeometryRevision.Region(2, 0);
        var islands = coverageGround(epoch, Set.of(origin, destination), false, false);
        var disconnected = new HierarchicalPedestrianSearch(PedestrianRouteRequest.toAny(islands, start, targets, PedestrianRouteExtent.ESTIMATE),
                new PedestrianRegionCache(), null, null);
        var waiting = disconnected.advance(2, () -> true, false);
        assertEquals(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY, waiting.status());
        assertEquals(Set.of(new BlockPosition(24, 63, 8)), waiting.missingGeometry());
        assertEquals(0, waiting.regions());

        var bridge = coverageGround(epoch, Set.of(origin, gap, destination), false, false);
        assertFalse(disconnected.dependencies().matches(bridge));
        var connected = new HierarchicalPedestrianSearch(PedestrianRouteRequest.toAny(bridge, start, targets, PedestrianRouteExtent.ESTIMATE),
                new PedestrianRegionCache(), null, null);
        assertEquals(PedestrianRouteResult.Status.ESTIMATED, connected.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK).status());

        var nearby = SurfaceAnchor.at(8, 63, 1);
        var mixed = new HierarchicalPedestrianSearch(PedestrianRouteRequest.toAny(islands, start, List.of(targets.getFirst(), nearby), PedestrianRouteExtent.ESTIMATE),
                new PedestrianRegionCache(), null, null);
        assertEquals(nearby, mixed.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK).estimate().orElseThrow().destination());
    }

    @Test void anAlternativeCoverageBridgeInvalidatesTheOldGapEvenWhenItsSampleTokensDidNotChange() {
        var epoch = PedestrianGeometryRevision.initial(); var start = SurfaceAnchor.at(1,63,1); var target = SurfaceAnchor.at(40,63,1);
        var islands = coverageGround(epoch, Set.of(new PedestrianGeometryRevision.Region(0,0), new PedestrianGeometryRevision.Region(2,0)), false, false);
        var search = new HierarchicalPedestrianSearch(islands,start,target);
        assertEquals(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY, search.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK).status());
        assertTrue(search.dependencies().matches(islands));
        var remote = coverageGround(epoch.changed(Set.of(new PedestrianGeometryRevision.Region(12, 12))),
                Set.of(new PedestrianGeometryRevision.Region(0,0), new PedestrianGeometryRevision.Region(2,0),
                        new PedestrianGeometryRevision.Region(12,12)), false, false);
        assertTrue(search.dependencies().matches(remote), "regional rebasing retains the same gap across an unrelated survey");
        var alternate = coverageGround(epoch, Set.of(new PedestrianGeometryRevision.Region(0,0), new PedestrianGeometryRevision.Region(2,0),
                new PedestrianGeometryRevision.Region(0,1), new PedestrianGeometryRevision.Region(1,1), new PedestrianGeometryRevision.Region(2,1)), false, false);
        assertFalse(search.dependencies().matches(alternate), "the envelope was read in addition to the sampled missing-region tokens");
    }
    private static PedestrianRouteGeometry coverageGround(Object epoch, Set<PedestrianGeometryRevision.Region> regions,
            boolean wall, boolean unknownEndpoint) {
        var coverage = new PedestrianKnownRegionCoverage(regions);
        return new PedestrianRouteGeometry() {
            public Object version() { return epoch; }
            public Optional<PedestrianGeometryRevision> regionalRevision() {
                return epoch instanceof PedestrianGeometryRevision revision ? Optional.of(revision) : Optional.empty();
            }
            public WorldBounds bounds() { return new WorldBounds(0, 0, 48, 4); }
            public Optional<PedestrianKnownRegionCoverage> knownRegionCoverage() { return Optional.of(coverage); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
            public boolean blocked(SurfaceAnchor p) { return wall && p.x() == 24; }
            public boolean clearanceKnown(SurfaceAnchor p) { return !unknownEndpoint || p.x() != 40; }
        };
    }
    @Test void aWaitingPeerGetsItsTurnEvenWhenEveryActiveSlotIsAServiceMinimum() {
        var geometry = ground(PedestrianGeometryRevision.initial()); var start = SurfaceAnchor.at(1, 63, 1);
        var services = List.of(PedestrianPlanningService.PASSAGE_CLEARANCE, PedestrianPlanningService.PASSAGE_CLEARANCE,
                PedestrianPlanningService.MOVEMENT_EXECUTION, PedestrianPlanningService.LOCAL_ACTIVITY_PREPARATION,
                PedestrianPlanningService.ORDINARY, PedestrianPlanningService.ORDINARY, PedestrianPlanningService.ORDINARY,
                PedestrianPlanningService.ORDINARY);
        var fairness = new PedestrianPlanningFairness(); var active = new ArrayList<PedestrianRouteRequest>();
        for (int n = 0; n < services.size(); n++) {
            var request = PedestrianRouteRequest.of(geometry, start, SurfaceAnchor.at(n < 5 ? 20 + n : 100 + n, 63, 1),
                    n == 7 ? PedestrianRouteExtent.ESTIMATE : PedestrianRouteExtent.COMPLETE);
            fairness.requested(request, services.get(n)); fairness.defer(request); fairness.admit(request); active.add(request);
        }
        var newcomer = PedestrianRouteRequest.of(geometry, start, SurfaceAnchor.at(3, 63, 1));
        fairness.requested(newcomer, PedestrianPlanningService.LOCAL_ACTIVITY_PREPARATION); fairness.defer(newcomer);
        assertNull(fairness.yieldFor(newcomer, active, active), "an unfinished quantum keeps its exact prefix");
        active.forEach(request -> fairness.sliceReturned(request, HierarchicalPedestrianSearch.MIN_SLICE_WORK));
        var victim = fairness.yieldFor(newcomer, active, active);
        assertNotNull(victim, "minimum service cannot become permanent ownership by its first request");
        assertEquals(PedestrianPlanningFairness.Lane.OPERATION, fairness.lane(victim));
        active.remove(victim); active.add(newcomer);
        assertEquals(6L, active.stream().map(fairness::lane).distinct().count(), "all service classes keep their coverage");
    }
    @Test void waitingPeerCanBorrowServedCapacityFromAnotherLaneWithoutTakingItsMinimum() {
        var geometry = ground(PedestrianGeometryRevision.initial()); var start = SurfaceAnchor.at(1, 63, 1);
        for (boolean localWaiting : List.of(true, false)) {
            var fairness = new PedestrianPlanningFairness(); var active = new ArrayList<PedestrianRouteRequest>();
            int locals = localWaiting ? 3 : 6;
            for (int n = 0; n < 8; n++) {
                boolean local = n < locals;
                var request = PedestrianRouteRequest.of(geometry, start, SurfaceAnchor.at((local ? 20 : 80) + n, 63, 1));
                fairness.requested(request, local ? PedestrianPlanningService.LOCAL_ACTIVITY_PREPARATION : PedestrianPlanningService.ORDINARY);
                fairness.defer(request); fairness.admit(request); active.add(request);
            }
            var waiting = PedestrianRouteRequest.of(geometry, start, SurfaceAnchor.at(localWaiting ? 50 : 110, 63, 1));
            fairness.requested(waiting, localWaiting ? PedestrianPlanningService.LOCAL_ACTIVITY_PREPARATION : PedestrianPlanningService.ORDINARY);
            fairness.defer(waiting);
            assertEquals(waiting, fairness.nextAdmission(active));
            assertNull(fairness.yieldFor(waiting, active, active), "a borrowed peer has not delivered its work quantum yet");
            active.forEach(request -> fairness.sliceReturned(request, HierarchicalPedestrianSearch.MIN_SLICE_WORK));
            var victim = fairness.yieldFor(waiting, active, active);
            assertNotNull(victim, "unused service classes cannot lend their capacity permanently to one busy class");
            assertNotEquals(fairness.lane(waiting), fairness.lane(victim));
            active.remove(victim); active.add(waiting);
            assertTrue(active.stream().filter(request -> fairness.lane(request) == PedestrianPlanningFairness.Lane.OPERATION).count() >= 2);
            assertTrue(active.stream().filter(request -> fairness.lane(request) == PedestrianPlanningFairness.Lane.DISTANT).count() >= 2);
            assertEquals(8, active.size());
        }
    }
    @Test void rootReplayedMovementDoesNotAccumulateHistoricalPositionsButKeepsTheRevisitedPrefix() {
        var geometry = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(0, 0, 8192, 4); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
            public boolean blocked(SurfaceAnchor surface) { return false; }
        };
        PedestrianRoutePlanner computed = (g, from, to) -> new PedestrianRouteResult(PedestrianRouteResult.Status.FOUND, List.of(from, to), 1, 1, "ADJACENT");
        var memory = PedestrianCalculationMemory.empty();
        for (int position = 0; position < 5000; position++) {
            var start = SurfaceAnchor.at(position, 63, 1); var target = start.offset(1, 0, 0);
            var step = PedestrianRoutePlanning.prepareReplay(computed, memory, () -> PedestrianRoutePlanning.query(geometry, start, target));
            memory = step.update().applyTo(memory);
            assertEquals(PedestrianRouteResult.Status.FOUND, step.observation().result().status());
            assertEquals(1, memory.completedReads().size(), "old positions are not the current calculation prefix");
        }
        var start = SurfaceAnchor.at(4999, 63, 1); var target = start.offset(1, 0, 0);
        PedestrianRoutePlanner absent = (g, from, to) -> { throw new AssertionError("acknowledged current prefix was discarded"); };
        var replay = PedestrianRoutePlanning.prepareReplay(absent, memory, () -> PedestrianRoutePlanning.query(geometry, start, target));
        assertEquals(PedestrianRouteResult.Status.FOUND, replay.observation().result().status());
        assertEquals(1, replay.update().applyTo(memory).completedReads().size());
    }
    @Test void explicitCursorCheckpointRetiresOnlyTheConsumedPrefixAcrossNestedPreparations() {
        var geometry = ground(PedestrianGeometryRevision.initial());
        var first = PedestrianRouteRequest.of(geometry, SurfaceAnchor.at(1, 63, 1), SurfaceAnchor.at(2, 63, 1));
        var next = PedestrianRouteRequest.of(geometry, SurfaceAnchor.at(2, 63, 1), SurfaceAnchor.at(3, 63, 1));
        PedestrianRoutePlanner view = (g, from, to) -> new PedestrianRouteResult(
                PedestrianRouteResult.Status.NO_PATH, List.of(), 1, 1, "EXACT_NEGATIVE");
        var original = PedestrianRoutePlanning.prepare(view, () -> PedestrianRoutePlanning.query(
                geometry, first.start(), first.target())).reads();
        assertTrue(original.holdsReadFor(first));
        var advanced = PedestrianRoutePlanning.prepare(view, original, () -> {
            assertEquals(PedestrianRouteResult.Status.NO_PATH, PedestrianRoutePlanning.query(
                    geometry, first.start(), first.target()).status());
            PedestrianRoutePlanning.retireCompletedReadPhase();
            return PedestrianRoutePlanning.observe(() -> PedestrianRoutePlanning.query(geometry, next.start(), next.target()));
        });
        var delivered = advanced.update().applyTo(original);
        assertFalse(delivered.holdsReadFor(first), "an advanced cursor must release its completed alternative");
        assertTrue(delivered.holdsReadFor(next));
        var suspended = PedestrianRoutePlanning.prepare(view, delivered, () -> "pending external dependency");
        assertTrue(suspended.reads().holdsReadFor(next), "absence of a checkpoint is never an implicit eviction");
        var terminal = PedestrianRoutePlanning.prepare(view, suspended.reads(), () -> {
            PedestrianRoutePlanning.retireCompletedReadPhase(); return "finished";
        });
        assertFalse(terminal.update().applyTo(delivered).holdsReadFor(next), "empty retirement must survive merging and publication");
    }
    @Test void calculationFactBudgetRejectsOverflowInsteadOfSilentlyDroppingAcknowledgedData() {
        var surfaces = java.util.stream.IntStream.range(0, 65_535).mapToObj(i ->
                SurfaceAnchor.at(i / 2, 63, (i + 1) / 2)).toList();
        var geometry = ground(PedestrianGeometryRevision.initial());
        var request = PedestrianRouteRequest.of(geometry, surfaces.getFirst(), surfaces.getLast());
        var result = new PedestrianRouteResult(PedestrianRouteResult.Status.FOUND, surfaces, 0, 0, "PACKED_ZIGZAG");
        var read = PedestrianCalculationMemory.Read.conservative(request, result);
        assertThrows(IllegalStateException.class, () -> PedestrianCalculationMemory.empty().including(read),
                "resource exhaustion is explicit, rather than an invisible infinite re-preparation loop");
    }
    @Test void deliveredNegativeEvidenceIsRetainedButReopensWhenItsTerrainChanges() {
        var revision = PedestrianGeometryRevision.initial();
        java.util.function.Function<PedestrianGeometryRevision, PedestrianRouteGeometry> geometry = current -> new PedestrianRouteGeometry() {
            public Object version() { return current; }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(current); }
            public WorldBounds bounds() { return new WorldBounds(0, 0, 16, 4); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
            public boolean blocked(SurfaceAnchor surface) { return surface.x() == 2; }
        };
        var start = SurfaceAnchor.at(1, 63, 1); var goal = SurfaceAnchor.at(3, 63, 1);
        var original = geometry.apply(revision);
        PedestrianCalculationMemory memory;
        try (var planner = new CooperativePedestrianPlanner()) {
            planner.query(original, start, goal);
            for (int n = 0; n < 100 && (planner.pendingCount() + planner.deferredCount()) > 0; n++) planner.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK * 2);
            assertEquals(0, (planner.pendingCount() + planner.deferredCount()));
            var request = PedestrianRouteRequest.of(original, start, goal);
            var delivered = planner.readFact(request).orElseThrow();
            assertEquals(PedestrianRouteResult.Status.NO_PATH, delivered.result().status());
            memory = PedestrianCalculationMemory.empty().including(delivered);
        }
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        PedestrianRoutePlanner unavailable = (g, from, to) -> {
            calls.incrementAndGet(); return new PedestrianRouteResult(PedestrianRouteResult.Status.PLANNING, List.of(), 0, 0, "NOT_COMPUTED");
        };
        var remote = geometry.apply(revision.changed(Set.of(new PedestrianGeometryRevision.Region(7, 0))));
        assertEquals(PedestrianRouteResult.Status.NO_PATH, PedestrianRoutePlanning.prepare(unavailable, memory, () ->
                PedestrianRoutePlanning.query(remote, start, goal)).observation().result().status());
        assertEquals(0, calls.get());
        var changed = geometry.apply(revision.changed(Set.of(new PedestrianGeometryRevision.Region(0, 0))));
        assertEquals(PedestrianRouteResult.Status.PLANNING, PedestrianRoutePlanning.prepare(unavailable, memory, () ->
                PedestrianRoutePlanning.query(changed, start, goal)).observation().result().status());
        assertEquals(1, calls.get(), "negative data cannot hide a later relevant terrain change");
    }
    @Test void privateSuccessfulReadsValidateRegionalChangesAndCannotSurviveAForeignBaseline() throws Exception {
        var revision = PedestrianGeometryRevision.initial(); var geometry = ground(revision);
        var start = SurfaceAnchor.at(1, 63, 1); var goal = SurfaceAnchor.at(5, 63, 1);
        PedestrianCalculationMemory memory;
        try (var planner = new CooperativePedestrianPlanner(); var binding = PedestrianRoutePlanning.bind(planner)) {
            planner.query(geometry, start, goal);
            while ((planner.pendingCount() + planner.deferredCount()) > 0) planner.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK * 2);
            memory = PedestrianRoutePlanning.prepare(planner.readView(), () ->
                    PedestrianRoutePlanning.query(geometry, start, goal)).reads();
        }
        var freshReads = new java.util.concurrent.atomic.AtomicInteger();
        PedestrianRoutePlanner emptyView = (g, from, to) -> {
            freshReads.incrementAndGet();
            return new PedestrianRouteResult(PedestrianRouteResult.Status.PLANNING, List.of(), 0, 0, "EMPTY_READ_VIEW");
        };
        var distant = ground(revision.changed(Set.of(new PedestrianGeometryRevision.Region(7, 0))));
        assertEquals(PedestrianRouteResult.Status.FOUND, PedestrianRoutePlanning.prepare(emptyView, memory, () ->
                PedestrianRoutePlanning.query(distant, start, goal)).observation().result().status());
        assertEquals(0, freshReads.get(), "a remote edit does not discard this caller's consumed positive proof");
        for (var changed : List.of(ground(revision.changed(Set.of(new PedestrianGeometryRevision.Region(0, 0)))),
                ground(PedestrianGeometryRevision.initial()), ground(PedestrianGeometryRevision.initial(revision.scope())))) {
            assertEquals(PedestrianRouteResult.Status.PLANNING, PedestrianRoutePlanning.prepare(emptyView, memory, () ->
                    PedestrianRoutePlanning.query(changed, start, goal)).observation().result().status(),
                    "local facts, foreign scope and a new baseline all require fresh calculation");
        }
        assertEquals(3, freshReads.get());
    }
    @Test void retainedUnknownGeometryDoesNotRepeatedlyCompleteAnAcceptedAdviceWait() throws Exception {
        var geometry = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(0, 0, 128, 4); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
            public boolean blocked(SurfaceAnchor surface) { return false; }
            public boolean clearanceKnown(SurfaceAnchor surface) { return false; }
        };
        var start = SurfaceAnchor.at(1, 63, 1); var goal = SurfaceAnchor.at(3, 63, 1);
        try (var planner = new CooperativePedestrianPlanner(); var binding = PedestrianRoutePlanning.bind(planner)) {
            planner.query(geometry, start, goal);
            for (int n = 0; n < 100 && (planner.pendingCount() + planner.deferredCount()) > 0; n++) planner.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK * 2);
            var result = planner.peek(geometry, start, goal).orElseThrow();
            assertEquals(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY, result.status());
            assertFalse(result.missingGeometry().isEmpty()); planner.drainChanges();
            var prepared = PedestrianRoutePlanning.prepare(PedestrianRoutePlanning.readView(), () -> {
                var current = PedestrianRoutePlanning.query(geometry, start, goal);
                PedestrianRoutePlanning.await(PedestrianRouteRequest.of(geometry, start, goal)); return current;
            });
            for (int n = 0; n < 20; n++) assertTrue(prepared.acquire().isEmpty(), "stable missing facts are not a new calculation result");
            assertTrue(planner.drainChanges().isEmpty());
            planner.geometryObserved(result.missingGeometry());
            assertTrue(planner.drainChanges().stream().anyMatch(change -> change.kind() == PedestrianPlanningChange.Kind.INVALIDATED),
                    "actual physical knowledge ingress still reopens the exact calculation");
        }
    }
    @Test void retiringLastConsumerCancelsItsRebasedWorkerWithoutPublishingAnArrival() {
        var tasks = new ArrayList<Runnable>(); var revision = PedestrianGeometryRevision.initial();
        var old = ground(revision); var next = ground(revision.changed(Set.of(new PedestrianGeometryRevision.Region(7, 0))));
        var start = SurfaceAnchor.at(1, 63, 1); var goal = SurfaceAnchor.at(90, 63, 1);
        try (var planner = new CooperativePedestrianPlanner(tasks::add)) {
            planner.query(old, start, goal); planner.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK);
            planner.query(next, start, goal);
            planner.discardUnobserved(PedestrianRouteRequest.of(old, start, goal));
            tasks.forEach(Runnable::run); planner.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK);
            assertEquals(0, (planner.pendingCount() + planner.deferredCount())); assertEquals(0, planner.inFlightCount());
            assertEquals(0, planner.completedCount()); assertTrue(planner.peek(next, start, goal).isEmpty());
        }
    }
    @Test void detachedAdviceNeverEnqueuesAndAcceptedAdviceObservesAlreadyCompletedRoute() throws Exception {
        var geometry = ground(PedestrianGeometryRevision.initial());
        var start = SurfaceAnchor.at(1, 63, 1); var goal = SurfaceAnchor.at(5, 63, 1);
        try (var planner = new CooperativePedestrianPlanner(); var binding = PedestrianRoutePlanning.bind(planner)) {
            var snapshot = PedestrianRoutePlanning.readView();
            var advice = PedestrianRoutePlanning.prepare(snapshot, () -> {
                var result = PedestrianRoutePlanning.query(geometry, start, goal);
                PedestrianRoutePlanning.await(PedestrianRouteRequest.of(geometry, start, goal));
                return result;
            });
            assertEquals(0, (planner.pendingCount() + planner.deferredCount()), "abandoning this advice must leave no live work");
            planner.query(geometry, start, goal);
            for (int n = 0; n < 100 && (planner.pendingCount() + planner.deferredCount()) > 0; n++) planner.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK * 2);
            assertEquals(PedestrianRouteResult.Status.FOUND, planner.peek(geometry, start, goal).orElseThrow().status());
            assertEquals(PedestrianRouteResult.Status.PLANNING, snapshot.query(geometry, start, goal).status(), "view is frozen");
            assertEquals(List.of(new PedestrianPlanningChange(PedestrianRouteRequest.of(geometry, start, goal),
                    PedestrianPlanningChange.Kind.RESULT_AVAILABLE)), advice.acquire(), "completion before publication must not lose wake");
            var current = PedestrianRoutePlanning.readView();
            assertEquals(PedestrianRouteResult.Status.FOUND, current.query(geometry, start, goal).status());
            var changed = ground(PedestrianGeometryRevision.initial());
            planner.query(changed, start, goal);
            assertEquals(PedestrianRouteResult.Status.PLANNING, planner.readView().query(changed, start, goal).status(),
                    "a foreign geometry scope cannot inherit the old completed result");
            assertEquals(PedestrianRouteResult.Status.FOUND, current.query(geometry, start, goal).status(),
                    "queue changes cannot mutate previously published result snapshots");
        }
    }
    private static PedestrianRouteGeometry ground(PedestrianGeometryRevision revision) {
        return new PedestrianRouteGeometry() {
            public Object version() { return revision; }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            public WorldBounds bounds() { return new WorldBounds(0, 0, 128, 4); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
            public boolean blocked(SurfaceAnchor surface) { return false; }
        };
    }
    @Test void oneDestinationWithSeveralStationsStartsOneSearchAndRetainsItsExactWake() throws Exception {
        var geometry = ground(PedestrianGeometryRevision.initial()); var start = SurfaceAnchor.at(1, 63, 1);
        var order = new MovementOrder(new SubjectId("owner:a"), new SubjectId("actor:a"), 1, 1,
                List.of(SurfaceAnchor.at(90, 63, 1), SurfaceAnchor.at(91, 63, 1), SurfaceAnchor.at(92, 63, 1)),
                TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.ANY_DECLARED_STATION);
        try (var planner = new CooperativePedestrianPlanner(); var binding = PedestrianRoutePlanning.bind(planner)) {
            var observation = PedestrianRoutePlanning.observe(() -> assertThrows(KnownPedestrianNavigation.RouteUnavailable.class,
                    () -> KnownPedestrianNavigation.plannedRoute(geometry, start, order)));
            assertEquals(PedestrianRouteResult.Status.PLANNING, observation.result().status());
            assertEquals(1, (planner.pendingCount() + planner.deferredCount())); assertEquals(1, observation.requests().size());
            var access = new PedestrianAccessSelection(geometry, start);
            for (var target : order.legalStations()) assertFalse(access.reachable(target));
            assertEquals(1, (planner.pendingCount() + planner.deferredCount()), "access selection must share the same bounded alternatives policy");
            for (int i = 0; i < 1000 && (planner.pendingCount() + planner.deferredCount()) > 0; i++) planner.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK * 2);
            assertEquals(PedestrianRouteResult.Status.FOUND, planner.peek(geometry, start, order.legalStations().getFirst()).orElseThrow().status());
            assertTrue(planner.drainChanges().stream().anyMatch(change -> observation.requests().contains(change.request())
                    && change.kind() == PedestrianPlanningChange.Kind.RESULT_AVAILABLE));
            assertEquals(order.legalStations().getFirst(), KnownPedestrianNavigation.plannedRoute(geometry, start, order).getLast());
        }
    }

    @Test void abandoningAnInspectionCannotCancelAnExistingSharedInFlightRequestAfterRebase() throws Exception {
        var tasks = new ArrayList<Runnable>(); var revision = PedestrianGeometryRevision.initial();
        var old = ground(revision); var current = ground(revision.changed(Set.of(new PedestrianGeometryRevision.Region(7, 0))));
        var start = SurfaceAnchor.at(1, 63, 1); var goal = SurfaceAnchor.at(3, 63, 1);
        try (var planner = new CooperativePedestrianPlanner(tasks::add); var binding = PedestrianRoutePlanning.bind(planner)) {
            planner.query(old, start, goal); planner.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK * 2);
            PedestrianRoutePlanning.observe(() -> PedestrianRoutePlanning.query(current, start, goal));
            assertEquals(1, (planner.pendingCount() + planner.deferredCount()), "another consumer's acquired search survives unused selection");
            tasks.removeFirst().run(); planner.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK * 2);
            assertEquals(PedestrianRouteResult.Status.FOUND, planner.peek(current, start, goal).orElseThrow().status());
        }
    }

    @Test void serviceScopePromotesASharedCalculationWithoutDuplicatingItAndRestoresOnFailure() throws Exception {
        var geometry = ground(PedestrianGeometryRevision.initial()); var start = SurfaceAnchor.at(1, 63, 1);
        var goal = SurfaceAnchor.at(3, 63, 1);
        try (var planner = new CooperativePedestrianPlanner(); var binding = PedestrianRoutePlanning.bind(planner)) {
            PedestrianRoutePlanning.query(geometry, start, goal);
            assertThrows(IllegalArgumentException.class, () -> PedestrianRoutePlanning.withService(PedestrianPlanningService.PASSAGE_CLEARANCE, () -> {
                PedestrianRoutePlanning.query(geometry, start, goal); throw new IllegalArgumentException("selection aborted");
            }));
            PedestrianRoutePlanning.query(geometry, start, SurfaceAnchor.at(4, 63, 1));
            assertEquals(2, (planner.pendingCount() + planner.deferredCount()));
            assertEquals(1, planner.serviceDiagnostics().stream().filter(value -> value.service().equals("CLEARANCE")).findFirst().orElseThrow().waiting());
            assertEquals(1, planner.serviceDiagnostics().stream().filter(value -> value.service().equals("LOCAL")).findFirst().orElseThrow().waiting());
        }
    }
    @Test void failedDependencyCleanupRestoresObservationAndServiceContexts() throws Exception {
        var geometry = ground(PedestrianGeometryRevision.initial());
        var start = SurfaceAnchor.at(1, 63, 1); var goal = SurfaceAnchor.at(3, 63, 1);
        var services = new ArrayList<PedestrianPlanningService>();
        var discards = new java.util.concurrent.atomic.AtomicInteger();
        var planner = new PedestrianRoutePlanner() {
            public PedestrianRouteResult query(PedestrianRouteGeometry g, SurfaceAnchor from, SurfaceAnchor to) {
                return new PedestrianRouteResult(PedestrianRouteResult.Status.PLANNING, List.of(), 0, 0, "PENDING");
            }
            public PedestrianRouteResult query(PedestrianRouteGeometry g, SurfaceAnchor from, SurfaceAnchor to,
                    PedestrianRouteExtent extent, PedestrianPlanningService service) {
                services.add(service); return query(g, from, to);
            }
            public boolean hasCalculation(PedestrianRouteGeometry g, SurfaceAnchor from, SurfaceAnchor to, PedestrianRouteExtent extent) { return false; }
            public void discardUnobserved(PedestrianRouteRequest request) {
                discards.incrementAndGet(); throw new IllegalArgumentException("cleanup failed");
            }
        };
        try (var binding = PedestrianRoutePlanning.bind(planner)) {
            assertThrows(IllegalArgumentException.class, () -> PedestrianRoutePlanning.withService(PedestrianPlanningService.PASSAGE_CLEARANCE,
                    () -> PedestrianRoutePlanning.observe(() -> PedestrianRoutePlanning.query(geometry, start, goal))));
            assertEquals(1, discards.get());
            assertTrue(PedestrianRoutePlanning.observe(() -> true).requests().isEmpty());
            PedestrianRoutePlanning.query(geometry, start, goal);
            assertEquals(List.of(PedestrianPlanningService.PASSAGE_CLEARANCE, PedestrianPlanningService.ORDINARY), services);
        }
    }

}
