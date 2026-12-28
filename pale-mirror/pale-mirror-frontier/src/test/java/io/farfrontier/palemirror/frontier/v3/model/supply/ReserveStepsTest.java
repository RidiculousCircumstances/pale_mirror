package io.farfrontier.palemirror.frontier.v3.model.supply;

import org.junit.jupiter.api.Test;

import java.util.*;

import static io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation.*;
import static org.junit.jupiter.api.Assertions.*;

class ReserveStepsTest {
    private static final ReserveSteps RESERVES = new ReserveSteps(Map.of("bread", new ReserveSteps.Share(40, 200),
            "charcoal", new ReserveSteps.Share(0, 30)), 48_000);

    /** One baker-smelter; bread and charcoal compete for the same hours. */
    private static ProductionPortfolioChoice.Evaluation plan(long hours, ReserveSteps reserves) {
        var processes = List.of(
                new SupplyPlanner.Process("oven", "bread", 1, Map.of("wheat", 1), 0, Map.of(), 0, 100, 100, 1000, 100, Map.of("smith", hours)),
                new SupplyPlanner.Process("smelter", "charcoal", 1, Map.of("log", 1), 0, Map.of(), 0, 100, 100, 1000, 100, Map.of("smith", hours)));
        var stock = Map.of("bread", 0L, "charcoal", 0L, "wheat", 900L, "log", 900L);
        var prices = Map.of("bread", 1000L, "charcoal", 1000L, "wheat", 1L, "log", 1L);
        var problem = new ProductionChainAllocation(processes, stock, Map.of(), Map.of("smith", hours), Map.of(), prices, Map.of())
                .costing(new Costing(1, Map.of())).requiredPortfolio(List.of(new Request("bread", 200, 96000, Set.of("oven"), 0),
                        new Request("charcoal", 30, 96000, Set.of("smelter"), 2)), List.of());
        var alternative = new ProductionPortfolioChoice.Alternative(problem, Map.of(), Map.of("bread", 200L, "charcoal", 30L), 0,
                Map.of("bread", reserves.isEmpty() ? 200L : 40L), List.of(), 0, 0, Map.of(), Map.of(), reserves);
        var scope = new ProductionPlanningContinuation();
        Optional<ProductionPortfolioChoice.Result> result = Optional.empty();
        while (result.isEmpty()) result = scope.advance(() -> ProductionPortfolioChoice.optimize(alternative, prices, ignored -> { }));
        return result.orElseThrow().alternatives().getFirst();
    }

    @Test void urgentFoodIsMadeBeforeAnyReserve() {
        assertEquals(Map.of("bread", 30L, "charcoal", 0L), plan(3_000, RESERVES).allocation().quantities());
    }

    @Test void aFoodReserveNoLongerKeepsEveryHourFromTheOtherReserves() {
        var before = plan(8_000, ReserveSteps.NONE).allocation().quantities();
        assertEquals(Map.of("bread", 80L, "charcoal", 0L), before);
        var staged = plan(8_000, RESERVES).allocation().quantities();
        assertEquals(15, staged.get("charcoal"), "half of the fuel reserve");
        assertEquals(65, staged.get("bread"), "urgent food and what remains of the hours");
    }

    @Test void enoughHoursFillEveryReserve() {
        assertEquals(Map.of("bread", 200L, "charcoal", 30L), plan(40_000, RESERVES).allocation().quantities());
    }

    @Test void theStoreCheapestToFinishGoesFirstAndStockedGoodsCount() {
        var requests = List.of(new Request("bread", 200, 96000, Set.of("oven"), 0), new Request("hoe", 2, 96000, Set.of("forge"), 1),
                new Request("charcoal", 30, 96000, Set.of("smelter"), 2));
        var steps = RESERVES.steps(requests, Map.of(), Map.of("bread", 119L), Map.of("bread", 10L, "charcoal", 10L));
        assertEquals(List.of(0, 1, 0, 2, 2, 0), steps.stream().map(ReserveSteps.Step::index).toList());
        assertEquals(List.of(40L, 2L, 120L, 15L, 30L, 200L), steps.stream().map(ReserveSteps.Step::upTo).toList());
        assertEquals(48_000, steps.getFirst().deadline());
        assertEquals(List.of(0, 1, 3, 3, 4, 4), steps.stream().map(ReserveSteps.Step::rank).toList());
        // Forty loaves already promised elsewhere are the whole urgent part.
        var promised = RESERVES.steps(List.of(new Request("bread", 160, 96000, Set.of("oven"), 0)), Map.of("bread", 40L), Map.of(), Map.of());
        assertEquals(List.of(80L, 160L), promised.stream().map(ReserveSteps.Step::upTo).toList());
        assertTrue(ReserveSteps.NONE.steps(requests, Map.of(), Map.of(), Map.of()).isEmpty());
    }

    @Test void aFirstHalfOutweighsEverySecondHalf() {
        long even = RESERVES.service(Map.of("bread", 120L, "charcoal", 15L));
        assertTrue(even > RESERVES.service(Map.of("bread", 200L, "charcoal", 14L)));
        assertTrue(even < RESERVES.service(Map.of("bread", 121L, "charcoal", 15L)));
        assertEquals(0, RESERVES.service(Map.of("bread", 40L)));
    }

    @Test void aReducedPlanVariantStillAsksForTheFirstHalfOfAStore() {
        var guarded = new ReserveSteps(RESERVES.shares(), RESERVES.urgentWithin(), true);
        assertEquals(40, RESERVES.needed("bread", 40), "earlier rules ask for urgent food only");
        assertEquals(120, guarded.needed("bread", 40));
        assertEquals(3, guarded.needed("hoe", 3), "goods without a store keep their own need");
        // Both first halves are full, whatever is in the second ones.
        assertEquals(1000, guarded.firstHalves(guarded.service(Map.of("bread", 200L, "charcoal", 15L))));
        assertEquals(500, guarded.firstHalves(guarded.service(Map.of("bread", 40L, "charcoal", 30L))));
        assertEquals(0, ReserveSteps.NONE.firstHalves(0));
    }

    /** Tools of many parts cost far more search work than bread, which must still be planned. */
    @Test void aCostlyToolSearchLeavesWorkForTheReservesBehindIt() {
        var processes = new ArrayList<SupplyPlanner.Process>();
        var stock = new HashMap<String, Long>(Map.of("wheat", 900L));
        var forges = new HashSet<String>();
        processes.add(new SupplyPlanner.Process("oven", "bread", 1, Map.of("wheat", 1), 0, Map.of(), 0, 1, 1, 1000, 1, Map.of("baker", 40_000L)));
        for (int tool = 0; tool < 8; tool++) {
            processes.add(new SupplyPlanner.Process("forge" + tool, "tool", 1, Map.of("part" + tool, 1), 0, Map.of(), 0, 100, 100, 1000, 100,
                    Map.of("smith", 40_000L)));
            processes.add(new SupplyPlanner.Process("lathe" + tool, "part" + tool, 1, Map.of("ore" + tool, 1), 0, Map.of(), 0, 100, 100, 1000, 100,
                    Map.of("smith", 40_000L)));
            stock.put("ore" + tool, 2L);
            forges.add("forge" + tool);
        }
        var basis = new Basis(processes, stock, Map.of(), Map.of("smith", 40_000L, "baker", 40_000L), Map.of(), stock, Map.of());
        var requests = List.of(new Request("bread", 200, 96_000, Set.of("oven"), 0), new Request("tool", 200, 96_000, forges, 1));
        var steps = new ReserveSteps(Map.of("bread", new ReserveSteps.Share(40, 200)), 48_000).steps(requests, Map.of(), Map.of(), Map.of());
        var goals = requests.stream().map(r -> new Goal(r.item(), r.maximum(), r.deadline(), r.allowed(), false)).toList();
        var plan = BatchProductionPlanning.calculate(new BatchProductionPlanning.Query(basis, List.of(), goals, List.of(0, 1), Map.of(), Map.of(),
                false, List.of(), null, steps), BatchProductionPlanning.WORK_LIMIT);
        assertEquals(ProductionSearchStatus.WORK_LIMIT, plan.outcome().status(), "the tools alone can use all the work");
        assertEquals(Map.of("tool", 12L, "bread", 200L), plan.quantities());
    }

    @Test void inputsAreStockedOnlyAfterEveryFinishedStore() {
        var reserves = new ReserveSteps(Map.of("bread", new ReserveSteps.Share(40, 200), "charcoal", new ReserveSteps.Share(0, 30),
                "wheat", new ReserveSteps.Share(0, 400, true)), 48_000, true);
        var requests = List.of(new Request("wheat", 400, 96_000, Set.of("field"), 0), new Request("bread", 200, 96_000, Set.of("oven"), 1),
                new Request("charcoal", 30, 96_000, Set.of("kiln"), 2));
        var steps = new ArrayList<>(reserves.steps(requests, Map.of(), Map.of(), Map.of()));
        var grain = steps.stream().filter(step -> step.index() == 0).toList();
        assertEquals(List.of(200L, 400L), grain.stream().map(ReserveSteps.Step::upTo).toList());
        assertTrue(steps.stream().filter(step -> step.index() != 0).allMatch(step -> step.rank() < grain.getFirst().rank()));
        assertEquals(reserves.service(Map.of("bread", 100L)), reserves.service(Map.of("bread", 100L, "wheat", 400L)));
        assertTrue(reserves.service(Map.of("bread", 101L)) > reserves.service(Map.of("bread", 100L, "wheat", 400L)));
        assertEquals(0, reserves.needed("wheat", 0));
    }

    /** A large granary must not take every spare hand before the small timber store has got its first half. */
    @Test void inputsShareTheSpareHandsLikeFinishedGoods() {
        var reserves = new ReserveSteps(Map.of("wheat", new ReserveSteps.Share(0, 400, true), "log", new ReserveSteps.Share(0, 50, true)), 48_000, true);
        var requests = List.of(new Request("wheat", 400, 96_000, Set.of("field"), 0), new Request("log", 50, 96_000, Set.of("forest"), 1));
        var steps = new ArrayList<>(reserves.steps(requests, Map.of(), Map.of(), Map.of()));
        steps.sort(java.util.Comparator.comparingInt(ReserveSteps.Step::rank));
        assertEquals(List.of(1, 0, 1, 0), steps.stream().map(ReserveSteps.Step::index).toList());
        assertEquals(List.of(25L, 200L, 50L, 400L), steps.stream().map(ReserveSteps.Step::upTo).toList());
    }
}
