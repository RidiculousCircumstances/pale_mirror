package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ProductionContinuationAllocationTest {
    private static ProductionChainAllocation.PortfolioProblem fieldAndBakery() {
        var field = new SupplyPlanner.Process("field", "wheat", 1, Map.of(), 0, Map.of(), 0, 1, 1, 3, 1, Map.of("farmer", 100L));
        var oven = new SupplyPlanner.Process("oven", "bread", 1, Map.of("wheat", 3), 0, Map.of(), 0, 1, 1, 1, 1, Map.of("baker", 100L));
        return new ProductionChainAllocation(List.of(field, oven), Map.of("wheat", 0L, "bread", 0L), Map.of(),
                Map.of("farmer", 100L, "baker", 100L), Map.of(), Map.of("wheat", 1L, "bread", 100L))
                .costing(new ProductionChainAllocation.Costing(1, Map.of()))
                .requiredPortfolio(List.of(new ProductionChainAllocation.Request("bread", 1, 100, Set.of("oven"), 0)), List.of());
    }
    private static ProductionPortfolioChoice.Result choose(ProductionChainAllocation.PortfolioProblem problem) {
        return ProductionPortfolioChoice.optimize(new ProductionPortfolioChoice.Alternative(problem, Map.of(), Map.of("bread", 4L), 0),
                Map.of("bread", 100L));
    }
    @Test void retainedHarvestFeedsTheBakeryInsteadOfBecomingASecondGrainConsumer() {
        var problem = fieldAndBakery().withProductionMinima(List.of(new ProductionChainAllocation.ProductionMinimum("old-harvest", Map.of("field", 1L), 3)));
        var selected = choose(problem);
        assertTrue(selected.commonWitness());
        assertEquals(1L, selected.alternatives().getFirst().allocation().quantities().get("bread"));
        var work = selected.alternatives().getFirst().allocation().next().plannedProcesses();
        assertEquals(3L, work.stream().filter(value -> value.process().equals("field")).mapToLong(ProductionChainAllocation.PlannedProcess::batches).sum());
        assertEquals(1L, work.stream().filter(value -> value.process().equals("oven")).mapToLong(ProductionChainAllocation.PlannedProcess::batches).sum());
    }
    @Test void anIncompatibleContinuationDoesNotPoisonTheReplacementQueryOrTurnAnEmptySeedIntoAValidWitness() {
        var original = fieldAndBakery();
        var impossible = original.withProductionMinima(List.of(new ProductionChainAllocation.ProductionMinimum("old-harvest", Map.of("field", 1L), 4)));
        var continuation = new ProductionPlanningContinuation();
        Optional<List<ProductionPortfolioChoice.Result>> result = Optional.empty();
        for (int i = 0; i < 128 && result.isEmpty(); i++) result = continuation.advance(() -> List.of(choose(impossible), choose(original)));
        var choices = result.orElseThrow();
        assertFalse(choices.getFirst().commonWitness());
        assertTrue(choices.getLast().commonWitness());
        assertEquals(1L, choices.getLast().alternatives().getFirst().allocation().quantities().get("bread"));
        assertThrows(IllegalArgumentException.class, () -> original.withProductionMinima(List.of(
                new ProductionChainAllocation.ProductionMinimum("missing", Map.of("another-oven", 1L), 1))));
    }
    @Test void aRunningFourLoafCompletionAndSingleLoafRecipesUseTheirActualOutputUnits() {
        var running = new SupplyPlanner.Process("running", "bread", 4, Map.of(), 0, Map.of(), 0, 1, 1, 1, 0, Map.of());
        var next = new SupplyPlanner.Process("next", "bread", 1, Map.of("wheat", 3), 0, Map.of(), 0, 1, 1, 4, 1, Map.of("baker", 100L));
        var problem = new ProductionChainAllocation(List.of(running, next), Map.of("wheat", 0L, "bread", 0L), Map.of(),
                Map.of("baker", 100L), Map.of(), Map.of("bread", 100L, "wheat", 1L))
                .costing(new ProductionChainAllocation.Costing(1, Map.of()))
                .requiredPortfolio(List.of(new ProductionChainAllocation.Request("bread", 4, 100, Set.of("running", "next"), 0)), List.of())
                .withProductionMinima(List.of(new ProductionChainAllocation.ProductionMinimum("remaining-oven", Map.of("running", 4L, "next", 1L), 4)));
        var choice = choose(problem);
        assertTrue(choice.commonWitness());
        assertEquals(4L, choice.alternatives().getFirst().allocation().quantities().get("bread"));
        assertTrue(choice.alternatives().getFirst().allocation().next().plannedProcesses().stream().noneMatch(process -> process.process().equals("next")));
    }
}
