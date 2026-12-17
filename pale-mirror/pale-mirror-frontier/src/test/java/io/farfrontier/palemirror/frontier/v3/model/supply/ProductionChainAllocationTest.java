package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ProductionChainAllocationTest {
    @Test void correctedLabourCandidatesCannotBorrowTheNextWorkWindowForAnEarlierDeadline() {
        var worker = Map.of("worker", 200L);
        var first = new SupplyPlanner.Process("first", "first", 1, Map.of(), 0, Map.of(), 0, 50, 50, 2, 50, worker);
        var second = new SupplyPlanner.Process("second", "second", 1, Map.of(), 0, Map.of(), 0, 50, 50, 2, 50, worker);
        var marker = new SupplyPlanner.Process("marker", "marker", 1, Map.of(), 0, Map.of(), 0, 1, 1, 1);
        var schedule = new io.farfrontier.palemirror.frontier.v3.model.SettlementDailySchedule(200, List.of(
                new io.farfrontier.palemirror.frontier.v3.model.SettlementDailySchedule.Segment(0, 100,
                        io.farfrontier.palemirror.frontier.v3.model.SettlementDailySchedule.Window.WORK),
                new io.farfrontier.palemirror.frontier.v3.model.SettlementDailySchedule.Segment(100, 200,
                        io.farfrontier.palemirror.frontier.v3.model.SettlementDailySchedule.Window.FREE)));
        for (long deadline : List.of(200L, 300L)) {
            var plan = new ProductionChainAllocation(List.of(first, second, marker),
                    Map.of("first", 0L, "second", 0L, "marker", 0L), Map.of(), worker, Map.of(),
                    Map.of("first", 1L, "second", 1L, "marker", 1L))
                    .withLabourCalendar(Optional.of(LabourCalendar.at(schedule, 0)));
            var result = plan.allocateAll(List.of(
                    new ProductionChainAllocation.Request("first", 2, 100, Set.of("first"), 0),
                    new ProductionChainAllocation.Request("second", 2, deadline, Set.of("second"), 1),
                    new ProductionChainAllocation.Request("marker", 1, 300, Set.of("marker"), 2)));
            assertEquals(2L, result.quantities().get("first"));
            assertEquals(deadline == 200 ? 0L : 2L, result.quantities().getOrDefault("second", 0L),
                    "a candidate hint cannot turn future WORK ticks into capacity before its deadline");
            assertEquals(1L, result.quantities().get("marker"));
        }
    }

    @Test void selectedOutputKeepsItsReleaseDateAndPurchasesCannotEraseTheirOwnUrgency() {
        var policy = new SupplyPolicy(1000, 1, 1, 100, 300, true);
        var facts = Map.of("food", new SupplyPlanner.Stock(2, 0, 0, 20, 0, 1, 10, policy));
        var purchase = new SourcingMarket.Selection("quote:food", "food", 8, 8, 150,
                io.farfrontier.palemirror.frontier.v3.model.market.ProcurementSelection.Departure.READY, Optional.empty());
        for (long release : List.of(5L, 200L)) {
            var process = new SupplyPlanner.Process("source", "food", 10, Map.of(), 0, Map.of(), 0, release, release, 1);
            var initial = new ProductionChainAllocation(List.of(process), Map.of("food", 2L), Map.of(), Map.of(), Map.of(), Map.of("food", 1L));
            var selected = initial.allocateNewOutput("food", 10, 300, Set.of("source"));
            assertEquals(10, selected.quantity());
            var demand = SupplyPlanner.describeSelected(facts, List.of(process), selected.next(), Set.of(), List.of(purchase), Map.of()).require("food");
            assertEquals(8, demand.purchase());
            assertEquals(release == 5 ? 0 : 8, demand.urgentPurchase(), "late production and a proposed purchase cannot cure an earlier shortage");
            assertEquals(release == 5 ? 8 : 0, demand.purchaseCapacityAt(150, 300));
        }
    }

    @Test void knownWorkPhaseAbsenceUnionAndOnHandStockHaveDistinctAvailability() {
        var worker = Map.of("worker", 160L); var empty = Map.of("grain", 0L);
        var source = new SupplyPlanner.Process("harvest", "grain", 1, Map.of(), 0, Map.of(), 0, 100, 100, 1, 100, worker);
        var schedule = new io.farfrontier.palemirror.frontier.v3.model.SettlementDailySchedule(200, List.of(
                new io.farfrontier.palemirror.frontier.v3.model.SettlementDailySchedule.Segment(0, 100, io.farfrontier.palemirror.frontier.v3.model.SettlementDailySchedule.Window.WORK),
                new io.farfrontier.palemirror.frontier.v3.model.SettlementDailySchedule.Segment(100, 200, io.farfrontier.palemirror.frontier.v3.model.SettlementDailySchedule.Window.FREE)));
        for (long deadline : List.of(239L, 240L)) {
            var plan = new ProductionChainAllocation(List.of(source), empty, Map.of(), worker, Map.of(), Map.of("grain", 1L))
                    .withLabourCalendar(Optional.of(LabourCalendar.at(schedule, 0)))
                    .excludingLabour(Map.of("worker", List.of(new ProductionChainAllocation.Absence(20, 50), new ProductionChainAllocation.Absence(40, 60))));
            assertEquals(deadline == 240 ? 1 : 0, plan.allocate("grain", 1, deadline, Set.of("harvest")).quantity(),
                    "overlapping absences remove forty WORK ticks once; the total budget was already reduced to160");
        }
        for (long phase : List.of(0L, 100L)) {
            var plan = new ProductionChainAllocation(List.of(source), empty, Map.of(), worker, Map.of(), Map.of("grain", 1L))
                    .withLabourCalendar(Optional.of(LabourCalendar.at(schedule, phase)));
            assertEquals(phase == 0 ? 1 : 0, plan.allocate("grain", 1, 100, Set.of("harvest")).quantity(),
                    "otherwise identical cached queries cannot borrow another calendar phase's witness");
        }
        var stored = Map.of("grain", 1L);
        var fed = new ProductionChainAllocation(List.of(source), stored, Map.of(), worker, Map.of(), Map.of("grain", 1L))
                .withLabourCalendar(Optional.of(LabourCalendar.at(schedule, 100)));
        assertEquals(1, fed.allocate("grain", 1, 100, Set.of("harvest")).quantity(), "FREE time does not hide already existing food");
    }
    @Test void aLongOperationMayPauseAcrossFreeTimeButKeepsItsMachineOccupied() {
        var worker = Map.of("worker", 1000L);
        var human = new SupplyPlanner.Process("make", "made", 1, Map.of(), 0, Map.of(), 0, 150, 150, 1, 150, worker);
        var automatic = new SupplyPlanner.Process("auto", "automatic", 1, Map.of(), 0, Map.of(), 0, 100, 100, 1);
        var schedule = new io.farfrontier.palemirror.frontier.v3.model.SettlementDailySchedule(200, List.of(
                new io.farfrontier.palemirror.frontier.v3.model.SettlementDailySchedule.Segment(0, 100, io.farfrontier.palemirror.frontier.v3.model.SettlementDailySchedule.Window.WORK),
                new io.farfrontier.palemirror.frontier.v3.model.SettlementDailySchedule.Segment(100, 200, io.farfrontier.palemirror.frontier.v3.model.SettlementDailySchedule.Window.FREE)));
        var stock = Map.of("made", 0L, "automatic", 0L); var machine = new ProductionChainAllocation.ProcessStock("machine", Map.of(), Map.of(), 0);
        for (long deadline : List.of(300L, 350L, Long.MAX_VALUE)) {
            var plan = new ProductionChainAllocation(List.of(human, automatic), stock, Map.of(), worker, Map.of(), Map.of("made", 1L, "automatic", 1L), Map.of("make", machine, "auto", machine))
                    .withLabourCalendar(Optional.of(LabourCalendar.at(schedule, 0)));
            var chosen = plan.allocateRequiredAll(List.of(new ProductionChainAllocation.Request("made", 1, deadline, Set.of("make"), 0),
                    new ProductionChainAllocation.Request("automatic", 1, deadline, Set.of("auto"), 0)));
            assertEquals(deadline >= 350 ? 2 : 1, chosen.quantities().values().stream().mapToLong(Long::longValue).sum(),
                    "a paused batch cannot release its machine for an overlapping automatic operation");
        }
    }
    @Test void processSpecificCrewCapacityIsSharedAcrossSeparateProductionEvents() {
        for (long privateBudget : List.of(100L, 200L)) {
            var source = new SupplyPlanner.Process("harvest", "grain", 1, Map.of(), 0, Map.of(), 0, 100, 100, 2, 100, Map.of("worker", privateBudget));
            var plan = new ProductionChainAllocation(List.of(source), Map.of("grain", 0L), Map.of(), Map.of("worker", 1000L), Map.of(), Map.of("grain", 1L));
            var early = plan.allocate("grain", 1, 100, Set.of("harvest")); assertEquals(1, early.quantity());
            assertEquals(privateBudget == 200 ? 1 : 0, early.next().allocate("grain", 1, 400, Set.of("harvest")).quantity());
        }
    }
    @Test void lateMaterialCannotUseTheWorkersEarlierFreeTimeForTwoSimultaneousJobs() {
        var worker = Map.of("worker", 1000L);
        var first = new SupplyPlanner.Process("first", "a", 1, Map.of("material", 1), 0, Map.of(), 0, 100, 100, 1, 100, worker);
        var second = new SupplyPlanner.Process("second", "b", 1, Map.of("material", 1), 0, Map.of(), 0, 100, 100, 1, 100, worker);
        var stock = Map.of("a", 0L, "b", 0L, "material", 0L);
        for (long deadline : List.of(1000L, 1100L)) {
            var plan = new ProductionChainAllocation(List.of(first, second), stock, Map.of(), worker, Map.of(), Map.of("a", 1L, "b", 1L, "material", 1L))
                    .withArrivals(Map.of("material", List.of(new SupplyPlanner.Arrival(2, 900))));
            var result = plan.allocateRequiredAll(List.of(new ProductionChainAllocation.Request("a", 1, deadline, Set.of("first"), 0),
                    new ProductionChainAllocation.Request("b", 1, deadline, Set.of("second"), 0)));
            assertEquals(deadline == 1100 ? 2 : 1, result.quantities().values().stream().mapToLong(Long::longValue).sum());
        }
    }
    @Test void earlyIndependentReleasesCannotSpendTheSameWorkersLaterCapacityTwice() {
        for (int workerCount : List.of(1, 2)) for (long deadline : List.of(100L, 200L)) {
            var crew = new TreeMap<String, Long>();
            for (int n = 0; n < workerCount; n++) crew.put("worker-" + n, 1000L);
            var grain = new SupplyPlanner.Process("harvest", "grain", 1, Map.of(), 0, Map.of(), 0, 100, 100, 1,
                    100, crew, 1, List.of(new SupplyPlanner.OutputRelease(100, 1)), Optional.empty());
            var wood = new SupplyPlanner.Process("fell", "wood", 1, Map.of(), 0, Map.of(), 0, 100, 100, 1,
                    100, crew, 1, List.of(new SupplyPlanner.OutputRelease(100, 1)), Optional.empty());
            var stock = Map.of("grain", 0L, "wood", 0L);
            var plan = new ProductionChainAllocation(List.of(grain, wood), stock, Map.of(), crew, Map.of(), Map.of("grain", 1L, "wood", 1L));
            var result = plan.allocateRequiredAll(List.of(new ProductionChainAllocation.Request("grain", 1, deadline, Set.of("harvest"), 0),
                    new ProductionChainAllocation.Request("wood", 1, deadline, Set.of("fell"), 0)));
            long completed = result.quantities().values().stream().mapToLong(Long::longValue).sum();
            assertEquals(workerCount == 1 && deadline == 100 ? 1 : 2, completed,
                    "independent source forecasts share actual time before the deadline; later unused capacity cannot prepare earlier output: crew=" + workerCount + ", deadline=" + deadline);
        }
    }
    @Test void completedOutcomesAndOptionalRefusalsReplayWithoutReadingTheRetiredOptimizer() {
        record Query(String label) implements ProductionPlanningContinuation.Query<String> { }
        for (boolean refuse : List.of(false, true)) {
            var scope = new ProductionPlanningContinuation();
            var reads = new java.util.concurrent.atomic.AtomicInteger();
            var tailTurns = new java.util.concurrent.atomic.AtomicInteger();
            var query = new Query("prefix"); var tail = new Query("tail");
            Optional<String> result = Optional.empty();
            for (int visit = 0; visit < 8 && result.isEmpty(); visit++) result = scope.advance(() -> {
                String prefix;
                try {
                    prefix = ProductionPlanningContinuation.evaluate(query, () -> new ProductionPlanningContinuation.Calculation<String>() {
                        public boolean advance() { return true; }
                        public boolean complete() { return true; }
                        public String nextPhase() { return "prefix"; }
                        public String result() {
                            reads.incrementAndGet();
                            if (refuse) throw new ProductionPlanningIncomplete("optional refusal");
                            return "retained";
                        }
                    });
                } catch (ProductionPlanningIncomplete expected) { prefix = "refused"; }
                return prefix + ":" + ProductionPlanningContinuation.evaluate(tail, () -> new ProductionPlanningContinuation.Calculation<String>() {
                    public boolean advance() { return tailTurns.incrementAndGet() == 2; }
                    public boolean complete() { return tailTurns.get() == 2; }
                    public String nextPhase() { return "tail"; }
                    public String result() { return "done"; }
                });
            });
            assertEquals((refuse ? "refused" : "retained") + ":done", result.orElseThrow());
            assertEquals(1, reads.get(), "replay must use the captured outcome after the optimizer is retired");
            assertEquals(2, tailTurns.get(), "compacting the prefix must preserve the unfinished calculation");
        }
    }
    private static <T> T withAllocationWitness(java.util.function.Supplier<T> action) {
        try (var recording = new jdk.jfr.Recording()) {
            recording.enable("io.farfrontier.palemirror.ProductionPlanWitness").withoutStackTrace();
            recording.start();
            return action.get();
        }
    }
    @Test void anUnfinishedOptionalEstimateCannotPoisonRequiredFeasibilityForTheSameInputs() {
        var bake = new SupplyPlanner.Process("bake", "bread", 1, Map.of("grain", 1), 0, Map.of(), 0, 1, 1, 1);
        var stock = Map.of("bread", 0L, "grain", 1L);
        var basis = new ProductionChainAllocation.Basis(List.of(bake), stock, Map.of(), Map.of(), Map.of(), stock, Map.of());
        var goals = List.of(new ProductionChainAllocation.Goal("bread", 1, 10, Set.of("bake"), false));
        java.util.function.Function<String, com.google.ortools.sat.CpSolver> expired = phase -> {
            var solver = new com.google.ortools.sat.CpSolver(); solver.getParameters().setMaxTimeInSeconds(0); return solver;
        };
        java.util.function.Function<String, com.google.ortools.sat.CpSolver> available = phase -> {
            var solver = new com.google.ortools.sat.CpSolver(); solver.getParameters().setNumSearchWorkers(1).setMaxTimeInSeconds(1); return solver;
        };
        var continuation = new ProductionPlanningContinuation();
        Optional<CpSatProductionPlanning.JointOutcome> result = Optional.empty();
        for (int visit = 0; visit < 24 && result.isEmpty(); visit++) {
            result = continuation.advance(() -> {
                try {
                    CpSatProductionPlanning.optimize(basis, List.of(), goals, List.of(0), Map.of(), Map.of(), expired, false);
                    fail("an expired estimate cannot establish production");
                } catch (ProductionPlanningIncomplete expected) { }
                return CpSatProductionPlanning.optimize(basis, List.of(), goals, List.of(0), Map.of(), Map.of(), available, true);
            });
        }
        assertEquals(1, result.orElseThrow().quantities().get("bread"));
        assertEquals(Map.of("grain", 1L), result.orElseThrow().outcome().planned().getFirst().inputs());
    }
    @Test void requiredFeasibilityCannotPromiseFoodBeyondTheAvailableGrain() {
        var bake = new SupplyPlanner.Process("bake", "bread", 1, Map.of("grain", 3), 0, Map.of(), 0, 1, 1, 10);
        var stock = Map.of("bread", 0L, "grain", 3L, "unused", 7L);
        var allocation = new ProductionChainAllocation(List.of(bake), stock, Map.of(), Map.of(), Map.of(), stock);
        var selected = withAllocationWitness(() -> allocation.allocateRequiredAll(List.of(new ProductionChainAllocation.Request("bread", 2, 10, Set.of("bake"), 0))));
        assertEquals(1, selected.quantities().get("bread"));
        assertFalse(selected.coverageOptimal(), "a bounded batch search reports a checked quantity, not a proof of the global maximum");
        var footprint = selected.next().footprint().orElseThrow();
        assertEquals(3, footprint.stockDraw().get("grain"));
        assertEquals(0, footprint.unallocatedSharedSupply().getOrDefault("grain", 0L));
        var balance = selected.next().materialWitness().orElseThrow().balance();
        assertEquals(footprint.stockDraw(), balance.stockDraw());
        assertEquals(footprint.localDraw(), balance.localDraw());
        assertEquals(footprint.unallocatedSharedSupply(), balance.unallocatedSharedSupply());
        assertEquals(7, balance.unallocatedSharedSupply().get("unused"), "unused shared supply must remain visible without a positive outgoing edge");
        assertEquals(0, selected.next().allocateNewOutput("bread", 1, 10, Set.of("bake")).quantity(),
                "the partial result still consumes the same finite grain");
    }
    @Test void labourAfterReturnCannotPrepareCargoBeforeReturnButAnotherAvailableWorkerCan() {
        var absent = new SupplyPlanner.Process("bake", "bread", 1, Map.of("grain", 1), 0, Map.of(), 0, 1, 1, 1, 1, Map.of("courier", 2L));
        var stock = Map.of("grain", 1L, "bread", 0L);
        var blocked = new ProductionChainAllocation(List.of(absent), stock, Map.of(), Map.of("courier", 2L), Map.of(), stock)
                .excludingLabour(Map.of("courier", List.of(new ProductionChainAllocation.Absence(0, 80))));
        assertEquals(0, blocked.allocate("bread", 1, 79, Set.of("bake")).quantity());
        assertEquals(1, blocked.allocate("bread", 1, 82, Set.of("bake")).quantity());
        var alternative = new SupplyPlanner.Process("bake", "bread", 1, Map.of("grain", 1), 0, Map.of(), 0, 1, 1, 1, 1, Map.of("courier", 2L, "baker", 2L));
        var staffed = new ProductionChainAllocation(List.of(alternative), stock, Map.of(), Map.of("courier", 2L, "baker", 2L), Map.of(), stock)
                .excludingLabour(Map.of("courier", List.of(new ProductionChainAllocation.Absence(0, 80))));
        var early = withAllocationWitness(() -> staffed.allocate("bread", 1, 79, Set.of("bake")));
        assertEquals(1, early.quantity());
        var labour = early.next().footprint().orElseThrow().workerTicks();
        assertEquals(0, labour.getOrDefault("courier", 0L), "later labour cannot appear in an earlier physical witness");
        assertTrue(labour.getOrDefault("baker", 0L) > 0);
    }
    @Test void aCompletedAdvisoryCheckpointWakesOnceAndCannotRevertWhenAnOptionalSearchYields() {
        var bake = new SupplyPlanner.Process("bake", "bread", 1, Map.of("grain", 1), 0, Map.of(), 0, 1, 1, 1);
        var stock = Map.of("bread", 0L, "grain", 1L);
        var basis = new ProductionChainAllocation.Basis(List.of(bake), stock, Map.of(), Map.of(), Map.of(), stock, Map.of());
        var observed = new ArrayList<String>();
        var continuation = new ProductionPlanningContinuation(String.class, observed::add);
        java.util.function.Function<String, com.google.ortools.sat.CpSolver> solved = phase -> {
            var solver = new com.google.ortools.sat.CpSolver(); solver.getParameters().setNumSearchWorkers(1).setMaxTimeInSeconds(1); return solver;
        };
        java.util.function.Function<String, com.google.ortools.sat.CpSolver> expired = phase -> {
            var solver = new com.google.ortools.sat.CpSolver(); solver.getParameters().setMaxTimeInSeconds(0); return solver;
        };
        Optional<CpSatProductionPlanning.JointOutcome> result = Optional.empty(); boolean witnessedEarlyPublication = false;
        for (int visit = 0; visit < 16 && result.isEmpty(); visit++) {
            result = continuation.advance(() -> {
                ProductionPlanningContinuation.publish(String.class, "earlier");
                var useful = CpSatProductionPlanning.optimize(basis, List.of(),
                        List.of(new ProductionChainAllocation.Goal("bread", 1, 10, Set.of("bake"), false)), List.of(0), Map.of(), Map.of(), solved);
                ProductionPlanningContinuation.publish(String.class, "refined");
                try {
                    CpSatProductionPlanning.optimize(basis, List.of(),
                            List.of(new ProductionChainAllocation.Goal("bread", 1, 9, Set.of("bake"), false)), List.of(0), Map.of(), Map.of(), expired);
                } catch (ProductionPlanningIncomplete expected) { }
                return useful;
            });
            witnessedEarlyPublication |= result.isEmpty() && observed.contains("refined");
        }
        assertEquals(1, result.orElseThrow().quantities().get("bread"));
        assertTrue(witnessedEarlyPublication, "finished advice is observable while the remaining calculation still yields");
        assertEquals(List.of("earlier", "refined"), observed, "replaying a pure prefix neither repeats wakeups nor publishes its older version");
    }
    @Test void anIncompleteRemainderKeepsOnlyTheDatedFoodAndItsMaterialCommitment() {
        var bake = new SupplyPlanner.Process("bake", "bread", 1, Map.of("grain", 3), 0, Map.of(), 0, 1, 1, 10);
        var stock = Map.of("bread", 0L, "grain", 6L);
        var allocation = new ProductionChainAllocation(List.of(bake), stock, Map.of(), Map.of(), Map.of(), stock);
        var due = List.of(new ProductionChainAllocation.Request("bread", 2, 10, Set.of("bake"), 0));
        var total = List.of(new ProductionChainAllocation.Request("bread", 10, 100, Set.of("bake"), 0));
        java.util.function.BiFunction<ProductionChainAllocation, List<ProductionChainAllocation.Request>, ProductionChainAllocation.JointSelection> expiredRemainder = (next, requests) -> {
            if (requests.equals(due)) return next.allocateAll(requests);
            throw new ProductionPlanningIncomplete("later search expired without a witness");
        };
        var selected = allocation.allocateWithDeadlines(total, due, expiredRemainder);
        assertEquals(Map.of("bread", 2L), selected.quantities());
        assertFalse(selected.coverageOptimal());
        assertEquals(Map.of("grain", 6L), selected.next().plannedProcesses().getFirst().inputs());
        assertEquals(0, selected.next().allocateNewOutput("bread", 1, 100, Set.of("bake")).quantity(),
                "keeping the early output must not release the grain for another use");
        var empty = new ProductionChainAllocation(List.of(bake), Map.of("bread", 0L, "grain", 0L), Map.of(), Map.of(), Map.of(), stock);
        assertThrows(ProductionPlanningIncomplete.class, () -> empty.allocateWithDeadlines(total, due, expiredRemainder),
                "without an early witness the failure must remain explicit");
    }
    @Test void anExpiredInitialAttemptResumesTheSameModelBeforeRejectingExecutableProduction() {
        var bake = new SupplyPlanner.Process("bake", "bread", 1, Map.of("grain", 1), 0, Map.of(), 0, 1, 1, 1);
        var stock = Map.of("bread", 0L, "grain", 1L);
        var basis = new ProductionChainAllocation.Basis(List.of(bake), stock, Map.of(), Map.of(), Map.of(), stock, Map.of());
        var goal = new ProductionChainAllocation.Goal("bread", 1, 10, Set.of("bake"), false);
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        java.util.function.Function<String, com.google.ortools.sat.CpSolver> interrupted = phase -> {
            var solver = new com.google.ortools.sat.CpSolver();
            // The bound completes; the first actual priority attempt expires.
            // Deliberate zero avoids a race against the machine's CPU load.
            solver.getParameters().setNumSearchWorkers(1).setMaxTimeInSeconds(calls.incrementAndGet() == 2 ? 0 : 1);
            return solver;
        };
        var continuation = new ProductionPlanningContinuation();
        Optional<CpSatProductionPlanning.JointOutcome> result = Optional.empty();
        for (int visit = 0; visit < 12 && result.isEmpty(); visit++) {
            int before = calls.get();
            result = continuation.advance(() -> CpSatProductionPlanning.optimize(basis, List.of(), List.of(goal),
                    List.of(0), Map.of(), Map.of(), interrupted));
            assertTrue(calls.get() - before <= 1, "an expired attempt returns its CPU slot before trying again");
        }
        assertEquals(1, result.orElseThrow().quantities().get("bread"));
        assertEquals(Map.of("grain", 1L), result.orElseThrow().outcome().planned().getFirst().inputs());
        assertEquals(1, continuation.progress().uniqueQueries(), "retry keeps the captured model and completed bound");
    }
    @Test void anAttainableEarlyPortionSurvivesCheaperFutureSupplyWithoutCountingItsStockTwice() {
        var now = new SupplyPlanner.Process("bake-now", "bread", 1, Map.of("grain", 3, "wood-now", 1),
                0, Map.of(), 0, 1, 1, 2);
        var later = new SupplyPlanner.Process("bake-later", "bread", 1, Map.of("grain", 3, "wood-later", 1),
                0, Map.of(), 0, 1, 1, 10);
        var stock = Map.of("bread", 0L, "grain", 30L, "wood-now", 2L, "wood-later", 0L);
        var prices = Map.of("bread", 1L, "grain", 1L, "wood-now", 1000L, "wood-later", 1L);
        var plan = new ProductionChainAllocation(List.of(now, later), stock, Map.of(), Map.of(), Map.of(), prices)
                .withArrivals(Map.of("wood-later", List.of(new SupplyPlanner.Arrival(10, 100))));
        var choices = Set.of("bake-now", "bake-later");
        var total = List.of(new ProductionChainAllocation.Request("bread", 10, 1000, choices, 0));
        assertTrue(plan.allocateAll(total).next().plannedProcesses().stream().noneMatch(p -> p.process().equals("bake-now")),
                "the fixture must expose the cheaper late branch");
        var due = List.of(new ProductionChainAllocation.Request("bread", 4, 10, choices, 0));
        var selected = plan.allocateWithDeadlines(total, due);
        assertEquals(10, selected.quantities().get("bread"));
        assertEquals(2, selected.next().plannedProcesses().stream().filter(p -> p.process().equals("bake-now"))
                .mapToLong(ProductionChainAllocation.PlannedProcess::batches).sum(), "the attainable two early meals cannot be postponed until all four are possible");
        assertEquals(8, selected.next().plannedProcesses().stream().filter(p -> p.process().equals("bake-later"))
                .mapToLong(ProductionChainAllocation.PlannedProcess::batches).sum());
        assertEquals(0, selected.next().allocate("grain", 1, 1000, Set.of()).quantity(),
                "both deadlines consume the same thirty grain, rather than independent budgets");
    }

    @Test void anUnseededRecipeCycleNeedsNoSolverAndPreservesAnAlreadyUsefulPlan() {
        var bake = new SupplyPlanner.Process("bake", "bread", 1, Map.of("grain", 1), 0, Map.of(), 0, 1, 1, 1);
        var a = new SupplyPlanner.Process("a", "a", 1, Map.of("b", 1), 0, Map.of(), 0, 1, 1, 10);
        var b = new SupplyPlanner.Process("b", "b", 1, Map.of("a", 1), 0, Map.of(), 0, 1, 1, 10);
        var stock = Map.of("bread", 0L, "grain", 1L, "a", 0L, "b", 0L);
        var original = new ProductionChainAllocation(List.of(bake, a, b), stock, Map.of(), Map.of(), Map.of(), stock);
        var useful = original.allocate("bread", 1, 10, Set.of("bake")).next();
        var continuation = new ProductionPlanningContinuation();
        var absent = continuation.advance(() -> useful.allocate("a", 10, Long.MAX_VALUE, Set.of("a"))).orElseThrow();
        assertEquals(0, absent.quantity());
        assertTrue(absent.coverageOptimal(), "absence is proven, not an expired optimizer answer");
        assertSame(useful, absent.next(), "a rejected alternative preserves the accepted witness and obligations");
        assertEquals(0, continuation.progress().uniqueQueries(), "a materially disconnected branch must not occupy the optimizer");
        assertEquals(0, absent.next().allocate("bread", 1, 10, Set.of("bake")).quantity(),
                "rejecting an impossible branch must not release grain already promised to bread");
    }

    @Test void anUnboundedOutlookSaturatesImmediateFiniteCapacityBeforeArithmeticCanOverflow() {
        var single = new SupplyPlanner.Process("source", "ore", 1, Map.of(), 0, Map.of(), 0, 0, 1, 7);
        assertEquals(0, single.recipesAvailableBy(-1));
        assertEquals(1, single.recipesAvailableBy(0));
        assertEquals(7, single.recipesAvailableBy(Long.MAX_VALUE));
        var grouped = new SupplyPlanner.Process("source", "ore", 1, Map.of(), 0, Map.of(), 0, 0, 1, 7, 0, Map.of(), 3);
        assertEquals(3, grouped.recipesAvailableBy(0));
        assertEquals(6, grouped.recipesAvailableBy(1));
        assertEquals(7, grouped.recipesAvailableBy(2));
        assertEquals(7, grouped.recipesAvailableBy(Long.MAX_VALUE));
    }

    @Test void aYieldRetainsBothThePriorityWitnessAndAnEarlierUnknownAssessment() {
        var bake = new SupplyPlanner.Process("bake", "bread", 1, Map.of("grain", 1), 0, Map.of(), 0, 1, 1, 1);
        var stock = Map.of("bread", 0L, "grain", 1L);
        var basis = new ProductionChainAllocation.Basis(List.of(bake), stock, Map.of(), Map.of(), Map.of(), stock, Map.of());
        var goal = new ProductionChainAllocation.Goal("bread", 1, 10, Set.of("bake"), false);
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        var unknown = new java.util.concurrent.atomic.AtomicInteger();
        var learnedUnknown = new java.util.concurrent.atomic.AtomicInteger(-1);
        var preparedCount = new java.util.concurrent.atomic.AtomicInteger();
        ProductionPlanningContinuation.Preparation<ProductionChainAllocation.Basis> captured = () -> {
            preparedCount.incrementAndGet(); return basis;
        };
        java.util.function.Function<String, com.google.ortools.sat.CpSolver> expired = phase -> {
            calls.incrementAndGet(); unknown.incrementAndGet();
            var solver = new com.google.ortools.sat.CpSolver(); solver.getParameters().setMaxTimeInSeconds(0);
            return solver;
        };
        java.util.function.Function<String, com.google.ortools.sat.CpSolver> solved = phase -> {
            calls.incrementAndGet(); var solver = new com.google.ortools.sat.CpSolver();
            solver.getParameters().setNumSearchWorkers(1).setMaxTimeInSeconds(1); return solver;
        };
        var continuation = new ProductionPlanningContinuation();
        Optional<CpSatProductionPlanning.JointOutcome> result = Optional.empty();
        for (int visit = 0; visit < 16 && result.isEmpty(); visit++) {
            int before = calls.get();
            result = continuation.advance(() -> {
                var prepared = ProductionPlanningContinuation.prepared(captured);
                try {
                    CpSatProductionPlanning.optimize(prepared, List.of(),
                            List.of(new ProductionChainAllocation.Goal("bread", 1, 9, Set.of("bake"), false)), List.of(0), Map.of(), Map.of(), expired);
                    fail("an expired search cannot supply a production plan");
                } catch (ProductionPlanningIncomplete expected) { /* A yield is deliberately not swallowed here. */ }
                if (learnedUnknown.get() < 0) learnedUnknown.set(unknown.get());
                else assertEquals(learnedUnknown.get(), unknown.get(), "completed UNKNOWN is not recalculated during replay");
                return CpSatProductionPlanning.optimize(prepared, List.of(), List.of(goal), List.of(0), Map.of(), Map.of(), solved);
            });
            assertTrue(calls.get() - before <= 1, "a continuation visit cannot run several native searches");
        }
        assertEquals(1, result.orElseThrow().quantities().get("bread"));
        assertEquals(Map.of("grain", 1L), result.orElseThrow().outcome().planned().getFirst().inputs());
        assertEquals(learnedUnknown.get(), unknown.get(), "UNKNOWN remains cached through useful result completion");
        assertTrue(continuation.progress().visits() > 1, "the check must cross real optimizer yields");
        assertEquals(1, preparedCount.get(), "replaying completed assessments must not rebuild captured source facts");
        assertSame(basis, new ProductionPlanningContinuation().advance(() -> ProductionPlanningContinuation.prepared(captured)).orElseThrow());
        assertEquals(2, preparedCount.get(), "another invocation owns fresh preparation even for the same input object");
    }

    @Test void aLaterUnfinishedPriorityCannotDiscardAlreadyBackedFood() {
        var bake = new SupplyPlanner.Process("bake", "bread", 1, Map.of("grain", 1), 0, Map.of(), 0, 1, 1, 1);
        var forge = new SupplyPlanner.Process("forge", "tool", 1, Map.of("metal", 1), 0, Map.of(), 0, 1, 1, 1);
        var stock = Map.of("bread", 0L, "tool", 0L, "grain", 1L, "metal", 1L);
        var basis = new ProductionChainAllocation.Basis(List.of(bake, forge), stock, Map.of(), Map.of(), Map.of(),
                Map.of("bread", 1L, "tool", 1L, "grain", 1L, "metal", 1L), Map.of());
        var goals = List.of(new ProductionChainAllocation.Goal("bread", 1, 10, Set.of("bake"), false),
                new ProductionChainAllocation.Goal("tool", 1, 10, Set.of("forge"), false));
        java.util.function.Function<String, com.google.ortools.sat.CpSolver> bounded = phase -> {
            var solver = new com.google.ortools.sat.CpSolver();
            // Zero is an intentional deterministic expiration, not a timing race.
            solver.getParameters().setNumSearchWorkers(1).setMaxTimeInSeconds(phase.equals("priority:0") ? 1 : 0);
            return solver;
        };
        var result = CpSatProductionPlanning.optimize(basis, List.of(), goals, List.of(0, 1), Map.of(), Map.of(), bounded);
        assertEquals(1, result.quantities().get("bread"));
        assertFalse(result.outcome().coverageOptimal(), "the lower-priority zero is not a shortage proof");
        assertTrue(result.outcome().planned().stream().anyMatch(step -> step.process().equals("bake")
                && step.batches() == 1 && step.inputs().equals(Map.of("grain", 1L))));
        assertThrows(ProductionPlanningIncomplete.class, () -> CpSatProductionPlanning.optimize(basis,
                List.of(), goals, List.of(1, 2), Map.of(), Map.of(), bounded), "no earlier witness means no invented plan");
    }
    @Test void cumulativeToolAndReleaseBoundariesDoNotInterpolateAcrossAPlateau() {
        var wear = List.of(new FiniteProductionCapacity.Limit(1, 4), new FiniteProductionCapacity.Limit(4, 8),
                new FiniteProductionCapacity.Limit(5, 9), new FiniteProductionCapacity.Limit(6, 10),
                new FiniteProductionCapacity.Limit(7, 11));
        var releases = List.of(new SupplyPlanner.OutputRelease(5, 1), new SupplyPlanner.OutputRelease(10, 4),
                new SupplyPlanner.OutputRelease(11, 5), new SupplyPlanner.OutputRelease(12, 6), new SupplyPlanner.OutputRelease(13, 7));
        // The second operation pays for a whole shared approach; later pieces
        // cost one extra unit each. These are exact owner-declared steps.
        for (var example : List.of(new long[]{3, 13, 0}, new long[]{4, 13, 1}, new long[]{7, 13, 1},
                new long[]{8, 13, 4}, new long[]{9, 13, 5}, new long[]{10, 13, 6},
                new long[]{11, 13, 7}, new long[]{11, 9, 1}, new long[]{11, 10, 4})) {
            var finite = new FiniteProductionCapacity(Map.of("pick", example[0]), wear);
            var source = new SupplyPlanner.Process("mine", "ore", 1, Map.of(), 0, Map.of(), 0, 5, 1, 7,
                    0, Map.of(), 1, releases, Optional.of(finite));
            var plan = new ProductionChainAllocation(List.of(source), Map.of("ore", 0L),
                    Map.of(), Map.of(), Map.of(), Map.of("ore", 1L));
            assertEquals(example[2], plan.allocate("ore", 7, example[1], Set.of("mine")).quantity(),
                    "wear=" + example[0] + ", deadline=" + example[1]);
        }
    }
    @Test void aSpecialistCanBeReleasedFromAnEarlierJobWithoutCountingEitherWorkerTwice() {
        var field = new SupplyPlanner.Process("harvest", "grain", 1, Map.of(), 0, Map.of(), 0, 1, 1, 2, 10,
                Map.of("a-baker", 10L, "b-farmer", 10L));
        var oven = new SupplyPlanner.Process("bake", "bread", 1, Map.of("grain", 1), 0, Map.of(), 0, 1, 1, 2, 10,
                Map.of("a-baker", 10L));
        var plan = new ProductionChainAllocation(List.of(field, oven), Map.of("grain", 0L, "bread", 0L),
                Map.of(), field.labourCapacity(), Map.of(), Map.of("grain", 1L, "bread", 1L));
        var bread = plan.allocate("bread", 2, 100, Set.of("bake"));
        assertEquals(1, bread.quantity());
        assertEquals(0, bread.next().allocate("grain", 1, 100, Set.of("harvest")).quantity());
    }
    @Test void anEarlyExportDoesNotWaitForAnUnrelatedLaterHarvestOfTheSameCrop() {
        var late = new SupplyPlanner.Process("late", "grain", 1, Map.of(), 0, Map.of(), 0, 100, 100, 1);
        var early = new SupplyPlanner.Process("early", "grain", 2, Map.of(), 0, Map.of(), 0, 5, 5, 1);
        var domestic = new ProductionChainAllocation(List.of(late, early), Map.of("grain", 0L),
                Map.of("late", 1L), Map.of(), Map.of(), Map.of("grain", 1L));
        var lot = domestic.allocateNewOutput("grain", 1, 10, Set.of("early", "late"));
        assertEquals(1, lot.quantity());
        assertEquals(5, domestic.sourceReleaseTick("grain", lot, 10));
        var remainder = lot.next().allocateNewOutput("grain", 1, 20, Set.of("early", "late"));
        assertEquals(1, remainder.quantity());
        assertEquals(5, lot.next().sourceReleaseTick("grain", remainder, 20), "both units are released by the same early batch");
    }

    @Test void assembledExportCanLeaveOnceItsLastInputArrivesAndWorkFinishes() {
        var boards = new SupplyPlanner.Process("saw", "boards", 8, Map.of("logs", 2), 0, Map.of(), 0, 10, 10, 1);
        var source = new ProductionChainAllocation(List.of(boards), Map.of("boards", 7L, "logs", 1L),
                Map.of(), Map.of(), Map.of(), Map.of("boards", 1L, "logs", 1L))
                .withArrivals(Map.of("logs", List.of(new SupplyPlanner.Arrival(1, 50)),
                        "boards", List.of(new SupplyPlanner.Arrival(10, 1))));
        var allowed = Set.of("saw");
        var lot = source.allocateNewOutput("boards", 8, 500, allowed);
        var dated = source.dateNewOutput("boards", lot, 500, allowed);
        assertEquals(8, dated.lot().quantity());
        assertEquals(60, dated.afterTicks());
        assertEquals(0, dated.lot().next().allocateNewOutput("boards", 1, 500, allowed).quantity());
        assertEquals(17, dated.lot().next().allocate("boards", 17, 1, Set.of()).quantity());
    }

    @Test void machineCalendarIsSharedByRecipesAndIndependentFromTheNumberOfWorkers() {
        var bake = new SupplyPlanner.Process("bake", "bread", 1, Map.of("wheat", 3), 0, Map.of(), 0, 10, 10, 100, 10, Map.of("crew", 10000L));
        var alternative = new SupplyPlanner.Process("cake", "cake", 1, Map.of("wheat", 1), 0, Map.of(), 0, 10, 10, 100, 10, Map.of("crew", 10000L));
        var second = new SupplyPlanner.Process("second", "bread", 1, Map.of("wheat", 3), 0, Map.of(), 0, 10, 10, 100, 10, Map.of("crew", 10000L));
        var stock = Map.of("bread", 0L, "cake", 0L, "wheat", 90L);
        var firstScope = new ProductionChainAllocation.ProcessStock("oven:one", Map.of(), Map.of(), 0, 20);
        var otherScope = new ProductionChainAllocation.ProcessStock("oven:two", Map.of(), Map.of(), 0, 20);
        var planner = new ProductionChainAllocation(List.of(bake, alternative, second), stock, Map.of(), Map.of("crew", 10000L), Map.of(),
                Map.of("bread", 1L, "cake", 1L, "wheat", 1L), Map.of(bake.id(), firstScope, alternative.id(), firstScope, second.id(), otherScope));
        var one = planner.allocate("bread", 10, Long.MAX_VALUE, Set.of(bake.id()));
        assertEquals(2, one.quantity(), "extra people cannot turn one oven into parallel machines");
        assertEquals(0, one.next().allocate("cake", 1, Long.MAX_VALUE, Set.of(alternative.id())).quantity());
        assertEquals(2, one.next().allocate("bread", 2, Long.MAX_VALUE, Set.of(second.id())).quantity());
        assertEquals(1, planner.allocate("cake", 1, Long.MAX_VALUE, Set.of(alternative.id())).quantity(), "a trial leaves the original calendar untouched");
    }
    @Test void aSecondRecipeInTheSameOperationDoesNotChargeMachineTimeTwice() {
        var batch = new SupplyPlanner.Process("batch", "bread", 1, Map.of("wheat", 1), 0, Map.of(), 0,
                10, 10, 100, 0, Map.of(), 2);
        var scope = new ProductionChainAllocation.ProcessStock("oven", Map.of(), Map.of(), 0, 10);
        var planner = new ProductionChainAllocation(List.of(batch), Map.of("bread", 0L, "wheat", 3L), Map.of(), Map.of(), Map.of(),
                Map.of("bread", 1L, "wheat", 1L), Map.of(batch.id(), scope));
        var first = planner.allocate("bread", 1, Long.MAX_VALUE, Set.of(batch.id())); assertEquals(1, first.quantity());
        var second = first.next().allocate("bread", 1, Long.MAX_VALUE, Set.of(batch.id())); assertEquals(1, second.quantity());
        assertEquals(0, second.next().allocate("bread", 1, Long.MAX_VALUE, Set.of(batch.id())).quantity());
    }
    @Test void downstreamDemandIncludesFuelAndTransitiveIngredientsWithoutInventingUnrelatedUse() {
        var oven = new SupplyPlanner.Process("oven", "food", 1, Map.of("grain", 2), 1, Map.of("fuel", 10L), 0, 5, 1, 20, 3);
        var mill = new SupplyPlanner.Process("mill", "grain", 2, Map.of("crop", 1), 0, Map.of(), 0, 5, 1, 20, 3);
        var processes = List.of(oven, mill);
        assertEquals(Set.of("crop", "grain", "food"), ProductionReachability.consumers(processes, "crop"));
        assertEquals(Set.of("fuel", "food"), ProductionReachability.consumers(processes, "fuel"));
        assertEquals(Set.of("metal"), ProductionReachability.consumers(processes, "metal"));
    }

    @Test void exactWearIsSharedBetweenProductsAndAFailedDownstreamBranchReturnsIt() {
        var finite = new FiniteProductionCapacity(Map.of("hoe:one", 1L), List.of(new FiniteProductionCapacity.Limit(1, 1)));
        var wheat = new SupplyPlanner.Process("wheat-field", "wheat", 1, Map.of(), 0, Map.of(), 0, 1, 1, 1, 0,
                Map.of(), 1, List.of(), Optional.of(finite));
        var cotton = new SupplyPlanner.Process("cotton-field", "cotton", 1, Map.of(), 0, Map.of(), 0, 1, 1, 1, 0,
                Map.of(), 1, List.of(), Optional.of(finite));
        var bread = new SupplyPlanner.Process("oven", "bread", 1, Map.of("wheat", 1, "fuel", 1), 0, Map.of(), 0, 1, 1, 1);
        var processes = List.of(wheat, cotton, bread);
        var quantities = Map.of("wheat", 0L, "cotton", 0L, "bread", 0L, "fuel", 0L);
        var values = Map.of("wheat", 1L, "cotton", 1L, "bread", 1L, "fuel", 1L);
        var original = new ProductionChainAllocation(processes, quantities, Map.of(), Map.of(), Map.of(), values);
        var failed = original.allocate("bread", 1, 10, Set.of("oven"));
        assertEquals(0, failed.quantity());
        var first = failed.next().allocate("wheat", 1, 10, Set.of("wheat-field")); assertEquals(1, first.quantity());
        assertEquals(0, first.next().allocate("cotton", 1, 10, Set.of("cotton-field")).quantity(), "the same exact hoe cannot harvest twice");
        assertEquals(1, original.allocate("cotton", 1, 10, Set.of("cotton-field")).quantity(), "a rejected branch leaves no wear debt");
        var policy = new SupplyPolicy(1000, 1, 1, 10, 100, false);
        var stock = new SupplyPlanner.Stock(0, 0, 0, 1, 0, 0, 1, policy);
        var plan = new SupplyPlanner().plan(Map.of("wheat", stock, "cotton", stock), List.of(wheat, cotton));
        assertEquals(1L, plan.backedRecipes().values().stream().mapToLong(Long::longValue).sum(), "supply and chain advice share the finite constraint");
    }

    @Test void simultaneousHarvestsKeepPartialWearForAnotherCrop() {
        var source = new RenewableWorkForecast.Source(1, 0, 1, 0, 100, 1, true, false, 0, 1);
        var forecast = new RenewableWorkForecast.Memo(1).forecast(List.of(source, source), 2, 100, 100, 10);
        assertEquals(List.of(new SupplyPlanner.OutputRelease(1, 2)), forecast.releases());
        var finite = new FiniteProductionCapacity(Map.of("hoe:a", 1L, "hoe:b", 1L), forecast.wear());
        var wheat = new SupplyPlanner.Process("wheat-field", "wheat", 1, Map.of(), 0, Map.of(), 0, 1, 1, 2, 0,
                Map.of(), 1, forecast.releases(), Optional.of(finite));
        var cotton = new SupplyPlanner.Process("cotton-field", "cotton", 1, Map.of(), 0, Map.of(), 0, 1, 1, 2, 0,
                Map.of(), 1, forecast.releases(), Optional.of(finite));
        var original = new ProductionChainAllocation(List.of(wheat, cotton), Map.of("wheat", 0L, "cotton", 0L),
                Map.of(), Map.of(), Map.of(), Map.of("wheat", 1L, "cotton", 1L));
        var first = original.allocate("wheat", 1, 10, Set.of("wheat-field")); assertEquals(1, first.quantity());
        var second = first.next().allocate("cotton", 1, 10, Set.of("cotton-field")); assertEquals(1, second.quantity());
        assertEquals(0, second.next().allocate("wheat", 1, 10, Set.of("wheat-field")).quantity());
    }
    @Test void jointlyReplansEarlierFuelChoiceToLeaveTheOnlyToolMaterialAvailable() {
        var bake = new SupplyPlanner.Process("bake", "bread", 1, Map.of(), 10, Map.of("wood", 10L, "coal", 10L), 0, 1, 1, 1);
        var tool = new SupplyPlanner.Process("tool", "tool", 1, Map.of("wood", 1), 0, Map.of(), 0, 1, 1, 1);
        var stock = Map.of("bread", 0L, "tool", 0L, "wood", 1L, "coal", 1L);
        var planner = new ProductionChainAllocation(List.of(bake, tool), stock, Map.of(), Map.of(), Map.of(),
                Map.of("bread", 1L, "tool", 1L, "wood", 1L, "coal", 20L));
        var food = planner.allocate("bread", 1, 10, Set.of("bake"));
        assertEquals(1, food.quantity());
        var together = food.next().allocate("tool", 1, 10, Set.of("tool"));
        assertEquals(1, together.quantity(), "the earlier hypothetical fuel may change without losing the bread");
        assertEquals(1L, together.next().plannedProcesses().stream().filter(p -> p.process().equals("bake")).findFirst().orElseThrow().fuels().get("coal"));
        assertEquals(0, together.next().allocate("wood", 1, 10, Set.of()).quantity());
    }
    @Test void combinesPartialFuelStocksToCompleteOneUsefulBatch() {
        var bake = new SupplyPlanner.Process("bake", "bread", 1, Map.of(), 10, Map.of("wood", 4L, "coal", 6L), 0, 1, 1, 1);
        var planner = new ProductionChainAllocation(List.of(bake), Map.of("bread", 0L, "wood", 1L, "coal", 1L), Map.of(), Map.of(), Map.of(),
                Map.of("bread", 1L, "wood", 1L, "coal", 1L));
        var food = planner.allocate("bread", 1, 10, Set.of("bake"));
        assertEquals(1, food.quantity());
        assertEquals(Map.of("wood", 1L, "coal", 1L), food.next().plannedProcesses().getFirst().fuels());
    }
    @Test void circularFuelConversionCannotInventItsOwnStartingStock() {
        var boards = new SupplyPlanner.Process("boards", "boards", 2, Map.of("logs", 1), 0, Map.of(), 0, 1, 1, 10);
        var logs = new SupplyPlanner.Process("logs", "logs", 1, Map.of("boards", 1), 0, Map.of(), 0, 1, 1, 10);
        var planner = new ProductionChainAllocation(List.of(boards, logs), Map.of("boards", 0L, "logs", 0L), Map.of(), Map.of(), Map.of(), Map.of("boards", 1L, "logs", 1L));
        assertEquals(0, planner.allocate("boards", 1, 100, Set.of("boards")).quantity());
    }

    @Test void aPublishedEarlyExportCannotBePostponedToFreeLabourForAnotherRoot() {
        var early = new SupplyPlanner.Process("early", "boards", 1, Map.of(), 0, Map.of(), 0, 1, 1, 1, 1, Map.of("worker", 2L));
        var late = new SupplyPlanner.Process("late", "boards", 1, Map.of(), 0, Map.of(), 0, 80, 1, 1);
        var other = new SupplyPlanner.Process("other", "ore", 1, Map.of(), 0, Map.of(), 0, 1, 1, 1, 2, Map.of("worker", 2L));
        var planner = new ProductionChainAllocation(List.of(early, late, other), Map.of("boards", 0L, "ore", 0L), Map.of(), Map.of("worker", 2L), Map.of(), Map.of("boards", 1L, "ore", 1L));
        var export = planner.allocateNewOutput("boards", 1, 100, Set.of("early", "late"));
        assertEquals(1, planner.sourceReleaseTick("boards", export, 100));
        assertEquals(0, export.next().allocate("ore", 1, 100, Set.of("other")).quantity(), "a quoted early delivery remains a real temporal constraint");
    }
    @Test void laterAllocationCannotCountTheSameExistingExportStockAgainAfterReoptimization() {
        var make = new SupplyPlanner.Process("make", "boards", 1, Map.of(), 0, Map.of(), 0, 1, 1, 1);
        var planner = new ProductionChainAllocation(List.of(make), Map.of("boards", 1L), Map.of(), Map.of(), Map.of(), Map.of("boards", 1L));
        var first = planner.allocate("boards", 1, 100, Set.of("make")); assertEquals(1, first.existingStock());
        var second = first.next().allocate("boards", 1, 100, Set.of("make"));
        assertEquals(1, second.quantity()); assertEquals(0, second.existingStock());
        assertEquals(Map.of("boards", 1L), second.next().additionalProduction());
    }

    @Test void separatelyCapturedEqualLargeToolCapacitiesAreOneSharedNumericBudget() {
        var a = new FiniteProductionCapacity(Map.of("tool", Long.valueOf("10000")), List.of(new FiniteProductionCapacity.Limit(1, 6000)));
        var b = new FiniteProductionCapacity(Map.of("tool", Long.valueOf("10000")), List.of(new FiniteProductionCapacity.Limit(1, 6000)));
        var first = new SupplyPlanner.Process("first", "a", 1, Map.of(), 0, Map.of(), 0, 1, 1, 1, 0, Map.of(), 1, List.of(), Optional.of(a));
        var second = new SupplyPlanner.Process("second", "b", 1, Map.of(), 0, Map.of(), 0, 1, 1, 1, 0, Map.of(), 1, List.of(), Optional.of(b));
        var planner = new ProductionChainAllocation(List.of(first, second), Map.of("a", 0L, "b", 0L), Map.of(), Map.of(), Map.of(), Map.of("a", 1L, "b", 1L));
        var selected = planner.allocate("a", 1, 10, Set.of("first")); assertEquals(1, selected.quantity());
        assertEquals(0, selected.next().allocate("b", 1, 10, Set.of("second")).quantity());
    }

    private static ProductionChainAllocation allocation(long labour, long fuel) {
        var field = new SupplyPlanner.Process("field", "grain", 2, Map.of(), 0, Map.of(), 0, 10, 1, 20, 2, Map.of("person", labour));
        var oven = new SupplyPlanner.Process("oven", "food", 1, Map.of("grain", 2), 1, Map.of("fuel", 10L), 0,
                5, 1, 20, 3, Map.of("person", labour));
        return new ProductionChainAllocation(List.of(field, oven), Map.of("grain", 0L, "food", 0L, "fuel", fuel),
                Map.of(), Map.of("person", labour), Map.of(), Map.of("grain", 1L, "food", 5L, "fuel", 1L));
    }
    @Test void finalProductPullsItsRealUpstreamChainWithoutBuyingInputsOrDuplicatingLabour() {
        var original = allocation(25, 1);
        var selected = original.allocate("food", 10, 100, Set.of("oven"));
        assertEquals(5, selected.quantity()); assertEquals(0, selected.existingStock());
        assertEquals(Map.of("grain", 10L, "food", 5L), selected.next().additionalProduction());
        assertEquals(Map.of(), original.additionalProduction(), "advice never mutates its predecessor");
        assertEquals(0, selected.next().allocate("grain", 1, 100, Set.of("field")).quantity(), "same resident's labour is not reused");
    }
    @Test void datedCargoCanFeedADeadlineButCannotBeSoldAsNewProduction() {
        var original = allocation(25, 0).withArrivals(Map.of("fuel", List.of(new SupplyPlanner.Arrival(1, 20))));
        assertEquals(0, original.allocate("food", 1, 20, Set.of("oven")).quantity());
        assertEquals(0, original.allocateNewOutput("fuel", 1, 100, Set.of()).quantity());
        var food = original.allocate("food", 5, 100, Set.of("oven"));
        assertEquals(5, food.quantity());
        assertEquals(0, food.next().allocate("fuel", 1, 100, Set.of()).quantity());
    }
    @Test void missingFuelOrLateHarvestCannotCreateOutputAndFailureConsumesNothing() {
        assertEquals(0, allocation(25, 0).allocate("food", 10, 100, Set.of("oven")).quantity());
        var original = allocation(25, 1);
        var blocked = original.allocate("food", 5, 14, Set.of("oven"));
        assertEquals(0, blocked.quantity()); assertSame(original, blocked.next());
        assertEquals(5, blocked.next().allocate("food", 5, 100, Set.of("oven")).quantity());
        var futureSurplus = original.allocate("grain", 1, 100, Set.of("field")).next();
        assertEquals(0, futureSurplus.allocate("grain", 1, 9, Set.of("field")).quantity(),
                "the spare unit of a future two-unit batch is not stock available before harvest");
        assertEquals(1, futureSurplus.allocate("grain", 1, 100, Set.of("field")).quantity());
    }
    @Test void workplaceStockIsSharedByAlternativesButNeverByOtherWorkplaces() {
        var a = new SupplyPlanner.Process("bake:a", "bread", 1, Map.of("wheat", 3), 1, Map.of("coal", 10L), 0, 1, 1, 20);
        var b = new SupplyPlanner.Process("bake:b", "bread", 1, Map.of("wheat", 3), 1, Map.of("coal", 10L), 0, 1, 1, 20);
        var other = new SupplyPlanner.Process("other:a", "other", 1, Map.of("wheat", 3), 0, Map.of(), 0, 1, 1, 20);
        var stock = Map.of("bread", 0L, "other", 0L, "wheat", 0L, "coal", 0L);
        var scopeA = new ProductionChainAllocation.ProcessStock("a", Map.of("wheat", 3L), Map.of("coal", 1L), 0);
        var scopeB = new ProductionChainAllocation.ProcessStock("b", Map.of("wheat", 3L), Map.of("coal", 1L), 0);
        var original = new ProductionChainAllocation(List.of(a, b, other), stock, Map.of(), Map.of(), Map.of(),
                Map.of("bread", 1L, "other", 1L, "wheat", 1L, "coal", 1L), Map.of(a.id(), scopeA, b.id(), scopeB, other.id(), scopeA));
        var selected = original.allocate("bread", 2, 100, Set.of(a.id(), b.id()));
        assertEquals(2, selected.quantity());
        var policy = new SupplyPolicy(1000, 1, 1, 10, 100, false);
        var empty = new SupplyPlanner.Stock(0, 0, 0, 0, 0, 0, 1, policy);
        var facts = Map.of("wheat", empty, "coal", empty, "bread", new SupplyPlanner.Stock(0, 0, 0, 2, 0, 0, 1, policy));
        var described = SupplyPlanner.describeSelected(facts, List.of(a, b, other), selected.next(), Set.of(), List.of(), Map.of());
        assertEquals(0, described.demands().get("wheat").purchase(), "local station input is not a second warehouse shortage");
        assertEquals(0, described.demands().get("wheat").protectedInput());
        assertEquals(0, described.demands().get("coal").purchase(), "station-local fuel is already accounted for");
        var recorded = withAllocationWitness(() -> original.allocate("bread", 2, 100, Set.of(a.id(), b.id())));
        assertTrue(recorded.next().footprint().isPresent(), "exercise actual enabled JFR witness capture");
        assertEquals(described, SupplyPlanner.describeSelected(facts, List.of(a, b, other), recorded.next(), Set.of(), List.of(), Map.of()),
                "recording a planning witness cannot change executable supply demand");
        assertEquals(0, selected.next().allocate("other", 1, 100, Set.of(other.id())).quantity());
        var wrong = new ProductionChainAllocation(List.of(a, b), stock, Map.of(), Map.of(), Map.of(),
                Map.of("bread", 1L, "other", 1L, "wheat", 1L, "coal", 1L), Map.of(a.id(),
                        new ProductionChainAllocation.ProcessStock("a", Map.of("wheat", 6L), Map.of(), 0), b.id(),
                        new ProductionChainAllocation.ProcessStock("b", Map.of(), Map.of("coal", 2L), 0)));
        assertEquals(0, wrong.allocate("bread", 2, 100, Set.of(a.id(), b.id())).quantity(), "fuel at b cannot power a");
        assertEquals(2, original.allocate("bread", 2, 100, Set.of(a.id(), b.id())).quantity(), "trials leave their predecessor untouched");
    }

}
