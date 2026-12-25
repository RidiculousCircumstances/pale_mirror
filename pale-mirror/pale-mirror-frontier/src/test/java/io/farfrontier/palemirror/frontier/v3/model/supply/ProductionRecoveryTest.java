package io.farfrontier.palemirror.frontier.v3.model.supply;

import static io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import org.junit.jupiter.api.Test;

class ProductionRecoveryTest {
    private static ProductionPortfolioChoice.Alternative timberKitchen(long arrival, long protectedMeals, int sticks) {
        var forge = new SupplyPlanner.Process("forge", "axe", 1, Map.of("stick", 2, "stone", 3), 0, Map.of(), 0, 20, 20, 1);
        var kitchen = new SupplyPlanner.Process("oven", "bread", 1, Map.of("grain", 3), 10, Map.of("plank", 10L, "log", 20L),
                0, 5, 5, 2);
        var wear = new FiniteProductionCapacity(Map.of("position", 0L), List.of(new FiniteProductionCapacity.Limit(1, 1)));
        var tree = new SupplyPlanner.Process("tree", "log", 1, Map.of(), 0, Map.of(), 0, 25, 25, 1, 25, Map.of("worker", 100L),
                1, List.of(new SupplyPlanner.OutputRelease(25, 1)), Optional.of(wear));
        var stock = Map.of("stick", (long) sticks, "stone", 3L, "grain", 6L, "plank", 1L, "log", 0L, "bread", 0L, "axe", 0L);
        var price = Map.of("stick", 1L, "stone", 1L, "grain", 1L, "plank", 1L, "log", 1L, "bread", 100L, "axe", 10L);
        var chain = new ProductionChainAllocation(List.of(forge, kitchen), stock, Map.of(), Map.of("worker", 100L), Map.of(), price)
                .withExpansion(List.of(new EquipmentTimeline.Expansion("position", 1000, tree)),
                        Map.of("tree", List.of(new EquipmentTimeline.Recovery("axe", 8, 1000, arrival))))
                .costing(new Costing(1, Map.of()));
        var roots = List.of(new Request("bread", 2, 100, Set.of("oven"), 0));
        return new ProductionPortfolioChoice.Alternative(chain.requiredPortfolio(roots, List.of()), Map.of(),
                Map.of("bread", 2L), 0, Map.of("bread", 2L), List.of(), 0, 0,
                Map.of("bread", new ProductionRequirement(1, 10)), Map.of("bread", protectedMeals));
    }

    @Test void aRecoveredAxeMustOpenRealFuelBeforeItCanIncreaseTheMealCount() {
        for (long covered : List.of(0L, 1L)) for (int sticks : List.of(1, 2)) for (long arrival : List.of(5L, 101L)) {
            var query = timberKitchen(arrival, covered, sticks);
            var choice = ProductionPortfolioChoice.optimize(query, query.production().basis.prices());
            var best = choice.alternatives().getFirst();
            boolean open = arrival == 5 && sticks == 2;
            assertEquals(1, best.earlyService());
            assertEquals(open ? 2 : 1, best.allocation().quantities().get("bread"), () -> best.allocation().next().releases().toString());
            assertEquals(open ? 2 : 0, best.materials().get("stick").productionUse());
            assertEquals(open ? 3 : 0, best.materials().get("stone").productionUse());
            assertEquals(open ? 1 : 0, best.allocation().next().releases().stream()
                    .mapToLong(release -> release.fuels().getOrDefault("log", 0L)).sum());
        }
    }

    private static ProductionPortfolioChoice.Alternative crisis(boolean field, int goal, long iron, long fuel) {
        var processes = new ArrayList<SupplyPlanner.Process>();
        if (field) processes.add(new SupplyPlanner.Process("field", "grain", 1, Map.of(), 0, Map.of(),
                0, 393, 393, 1101, 100, Map.of("farmer", 48000L)));
        processes.add(new SupplyPlanner.Process("bakery", "food", 1, Map.of("grain", 3), 1,
                Map.of("fuel", 100L), 0, 2, 2, 500));
        processes.add(new SupplyPlanner.Process("workshop", "tool", 1, Map.of("iron", 1), 0, Map.of(), 0, 2, 2, 1));
        var stock = Map.of("food", 0L, "grain", 0L, "fuel", fuel, "iron", iron, "tool", 0L);
        var prices = Map.of("food", 100L, "grain", 1L, "fuel", 1L, "iron", 1L, "tool", 100L);
        var plan = new ProductionChainAllocation(processes, stock, Map.of(), Map.of("farmer", 48000L),
                Map.of(), prices, Map.of()).costing(new Costing(1, Map.of()));
        var roots = List.of(new Request("food", goal, 96000, Set.of("bakery"), 0),
                new Request("tool", 1, 96000, Set.of("workshop"), 1));
        var metric = new ProductionServiceDemand.Metric("availability", 1,
                new ProductionPortfolioChoice.ServiceValue(100, Map.of()),
                Map.of("tool", new ProductionServiceDemand.Contribution(1, 0)), false,
                ProductionServiceDemand.Minimum.AVAILABILITY);
        var service = new ProductionServiceDemand("equipment", Map.of("tool", 1L), List.of(metric));
        return new ProductionPortfolioChoice.Alternative(plan.requiredPortfolio(roots, List.of()), Map.of(),
                Map.of("food", (long) goal), 0, Map.of("food", Math.min(298L, goal)), List.of(service), 0, 0,
                goal == 0 ? Map.of() : Map.of("food", new ProductionRequirement(Math.min(148, goal), 12000)), Map.of());
    }

    @Test void blockedBakingStillFindsAndValuesTheIndependentWorkshop() {
        for (boolean field : List.of(false, true)) for (int goal : List.of(0, 4, 40, 298, 446)) {
            var alternative = crisis(field, goal, 1, 0);
            var scope = new ProductionPlanningContinuation();
            var publications = new ArrayList<ProductionPortfolioChoice.Result>();
            Optional<ProductionPortfolioChoice.Result> result = Optional.empty();
            while (result.isEmpty()) {
                result = scope.advance(() -> ProductionPortfolioChoice.optimize(alternative,
                        alternative.production().basis.prices(), publications::add));
                assertTrue(scope.progress().visits() < 1000);
            }
            var selected = result.orElseThrow().alternatives().getFirst();
            assertEquals(1, selected.capabilityService());
            assertEquals(Map.of("food", 0L, "tool", 1L), selected.allocation().quantities());
            assertEquals(1, selected.materials().get("iron").productionUse());
            var summary = scope.summary();
            assertTrue(summary.work() <= 12000L * summary.trials());
            var visit = summary.demand().orElseThrow().roots().get(1);
            assertTrue(visit.deepened() || visit.firstPass() == ProductionSearchReview.Attempt.ADDED);
            if (field && goal >= 40) {
                assertEquals(ProductionPortfolioChoice.Assessment.WORK_LIMIT, result.orElseThrow().assessment());
            }
        }
        var missing = crisis(true, 446, 0, 0);
        assertEquals(0, ProductionPortfolioChoice.optimize(missing, missing.production().basis.prices())
                .alternatives().getFirst().capabilityService());
        var supplied = crisis(true, 4, 1, 1);
        var fed = ProductionPortfolioChoice.optimize(supplied, supplied.production().basis.prices()).alternatives().getFirst();
        assertEquals(4, fed.earlyService());
        assertEquals(1, fed.capabilityService());
    }

    /** Arrows without string stood before charcoal only by name and spent the budget of both. */
    @Test void namesOfEqualGoodsDoNotDecideWhichOfThemIsWorkedOut() {
        for (var names : List.of(List.of("arrow", "charcoal"), List.of("charcoal", "arrow"))) {
            String blocked = names.getFirst(), open = names.getLast();
            var processes = List.of(
                    new SupplyPlanner.Process("field", "string", 1, Map.of("seed", 1), 0, Map.of(), 0, 393, 393, 1101, 100, Map.of("farmer", 48000L)),
                    new SupplyPlanner.Process("bench", blocked, 1, Map.of("string", 3), 0, Map.of(), 0, 2, 2, 500),
                    new SupplyPlanner.Process("smelter", open, 1, Map.of("log", 1), 0, Map.of(), 0, 2, 2, 500));
            var stock = Map.of(blocked, 0L, open, 0L, "string", 0L, "seed", 0L, "log", 30L);
            var prices = Map.of(blocked, 100L, open, 100L, "string", 1L, "seed", 1L, "log", 1L);
            var plan = new ProductionChainAllocation(processes, stock, Map.of(), Map.of("farmer", 48000L), Map.of(), prices, Map.of()).costing(new Costing(1, Map.of()));
            var roots = List.of(new Request(blocked, 128, 96000, Set.of("bench"), 2), new Request(open, 30, 96000, Set.of("smelter"), 2));
            var alternative = new ProductionPortfolioChoice.Alternative(plan.requiredPortfolio(roots, List.of()), Map.of(),
                    Map.of(blocked, 128L, open, 30L), 0, Map.of(), List.of(), 0, 0, Map.of(), Map.of());
            var scope = new ProductionPlanningContinuation();
            Optional<ProductionPortfolioChoice.Result> result = Optional.empty();
            while (result.isEmpty()) result = scope.advance(() -> ProductionPortfolioChoice.optimize(alternative, prices, ignored -> { }));
            assertEquals(Map.of(blocked, 0L, open, 30L), result.orElseThrow().alternatives().getFirst().allocation().quantities());
            var visits = scope.summary().demand().orElseThrow().roots();
            assertEquals(ProductionSearchReview.Attempt.CHECKED, visits.getFirst().firstPass());
            assertTrue(visits.getLast().deepened());
        }
    }

    @Test void repeatedReviewsPoolDeferredSharesAndKeepTheHardDrawExclusive() {
        var stock = new TreeMap<>(Map.of("iron", 2L, "hard", 0L));
        var processes = new ArrayList<SupplyPlanner.Process>();
        var roots = new ArrayList<Goal>();
        for (int i = 0; i < 12; i++) {
            String item = "tool" + i;
            stock.put(item, 0L);
            processes.add(new SupplyPlanner.Process(item, item, 1, Map.of("iron", 1), 0, Map.of(), 0, 1, 1, 1));
            roots.add(new Goal(item, 1, 10, Set.of(item), false));
        }
        processes.add(new SupplyPlanner.Process("hard", "hard", 1, Map.of("iron", 1), 0, Map.of(), 0, 1, 1, 1));
        var basis = new Basis(processes, stock, Map.of(), Map.of(), Map.of(), stock, Map.of());
        var hard = new Goal("hard", 1, 10, Set.of("hard"), false);
        ProductionSearchReview.Focus next = null;
        var visited = new HashSet<String>();
        for (int review = 0; review <= roots.size(); review++) {
            var q = new BatchProductionPlanning.Query(basis, List.of(hard), roots, Collections.nCopies(roots.size(), 0),
                    Map.of(), Map.of(), false, List.of(), next);
            var search = new BatchProductionPlanning.Search(q, 50);
            while (!search.advance()) {}
            var report = search.review();
            assertTrue(report.commitmentsChecked());
            assertEquals(50, report.work());
            var witness = search.result().outcome().materialWitness().orElseThrow();
            assertEquals(2L, witness.balance().stockDraw().get("iron"));
            assertEquals(1L, witness.events().stream().filter(e -> e.process().equals("hard")).count());
            if (next != null) assertEquals(ProductionSearchReview.Attempt.ADDED,
                    report.roots().get(roots.stream().map(Goal::item).toList().indexOf(next.item())).firstPass());
            report.roots().stream().filter(v -> v.selected() == 1 || v.firstPass() == ProductionSearchReview.Attempt.ADDED).forEach(v -> visited.add(v.item()));
            next = report.next().orElseThrow();
        }
        assertEquals(roots.size(), visited.size());
    }

    @Test void localInterruptionDoesNotLeakInputsAndACycleCannotCreateFuel() {
        var processes = new ArrayList<SupplyPlanner.Process>();
        var stock = new TreeMap<>(Map.of("iron", 1L, "food", 0L, "tool", 0L, "coal", 0L));
        // Each recursive choice spends work after the parent has taken the same iron
        // that the workshop needs. No coal can be mined without this chain.
        for (int i = 0; i < 16; i++) {
            String item = "link" + i;
            stock.put(item, 0L);
            processes.add(new SupplyPlanner.Process(item, item, 1,
                    Map.of(i == 15 ? "coal" : "link" + (i + 1), 1), 0, Map.of(), 0, 1, 1, 1));
        }
        processes.add(new SupplyPlanner.Process("mine", "coal", 1, Map.of("link0", 1), 0, Map.of(), 0, 1, 1, 1));
        processes.add(new SupplyPlanner.Process("bake", "food", 1, Map.of("iron", 1, "link0", 1), 0, Map.of(), 0, 1, 1, 1));
        processes.add(new SupplyPlanner.Process("workshop", "tool", 1, Map.of("iron", 1), 0, Map.of(), 0, 1, 1, 1));
        var basis = new Basis(processes, stock, Map.of(), Map.of(), Map.of(), stock, Map.of());
        var query = new BatchProductionPlanning.Query(basis, List.of(), List.of(
                new Goal("food", 1, 100, Set.of("bake"), false), new Goal("tool", 1, 100, Set.of("workshop"), false)),
                List.of(0, 1), Map.of(), Map.of(), false);
        for (int work : List.of(100, 12000)) {
            var search = new BatchProductionPlanning.Search(query, work);
            while (!search.advance()) {}
            if (work == 100) assertEquals(ProductionSearchReview.Attempt.DEFERRED, search.review().roots().getFirst().firstPass());
            assertEquals(Map.of("tool", 1L, "food", 0L), search.result().quantities());
            var witness = search.result().outcome().materialWitness().orElseThrow();
            assertEquals(List.of("workshop"), witness.events().stream().map(ProductionMaterialWitness.Event::process).toList());
            assertEquals(Map.of("iron", 1L), witness.balance().stockDraw());
        }
    }
}
