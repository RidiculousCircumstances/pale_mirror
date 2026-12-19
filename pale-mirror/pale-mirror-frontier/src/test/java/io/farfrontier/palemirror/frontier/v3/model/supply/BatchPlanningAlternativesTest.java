package io.farfrontier.palemirror.frontier.v3.model.supply;

import static io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation.*;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.util.*;

class BatchPlanningAlternativesTest {
    private static List<SupplyPlanner.Process> producers(
            boolean fuel, boolean flip, long alternativeDuration) {
        String first = flip ? "coal" : "wood";
        String second = flip ? "wood" : "coal";
        return List.of(
                new SupplyPlanner.Process(
                        "a",
                        "product",
                        1,
                        fuel ? Map.of("grain", 3) : Map.of("grain", 3, first, 1),
                        fuel ? 10 : 0,
                        fuel ? Map.of(first, 10L) : Map.of(),
                        0,
                        1,
                        1,
                        1),
                new SupplyPlanner.Process(
                        "b",
                        "product",
                        1,
                        fuel ? Map.of("grain", 3) : Map.of("grain", 3, second, 1),
                        fuel ? 10 : 0,
                        fuel ? Map.of(second, 10L) : Map.of(),
                        0,
                        alternativeDuration,
                        1,
                        1),
                new SupplyPlanner.Process(
                        "tool", "tool", 1, Map.of("wood", 1), 0, Map.of(), 0, 1, 1, 1));
    }

    private static ProductionChainAllocation initial(
            List<SupplyPlanner.Process> processes, boolean reverse) {
        var stock = new LinkedHashMap<String, Long>();
        var entries =
                new ArrayList<>(
                        Map.of(
                                        "grain", 3L, "wood", 1L, "coal", 1L, "product", 0L, "tool",
                                        0L, "other", 0L)
                                .entrySet());
        entries.sort(Map.Entry.comparingByKey());
        if (reverse) Collections.reverse(entries);
        entries.forEach(e -> stock.put(e.getKey(), e.getValue()));
        return new ProductionChainAllocation(
                processes,
                stock,
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of(
                        "grain", 3L, "wood", 1L, "coal", 2L, "product", 1L, "tool", 1L, "other",
                        1L));
    }

    @Test
    void localProducerRepairPreservesBothRootsForFuelIngredientsAndInputPermutations() {
        for (boolean fuel : List.of(true, false))
            for (boolean flip : List.of(false, true))
                for (boolean productFirst : List.of(true, false))
                    for (boolean reverse : List.of(false, true)) {
                        var processes = new ArrayList<>(producers(fuel, flip, 1));
                        if (reverse) Collections.reverse(processes);
                        var plan = initial(processes, reverse);
                        for (boolean product : List.of(productFirst, !productFirst)) {
                            var selected =
                                    plan.allocate(
                                            product ? "product" : "tool",
                                            1,
                                            10,
                                            product ? Set.of("a", "b") : Set.of("tool"));
                            assertEquals(
                                    1,
                                    selected.quantity(),
                                    "fuel="
                                            + fuel
                                            + ",flip="
                                            + flip
                                            + ",productFirst="
                                            + productFirst
                                            + ",reverse="
                                            + reverse);
                            plan = selected.next();
                        }
                        var balance = plan.materialWitness().orElseThrow().balance();
                        assertEquals(3, balance.stockDraw().get("grain"));
                        assertEquals(1, balance.stockDraw().get("wood"));
                        assertEquals(1, balance.stockDraw().get("coal"));
                        assertEquals(2, plan.materialWitness().orElseThrow().events().size());
                    }
    }

    @Test
    void replacingAnEarlierProducerReplaysAndPreservesTheInterveningRoot() {
        var processes = new ArrayList<>(producers(false, false, 1));
        processes.add(
                new SupplyPlanner.Process("other", "other", 1, Map.of(), 0, Map.of(), 0, 1, 1, 1));
        var plan = initial(processes, false);
        plan = plan.allocate("product", 1, 10, Set.of("a", "b")).next();
        plan = plan.allocate("other", 1, 10, Set.of("other")).next();
        var selected = plan.allocate("tool", 1, 10, Set.of("tool"));
        assertEquals(1, selected.quantity());
        assertEquals(
                Set.of("b", "other", "tool"),
                selected.next().plannedProcesses().stream()
                        .map(PlannedProcess::process)
                        .collect(java.util.stream.Collectors.toSet()));
    }

    @Test
    void aLateAlternativeCannotReplaceAnEarlierPromiseOrEraseItsWitness() {
        var plan = initial(producers(false, false, 20), false);
        plan = plan.allocate("product", 1, 10, Set.of("a", "b")).next();
        var selected = plan.allocate("tool", 1, 30, Set.of("tool"));
        assertEquals(0, selected.quantity());
        assertEquals(
                1,
                selected.next().plannedProcesses().stream()
                        .filter(p -> p.process().equals("a"))
                        .mapToLong(PlannedProcess::batches)
                        .sum());
        assertTrue(
                selected.next().materialWitness().orElseThrow().events().stream()
                        .allMatch(e -> e.releasedAt() <= 10));
        assertEquals(
                1,
                selected.next().materialWitness().orElseThrow().balance().stockDraw().get("wood"));
    }

    @Test
    void processMinimaRemainOutsideTheRepairWindow() {
        var basis =
                new Basis(
                        producers(false, false, 1),
                        Map.of("grain", 3L, "wood", 1L, "coal", 1L, "product", 0L, "tool", 0L),
                        Map.of(),
                        Map.of(),
                        Map.of(),
                        Map.of("grain", 3L, "wood", 1L, "coal", 2L, "product", 1L, "tool", 1L),
                        Map.of());
        var query =
                new BatchProductionPlanning.Query(
                        basis,
                        List.of(new Goal("product", 1, 10, Set.of("a", "b"), false)),
                        List.of(new Goal("tool", 1, 10, Set.of("tool"), false)),
                        List.of(0),
                        Map.of(),
                        Map.of(),
                        false,
                        List.of(new ProductionMinimum("retained-a", Map.of("a", 1L), 1)));
        var selected = BatchProductionPlanning.calculate(query, BatchProductionPlanning.WORK_LIMIT);
        assertEquals(0, selected.quantities().get("tool"));
        assertTrue(
                selected.outcome().planned().stream()
                        .anyMatch(p -> p.process().equals("a") && p.batches() == 1));
    }

    @Test
    void exhaustionDuringRepairRetainsTheEarlierCheckedResultWithinTheSameBudget() {
        var basis =
                new Basis(
                        producers(false, false, 1),
                        Map.of("grain", 3L, "wood", 1L, "coal", 1L, "product", 0L, "tool", 0L),
                        Map.of(),
                        Map.of(),
                        Map.of(),
                        Map.of("grain", 3L, "wood", 1L, "coal", 2L, "product", 1L, "tool", 1L),
                        Map.of());
        var query =
                new BatchProductionPlanning.Query(
                        basis,
                        List.of(),
                        List.of(
                                new Goal("product", 1, 10, Set.of("a", "b"), false),
                                new Goal("tool", 1, 10, Set.of("tool"), false)),
                        List.of(0, 0),
                        Map.of(),
                        Map.of(),
                        false);
        boolean retainedPrefix = false;
        boolean foundBoth = false;
        for (int workLimit = 0; workLimit < 160; workLimit++) {
            BatchProductionPlanning.JointResult result;
            try { result = BatchProductionPlanning.calculate(query, workLimit); }
            catch (ProductionPlanningIncomplete exhaustedBeforeInventory) {
                // Inventory/index construction is charged too, before a witness exists.
                assertEquals(ProductionPlanningIncomplete.Reason.WORK_LIMIT, exhaustedBeforeInventory.reason());
                continue;
            }
            assertTrue(result.outcome().workUnits() <= workLimit);
            if (result.outcome().status() == ProductionSearchStatus.WORK_LIMIT
                    && result.quantities().getOrDefault("product", 0L) == 1) {
                assertEquals(
                        3,
                        result.outcome()
                                .materialWitness()
                                .orElseThrow()
                                .balance()
                                .stockDraw()
                                .get("grain"));
                retainedPrefix |= result.quantities().getOrDefault("tool", 0L) == 0;
                foundBoth |= result.quantities().getOrDefault("tool", 0L) == 1;
            }
        }
        assertTrue(retainedPrefix, "a failed repair must keep the checked earlier root");
        assertTrue(foundBoth, "a useful complete witness can coexist with a later work limit");
    }

    @Test
    void portfolioRequestAndProducerOrderAlsoPreserveTheSimpleJointOpportunity() {
        for (boolean flip : List.of(false, true))
            for (boolean reverse : List.of(false, true)) {
                var processes = new ArrayList<>(producers(false, flip, 1));
                if (reverse) Collections.reverse(processes);
                var plan = initial(processes, reverse).costing(new Costing(1, Map.of()));
                var requests =
                        new ArrayList<>(
                                List.of(
                                        new Request("product", 1, 10, Set.of("a", "b"), 0),
                                        new Request("tool", 1, 10, Set.of("tool"), 0)));
                if (reverse) Collections.reverse(requests);
                var alternative =
                        new ProductionPortfolioChoice.Alternative(
                                plan.requiredPortfolio(requests, List.of()),
                                Map.of(),
                                Map.of("product", 1L, "tool", 1L),
                                0,
                                Map.of("product", 1L, "tool", 1L),
                                List.of());
                var result =
                        ProductionPortfolioChoice.optimize(
                                alternative, Map.of("product", 100L, "tool", 100L));
                assertEquals(
                        Map.of("product", 1L, "tool", 1L),
                        result.alternatives().getFirst().allocation().quantities());
            }
    }

    @Test
    void workerNamesAndEnumerationDoNotDisplaceTheOnlyQualifiedFinisher() {
        for (boolean rename : List.of(false, true))
            for (boolean reverse : List.of(false, true)) {
                String specialist = rename ? "z" : "a";
                String generalist = rename ? "a" : "z";
                var people = new LinkedHashMap<String, Long>();
                people.put(specialist, 10L);
                people.put(generalist, 10L);
                var harvest =
                        new SupplyPlanner.Process(
                                "harvest", "grain", 1, Map.of(), 0, Map.of(), 0, 1, 1, 1, 10,
                                people);
                var finish =
                        new SupplyPlanner.Process(
                                "finish",
                                "product",
                                1,
                                Map.of("grain", 1),
                                0,
                                Map.of(),
                                0,
                                1,
                                1,
                                1,
                                10,
                                Map.of(specialist, 10L));
                var stock = Map.of("grain", 0L, "product", 0L);
                var plan =
                        new ProductionChainAllocation(
                                reverse ? List.of(finish, harvest) : List.of(harvest, finish),
                                stock,
                                Map.of(),
                                people,
                                Map.of(),
                                stock);
                var selected = plan.allocateNewOutput("product", 1, 20, Set.of("finish"));
                assertEquals(1, selected.quantity());
                assertEquals(
                        Map.of(specialist, 10L, generalist, 10L),
                        selected.next().footprint().orElseThrow().workerTicks());
            }
    }

    @Test
    void anUnavailableReservedWorkerIsNotReportedAsComputationalExhaustion() {
        var process =
                new SupplyPlanner.Process(
                        "make",
                        "product",
                        1,
                        Map.of(),
                        0,
                        Map.of(),
                        0,
                        1,
                        1,
                        1,
                        1,
                        Map.of("worker", 1L));
        var stock = Map.of("product", 0L);
        var basis =
                new Basis(
                        List.of(process),
                        stock,
                        Map.of(),
                        Map.of("worker", 0L),
                        Map.of(),
                        stock,
                        Map.of());
        var query =
                new BatchProductionPlanning.Query(
                        basis,
                        List.of(),
                        List.of(new Goal("product", 1, 10, Set.of("make"), false)),
                        List.of(0),
                        Map.of(),
                        Map.of("make", 1L),
                        false);
        var failure =
                assertThrows(
                        ProductionPlanningIncomplete.class,
                        () ->
                                BatchProductionPlanning.calculate(
                                        query, BatchProductionPlanning.WORK_LIMIT));
        assertEquals(ProductionPlanningIncomplete.Reason.NO_WITNESS, failure.reason());
    }
}
