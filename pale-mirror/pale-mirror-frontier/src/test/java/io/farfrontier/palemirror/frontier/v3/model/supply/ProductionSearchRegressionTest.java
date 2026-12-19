package io.farfrontier.palemirror.frontier.v3.model.supply;

import static io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import org.junit.jupiter.api.Test;

class ProductionSearchRegressionTest {
    private static Basis basis(List<SupplyPlanner.Process> processes, Map<String, Long> stock) {
        var prices = new TreeMap<String, Long>();
        stock.keySet().forEach(item -> prices.put(item, 1L));
        return new Basis(processes, stock, Map.of(), Map.of(), Map.of(), prices, Map.of());
    }

    private static BatchProductionPlanning.Query query(Basis basis, long quantity, long deadline,
            Set<String> allowed, Map<String, List<SupplyPlanner.Arrival>> arrivals) {
        return new BatchProductionPlanning.Query(basis, List.of(),
                List.of(new Goal("food", quantity, deadline, allowed, false)), List.of(0),
                arrivals, Map.of(), false);
    }

    private static ProductionPortfolioChoice.Alternative alternative(BatchProductionPlanning.Query query) {
        var b = query.basis();
        var plan = new ProductionChainAllocation(b.processes(), b.stock(), b.used(), b.labour(),
                b.heat(), b.prices(), b.local()).withArrivals(query.arrivals()).costing(new Costing(1, Map.of()));
        var goal = query.requests().getFirst();
        var services = Map.of("food", goal.quantity());
        return new ProductionPortfolioChoice.Alternative(plan.requiredPortfolio(
                List.of(new Request("food", goal.quantity(), goal.deadline(), goal.allowed(), 0)), List.of()),
                Map.of(), services, 0, services, List.of());
    }

    @Test
    void nonMonotoneNestedBatchesKeepTheFullFeasibleWitness() {
        var fast = new SupplyPlanner.Process("fast", "a", 1, Map.of("y", 2, "z", 1), 0, Map.of(), 0, 1, 1, 4);
        var slow = new SupplyPlanner.Process("slow", "a", 1, Map.of(), 0, Map.of(), 0, 2, 2, 4, 0, Map.of(), 4);
        var finish = new SupplyPlanner.Process("finish", "food", 1, Map.of("a", 1, "y", 1), 0, Map.of(), 0, 1, 1, 4);
        for (var processes : List.of(List.of(fast, slow, finish), List.of(finish, slow, fast))) {
            var q = query(basis(processes, Map.of("a", 0L, "food", 0L, "y", 4L, "z", 0L)),
                    4, 10, Set.of("finish"), Map.of("z", List.of(new SupplyPlanner.Arrival(4, 6))));
            for (long count : List.of(2L, 6L)) {
                var direct = new BatchProductionSchedule(q.basis(), q.arrivals(), Map.of(), new BatchProductionPlanning.Budget(12000), 0);
                assertFalse(direct.produce(finish, count, 10, Set.of("food")));
            }
            var intermediate = query(q.basis(), 6, 10, Set.of("finish"), q.arrivals());
            assertEquals(4L, BatchProductionPlanning.calculate(intermediate, 12000).quantities().get("food"));
            var selected = BatchProductionPlanning.calculate(q, 12000);
            assertEquals(4L, selected.quantities().get("food"));
            assertTrue(selected.outcome().materialWitness().isPresent());
            assertTrue(selected.outcome().releases().stream().allMatch(r -> r.releasedAt() <= 10));
            var portfolio = ProductionPortfolioChoice.optimize(alternative(q), Map.of("food", 100L));
            assertEquals(4L, portfolio.alternatives().getFirst().allocation().quantities().get("food"));
        }
    }

    @Test
    void ordinaryAlternativeCannotConsumeAwayTheFirstRootsUsefulOutput() {
        var fast = new SupplyPlanner.Process("fast", "food", 1, Map.of("grain", 2), 0, Map.of(), 0, 1, 1, 4);
        var slow = new SupplyPlanner.Process("slow", "food", 1, Map.of("grain", 1), 0, Map.of(), 0, 2, 2, 4);
        for (var allowed : List.of(Set.of("slow"), Set.of("fast", "slow"))) {
            var q = query(basis(List.of(fast, slow), Map.of("grain", 4L, "food", 0L)), 4, 100, allowed, Map.of());
            var selected = BatchProductionPlanning.calculate(q, 12000);
            assertEquals(4L, selected.quantities().get("food"));
            assertEquals(4L, selected.outcome().materialWitness().orElseThrow().balance().stockDraw().get("grain"));
        }
        var urgent = query(basis(List.of(fast, slow), Map.of("grain", 4L, "food", 0L)), 2, 1,
                Set.of("fast", "slow"), Map.of());
        assertEquals(1L, BatchProductionPlanning.calculate(urgent, 12000).quantities().get("food"));
    }

    @Test
    void irrelevantInventoryCannotDisplaceSixteenUnitsWithinTheSameBudget() {
        for (int extra : List.of(0, 100, 150, 200)) for (long target : List.of(40L, 446L)) {
            var stock = new TreeMap<>(Map.of("grain", 10000L, "food", 0L));
            for (int i = 0; i < extra; i++) stock.put("other-" + i, 1L);
            var producers = new ArrayList<SupplyPlanner.Process>();
            for (int i = 0; i < 4; i++) producers.add(new SupplyPlanner.Process("p" + i, "food", 1,
                    Map.of("grain", 1), 0, Map.of(), 0, 1, 1, 4));
            var allowed = new TreeSet<String>();
            producers.forEach(p -> allowed.add(p.id()));
            var q = query(basis(producers, stock), target, 100, allowed, Map.of());
            var selected = BatchProductionPlanning.calculate(q, 12000);
            assertEquals(16L, selected.quantities().get("food"), "extra=" + extra + ",target=" + target);
            assertTrue(selected.outcome().workUnits() <= 12000);
            assertEquals(16L, ProductionPortfolioChoice.optimize(alternative(q), Map.of("food", 100L))
                    .alternatives().getFirst().allocation().quantities().get("food"));
        }
    }

    @Test
    void smallCompletedProblemsAgreeWithIndependentEnumerationOfBothTechnologies() {
        for (int grain = 0; grain <= 5; grain++) for (int deadline = 1; deadline <= 6; deadline++) {
            long expected = 0, cheapest = Long.MAX_VALUE;
            // Exact independent enumeration of two bounded machine counts, not the planner's probes.
            for (int fast = 0; fast <= 4; fast++) for (int slow = 0; slow <= 4; slow++) {
                long cost = fast * 2L + slow;
                if (cost > grain || fast > deadline || slow * 2 > deadline || fast + slow > 6) continue;
                if (fast + slow > expected) { expected = fast + slow; cheapest = cost; }
                else if (fast + slow == expected) cheapest = Math.min(cheapest, cost);
            }
            var a = new SupplyPlanner.Process("a", "food", 1, Map.of("grain", 2), 0, Map.of(), 0, 1, 1, 4);
            var b = new SupplyPlanner.Process("b", "food", 1, Map.of("grain", 1), 0, Map.of(), 0, 2, 2, 4);
            var q = query(basis(List.of(a, b), Map.of("grain", (long) grain, "food", 0L)), 6, deadline,
                    Set.of("a", "b"), Map.of());
            var selected = BatchProductionPlanning.calculate(q, 12000);
            assertEquals(expected, selected.quantities().get("food"), "grain=" + grain + ",deadline=" + deadline);
            assertEquals(cheapest, selected.outcome().monetaryCost(), "grain=" + grain + ",deadline=" + deadline);
        }
    }

    @Test
    void aRetainedSearchImprovesAfterPublicationWithoutRebuildingItsEarlierWork() {
        var p = new SupplyPlanner.Process("p", "food", 1, Map.of("grain", 1), 0, Map.of(), 0, 1, 1, 8);
        var q = query(basis(List.of(p), Map.of("food", 0L, "grain", 8L)), 8, 100, Set.of("p"), Map.of());
        var search = new BatchProductionPlanning.Search(q, 12000);
        BatchProductionPlanning.JointResult first = null;
        int firstWork = 0, advances = 0;
        while (!search.complete()) {
            search.advance();
            if (first == null && search.checkpoint().isPresent()
                    && search.checkpoint().orElseThrow().quantities().get("food") == 1) {
                first = search.checkpoint().orElseThrow();
                firstWork = first.outcome().workUnits();
            }
            assertTrue(++advances < 256);
        }
        assertNotNull(first);
        assertEquals(1L, first.quantities().get("food"));
        assertEquals(8L, search.result().quantities().get("food"));
        assertEquals(first.query(), search.result().query());
        assertTrue(search.result().outcome().workUnits() > firstWork);
        assertEquals(1L, first.outcome().materialWitness().orElseThrow().events().getFirst().output());
    }
    @Test
    void cancellationReleasesPendingSearchAndDoesNotPublishAnotherWitness() {
        var p = new SupplyPlanner.Process("p", "food", 1, Map.of("grain", 1), 0, Map.of(), 0, 1, 1, 8);
        var q = query(basis(List.of(p), Map.of("food", 0L, "grain", 8L)), 8, 100, Set.of("p"), Map.of());
        var scope = new ProductionPlanningContinuation();
        assertTrue(scope.advance(() -> BatchProductionPlanning.run(q)).isEmpty());
        scope.cancel();
        assertThrows(java.util.concurrent.CancellationException.class,
                () -> scope.advance(() -> BatchProductionPlanning.run(q)));
        assertEquals("CANCELLED", scope.progress().phase());
        // A distinct invocation owns its own cursor and can use the same immutable input.
        assertEquals(8L, BatchProductionPlanning.calculate(q, 12000).quantities().get("food"));
    }

    @Test
    void portfolioPublishesEarlyWorkAndThenAnImprovementWhileItsCursorIsPending() {
        var p = new SupplyPlanner.Process("p", "food", 1, Map.of("grain", 1), 0, Map.of(), 0, 1, 1, 8);
        var q = query(basis(List.of(p), Map.of("food", 0L, "grain", 8L)), 8, 100, Set.of("p"), Map.of());
        var a = alternative(q);
        a = new ProductionPortfolioChoice.Alternative(a.production(), a.serviceCredits(), a.serviceLimits(),
                a.cash(), a.essentialServices(), a.serviceDemands(), 0, 0,
                Map.of("food", new ProductionRequirement(1, 2)), Map.of());
        var calculation = new BatchPortfolioPlanning(new ProductionPortfolioChoice.Query(List.of(a), Map.of("food", 100L)));
        long last = 0;
        boolean earlyBeforeComplete = false, improvementBeforeComplete = false;
        int visits = 0;
        while (!calculation.complete()) {
            calculation.advance();
            var checkpoint = calculation.checkpoint();
            if (checkpoint.isPresent()) {
                var selected = checkpoint.orElseThrow().alternatives().getFirst().allocation();
                long n = selected.quantities().get("food");
                assertTrue(n >= last);
                if (n == 1 && !calculation.complete()) earlyBeforeComplete = true;
                if (earlyBeforeComplete && n > 1 && !calculation.complete()) {
                    improvementBeforeComplete = true;
                    assertTrue(selected.nearTerm().get("food") >= 1);
                }
                last = n;
            }
            assertTrue(++visits < 4096);
        }
        assertTrue(earlyBeforeComplete);
        assertTrue(improvementBeforeComplete);
        assertEquals(8L, calculation.result().alternatives().getFirst().allocation().quantities().get("food"));
    }

    @Test
    void cheapIntermediatePrefixIsCheckedBeforeLargeHorizonTrials() {
        var p = new SupplyPlanner.Process("p", "food", 1, Map.of("grain", 1), 0, Map.of(), 0, 1, 1, 1000);
        var q = query(basis(List.of(p), Map.of("food", 0L, "grain", 1000L)), 148, 3, Set.of("p"), Map.of());
        var selected = BatchProductionPlanning.calculate(q, 12000);
        assertEquals(3L, selected.quantities().get("food"));
        assertTrue(selected.outcome().releases().stream().allMatch(r -> r.releasedAt() <= 3));
    }

    @Test
    void smallIngredientConflictsAgreeWithAnIndependentDatedTwoGoalEnumeration() {
        for (int wood = 0; wood <= 2; wood++) for (int coal = 0; coal <= 1; coal++)
            for (int date = 1; date <= 2; date++) for (boolean reverse : List.of(false, true)) {
                int bestFood = 0, bestTool = 0;
                for (int a = 0; a <= 1; a++) for (int b = 0; b <= 1; b++) for (int tool = 0; tool <= 1; tool++) {
                    if (a + b > 1 || a + tool > wood || b > coal || b > 0 && date < 2) continue;
                    if (a + b > bestFood || a + b == bestFood && tool > bestTool) { bestFood = a + b; bestTool = tool; }
                }
                var a = new SupplyPlanner.Process("a", "food", 1, Map.of("grain", 1, "wood", 1), 0, Map.of(), 0, 1, 1, 1);
                var b = new SupplyPlanner.Process("b", "food", 1, Map.of("grain", 1, "coal", 1), 0, Map.of(), 0, 2, 2, 1);
                var tool = new SupplyPlanner.Process("tool", "tool", 1, Map.of("wood", 1), 0, Map.of(), 0, 1, 1, 1);
                var foodGoal = new Goal("food", 1, date, Set.of("a", "b"), false);
                var toolGoal = new Goal("tool", 1, 1, Set.of("tool"), false);
                var q = new BatchProductionPlanning.Query(basis(reverse ? List.of(tool, b, a) : List.of(a, b, tool),
                        Map.of("food", 0L, "tool", 0L, "grain", 1L, "wood", (long) wood, "coal", (long) coal)),
                        List.of(), reverse ? List.of(toolGoal, foodGoal) : List.of(foodGoal, toolGoal),
                        reverse ? List.of(1, 0) : List.of(0, 1), Map.of(), Map.of(), false);
                var selected = BatchProductionPlanning.calculate(q, 12000);
                assertEquals((long) bestFood, selected.quantities().get("food"));
                assertEquals((long) bestTool, selected.quantities().get("tool"));
                assertEquals(2L * bestFood + bestTool, selected.outcome().monetaryCost());
            }
    }

    @Test
    void truncatedHardGoalRepairIsUnknownEvenBeforeTheFirstWitness() {
        var producers = new ArrayList<SupplyPlanner.Process>();
        for (String input : List.of("wood", "coal", "ore")) producers.add(new SupplyPlanner.Process(input, "food", 1,
                Map.of(input, 1), 0, Map.of(), 0, 1, 1, 2));
        var b = basis(producers, Map.of("food", 0L, "wood", 1L, "coal", 0L, "ore", 0L));
        var q = new BatchProductionPlanning.Query(b,
                List.of(new Goal("food", 2, 10, Set.of("wood", "coal", "ore"), false)),
                List.of(new Goal("food", 1, 10, Set.of("wood", "coal", "ore"), false)),
                List.of(0), Map.of(), Map.of(), false);
        var failure = assertThrows(ProductionPlanningIncomplete.class, () -> BatchProductionPlanning.calculate(q, 12000));
        assertEquals(ProductionPlanningIncomplete.Reason.WORK_LIMIT, failure.reason());
    }

    @Test
    void itemBucketsRetainScopeDatesAndIdentityAfterFailedSpeculativeDraws() {
        var p = new SupplyPlanner.Process("p", "food", 1, Map.of("grain", 1), 10, Map.of("wood", 10L), 0, 1, 1, 2);
        var peer = new SupplyPlanner.Process("peer", "other", 1, Map.of(), 0, Map.of(), 0, 1, 1, 1);
        var b = new Basis(List.of(p, peer), Map.of("food", 0L, "other", 0L, "grain", 0L, "wood", 0L),
                Map.of(), Map.of(), Map.of(), Map.of("food", 1L, "other", 1L, "grain", 1L, "wood", 1L),
                Map.of("p", new ProcessStock("own", Map.of("grain", 1L), Map.of("wood", 1L), 0, 10),
                        "peer", new ProcessStock("foreign", Map.of("grain", 100L), Map.of("wood", 100L), 0, 10)));
        var original = new BatchProductionSchedule(b, Map.of(), Map.of(), new BatchProductionPlanning.Budget(12000), 0);
        var failed = new BatchProductionSchedule(original);
        failed.add(ProductionMaterialWitness.Origin.ARRIVAL, "grain", 1, 20, null, null);
        assertFalse(failed.root(new Goal("food", 2, 10, Set.of("p"), false), 2));
        assertEquals(0, original.available("grain", 100));
        assertTrue(original.root(new Goal("food", 1, 10, Set.of("p"), false), 1));
        var result = original.result(new Goal("food", 1, 10, Set.of("p"), false), Map.of("food", 1L), true, "index", false, 0);
        assertEquals(Map.of("grain", 1L, "wood", 1L), result.materialWitness().orElseThrow().balance().localDraw());
        assertTrue(result.materialWitness().orElseThrow().balance().stockDraw().isEmpty());
    }

    @Test
    void nestedAndEarlierProducerChoicesCanReleaseTheOnlyQualifiedWorker() {
        for (boolean accepted : List.of(false, true)) for (boolean reverse : List.of(false, true)) {
            var fast = new SupplyPlanner.Process("fast", "a", 1, Map.of(), 0, Map.of(), 0, 1, 1, 1, 1, Map.of("shared", 1L));
            var slow = new SupplyPlanner.Process("slow", "a", 1, Map.of(), 0, Map.of(), 0, 2, 2, 1, 1, Map.of("other", 1L));
            var finish = new SupplyPlanner.Process("finish", "food", 1, accepted ? Map.of() : Map.of("a", 1),
                    0, Map.of(), 0, 1, 1, 1, 1, Map.of("shared", 1L));
            for (long shared : List.of(0L, 1L)) {
                var b = new Basis(reverse ? List.of(finish, slow, fast) : List.of(fast, slow, finish),
                        Map.of("food", 0L, "a", 0L), Map.of(), Map.of("shared", shared, "other", 1L),
                        Map.of(), Map.of("food", 1L, "a", 1L), Map.of());
                var q = new BatchProductionPlanning.Query(b,
                        accepted ? List.of(new Goal("a", 1, 10, Set.of("fast", "slow"), false)) : List.of(),
                        List.of(new Goal("food", 1, 10, Set.of("finish"), false)), List.of(0), Map.of(), Map.of(), false);
                var selected = BatchProductionPlanning.calculate(q, 12000);
                assertEquals(shared, selected.quantities().get("food"));
                if (shared == 1) assertEquals(Set.of("slow", "finish"), selected.outcome().planned().stream()
                        .map(PlannedProcess::process).collect(java.util.stream.Collectors.toSet()));
            }
        }
    }

    @Test
    void localStationReplacementRetainsTheEarlierPromiseAndTheNewDeadline() {
        var fast = new SupplyPlanner.Process("fast", "a", 1, Map.of(), 0, Map.of(), 0, 1, 1, 1);
        var slow = new SupplyPlanner.Process("slow", "a", 1, Map.of(), 0, Map.of(), 0, 2, 2, 1);
        var finish = new SupplyPlanner.Process("finish", "food", 1, Map.of(), 0, Map.of(), 0, 1, 1, 1);
        var machine = new ProcessStock("shared", Map.of(), Map.of(), 0, 10);
        var other = new ProcessStock("other", Map.of(), Map.of(), 0, 10);
        var b = new Basis(List.of(fast, slow, finish), Map.of("food", 0L, "a", 0L), Map.of(), Map.of(), Map.of(),
                Map.of("food", 1L, "a", 1L), Map.of("fast", machine, "finish", machine, "slow", other));
        var q = new BatchProductionPlanning.Query(b, List.of(new Goal("a", 1, 10, Set.of("fast", "slow"), false)),
                List.of(new Goal("food", 1, 1, Set.of("finish"), false)), List.of(0), Map.of(), Map.of(), false);
        var result = BatchProductionPlanning.calculate(q, 12000);
        assertEquals(1L, result.quantities().get("food"));
        assertTrue(result.outcome().releases().stream().filter(r -> r.process().equals("finish")).allMatch(r -> r.releasedAt() <= 1));
        assertTrue(result.outcome().releases().stream().filter(r -> r.process().equals("slow")).allMatch(r -> r.releasedAt() <= 10));
        assertFalse(result.outcome().planned().stream().anyMatch(p -> p.process().equals("fast")));
    }

}
