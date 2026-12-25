package io.farfrontier.palemirror.frontier.v3.model.supply;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.util.*;

class BatchPortfolioSelectionTest {
    static ProductionPortfolioChoice.Alternative alternative(
            int kind, boolean reverse, boolean usefulFirst) {
        var offers = new ArrayList<ProductionPurchaseOptions.Lot>();
        var stock = new TreeMap<String, Long>();
        stock.put("product", 0L);
        stock.put("grain", 0L);
        stock.put("coal", 0L);
        stock.put("junk", 0L);
        for (int i = 0; i < 20; i++)
            offers.add(
                    new ProductionPurchaseOptions.Lot(
                            new SourcingMarket.Offer(
                                    String.format("a%02d", i),
                                    kind == 0 ? "junk" : kind == 3 ? "grain" : "product",
                                    1,
                                    kind == 1 ? 101 : 1,
                                    kind == 1 ? 101 : 1,
                                    kind == 2 ? 100 : 1,
                                    0)));
        offers.add(
                new ProductionPurchaseOptions.Lot(
                        new SourcingMarket.Offer(
                                usefulFirst ? "0-useful" : "zz-useful",
                                kind == 3 ? "coal" : "product",
                                1,
                                1,
                                1,
                                1,
                                0)));
        if (reverse) Collections.reverse(offers);
        var recipe =
                new SupplyPlanner.Process(
                        "make",
                        "product",
                        1,
                        Map.of("grain", 1, "coal", 1),
                        0,
                        Map.of(),
                        0,
                        1,
                        1,
                        1);
        var plan =
                new ProductionChainAllocation(
                                kind == 3 ? List.of(recipe) : List.of(),
                                stock,
                                Map.of(),
                                Map.of(),
                                Map.of(),
                                stock)
                        .costing(new ProductionChainAllocation.Costing(1, Map.of()));
        var request =
                new ProductionChainAllocation.Request(
                        "product", 1, 10, kind == 3 ? Set.of("make") : Set.of(), 0);
        var problem =
                plan.requiredPortfolio(List.of(request), List.of())
                        .withPurchaseOptions(new ProductionPurchaseOptions(1000, offers));
        return new ProductionPortfolioChoice.Alternative(
                problem, Map.of(), Map.of("product", 1L), 0);
    }

    @Test
    void usefulOffersSurviveMoreThanSixteenIrrelevantExpensiveLateOrEquivalentPeers() {
        for (int kind = 0; kind < 4; kind++)
            for (boolean reverse : List.of(false, true))
                for (boolean usefulFirst : List.of(false, true)) {
                    var alternative = alternative(kind, reverse, usefulFirst);
                    var calculation =
                            new BatchPortfolioPlanning(
                                    new ProductionPortfolioChoice.Query(
                                            List.of(alternative), Map.of("product", 100L)));
                    int advances = 0;
                    while (!calculation.complete()) {
                        calculation.advance();
                        // A trial now yields between size inquiries instead of running atomically.
                        assertTrue(++advances <= 4096, "retained local search must finish");
                    }
                    var result = calculation.result();
                    assertTrue(result.commonWitness());
                    var selected = result.alternatives().getFirst().allocation();
                    assertEquals(
                            1,
                            selected.quantities().get("product"),
                            "kind=" + kind + ",reverse=" + reverse + ",usefulFirst=" + usefulFirst);
                    alternative.production().purchaseOptions.validate(selected.purchases());
                    assertTrue(
                            selected.purchases().stream()
                                    .anyMatch(c -> c.lot().offer().id().endsWith("useful")));
                }
    }

    private static ProductionPortfolioChoice.Alternative hardRequirement() {
        var plan =
                new ProductionChainAllocation(
                                List.of(),
                                Map.of("product", 0L),
                                Map.of(),
                                Map.of(),
                                Map.of(),
                                Map.of("product", 1L))
                        .costing(new ProductionChainAllocation.Costing(1, Map.of()));
        var request = new ProductionChainAllocation.Request("product", 1, 10, Set.of(), 0);
        var problem =
                plan.requiredPortfolio(
                        List.of(request),
                        List.of(
                                new ProductionChainAllocation.Requirement(
                                        "promise", request, true)));
        return new ProductionPortfolioChoice.Alternative(
                problem, Map.of(), Map.of("product", 1L), 0);
    }

    @Test
    void exhaustionBeforeAnyWitnessIsDifferentFromACheckedMissingWitness() {
        var query =
                new ProductionPortfolioChoice.Query(
                        List.of(hardRequirement()), Map.of("product", 10L));
        var interrupted = new BatchPortfolioPlanning(query);
        try {
            Thread.currentThread().interrupt();
            while (!interrupted.complete()) interrupted.advance();
        } finally {
            Thread.interrupted();
        }
        assertFalse(interrupted.result().commonWitness());
        assertEquals(
                ProductionPortfolioChoice.Assessment.WORK_LIMIT, interrupted.result().assessment());
        assertEquals(
                ProductionPortfolioChoice.Feasibility.UNKNOWN,
                interrupted.result().alternatives().getFirst().feasibility());
        var checked = new BatchPortfolioPlanning(query);
        while (!checked.complete()) checked.advance();
        assertFalse(checked.result().commonWitness());
        assertEquals(
                ProductionPortfolioChoice.Assessment.NO_WITNESS, checked.result().assessment());
    }

    @Test
    void aLaterInterruptedImprovementKeepsTheAlreadyCheckedProgramme() {
        var plan =
                new ProductionChainAllocation(
                                List.of(),
                                Map.of("product", 1L),
                                Map.of(),
                                Map.of(),
                                Map.of(),
                                Map.of("product", 1L))
                        .costing(new ProductionChainAllocation.Costing(1, Map.of()));
        var request = new ProductionChainAllocation.Request("product", 1, 10, Set.of(), 0);
        var alternative =
                new ProductionPortfolioChoice.Alternative(
                        plan.requiredPortfolio(List.of(request), List.of()),
                        Map.of(),
                        Map.of("product", 1L),
                        0);
        var first =
                ProductionPortfolioChoice.optimize(alternative, Map.of("product", 10L))
                        .alternatives()
                        .getFirst()
                        .allocation();
        var calculation =
                new BatchPortfolioPlanning(
                        new ProductionPortfolioChoice.Query(
                                List.of(alternative.withIncumbent(first)), Map.of("product", 10L)));
        try {
            Thread.currentThread().interrupt();
            while (!calculation.complete()) calculation.advance();
        } finally {
            Thread.interrupted();
        }
        assertEquals(
                ProductionPortfolioChoice.Assessment.WORK_LIMIT, calculation.result().assessment());
        assertTrue(calculation.result().commonWitness());
        assertEquals(
                first.quantities(),
                calculation.result().alternatives().getFirst().allocation().quantities());
        assertEquals(
                first.next().materialWitness(),
                calculation
                        .result()
                        .alternatives()
                        .getFirst()
                        .allocation()
                        .next()
                        .materialWitness());
    }

    @Test
    void aCheckedEarlyWitnessRetainsExhaustionMetadataDuringRemainderReconstruction() {
        var a = new SupplyPlanner.Process("a", "a", 1, Map.of(), 0, Map.of(), 0, 1, 1, 1);
        var b = new SupplyPlanner.Process("b", "b", 1, Map.of(), 0, Map.of(), 0, 1, 1, 1);
        var machine =
                new ProductionChainAllocation.ProcessStock("machine", Map.of(), Map.of(), 0, 10);
        var plan =
                new ProductionChainAllocation(
                                List.of(a, b),
                                Map.of("a", 0L, "b", 0L),
                                Map.of(),
                                Map.of(),
                                Map.of(),
                                Map.of("a", 1L, "b", 1L),
                                Map.of("a", machine, "b", machine))
                        .costing(new ProductionChainAllocation.Costing(1, Map.of()));
        var requests =
                List.of(
                        new ProductionChainAllocation.Request("a", 1, 10, Set.of("a"), 0),
                        new ProductionChainAllocation.Request("b", 1, 10, Set.of("b"), 0));
        var alternative =
                new ProductionPortfolioChoice.Alternative(
                        plan.requiredPortfolio(requests, List.of()),
                        Map.of(),
                        Map.of("a", 1L, "b", 1L),
                        0,
                        Map.of("a", 1L, "b", 1L),
                        List.of(),
                        0,
                        0,
                        Map.of(
                                "a",
                                new ProductionRequirement(1, 10),
                                "b",
                                new ProductionRequirement(1, 1)),
                        Map.of());
        boolean retained = false;
        // Copy/index construction is now charged. Select the semantic boundary, not an
        // obsolete magic work count: early work exists and some search remains truncated.
        for (int budget = 1; budget <= 128 && !retained; budget++) {
            var calculation = new BatchPortfolioPlanning(new ProductionPortfolioChoice.Query(
                    List.of(alternative), Map.of("a", 10L, "b", 10L)), budget);
            while (!calculation.complete()) calculation.advance();
            var result = calculation.result();
            if (!result.commonWitness() || result.assessment() != ProductionPortfolioChoice.Assessment.WORK_LIMIT) continue;
            var selected = result.alternatives().getFirst().allocation();
            if (!selected.nearTerm().equals(Map.of("a", 1L, "b", 1L))) continue;
            assertEquals(ProductionSearchStatus.WORK_LIMIT, selected.next().searchStatus());
            assertEquals(2, selected.next().materialWitness().orElseThrow().events().size());
            assertTrue(selected.next().materialWitness().orElseThrow().events().stream()
                    .filter(e -> e.product().equals("b")).allMatch(e -> e.releasedAt() <= 1));
            retained = true;
        }
        assertTrue(retained, "an incomplete remainder retains the complete early witness and its status");
    }
}
