package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.WorldBounds;
import java.util.*;
import java.util.concurrent.Executor;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PedestrianWorkerPlanningTest {
    private static final int BUDGET = HierarchicalPedestrianSearch.MIN_SLICE_WORK * 2;
    private static final class ManualWorkers implements Executor {
        final List<Runnable> queue = new ArrayList<>();
        boolean calculating;
        int grantChecks = Integer.MAX_VALUE;
        public void execute(Runnable action) { queue.add(action); }
        void run(int index) {
            var action = queue.remove(index); calculating = true;
            try {
                if (grantChecks == Integer.MAX_VALUE) action.run();
                else {
                    int[] checks = {grantChecks};
                    try (var grant = io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget.bind(() -> --checks[0] > 0)) { action.run(); }
                }
            } finally { calculating = false; }
        }
        void drain() { while (!queue.isEmpty()) run(0); }
    }

    @Test void operatorConnectivityInspectionUsesTheCalculationLane() {
        var workers=new ManualWorkers();workers.grantChecks=512;
        var revision=PedestrianGeometryRevision.initial();
        var geometry=new PedestrianRouteGeometry() {
            public Optional<PedestrianGeometryRevision> regionalRevision(){return Optional.of(revision);}
            public WorldBounds bounds(){return new WorldBounds(0,0,400,400);}
            public SurfaceAnchor supportAt(int x,int z){assertTrue(workers.calculating);return SurfaceAnchor.at(x,63,z);}
            public boolean blocked(SurfaceAnchor p){return p.x()==100&&p.z()<350;}
        };
        try(var planner=new CooperativePedestrianPlanner(workers)) {
            planner.query(geometry,SurfaceAnchor.at(1,63,1),SurfaceAnchor.at(180,63,1));
            Map<String,Object> image=Map.of();
            for(int turn=0;turn<4096;turn++) {
                var snapshot=planner.queueSnapshot();image=snapshot.connectivity();
                if(!image.isEmpty()&&((Number)image.get("work")).longValue()>0)break;
                planner.advance(BUDGET);workers.drain();
            }
            assertEquals("CAPTURED",image.get("state"));
            assertTrue(((List<?>)image.get("regions")).size()<=8);
            assertEquals(0L,((Number)image.get("exactNodeIntersection")).longValue());
            assertEquals(SurfaceAnchor.at(1,63,1),image.get("start"));
        }
        workers.drain();
    }

    @Test void readyCalculationsContinueWithoutNativeTickCreditsAndRespectCpuDenial() {
        var workers = new ManualWorkers();
        var geometry = geometry(workers, PedestrianGeometryRevision.initial(), -1);
        try (var planner = new CooperativePedestrianPlanner(workers)) {
            for (int x = 2; x < 26; x++) planner.query(geometry, SurfaceAnchor.at(1, 63, 1), SurfaceAnchor.at(x, 63, 1));
            planner.advanceReady(() -> false);
            assertTrue(workers.queue.isEmpty(), "a denied CPU portion cannot admit calculations");
            for (int callback = 0; callback < 128 && planner.completedCount() < 24; callback++) {
                planner.advanceReady(() -> true); workers.drain();
                assertTrue(planner.inFlightCount() <= 8 && workers.queue.size() <= 8);
            }
            assertEquals(24, planner.completedCount(), "readiness alone completes the burst without tick credits");
        }
        workers.drain();
    }

    @Test void registeredBurstWaitsForItsGrantAndDeliversWithoutProducerPolling() {
        var workers = new ManualWorkers(); var version = new Object();
        var geometry = new PedestrianRouteGeometry() {
            public Object version() { return version; }
            public WorldBounds bounds() { return new WorldBounds(0, 0, 32, 4); }
            public SurfaceAnchor supportAt(int x, int z) { assertTrue(workers.calculating); return SurfaceAnchor.at(x, 63, z); }
            public boolean blocked(SurfaceAnchor surface) { return false; }
        };
        var start = SurfaceAnchor.at(1, 63, 1); var goals = new ArrayList<SurfaceAnchor>();
        var wakes = new java.util.concurrent.atomic.AtomicInteger();
        try (var planner = new CooperativePedestrianPlanner(workers)) {
            planner.onReady(wakes::incrementAndGet);
            for (int x = 2; x <= 9; x++) {
                var goal = SurfaceAnchor.at(x, 63, 1); goals.add(goal);
                assertTrue(planner.query(geometry, start, goal).awaitable());
                assertTrue(planner.hasCalculation(geometry, start, goal, PedestrianRouteExtent.COMPLETE));
            }
            assertTrue(wakes.get() > 0, "accepted registration must wake the consumer without producer polling");
            assertEquals(0L, planner.searchRetentionDiagnostic().get("cursors"), "registration has no admission grant");
            var cancelled = goals.removeLast();
            planner.discardUnobserved(PedestrianRouteRequest.of(geometry, start, cancelled));
            planner.advance(BUDGET * 4, () -> false);
            assertTrue(workers.queue.isEmpty(), "a denied native grant cannot submit worker calculations");
            planner.advance(BUDGET * 4);
            assertFalse(workers.queue.isEmpty());
            assertEquals(0L, planner.searchRetentionDiagnostic().get("reservedHeavy"),
                    "a cheap local burst must leave graph capacity for calculations awaiting it");
            workers.drain();
            for (int turn = 0; turn < 32; turn++) { planner.advance(BUDGET * 4); workers.drain(); }
            for (var goal : goals) assertEquals(PedestrianRouteResult.Status.FOUND, planner.peek(geometry, start, goal).orElseThrow().status());
            assertFalse(planner.hasCalculation(geometry, start, cancelled, PedestrianRouteExtent.COMPLETE));
        }
    }

    @Test void parkedEstimateCanBeReleasedUntilItsWorkerHasAcceptedAFlight() {
        var workers = new ManualWorkers();
        var geometry = new PedestrianRouteGeometry() {
            public Object version() { return this; }
            public WorldBounds bounds() { return new WorldBounds(0, 0, 2048, 4); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
            public boolean blocked(SurfaceAnchor surface) { return false; }
        };
        var request = PedestrianRouteRequest.of(geometry, SurfaceAnchor.at(1, 63, 1),
                SurfaceAnchor.at(1500, 63, 1), PedestrianRouteExtent.ESTIMATE);
        var demand = PedestrianDemandKey.of(request);
        try (var planner = new CooperativePedestrianPlanner(workers)) {
            assertFalse(planner.unstartedDeferred(demand));
            assertTrue(planner.query(request, PedestrianPlanningService.ORDINARY).awaitable());
            assertTrue(planner.unstartedDeferred(demand));
            planner.advance(BUDGET * 4);
            assertFalse(workers.queue.isEmpty());
            assertFalse(planner.unstartedDeferred(demand), "a running route must be retained even before the worker returns work");
        } finally { workers.drain(); }
    }

    @Test void reservedGraphsFinishWhileCostlyNewLocalProbesKeepArriving() {
        int reference = reservedGraphScenario(false, 2048);
        // One same-service stream must not multiply the reserved batch's
        // completion time by its unbounded request count. The probe itself
        // also receives service, including a late short contact.
        reservedGraphScenario(true, reference * 2 + 16);
    }
    private int reservedGraphScenario(boolean flood, int maximumTurns) {
        var workers = new ManualWorkers(); workers.grantChecks = 4096;
        var revision = PedestrianGeometryRevision.initial();
        var geometry = new PedestrianRouteGeometry() {
            public Object version() { return revision; }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            public WorldBounds bounds() { return new WorldBounds(0, 0, 4096, 128); }
            public SurfaceAnchor supportAt(int x, int z) { assertTrue(workers.calculating); return SurfaceAnchor.at(x, 63 + x / 8 % 2, z); }
            // Four independent levels keep this a real heavy-retention fixture
            // after sector compression; a single floor can now remain lightweight.
            public List<SurfaceAnchor> surfacesAt(int x, int z) {
                var top = supportAt(x, z); return List.of(top, top.offset(0, -3, 0), top.offset(0, -6, 0), top.offset(0, -9, 0));
            }
            public boolean blocked(SurfaceAnchor surface) { return surface.x() == 512 && surface.z() < 96; }
        };
        var start = SurfaceAnchor.at(1, 63, 1); var goals = new ArrayList<SurfaceAnchor>();
        try (var planner = new CooperativePedestrianPlanner(workers)) {
            for (int n = 0; n < 9; n++) {
                int x = 2048 + n * 8; var goal = SurfaceAnchor.at(x, 63 + x / 8 % 2, 1); goals.add(goal);
                planner.query(geometry, start, goal, PedestrianRouteExtent.COMPLETE, PedestrianPlanningService.LOCAL_ACTIVITY_PREPARATION);
            }
            for (int turn = 0; turn < 256 && planner.searchRetentionDiagnostic().get("heavy") < 9; turn++) {
                planner.advance(BUDGET * 4); workers.drain();
            }
            assertEquals(9L, planner.searchRetentionDiagnostic().get("heavy"), "exercise saved regional graphs, not only lightweight starts");
            var finished = new HashSet<SurfaceAnchor>(); var shortGoal = SurfaceAnchor.at(3, 63, 1);
            boolean shortFinished = false; int probes = 0;
            for (int turn = 0; turn < maximumTurns; turn++) {
                if (flood) {
                    for (int n = 0; n < 8; n++, probes++) {
                        int x = 2 + probes % 8; int goalX = 700 + probes / 8 % 200;
                        planner.query(geometry, SurfaceAnchor.at(x, 63 + x / 8 % 2, 1),
                                SurfaceAnchor.at(goalX, 63 + goalX / 8 % 2, 1 + probes / 1600),
                                PedestrianRouteExtent.COMPLETE, PedestrianPlanningService.LOCAL_ACTIVITY_PREPARATION);
                    }
                    if (turn == 2) planner.query(geometry, start, shortGoal, PedestrianRouteExtent.COMPLETE,
                            PedestrianPlanningService.LOCAL_ACTIVITY_PREPARATION);
                }
                planner.advance(BUDGET * 4); workers.drain();
                for (var goal : goals) planner.peek(geometry, start, goal)
                        .filter(result -> result.status() == PedestrianRouteResult.Status.FOUND).ifPresent(result -> finished.add(goal));
                shortFinished |= planner.peek(geometry, start, shortGoal).filter(result -> result.status() == PedestrianRouteResult.Status.FOUND).isPresent();
                var retention = planner.searchRetentionDiagnostic();
                assertEquals(0L, retention.get("evictions"));
                assertTrue(retention.get("reservedHeavy") <= 16 && retention.get("cursors") <= 128 && workers.queue.size() <= 8);
                if (finished.containsAll(goals) && (!flood || shortFinished)) {
                    if (flood) assertTrue(planner.deferredCount() > 0, "the producer must still have unfinished probes when the reserved batch delivers");
                    return turn + 1;
                }
            }
            fail("reserved batch stalled behind newly arriving probes: finished=" + finished.size() + "/" + goals.size()
                    + ", short=" + shortFinished + ", budgeted turns=" + maximumTurns);
            return -1;
        } finally { workers.drain(); }
    }

    @Test void aNewRegionalEstimateCanRequestTerrainWhileOlderGraphsRemainRetained() {
        var workers = new ManualWorkers();
        workers.grantChecks = 4096;
        var revision = PedestrianGeometryRevision.initial();
        var geometry = new PedestrianRouteGeometry() {
            public Object version() { return revision; }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            public WorldBounds bounds() { return new WorldBounds(0, 0, 4096, 128); }
            public SurfaceAnchor supportAt(int x, int z) { assertTrue(workers.calculating); return SurfaceAnchor.at(x, 63 + x / 8 % 2, z); }
            // Four independent levels keep this a real heavy-retention fixture
            // after sector compression; a single floor can now remain lightweight.
            public List<SurfaceAnchor> surfacesAt(int x, int z) {
                var top = supportAt(x, z); return List.of(top, top.offset(0, -3, 0), top.offset(0, -6, 0), top.offset(0, -9, 0));
            }
            public boolean blocked(SurfaceAnchor surface) { return surface.x() == 512 && surface.z() < 96; }
        };
        var islands = new PedestrianKnownRegionCoverage(Set.of(new PedestrianGeometryRevision.Region(0, 0),
                new PedestrianGeometryRevision.Region(100, 0)));
        var incomplete = new PedestrianRouteGeometry() {
            public Object version() { return islands; }
            public WorldBounds bounds() { return geometry.bounds(); }
            public SurfaceAnchor supportAt(int x, int z) { return geometry.supportAt(x, z); }
            public boolean blocked(SurfaceAnchor surface) { return false; }
            public Optional<PedestrianKnownRegionCoverage> knownRegionCoverage() { return Optional.of(islands); }
        };
        var start = SurfaceAnchor.at(1, 63, 1);
        var frontier = SurfaceAnchor.at(1600, 63, 1);
        try (var planner = new CooperativePedestrianPlanner(workers)) {
            for (int n = 0; n < 9; n++) {
                int x = 2048 + n * 8;
                planner.query(geometry, start, SurfaceAnchor.at(x, 63 + n % 2, 1), PedestrianRouteExtent.ESTIMATE);
            }
            for (int turn = 0; turn < 256 && planner.searchRetentionDiagnostic().get("heavy") < 9; turn++) {
                planner.advance(BUDGET * 4);
                workers.drain();
            }
            assertEquals(9L, planner.searchRetentionDiagnostic().get("heavy"));
            assertTrue(planner.suspendedCount() > 0);
            planner.query(incomplete, start, frontier, PedestrianRouteExtent.ESTIMATE);
            PedestrianRouteResult result = null;
            for (int turn = 0; turn < 40; turn++) {
                planner.advance(BUDGET * 4);
                workers.drain();
                result = planner.peek(incomplete, start, frontier, PedestrianRouteExtent.ESTIMATE).orElseThrow();
                if (!result.awaitable() || result.status() == PedestrianRouteResult.Status.UNKNOWN_GEOMETRY) break;
            }
            assertEquals(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY, result.status());
            assertFalse(result.missingGeometry().isEmpty());
            assertTrue(planner.completedCount() < 10, "older jobs still retain real contention");
        } finally { workers.drain(); }
    }

    @Test void aLocalTransferLegProgressesWhileUnversionedRegionalSearchesHoldGraphCapacity() throws Exception {
        var workers = new ManualWorkers();
        workers.grantChecks = 4096;
        var revision = PedestrianGeometryRevision.initial();
        var geometry = new PedestrianRouteGeometry() {
            public Object version() { return revision; }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            public WorldBounds bounds() { return new WorldBounds(0, 0, 4096, 128); }
            public SurfaceAnchor supportAt(int x, int z) {
                assertTrue(workers.calculating);
                return SurfaceAnchor.at(x, 63 + x / 8 % 2, z);
            }
            public boolean blocked(SurfaceAnchor surface) {
                return surface.x() == 32 && surface.z() < 90;
            }
        };
        var start = SurfaceAnchor.at(1, 63, 1);
        var contacts = List.of(SurfaceAnchor.at(72, 64, 1), SurfaceAnchor.at(72, 64, 2));
        var request = PedestrianRouteRequest.toAny(geometry, start, contacts, PedestrianRouteExtent.ESTIMATE);
        // Versioned estimates now retain compact topology. Use the supported
        // unversioned input to occupy actual full-graph reservations here.
        var fullGraphs = new PedestrianRouteGeometry() {
            public Object version() { return this; }
            public WorldBounds bounds() { return new WorldBounds(0, 0, 200_000, 128); }
            public SurfaceAnchor supportAt(int x, int z) { return geometry.supportAt(x, z); }
            public boolean blocked(SurfaceAnchor surface) { return geometry.blocked(surface); }
        };
        try (var planner = new CooperativePedestrianPlanner(workers); var binding = PedestrianRoutePlanning.bind(planner)) {
            for (int i = 0; i < 9; i++) {
                int x = 190_000 + i * 8;
                planner.query(fullGraphs, start, SurfaceAnchor.at(x, 63 + x / 8 % 2, 1), PedestrianRouteExtent.ESTIMATE);
            }
            for (int turn = 0; turn < 256 && planner.searchRetentionDiagnostic().get("reservedHeavy") < 9; turn++) {
                planner.advance(BUDGET * 4);
                workers.drain();
            }
            assertEquals(9L, planner.searchRetentionDiagnostic().get("reservedHeavy"));
            var prepared = PedestrianRoutePlanning.prepare(planner.readView(), PedestrianCalculationMemory.empty(),
                    () -> PedestrianRoutePlanning.forLocalTransferEstimate(() -> {
                        PedestrianRoutePlanning.query(request);
                        PedestrianRoutePlanning.await(request);
                        return false;
                    }));
            prepared.acquire();
            PedestrianRouteResult result = null;
            for (int turn = 0; turn < 96; turn++) {
                planner.advance(BUDGET * 4);
                workers.drain();
                result = planner.peek(request).orElseThrow();
                if (!result.awaitable()) break;
            }
            assertNotNull(result);
            assertEquals(PedestrianRouteResult.Status.ESTIMATED, result.status(), result.reason());
            var estimate = result.estimate().orElseThrow();
            assertTrue(contacts.contains(estimate.destination()));
            assertTrue(estimate.estimatedEdges() > 150, "the wall requires the regional fallback");
            assertEquals(1, planner.completedCount(), "the local transfer completes while regional searches still hold their graphs");
        } finally { workers.drain(); }
    }

    @Test void anOverflowBatchFinishesWithoutRestartingNeededSearchesAndKeepsReactionCapacity() {
        var workers = new ManualWorkers(); workers.grantChecks = 4096;
        var revision = PedestrianGeometryRevision.initial();
        var geometry = new PedestrianRouteGeometry() {
            public Object version() { return revision; }
            // This case exercises full-graph reservation overflow. Versioned
            // compiled witnesses no longer need those heavy graph slots.
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.empty(); }
            public WorldBounds bounds() { return new WorldBounds(0, 0, 8192, 4); }
            public SurfaceAnchor supportAt(int x, int z) { assertTrue(workers.calculating); return SurfaceAnchor.at(x, 63 + x / 8 % 2, z); }
            public boolean blocked(SurfaceAnchor surface) { return false; }
        };
        var start = SurfaceAnchor.at(1, 63, 1);
        var goals = new ArrayList<SurfaceAnchor>();
        try (var planner = new CooperativePedestrianPlanner(workers)) {
            for (int n = 0; n < 24; n++) {
                int x = 6000 + n * 8; var goal = SurfaceAnchor.at(x, 63 + x / 8 % 2, 1); goals.add(goal);
                planner.query(geometry, start, goal, PedestrianRouteExtent.COMPLETE, PedestrianPlanningService.LOCAL_ACTIVITY_PREPARATION);
            }
            planner.retainDemands(goals.stream().map(goal -> PedestrianRouteRequest.of(geometry, start, goal)).toList());
            for (int turn = 0; turn < 256 && planner.searchRetentionDiagnostic().get("heavy") < 9; turn++) { planner.advance(BUDGET * 4); workers.drain(); }
            assertEquals(9L, planner.searchRetentionDiagnostic().get("heavy"),
                    "this check must exhaust the normal lane's graph admission, not just test CPU rotation");
            var shortGoal = SurfaceAnchor.at(3, 63, 1);
            planner.query(geometry, start, shortGoal, PedestrianRouteExtent.COMPLETE, PedestrianPlanningService.LOCAL_ACTIVITY_PREPARATION);
            var reactionGoal = SurfaceAnchor.at(7600, 63, 1);
            planner.query(geometry, start, reactionGoal, PedestrianRouteExtent.COMPLETE, PedestrianPlanningService.IMMEDIATE_REACTION);
            var work = new HashMap<SurfaceAnchor, Long>(); boolean reactionProgress = false;
            var all = new ArrayList<>(goals); all.add(shortGoal); all.add(reactionGoal);
            var finished = new HashSet<SurfaceAnchor>();
            planner.retainDemands(all.stream().map(goal -> PedestrianRouteRequest.of(geometry, start, goal)).toList());
            for (int turn = 0; turn < 4096; turn++) {
                planner.advance(BUDGET * 4); workers.drain();
                var retained = planner.searchRetentionDiagnostic();
                assertEquals(0L, retained.get("evictions"));
                assertTrue(retained.get("reservedHeavy") <= 16 && retained.get("heavy") <= 16 && retained.get("cursors") <= 128);
                assertTrue(workers.queue.size() <= 8);
                for (var observed : planner.waitingDiagnostics(128)) {
                    long before = work.getOrDefault(observed.target(), 0L);
                    assertTrue(observed.searchWorkUnits() >= before, "retained immutable search work cannot restart under capacity pressure");
                    work.put(observed.target(), observed.searchWorkUnits());
                    if (observed.target().equals(reactionGoal) && observed.searchWorkUnits() > 0) reactionProgress = true;
                }
                for (var goal : all) if (!finished.contains(goal)) planner.peek(geometry, start, goal)
                        .filter(result -> result.status() == PedestrianRouteResult.Status.FOUND).ifPresent(result -> finished.add(goal));
                // Real consumers acknowledge deliveries rather than pinning all
                // long completed paths in the finite publication buffer forever.
                planner.retainDemands(all.stream().filter(goal -> !finished.contains(goal))
                        .map(goal -> PedestrianRouteRequest.of(geometry, start, goal)).toList());
                if (turn == 64) {
                    assertTrue(finished.contains(shortGoal));
                    assertTrue(reactionProgress || finished.contains(reactionGoal),
                            "ordinary full-graph work cannot borrow the reaction's minimum memory reservation");
                }
                if (finished.containsAll(all)) break;
            }
            assertTrue(finished.containsAll(all), "every subscribed route must deliver, including the overflow cohort");
        }
        workers.drain();
    }

    @Test void aFullCursorInventoryStillAdmitsNewReactionAndMovementProbes() {
        var workers = new ManualWorkers(); workers.grantChecks = 4096;
        var revision = PedestrianGeometryRevision.initial();
        var geometry = new PedestrianRouteGeometry() {
            public Object version() { return revision; }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            public WorldBounds bounds() { return new WorldBounds(0, 0, 2048, 256); }
            public SurfaceAnchor supportAt(int x, int z) { assertTrue(workers.calculating); return SurfaceAnchor.at(x, 63 + x / 8 % 2, z); }
            public boolean blocked(SurfaceAnchor surface) { return surface.x() == 512 && surface.z() < 240; }
        };
        var start = SurfaceAnchor.at(1, 63, 1);
        try (var planner = new CooperativePedestrianPlanner(workers)) {
            // Distinct town permission scopes cannot reuse each other's graphs.
            // Keep memory genuinely occupied while local probes fill the cursor
            // inventory; a now-fast drained batch would not test its boundary.
            for (int home = 0; home < 9; home++) {
                var town = PedestrianGeometryRevision.initial();
                var distant = new PedestrianRouteGeometry() {
                    public Object version() { return town; }
                    public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(town); }
                    public WorldBounds bounds() { return new WorldBounds(0, 0, 65536, 4); }
                    public SurfaceAnchor supportAt(int x, int z) { assertTrue(workers.calculating); return SurfaceAnchor.at(x, 63 + x / 8 % 2, z); }
                    public boolean blocked(SurfaceAnchor surface) { return false; }
                };
                planner.query(distant, start, SurfaceAnchor.at(60000, 63, 1), PedestrianRouteExtent.COMPLETE,
                        PedestrianPlanningService.LOCAL_ACTIVITY_PREPARATION);
            }
            // Wait for the actual capacity prerequisite, including the shared
            // transition-knowledge preparation, under a finite hang guard.
            for (int turn = 0; turn < 4096 && planner.searchRetentionDiagnostic().get("heavy") < 9; turn++) {
                planner.advance(BUDGET * 4); workers.drain();
            }
            assertEquals(9L, planner.searchRetentionDiagnostic().get("heavy"));
            for (int n = 0; n < 160; n++) {
                int x = 900 + n % 100;
                planner.query(geometry, start, SurfaceAnchor.at(x, 63 + x / 8 % 2, 1 + n / 100),
                        PedestrianRouteExtent.COMPLETE, PedestrianPlanningService.LOCAL_ACTIVITY_PREPARATION);
            }
            for (int turn = 0; turn < 1024 && planner.searchRetentionDiagnostic().get("cursors") < 121; turn++) {
                planner.advance(BUDGET * 4); workers.drain();
            }
            assertEquals(121L, planner.searchRetentionDiagnostic().get("cursors"), "ordinary work must fill only its shared capacity and own minimum");
            var reaction = SurfaceAnchor.at(3, 63, 1); var movement = SurfaceAnchor.at(5, 63, 1);
            planner.query(geometry, start, reaction, PedestrianRouteExtent.COMPLETE, PedestrianPlanningService.IMMEDIATE_REACTION);
            planner.query(geometry, start, movement, PedestrianRouteExtent.COMPLETE, PedestrianPlanningService.MOVEMENT_EXECUTION);
            for (int turn = 0; turn < 128 && (planner.peek(geometry, start, reaction).orElseThrow().awaitable()
                    || planner.peek(geometry, start, movement).orElseThrow().awaitable()); turn++) {
                planner.advance(BUDGET * 4); workers.drain();
                assertTrue(planner.searchRetentionDiagnostic().get("cursors") <= 128);
                assertTrue(planner.searchRetentionDiagnostic().get("reservedHeavy") <= 16);
            }
            assertEquals(PedestrianRouteResult.Status.FOUND, planner.peek(geometry, start, reaction).orElseThrow().status());
            assertEquals(PedestrianRouteResult.Status.FOUND, planner.peek(geometry, start, movement).orElseThrow().status());
            assertEquals(0L, planner.searchRetentionDiagnostic().get("evictions"));
        }
        workers.drain();
    }

    @Test void aLaterShortRouteAccumulatesCpuYieldedSlicesWhileOlderLongRoutesRemainPending() {
        var workers = new ManualWorkers(); workers.grantChecks = 256;
        var revision = PedestrianGeometryRevision.initial();
        var geometry = new PedestrianRouteGeometry() {
            public Object version() { return revision; }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            public WorldBounds bounds() { return new WorldBounds(0, 0, 8192, 4); }
            public SurfaceAnchor supportAt(int x, int z) { assertTrue(workers.calculating); return SurfaceAnchor.at(x, 63 + x / 8 % 2, z); }
            public boolean blocked(SurfaceAnchor surface) { return false; }
        };
        var start = SurfaceAnchor.at(1, 63, 1); var shortGoal = SurfaceAnchor.at(81, 63, 1);
        try (var planner = new CooperativePedestrianPlanner(workers)) {
            for (int n = 0; n < 20; n++) planner.query(geometry, start, SurfaceAnchor.at(6000 + n * 8, 63 + (6000 + n * 8) / 8 % 2, 1),
                    PedestrianRouteExtent.COMPLETE, PedestrianPlanningService.LOCAL_ACTIVITY_PREPARATION);
            planner.advance(BUDGET * 4); workers.drain();
            planner.query(geometry, start, shortGoal, PedestrianRouteExtent.COMPLETE, PedestrianPlanningService.LOCAL_ACTIVITY_PREPARATION);
            long priorWork = 0; boolean restarted = false;
            for (int turn = 0; turn < 256 && planner.peek(geometry, start, shortGoal).orElseThrow().status() == PedestrianRouteResult.Status.PLANNING; turn++) {
                planner.advance(BUDGET * 4); workers.drain();
                var observed = planner.activeDiagnostics().stream().filter(value -> value.target().equals(shortGoal)).findFirst();
                if (observed.isPresent()) {
                    long current = observed.orElseThrow().searchWorkUnits();
                    if (priorWork > current) restarted = true;
                    priorWork = Math.max(priorWork, current);
                }
                assertTrue(planner.pendingCount() <= 8 && planner.suspendedCount() <= 128 && planner.searchRetentionDiagnostic().get("heavy") <= 16 && workers.queue.size() <= 8);
            }
            assertFalse(restarted, "a CPU-yielded prefix of the same immutable short demand cannot be discarded before receiving its algorithm work quantum");
            assertEquals(PedestrianRouteResult.Status.FOUND, planner.peek(geometry, start, shortGoal).orElseThrow().status(),
                    "a short multi-slice route must not wait for the older long batch to finish");
            assertTrue(planner.activeDiagnostics().stream().anyMatch(value -> value.target().x() >= 6000 && value.searchWorkUnits() > 256),
                    "the older long routes also keep real progress");
            assertTrue(planner.completedCount() < 21);
        }
        workers.drain();
    }
    @Test void aLateTwoBlockRouteRunsAfterTheHeavyActiveAndSavedWindowsAreFull() {
        var workers = new ManualWorkers(); workers.grantChecks = 4096;
        var revision = PedestrianGeometryRevision.initial();
        var geometry = new PedestrianRouteGeometry() {
            public Object version() { return revision; }
            // This fixture deliberately requires full graphs, so the heavy window is actually occupied.
            public WorldBounds bounds() { return new WorldBounds(0, 0, 65536, 4); }
            public SurfaceAnchor supportAt(int x, int z) {
                assertTrue(workers.calculating);
                return SurfaceAnchor.at(x, 63 + x / 8 % 2, z);
            }
            public boolean blocked(SurfaceAnchor surface) { return false; }
        };
        var start = SurfaceAnchor.at(1, 63, 1); var goal = SurfaceAnchor.at(3, 63, 1);
        try (var planner = new CooperativePedestrianPlanner(workers)) {
            for (int n = 0; n < 16; n++) planner.query(geometry, start,
                    SurfaceAnchor.at(60000 + n * 8, 63 + (60000 + n * 8) / 8 % 2, 1),
                    PedestrianRouteExtent.COMPLETE, PedestrianPlanningService.LOCAL_ACTIVITY_PREPARATION);
            for (int turn = 0; turn < 256 && planner.searchRetentionDiagnostic().get("heavy") < 9; turn++) { planner.advance(BUDGET * 4); workers.drain(); }
            assertEquals(9L, planner.searchRetentionDiagnostic().get("heavy"));
            var oldest = planner.waitingDiagnostics(128).stream().min(Comparator.comparingInt(value -> value.target().x())).orElseThrow();
            long priorWork = oldest.searchWorkUnits();
            planner.query(geometry, start, goal, PedestrianRouteExtent.COMPLETE, PedestrianPlanningService.LOCAL_ACTIVITY_PREPARATION);
            for (int turn = 0; turn < 64 && planner.peek(geometry, start, goal).orElseThrow().status() == PedestrianRouteResult.Status.PLANNING; turn++) {
                planner.advance(BUDGET * 4); workers.drain();
                assertTrue(planner.pendingCount() <= 8 && planner.suspendedCount() <= 128);
                assertTrue(planner.searchRetentionDiagnostic().get("heavy") <= 16 && workers.queue.size() <= 8);
            }
            assertEquals(PedestrianRouteResult.Status.FOUND, planner.peek(geometry, start, goal).orElseThrow().status());
            for (int turn = 0; turn < 32; turn++) { planner.advance(BUDGET * 4); workers.drain(); }
            assertTrue(planner.waitingDiagnostics(64).stream().anyMatch(value -> value.target().equals(oldest.target())
                    && value.searchWorkUnits() > priorWork), "long-search progress survives short-route admission");
            assertTrue(planner.completedCount() < 17, "the short route finishes before the heavy batch drains");
        }
        workers.drain();
    }
    @Test void retainedSearchWorkSurvivesSameServicePressureBeyondGraphCapacity() {
        for (int requests : List.of(16, 32)) {
            var workers = new ManualWorkers();
            var revision = PedestrianGeometryRevision.initial();
            var geometry = new PedestrianRouteGeometry() {
                public Object version() { return revision; }
                public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
                public WorldBounds bounds() { return new WorldBounds(0, 0, 8192, 4); }
                public SurfaceAnchor supportAt(int x, int z) {
                    assertTrue(workers.calculating);
                    return SurfaceAnchor.at(x, 63 + x / 8 % 2, z);
                }
                public boolean blocked(SurfaceAnchor surface) { return false; }
            };
            var start = SurfaceAnchor.at(1, 63, 1);
            try (var planner = new CooperativePedestrianPlanner(workers)) {
                // Both a fitting batch and an overflow batch must preserve already
                // prepared work: new same-service queries can wait before allocation.
                for (int n = 0; n < requests; n++) planner.query(geometry, start,
                        SurfaceAnchor.at(6000 + n * 8, 63 + (6000 + n * 8) / 8 % 2, 1),
                        PedestrianRouteExtent.COMPLETE, PedestrianPlanningService.LOCAL_ACTIVITY_PREPARATION);
                boolean saved = false;
                for (int turn = 0; turn < 64; turn++) {
                    planner.advance(BUDGET * 4); workers.drain();
                    saved |= planner.suspendedCount() > 0;
                    assertTrue(planner.pendingCount() <= 8 && planner.suspendedCount() <= 128 && planner.searchRetentionDiagnostic().get("heavy") <= 16 && workers.queue.size() <= 8);
                }
                assertTrue(saved, "the check must exercise saved continuation rotation");
                assertTrue(planner.workUnits() > BUDGET * 8L, "searches must actually execute, not just remain queued");
                if (requests == 16) assertEquals(0L, planner.searchRetentionDiagnostic().get("evictions"),
                        "a fitting batch keeps every prepared graph");
            }
            workers.drain();

        }
    }

    @Test void workerCompletionRequiresCalculationAdoptionButNotAnotherNativeTick() {
        var workers = new ManualWorkers(); var notices = new java.util.concurrent.atomic.AtomicInteger();
        var geometry = geometry(workers, PedestrianGeometryRevision.initial(), -1);
        try (var planner = new CooperativePedestrianPlanner(workers)) {
            planner.onReady(notices::incrementAndGet);
            for (int i = 0; i < 24; i++) {
                var start = SurfaceAnchor.at(1 + i % 8 * 3, 63, i / 8 * 4);
                planner.query(geometry, start, SurfaceAnchor.at(start.x() + 1, 63, start.z()));
            }
            planner.advanceReady(() -> true); workers.drain();
            assertEquals(0, planner.completedCount(), "a search worker cannot publish its own result");
            assertTrue(notices.get() > 24);
            for (int callback = 0; callback < 128 && planner.completedCount() < 24; callback++) {
                planner.advanceReady(() -> true); workers.drain();
            }
            assertEquals(24, planner.completedCount());
            assertFalse(planner.hasReadyCalculation(), "completed work must park instead of spinning");
        }
        workers.drain();
    }

    @Test void completedRoutesStayWithTheirConsumersAndFullResultCapacityBackpressuresNewWork() {
        var workers = new ManualWorkers(); var revision = PedestrianGeometryRevision.initial();
        var geometry = geometry(workers, revision, -1);
        var requests = java.util.stream.IntStream.range(0, 140).mapToObj(i -> {
            var start = SurfaceAnchor.at(1 + i / 8 * 3, 63, i % 8 * 2);
            return PedestrianRouteRequest.of(geometry, start, SurfaceAnchor.at(start.x() + 1, 63, start.z()));
        }).toList();
        try (var planner = new CooperativePedestrianPlanner(workers)) {
            for (var request : requests) planner.query(geometry, request.start(), request.target());
            planner.retainDemands(requests);
            for (int turn = 0; turn < 4_096 && planner.completedCount() < 128; turn++) {
                planner.advance(BUDGET * 8); workers.drain();
            }
            assertEquals(128, planner.completedCount());
            for (int turn = 0; turn < 16; turn++) { planner.advance(BUDGET * 8); workers.drain(); }
            assertEquals(128, planner.retainedResultCount(), "the result-memory bound remains unchanged");
            assertTrue(planner.awaitingPublicationCount() > 0 && planner.awaitingPublicationCount() <= 8);
            assertTrue(planner.pendingCount() <= 8 && workers.queue.size() <= 8, "no extra calculation or executor capacity");
            var first = requests.getFirst(); var second = requests.get(1);
            assertEquals(PedestrianRouteResult.Status.FOUND, planner.query(geometry, first.start(), first.target()).status(),
                    "a delayed consumer must receive its already computed route despite unrelated demand");
            long work = planner.workUnits();
            planner.retainDemands(requests.subList(1, requests.size()));
            for (int turn = 0; turn < 32 && planner.completedCount() == 128; turn++) {
                planner.advance(BUDGET * 8); workers.drain();
            }
            assertTrue(planner.completedCount() > 128, "releasing a consumer admits the buffered completion");
            assertEquals(PedestrianRouteResult.Status.FOUND, planner.query(geometry, second.start(), second.target()).status());
            assertEquals(work, planner.workUnits(), "publishing a buffered result does not recalculate it");
            var changed = geometry(workers, revision.changed(Set.of(new PedestrianGeometryRevision.Region(0, 0))), 1);
            assertNotEquals(PedestrianRouteResult.Status.FOUND, planner.query(changed, second.start(), second.target()).status(),
                    "consumer retention never authorizes an obsolete terrain result");
        }
        workers.drain();
    }

    @Test void cancellationCannotRecycleAcceptedExecutorSlotsBeforeWorkersActuallyReturn() {
        var workers = new ManualWorkers();
        java.util.concurrent.Executor bounded = work -> {
            if (workers.queue.size() >= 8) throw new java.util.concurrent.RejectedExecutionException("full test worker queue");
            workers.execute(work);
        };
        var revision = PedestrianGeometryRevision.initial();
        var geometry = new PedestrianRouteGeometry() {
            public Object version() { return revision; }
            // This fixture deliberately requires full graphs, so the heavy window is actually occupied.
            public WorldBounds bounds() { return new WorldBounds(0, 0, 1152, 16); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
            public OptionalInt uniformSupport(WorldBounds area) { return OptionalInt.of(63); }
            public boolean blocked(SurfaceAnchor surface) { return false; }
        };
        var start = SurfaceAnchor.at(0, 63, 0);
        var targets = java.util.stream.IntStream.range(1024, 1032).mapToObj(i -> SurfaceAnchor.at(i, 63, 0)).toList();
        try (var planner = new CooperativePedestrianPlanner(bounded)) {
            for (int round = 0; round < 20; round++) {
                for (var target : targets) {
                    planner.discardUnobserved(PedestrianRouteRequest.of(geometry, start, target, PedestrianRouteExtent.COMPLETE));
                    planner.query(geometry, start, target);
                }
                planner.advance(BUDGET * 8);
                assertEquals(8, workers.queue.size(), "unreturned cancelled slices still consume the bounded executor capacity");
                assertEquals(8, planner.inFlightCount());
                assertEquals(8L, planner.searchRetentionDiagnostic().get("reservedHeavy"),
                        "cancellation cannot release a memory permit before its already accepted slice returns");
                assertTrue(planner.drainChanges().stream().noneMatch(c -> c.kind() == PedestrianPlanningChange.Kind.RESULT_AVAILABLE));
            }
            for (int turn = 0; turn < 100 && planner.completedCount() < targets.size(); turn++) {
                workers.drain(); planner.advance(BUDGET * 8);
            }
            for (var target : targets) assertEquals(PedestrianRouteResult.Status.FOUND, planner.query(geometry, start, target).status());
        }
    }
    @Test void independentRegionsActuallyBuildConcurrentlyRatherThanUnderOneGlobalCacheLock() throws Exception {
        var cache = new PedestrianRegionCache(); var revision = PedestrianGeometryRevision.initial();
        var entered = new java.util.concurrent.CountDownLatch(2);
        var firstColumns = java.util.concurrent.ConcurrentHashMap.<Integer>newKeySet();
        var geometry = new PedestrianRouteGeometry() {
            public Object version() { return revision; }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            public WorldBounds bounds() { return new WorldBounds(0, 0, 32, 16); }
            public OptionalInt uniformSupport(WorldBounds area) {
                if (firstColumns.add(Math.floorDiv(area.minX(), 16))) {
                    entered.countDown();
                    try { assertTrue(entered.await(5, java.util.concurrent.TimeUnit.SECONDS), "another region must enter while this survey is running"); }
                    catch (InterruptedException failure) { Thread.currentThread().interrupt(); throw new AssertionError(failure); }
                }
                return OptionalInt.empty();
            }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
            public boolean blocked(SurfaceAnchor surface) { return false; }
        };
        try (var executor = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> cache.region(geometry, new PedestrianRegion.Tile(0, 0), BUDGET));
            var second = executor.submit(() -> cache.region(geometry, new PedestrianRegion.Tile(1, 0), BUDGET));
            assertNotNull(first.get(10, java.util.concurrent.TimeUnit.SECONDS).region());
            assertNotNull(second.get(10, java.util.concurrent.TimeUnit.SECONDS).region());
        }
    }

    @Test void hostNeverSurveysAndFinishedRoutesDoNotWaitForUnfinishedPeers() {
        var workers = new ManualWorkers();
        var geometry = geometry(workers, PedestrianGeometryRevision.initial(), -1);
        var a = SurfaceAnchor.at(1, 63, 1); var b = SurfaceAnchor.at(2, 63, 1); var goal = SurfaceAnchor.at(8, 63, 1);
        try (var planner = new CooperativePedestrianPlanner(workers)) {
            planner.query(geometry, a, goal); planner.query(geometry, b, goal);
            planner.advance(BUDGET); assertEquals(2, workers.queue.size());
            workers.run(1); planner.advance(BUDGET);
            assertEquals(List.of(PedestrianRouteRequest.of(geometry, b, goal)),
                    planner.drainChanges().stream().map(PedestrianPlanningChange::request).toList(),
                    "an unrelated unfinished route in the same lane cannot withhold a ready result");
            assertEquals(PedestrianRouteResult.Status.FOUND, planner.peek(geometry, b, goal).orElseThrow().status());
            assertEquals(PedestrianRouteResult.Status.PLANNING, planner.peek(geometry, a, goal).orElseThrow().status());
            workers.run(0); planner.advance(BUDGET);
            var changes = planner.drainChanges();
            assertEquals(List.of(PedestrianRouteRequest.of(geometry, a, goal)),
                    changes.stream().map(PedestrianPlanningChange::request).toList());
            assertEquals(PedestrianRouteResult.Status.FOUND, planner.query(geometry, a, goal).status());
            assertEquals(0, planner.inFlightCount());
        }
    }

    @Test void anExpiredCooperativeWorkerGrantRetainsTheSearchForItsNextSlice() {
        var workers = new ManualWorkers(); var geometry = geometry(workers, PedestrianGeometryRevision.initial(), -1);
        var start = SurfaceAnchor.at(1, 63, 1); var goal = SurfaceAnchor.at(48, 63, 1);
        try (var planner = new CooperativePedestrianPlanner(workers)) {
            planner.query(geometry, start, goal); planner.advance(BUDGET);
            try (var grant = io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget.bind(() -> false)) {
                workers.run(0);
            }
            planner.advance(BUDGET);
            assertEquals(0, planner.completedCount(), "expiry cannot fabricate a no-path or discard the unfinished search");
            assertTrue((planner.pendingCount() + planner.deferredCount()) > 0);
            for (int n = 0; n < 128 && planner.completedCount() == 0; n++) {
                workers.drain(); planner.advance(BUDGET);
            }
            assertEquals(PedestrianRouteResult.Status.FOUND, planner.query(geometry, start, goal).status());
            assertEquals(0, planner.inFlightCount());
        }
    }

    @Test void completedClearanceDoesNotWaitForAnUnfinishedIndependentLane() {
        var workers = new ManualWorkers();
        var geometry = geometry(workers, PedestrianGeometryRevision.initial(), -1);
        var start = SurfaceAnchor.at(1, 63, 1); var ordinary = SurfaceAnchor.at(10, 63, 1);
        var clearance = SurfaceAnchor.at(2, 63, 1);
        try (var planner = new CooperativePedestrianPlanner(workers)) {
            planner.query(geometry, start, ordinary); planner.advance(BUDGET);
            planner.query(geometry, start, clearance, PedestrianRouteExtent.COMPLETE, PedestrianPlanningService.PASSAGE_CLEARANCE);
            planner.advance(BUDGET); workers.run(1); planner.advance(BUDGET);
            assertEquals(PedestrianRouteResult.Status.FOUND, planner.peek(geometry, start, clearance).orElseThrow().status());
            assertEquals(PedestrianRouteResult.Status.PLANNING, planner.peek(geometry, start, ordinary).orElseThrow().status());
            workers.drain(); planner.advance(BUDGET);
            assertEquals(PedestrianRouteResult.Status.FOUND, planner.peek(geometry, start, ordinary).orElseThrow().status());
        }
    }

    @Test void immediateReactionPromotesAnExistingOrdinaryDemandWithoutBlockingItsOtherConsumers() {
        var workers = new ManualWorkers(); var geometry = geometry(workers, PedestrianGeometryRevision.initial(), -1);
        var start = SurfaceAnchor.at(1, 63, 1); var reactive = SurfaceAnchor.at(2, 63, 1);
        try (var planner = new CooperativePedestrianPlanner(workers)) {
            for (int i = 0; i < 8; i++) planner.query(geometry, start, SurfaceAnchor.at(3 + i, 63, 1));
            planner.query(geometry, start, reactive);
            planner.query(geometry, start, reactive, PedestrianRouteExtent.COMPLETE, PedestrianPlanningService.IMMEDIATE_REACTION);
            planner.advance(BUDGET); workers.drain(); planner.advance(BUDGET);
            assertEquals(PedestrianRouteResult.Status.FOUND, planner.peek(geometry, start, reactive).orElseThrow().status());
            for (int i = 0; i < 32 && planner.pendingCount() + planner.deferredCount() > 0; i++) {
                workers.drain(); planner.advance(BUDGET);
            }
            assertEquals(9, planner.completedCount(), "promotion shares the original demand and ordinary work still finishes");
        }
    }

    @Test void clearanceCanBorrowBackCapacityAndOrdinaryWorkStillCompletes() {
        var workers = new ManualWorkers(); var geometry = geometry(workers, PedestrianGeometryRevision.initial(), -1);
        var start = SurfaceAnchor.at(1, 63, 1); var clearance = SurfaceAnchor.at(1, 63, 2);
        try (var planner = new CooperativePedestrianPlanner(workers)) {
            for (int i = 0; i < 8; i++) planner.query(geometry, start, SurfaceAnchor.at(3 + i, 63, 1));
            assertTrue(planner.query(geometry, start, clearance,
                    PedestrianRouteExtent.COMPLETE, PedestrianPlanningService.PASSAGE_CLEARANCE).awaitable());
            planner.advance(BUDGET); workers.drain(); planner.advance(BUDGET);
            assertEquals(PedestrianRouteResult.Status.FOUND, planner.peek(geometry, start, clearance).orElseThrow().status());
            for (int i = 0; i < 32 && planner.pendingCount() + planner.deferredCount() > 0; i++) {
                workers.drain(); planner.advance(BUDGET);
            }
            assertEquals(9, planner.completedCount()); assertEquals(0, planner.deferredCount());
        }
    }

    @Test void mixedPressureCompletesLocalServiceBeforeDistantJourneysWithoutStarvingEither() {
        var workers = new ManualWorkers(); var revision = PedestrianGeometryRevision.initial();
        var geometry = new PedestrianRouteGeometry() {
            public Object version() { return revision; }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            public WorldBounds bounds() { return new WorldBounds(0, 0, 512, 16); }
            public SurfaceAnchor supportAt(int x, int z) {
                assertTrue(workers.calculating, "no host surveying under mixed pressure");
                return SurfaceAnchor.at(x, 63, z);
            }
            public boolean blocked(SurfaceAnchor surface) { return false; }
        };
        var start = SurfaceAnchor.at(1, 63, 1); var local = SurfaceAnchor.at(3, 63, 1);
        var clearance = SurfaceAnchor.at(1, 63, 2);
        try (var planner = new CooperativePedestrianPlanner(workers)) {
            for (int i = 0; i < 16; i++) planner.query(geometry, start, SurfaceAnchor.at(480 + i, 63, 1));
            planner.advance(BUDGET * 4); // All borrowed slots have a real in-flight slice.
            planner.query(geometry, start, local);
            planner.query(geometry, start, clearance, PedestrianRouteExtent.COMPLETE, PedestrianPlanningService.PASSAGE_CLEARANCE);
            for (int turn = 0; turn < 8 && planner.peek(geometry, start, local).orElseThrow().status() == PedestrianRouteResult.Status.PLANNING; turn++) {
                workers.drain(); planner.advance(BUDGET * 4);
            }
            assertEquals(PedestrianRouteResult.Status.FOUND, planner.peek(geometry, start, clearance).orElseThrow().status());
            assertEquals(PedestrianRouteResult.Status.FOUND, planner.peek(geometry, start, local).orElseThrow().status());
            assertTrue(planner.pendingCount() + planner.deferredCount() > 0, "local requests cannot wait for the distant batch to drain");
            for (int turn = 0; turn < 1000 && planner.pendingCount() + planner.deferredCount() > 0; turn++) {
                workers.drain(); planner.advance(BUDGET * 4);
                assertTrue(planner.pendingCount() <= 8); assertTrue(planner.suspendedCount() <= 128 && planner.searchRetentionDiagnostic().get("heavy") <= 16);
                assertTrue(workers.queue.size() <= 8);
            }
            assertEquals(18, planner.completedCount(), "distant demand retains eventual service");
            assertEquals(0, planner.deferredCount());
        }
    }

    @Test void retainedWaitKeepsItsLocalActivityServiceWithoutRepeatingTheQuery() throws Exception {
        var workers = new ManualWorkers();
        var geometry = geometry(workers, PedestrianGeometryRevision.initial(), -1);
        var request = PedestrianRouteRequest.of(geometry, SurfaceAnchor.at(1, 63, 1),
                SurfaceAnchor.at(60, 63, 1), PedestrianRouteExtent.ESTIMATE);
        try (var planner = new CooperativePedestrianPlanner(workers); var binding = PedestrianRoutePlanning.bind(planner)) {
            var wait = PedestrianRoutePlanning.forLocalActivityPreparation(() -> PedestrianRoutePlanning.prepareCursor(
                    planner.readView(), PedestrianCalculationMemory.empty(), () -> {
                        PedestrianRoutePlanning.await(request);
                        return Optional.empty();
                    }));
            wait.acquire();
            assertTrue(wait.observation().awaitsDependency());
            assertEquals(1, planner.serviceDiagnostics().stream().filter(lane -> lane.service().equals("OPERATION"))
                    .mapToLong(CooperativePedestrianPlanner.ServiceDiagnostic::waiting).sum());
        }
    }

    @Test void admittedMovementDoesNotQueueBehindSlowActivityContactSelection() throws Exception {
        var workers = new ManualWorkers(); workers.grantChecks = 256;
        var revision = PedestrianGeometryRevision.initial();
        var geometry = new PedestrianRouteGeometry() {
            public Object version() { return revision; }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            public WorldBounds bounds() { return new WorldBounds(0, 0, 8192, 4); }
            public SurfaceAnchor supportAt(int x, int z) {
                assertTrue(workers.calculating);
                return SurfaceAnchor.at(x, 63 + x / 8 % 2, z);
            }
            public boolean blocked(SurfaceAnchor surface) { return false; }
        };
        var start = SurfaceAnchor.at(1, 63, 1); var destination = SurfaceAnchor.at(81, 63, 1);
        try (var planner = new CooperativePedestrianPlanner(workers); var binding = PedestrianRoutePlanning.bind(planner)) {
            for (int n = 0; n < 20; n++) planner.query(geometry, start,
                    SurfaceAnchor.at(6000 + n * 8, 63 + (6000 + n * 8) / 8 % 2, 1),
                    PedestrianRouteExtent.COMPLETE, PedestrianPlanningService.LOCAL_ACTIVITY_PREPARATION);
            planner.advance(BUDGET * 4); workers.drain();
            var request = PedestrianRouteRequest.of(geometry, start, destination, PedestrianRouteExtent.MOVEMENT_SEGMENT);
            var prepared = PedestrianRoutePlanning.forLocalActivityPreparation(() ->
                    PedestrianRoutePlanning.forMovementExecution(() -> PedestrianRoutePlanning.prepare(
                            planner.readView(), PedestrianCalculationMemory.empty(), () -> {
                                var result = PedestrianRoutePlanning.query(geometry, start, destination, request.extent());
                                if (result.awaitable()) PedestrianRoutePlanning.await(request);
                                return result;
                            })));
            assertEquals(PedestrianPlanningService.MOVEMENT_EXECUTION, prepared.demands().get(request));
            prepared.acquire();
            // Submitted slices finish before their capacity can be reclaimed.
            for (int turn = 0; turn < 4 && planner.activeDiagnostics().stream().noneMatch(value -> value.target().equals(destination)); turn++) {
                planner.advance(BUDGET * 4); workers.drain();
            }
            assertTrue(planner.activeDiagnostics().stream().anyMatch(value -> value.target().equals(destination)),
                    "admitted movement must reclaim a slot while contact searches are still pending");
            for (int turn = 0; turn < 256 && planner.peek(geometry, start, destination, request.extent()).orElseThrow().awaitable(); turn++) {
                planner.advance(BUDGET * 4); workers.drain();
                assertTrue(planner.pendingCount() <= 8 && planner.suspendedCount() <= 128 && planner.searchRetentionDiagnostic().get("heavy") <= 16 && workers.queue.size() <= 8);
            }
            assertEquals(PedestrianRouteResult.Status.FOUND, planner.peek(geometry, start, destination, request.extent()).orElseThrow().status());
            assertTrue(planner.activeDiagnostics().stream().anyMatch(value -> value.target().x() >= 6000 && value.searchWorkUnits() > 256),
                    "selection retains real progress while execution is served");
        }
        workers.drain();
    }

    @Test void admittedMovementAcrossTownReclaimsPreviewCapacityAndKeepsStrongerService() throws Exception {
        townServiceReclaimsPreviewCapacity(PedestrianPlanningService.MOVEMENT_EXECUTION);
    }
    @Test void localActivityPreparationAcrossTownCannotWaitBehindIntertownPreviews() throws Exception {
        townServiceReclaimsPreviewCapacity(PedestrianPlanningService.LOCAL_ACTIVITY_PREPARATION);
    }
    private void townServiceReclaimsPreviewCapacity(PedestrianPlanningService purpose) throws Exception {
        for (boolean nearby : List.of(false, true)) townServiceReclaimsPreviewCapacity(purpose, nearby);
    }
    private void townServiceReclaimsPreviewCapacity(PedestrianPlanningService purpose, boolean nearbyPreviews) throws Exception {
        var workers = new ManualWorkers(); var revision = PedestrianGeometryRevision.initial();
        var geometry = new PedestrianRouteGeometry() {
            public Object version() { return revision; }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            public WorldBounds bounds() { return new WorldBounds(0, 0, 1024, 16); }
            public SurfaceAnchor supportAt(int x, int z) { assertTrue(workers.calculating); return SurfaceAnchor.at(x, 63, z); }
            public boolean blocked(SurfaceAnchor surface) { return false; }
        };
        var start = SurfaceAnchor.at(1, 63, 1); var destination = SurfaceAnchor.at(nearbyPreviews ? 45 : 101, 63, 1);
        try (var planner = new CooperativePedestrianPlanner(workers); var binding = PedestrianRoutePlanning.bind(planner)) {
            for (int i = 0; i < 20; i++) planner.query(geometry, start, SurfaceAnchor.at((nearbyPreviews ? 20 : 900) + i, 63, 1));
            var request = PedestrianRouteRequest.of(geometry, start, destination, purpose == PedestrianPlanningService.MOVEMENT_EXECUTION
                    ? PedestrianRouteExtent.MOVEMENT_SEGMENT : PedestrianRouteExtent.COMPLETE);
            for (var service : List.of(PedestrianPlanningService.ORDINARY, PedestrianPlanningService.IMMEDIATE_REACTION, PedestrianPlanningService.PASSAGE_CLEARANCE)) {
                java.util.function.Supplier<PedestrianRoutePlanning.Prepared<Boolean>> calculation = () ->
                        PedestrianRoutePlanning.prepare(planner.readView(), PedestrianCalculationMemory.empty(), () -> {
                            PedestrianRoutePlanning.query(geometry, start, destination, request.extent()); PedestrianRoutePlanning.await(request); return false;
                        });
                var prepared = PedestrianRoutePlanning.withService(service, () -> purpose == PedestrianPlanningService.MOVEMENT_EXECUTION
                        ? PedestrianRoutePlanning.forMovementExecution(calculation) : PedestrianRoutePlanning.forLocalActivityPreparation(calculation));
                assertEquals(service == PedestrianPlanningService.ORDINARY ? purpose : service, prepared.demands().get(request));
                prepared.acquire(); planner.advance(BUDGET);
                assertTrue(planner.activeDiagnostics().stream().anyMatch(value -> value.target().equals(destination)),
                        "an explicit operation needs service before unfinished previews, including nearby ordinary searches");
                assertTrue(planner.pendingCount() <= 8 && planner.suspendedCount() <= 128 && planner.searchRetentionDiagnostic().get("heavy") <= 16);
            }
            for (int turn = 0; turn < 32 && planner.peek(geometry, start, destination, request.extent()).orElseThrow().status() == PedestrianRouteResult.Status.PLANNING; turn++) {
                planner.advance(BUDGET * 4); workers.drain();
            }
            assertEquals(PedestrianRouteResult.Status.FOUND, planner.peek(geometry, start, destination, request.extent()).orElseThrow().status());
        }
        workers.drain();
    }

    @Test void aTownCrossingReceivesServiceWhileOlderJourneysOccupyItsSameLane() {
        var workers = new ManualWorkers(); workers.grantChecks = 256; var revision = PedestrianGeometryRevision.initial();
        var geometry = new PedestrianRouteGeometry() {
            public Object version() { return revision; }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            public WorldBounds bounds() { return new WorldBounds(0, 0, 4096, 16); }
            public SurfaceAnchor supportAt(int x, int z) {
                assertTrue(workers.calculating, "route admission cannot survey on its owner thread");
                return SurfaceAnchor.at(x, 63, z);
            }
            public boolean blocked(SurfaceAnchor surface) { return false; }
        };
        var start = SurfaceAnchor.at(1, 63, 1); var crossing = SurfaceAnchor.at(101, 63, 1);
        try (var planner = new CooperativePedestrianPlanner(workers)) {
            for (int i = 0; i < 20; i++) planner.query(geometry, start, SurfaceAnchor.at(3000 + i, 63, 1));
            planner.advance(BUDGET * 4);
            planner.query(geometry, start, crossing);
            for (int turn = 0; turn < 32 && planner.peek(geometry, start, crossing).orElseThrow().status() == PedestrianRouteResult.Status.PLANNING; turn++) {
                workers.drain(); planner.advance(BUDGET * 4);
                assertTrue(planner.pendingCount() <= 8 && planner.suspendedCount() <= 128 && planner.searchRetentionDiagnostic().get("heavy") <= 16 && workers.queue.size() <= 8);
            }
            assertEquals(PedestrianRouteResult.Status.FOUND, planner.peek(geometry, start, crossing).orElseThrow().status(),
                    "a finite town crossing must not wait for the earlier intertown batch to finish");
            assertTrue(planner.completedCount() < 21, "the check must exercise contention, not an already drained batch");
            for (int turn = 0; turn < 4096 && planner.pendingCount() + planner.deferredCount() > 0; turn++) {
                workers.drain(); planner.advance(BUDGET * 4);
            }
            assertEquals(21, planner.completedCount(), "older long journeys also retain eventual progress beyond the suspension window");
        }
        workers.drain();
    }

    @Test void changedDependencyDiscardsWorkerResultButUnrelatedRevisionRetainsIt() {
        for (boolean changedRoute : List.of(false, true)) {
            var workers = new ManualWorkers(); var revision = PedestrianGeometryRevision.initial();
            var old = geometry(workers, revision, -1);
            var start = SurfaceAnchor.at(1, 63, 1); var goal = SurfaceAnchor.at(8, 63, 1);
            try (var planner = new CooperativePedestrianPlanner(workers)) {
                planner.query(old, start, goal); planner.advance(BUDGET);
                var current = geometry(workers, revision.changed(Set.of(new PedestrianGeometryRevision.Region(changedRoute ? 0 : 3, 0))),
                        changedRoute ? 4 : -1);
                assertEquals(PedestrianRouteResult.Status.PLANNING, planner.query(current, start, goal).status());
                workers.drain(); planner.advance(BUDGET);
                var result = planner.query(current, start, goal);
                if (!changedRoute) assertEquals(PedestrianRouteResult.Status.FOUND, result.status());
                else {
                    assertEquals(PedestrianRouteResult.Status.PLANNING, result.status(), "old open route must not be published");
                    for (int i = 0; i < 512 && result.status() == PedestrianRouteResult.Status.PLANNING; i++) {
                        workers.drain(); planner.advance(BUDGET); result = planner.query(current, start, goal);
                    }
                    assertEquals(PedestrianRouteResult.Status.NO_PATH, result.status());
                }
            }
        }
    }

    @Test void delayedPreparationCannotRebaseAnActiveRouteToAnOlderPublication() {
        var workers = new ManualWorkers();
        var revision = PedestrianGeometryRevision.initial();
        var prior = geometry(workers, revision.publishedAt(4), -1);
        var current = geometry(workers, revision.changed(Set.of(new PedestrianGeometryRevision.Region(0, 0))).publishedAt(5), 4);
        var from = SurfaceAnchor.at(1, 63, 1);
        var target = SurfaceAnchor.at(8, 63, 1);
        try (var planner = new CooperativePedestrianPlanner(workers)) {
            var result = planner.query(current, from, target);
            for (int turn = 0; turn < 512 && result.awaitable(); turn++) {
                planner.advance(BUDGET);
                workers.drain();
                result = planner.query(current, from, target);
            }
            assertEquals(PedestrianRouteResult.Status.NO_PATH, result.status());
            assertEquals(result, planner.query(prior, from, target), "a delayed acquisition must use the newer known scope");
            assertEquals(result, planner.peek(current, from, target).orElseThrow());
        }
        workers.drain();
    }

    @Test void evictingAScopeViewCannotGiveOneDemandTwoLiveCursors() {
        var workers = new ManualWorkers();
        var revision = PedestrianGeometryRevision.initial();
        var old = geometry(workers, revision.publishedAt(3), -1);
        var middle = geometry(workers, revision.publishedAt(4), -1);
        var latest = geometry(workers, revision.publishedAt(5), -1);
        var from = SurfaceAnchor.at(1, 63, 1);
        var to = SurfaceAnchor.at(24, 63, 1);
        try (var planner = new CooperativePedestrianPlanner(workers)) {
            planner.query(middle, from, to);
            planner.advance(BUDGET);
            for (int i = 0; i < 129; i++) {
                var ephemeral = PedestrianRouteRequest.of(
                        geometry(workers, PedestrianGeometryRevision.initial().publishedAt(5), -1), from, to);
                planner.query(ephemeral, PedestrianPlanningService.ORDINARY);
                planner.discardUnobserved(ephemeral);
            }
            planner.query(old, from, to);
            assertEquals(1, planner.pendingCount() + planner.deferredCount());
            planner.query(latest, from, to);
            for (int turn = 0; turn < 512; turn++) {
                workers.drain();
                planner.advance(BUDGET);
                if (planner.query(latest, from, to).status() == PedestrianRouteResult.Status.FOUND) break;
            }
            assertEquals(PedestrianRouteResult.Status.FOUND, planner.query(latest, from, to).status());
        }
        workers.drain();
    }

    @Test void rebasingACachedAnswerCannotOrphanALiveDeferredDemand() {
        var workers = new ManualWorkers();
        var revision = PedestrianGeometryRevision.initial();
        var old = geometry(workers, revision.publishedAt(3), -1);
        var answered = geometry(workers, revision.publishedAt(4), -1);
        var refreshed = geometry(workers, revision.publishedAt(5), -1);
        var current = geometry(workers, revision.publishedAt(6), -1);
        var from = SurfaceAnchor.at(1, 63, 1);
        var to = SurfaceAnchor.at(24, 63, 1);
        try (var planner = new CooperativePedestrianPlanner(workers)) {
            var result = planner.query(answered, from, to);
            for (int turn = 0; turn < 512 && result.awaitable(); turn++) {
                planner.advance(BUDGET);
                workers.drain();
                result = planner.query(answered, from, to);
            }
            assertEquals(PedestrianRouteResult.Status.FOUND, result.status());

            for (int i = 0; i < 128; i++) {
                var ephemeral = PedestrianRouteRequest.of(
                        geometry(workers, PedestrianGeometryRevision.initial().publishedAt(5), -1), from, to);
                planner.query(ephemeral, PedestrianPlanningService.ORDINARY);
                planner.discardUnobserved(ephemeral);
            }
            assertEquals(PedestrianRouteResult.Status.PLANNING, planner.query(old, from, to).status());
            planner.query(refreshed, from, to);
            var continuing = planner.query(current, from, to);
            for (int turn = 0; turn < 512 && continuing.awaitable(); turn++) {
                planner.advance(BUDGET);
                workers.drain();
                continuing = planner.query(current, from, to);
            }
            assertEquals(PedestrianRouteResult.Status.FOUND, continuing.status());
            assertEquals(0, planner.pendingCount() + planner.deferredCount());
        }
        workers.drain();
    }

    @Test void liveRebaseCannotShareAnAddressWithAnAlreadyCachedAnswer() {
        var workers = new ManualWorkers();
        var revision = PedestrianGeometryRevision.initial();
        var old = geometry(workers, revision.publishedAt(3), -1);
        var current = geometry(workers, revision.publishedAt(4), -1);
        var from = SurfaceAnchor.at(1, 63, 1);
        var to = SurfaceAnchor.at(24, 63, 1);
        try (var planner = new CooperativePedestrianPlanner(workers)) {
            var result = planner.query(current, from, to);
            for (int turn = 0; turn < 512 && result.awaitable(); turn++) {
                planner.advance(BUDGET);
                workers.drain();
                result = planner.query(current, from, to);
            }
            assertEquals(PedestrianRouteResult.Status.FOUND, result.status());

            for (int i = 0; i < 128; i++) {
                var ephemeral = PedestrianRouteRequest.of(
                        geometry(workers, PedestrianGeometryRevision.initial().publishedAt(5), -1), from, to);
                planner.query(ephemeral, PedestrianPlanningService.ORDINARY);
                planner.discardUnobserved(ephemeral);
            }
            assertEquals(PedestrianRouteResult.Status.PLANNING, planner.query(old, from, to).status());

            var rebased = planner.query(current, from, to);
            assertEquals(PedestrianRouteResult.Status.PLANNING, rebased.status(),
                    "an admitted cursor must have exclusive ownership of its current address");
            for (int turn = 0; turn < 512 && rebased.awaitable(); turn++) {
                planner.advance(BUDGET);
                workers.drain();
                rebased = planner.query(current, from, to);
            }
            assertEquals(PedestrianRouteResult.Status.FOUND, rebased.status());
            assertEquals(0, planner.pendingCount() + planner.deferredCount());
        }
        workers.drain();
    }

    @Test void severalSearchesFromOneOwnerCannotTakeConsecutiveGrantsAheadOfItsPeer() {
        var workers = new ManualWorkers();
        var view = geometry(workers, PedestrianGeometryRevision.initial(), -1);
        var origin = SurfaceAnchor.at(1, 63, 1);
        var first = PedestrianRouteRequest.of(view, origin, SurfaceAnchor.at(5, 63, 1));
        var second = PedestrianRouteRequest.of(view, origin, SurfaceAnchor.at(6, 63, 1));
        var other = PedestrianRouteRequest.of(view, origin, SurfaceAnchor.at(7, 63, 1));
        var fairness = new PedestrianPlanningFairness();
        var a = new io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner(
                io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner.Kind.SETTLEMENT, new io.farfrontier.palemirror.frontier.v3.api.SubjectId("settlement:a"));
        var b = new io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner(
                io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner.Kind.SETTLEMENT, new io.farfrontier.palemirror.frontier.v3.api.SubjectId("settlement:b"));
        fairness.owners(request -> request.equals(other) ? b : a);
        var queued = new ArrayDeque<>(List.of(first, second, other));
        for (var request : queued) fairness.requested(request, PedestrianPlanningService.LOCAL_ACTIVITY_PREPARATION);
        assertEquals(first, fairness.take(queued, request -> true));
        assertEquals(other, fairness.take(queued, request -> true));
        assertNull(fairness.take(queued, request -> !request.equals(second)),
                "a search waiting for regional capacity does not receive another grant");
        assertEquals(List.of(second), List.copyOf(queued), "the computed prefix remains eligible once capacity returns");
        assertEquals(second, fairness.take(queued, request -> true));
    }

    @Test void shutdownRejectsLateResultsWithoutWaitingForTheWorkerOrLosingABound() {
        var workers = new ManualWorkers(); var geometry = geometry(workers, PedestrianGeometryRevision.initial(), -1);
        var planner = new CooperativePedestrianPlanner(workers);
        var start = SurfaceAnchor.at(1, 63, 1); var goal = SurfaceAnchor.at(60, 63, 1);
        for (int i = 0; i < 32; i++) planner.query(geometry, SurfaceAnchor.at(1, 63, i % 16), goal);
        for (int i = 0; i < 32; i++) planner.advance(BUDGET);
        assertTrue(workers.queue.size() <= 8); assertTrue(planner.pendingCount() <= 8);
        planner.close(); workers.drain();
        assertTrue(planner.drainChanges().isEmpty());
        assertEquals(0, (planner.pendingCount() + planner.deferredCount()));
        assertThrows(IllegalStateException.class, () -> planner.query(geometry, start, goal));
    }

    @Test void refreshingGeometryCannotMoveAnOlderCapacityWaitBehindAnotherScope() {
        var workers = new ManualWorkers();
        var occupied = geometry(workers, PedestrianGeometryRevision.initial(), -1);
        var revision = PedestrianGeometryRevision.initial();
        var older = geometry(workers, revision, -1);
        var newer = geometry(workers, PedestrianGeometryRevision.initial(), -1);
        var start = SurfaceAnchor.at(1, 63, 1); var goal = SurfaceAnchor.at(12, 63, 1);
        try (var planner = new CooperativePedestrianPlanner(workers)) {
            for (int i = 0; i < 8; i++) planner.query(occupied, start, SurfaceAnchor.at(3 + i, 63, 1));
            assertEquals("PLANNING_QUEUE_CAPACITY", planner.query(older, start, goal).reason());
            assertEquals("PLANNING_QUEUE_CAPACITY", planner.query(newer, start, goal).reason());
            var refreshed = geometry(workers, revision.changed(Set.of(new PedestrianGeometryRevision.Region(3, 0))), -1);
            planner.query(refreshed, start, goal);
            planner.advance(BUDGET); workers.run(0); planner.advance(BUDGET);
            assertEquals("PLANNING_QUEUED", planner.query(refreshed, start, goal).reason(),
                    "replacing immutable geometry must preserve admission order across task scopes");
            assertEquals("PLANNING_QUEUE_CAPACITY", planner.query(newer, start, goal).reason());
        }
    }

    private static PedestrianRouteGeometry geometry(ManualWorkers workers, PedestrianGeometryRevision revision, int wallX) {
        return new PedestrianRouteGeometry() {
            public Object version() { return revision; }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            public WorldBounds bounds() { return new WorldBounds(0, 0, 64, 16); }
            public SurfaceAnchor supportAt(int x, int z) {
                assertTrue(workers.calculating, "server thread must never survey geometry");
                return SurfaceAnchor.at(x, 63, z);
            }
            public boolean blocked(SurfaceAnchor surface) { return surface.x() == wallX; }
        };
    }
}
