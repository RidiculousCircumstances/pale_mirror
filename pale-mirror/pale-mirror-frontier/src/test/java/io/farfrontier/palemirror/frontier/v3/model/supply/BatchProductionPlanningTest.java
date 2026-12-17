package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BatchProductionPlanningTest {
    @Test void budgetBeforeFirstResultIsUnknownAndAfterFirstResultKeepsItsMaterialProgramme() {
        var a = new SupplyPlanner.Process("a", "a", 1, Map.of("input", 1), 0, Map.of(), 0, 1, 1, 1);
        var b = new SupplyPlanner.Process("b", "b", 1, Map.of("input", 1), 0, Map.of(), 0, 1, 1, 1);
        var stock = Map.of("input", 1L, "a", 0L, "b", 0L);
        var basis = new ProductionChainAllocation.Basis(List.of(a, b), stock, Map.of(), Map.of(), Map.of(), stock, Map.of());
        var query = new BatchProductionPlanning.Query(basis, List.of(), List.of(
                new ProductionChainAllocation.Goal("a", 1, 10, Set.of("a"), false),
                new ProductionChainAllocation.Goal("b", 1, 10, Set.of("b"), false)), List.of(0, 0), Map.of(), Map.of(), false);
        var unknown = BatchProductionPlanning.calculate(query, 0);
        assertEquals(0, unknown.quantities().getOrDefault("a", 0L));
        assertFalse(unknown.outcome().requestedCoverageComplete());
        assertEquals(ProductionSearchStatus.WORK_LIMIT, unknown.outcome().status());
        var prefix = BatchProductionPlanning.calculate(query, 8);
        assertEquals(1, prefix.quantities().get("a"));
        assertEquals(0, prefix.quantities().getOrDefault("b", 0L));
        assertFalse(prefix.outcome().requestedCoverageComplete());
        assertEquals(1, prefix.outcome().materialWitness().orElseThrow().balance().stockDraw().get("input"));
    }
    @Test void aLaterBiologicalWaveKeepsItsActualAvailabilityRatherThanTheNominalOperationTime() {
        var p = new SupplyPlanner.Process("source", "x", 1, Map.of(), 0, Map.of(), 0, 10, 1, 2, 0, Map.of(), 1,
                List.of(new SupplyPlanner.OutputRelease(10, 1), new SupplyPlanner.OutputRelease(1000, 2)));
        var plan = new ProductionChainAllocation(List.of(p), Map.of("x", 0L), Map.of(), Map.of(), Map.of(), Map.of("x", 1L));
        var result = plan.allocateNewOutput("x", 2, 1000, Set.of("source"));
        assertEquals(2, result.quantity());
        assertEquals(1000, result.next().materialWitness().orElseThrow().events().getLast().releasedAt());
    }
}
