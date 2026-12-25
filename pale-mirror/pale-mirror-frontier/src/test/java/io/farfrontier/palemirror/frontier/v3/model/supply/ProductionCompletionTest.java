package io.farfrontier.palemirror.frontier.v3.model.supply;

import static io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import org.junit.jupiter.api.Test;

class ProductionCompletionTest {
    private static ProductionPortfolioChoice.Alternative option(int coal, int food, int tools) {
        var stock = Map.of("grain", 5L, "food", 0L, "tool", 0L, "coal", (long) coal, "ore", 2L);
        var lines = List.of(
                new SupplyPlanner.Process("bake", "food", 1, Map.of("grain", 1), 1, Map.of("coal", 5L), 0, 1, 1, 10),
                new SupplyPlanner.Process("forge", "tool", 1, Map.of("ore", 1), 1, Map.of("coal", 5L), 0, 1, 1, 10));
        var prefix = new ProductionChainAllocation(lines, stock, Map.of(), Map.of(), Map.of(), stock)
                .costing(new Costing(1, Map.of()));
        var empty = prefix.allocateAll(List.of());
        var metric = new ProductionServiceDemand.Metric("tools", 2,
                new ProductionPortfolioChoice.ServiceValue(10000, Map.of()),
                Map.of("tool", new ProductionServiceDemand.Contribution(1, 0)));
        var demand = new ProductionServiceDemand("work", Map.of("tool", 2L), List.of(metric));
        var roots = List.of(new Request("food", food, 100, Set.of("bake"), 0),
                new Request("tool", tools, 100, Set.of("forge"), 1));
        return new ProductionPortfolioChoice.Alternative(prefix.portfolioProblem(roots, List.of(), empty, empty.next()),
                Map.of(), Map.of("food", 100L), 0, Map.of("food", 100L), List.of(demand),
                0, 0, Map.of("food", new ProductionRequirement(1, 10)), Map.of());
    }

    @Test void completedServiceCanLeaveRoomForOtherProductionAtFixedWork() {
        for (int coal : List.of(1, 2)) {
            var programme = option(coal, 100, 2);
            var prices = Map.of("food", 100L);
            var search = new BatchPortfolioPlanning(
                    new ProductionPortfolioChoice.Query(List.of(programme), prices), 160);
            while (!search.complete()) search.advance();
            var actual = search.result().alternatives().getFirst();

            // Exhaust the small physical box independently. Each station consumes
            // one separate unit of fuel, even for the first recipe.
            ProductionPortfolioChoice.Evaluation oracle = null;
            for (int food = 1; food <= 5; food++) {
                for (int tools = 0; tools <= 2; tools++) {
                    var checked = ProductionPortfolioChoice.optimize(option(coal, food, tools), prices)
                            .alternatives().getFirst();
                    if (oracle == null || ProductionPortfolioChoice.compare(checked, oracle) > 0)
                        oracle = checked;
                }
            }
            assertEquals(1, actual.earlyService());
            assertEquals(5, actual.essentialService());
            assertEquals(coal == 1 ? 0L : 2L, actual.allocation().quantities().get("tool"));
            assertEquals(0, ProductionPortfolioChoice.compare(actual, oracle));
            assertFalse(actual.allocation().requestedCoverageComplete());
        }
    }
}
