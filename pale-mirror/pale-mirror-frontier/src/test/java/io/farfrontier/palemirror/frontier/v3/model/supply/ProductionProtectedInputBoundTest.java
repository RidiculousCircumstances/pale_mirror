package io.farfrontier.palemirror.frontier.v3.model.supply;

import static io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import org.junit.jupiter.api.Test;

class ProductionProtectedInputBoundTest {
    @Test void protectedQuantityIsBoundedByAllCapturedIngredientUnits() {
        var oven = new SupplyPlanner.Process("oven", "bread", 1, Map.of("grain", 3), 0, Map.of(), 0, 1, 1, 128);
        var stock = Map.of("grain", 12L, "bread", 0L);
        var basis = new Basis(List.of(oven), stock, Map.of(), Map.of(), Map.of(), stock, Map.of());
        var goal = new Goal("bread", 128, 1000, Set.of("oven"), false, List.of(), Purpose.PROTECTED);
        var result = BatchProductionPlanning.calculate(new BatchProductionPlanning.Query(basis, List.of(), List.of(goal),
                List.of(0), Map.of(), Map.of(), false), 200);
        assertEquals(4L, result.quantities().get("bread"));
        assertEquals(ProductionSearchStatus.CHECKED_OPTIONS, result.outcome().status());
    }

    @Test void aCompletionAndTwoRecipeAlternativesRetainTheirSharedInput() {
        var first = new SupplyPlanner.Process("oven", "bread", 1, Map.of("grain", 3), 0, Map.of(), 0, 1, 1, 10);
        var second = new SupplyPlanner.Process("other-oven", "bread", 1, Map.of("grain", 3), 0, Map.of(), 0, 1, 1, 10);
        var completion = new SupplyPlanner.Process("completion", "bread", 1, Map.of(), 0, Map.of(), 0, 1, 1, 2);
        var stock = Map.of("grain", 3L, "bread", 0L);
        var port = new ProcessStock("oven-scope", Map.of("grain", 3L), Map.of(), 0);
        var basis = new Basis(List.of(first, second, completion), stock, Map.of(), Map.of(), Map.of(), stock,
                Map.of("oven", port, "other-oven", port));
        var goal = new Goal("bread", 10, 100, Set.of("oven", "other-oven", "completion"), false, List.of(), Purpose.PROTECTED);
        var result = BatchProductionPlanning.calculate(new BatchProductionPlanning.Query(basis, List.of(), List.of(goal),
                List.of(0), Map.of(), Map.of(), false), 12000);
        assertEquals(4L, result.quantities().get("bread"));
    }

    @Test void mixedRequestsMayUseSurplusAlreadyProducedByARecoveredTool() {
        var wear = new FiniteProductionCapacity(Map.of("position", 0L), List.of(new FiniteProductionCapacity.Limit(1, 1)))
                .timed(new EquipmentTimeline.Use(List.of(), false, OptionalLong.empty(),
                        List.of(new EquipmentTimeline.Recovery("hoe", 1, 1000, 5))));
        var field = new SupplyPlanner.Process("field", "grain", 2, Map.of(), 0, Map.of(), 0, 1, 1, 1,
                1, Map.of("farmer", 100L), 1, List.of(), Optional.of(wear));
        var forge = new SupplyPlanner.Process("forge", "hoe", 1, Map.of("board", 1), 0, Map.of(), 0, 1, 1, 1);
        var oven = new SupplyPlanner.Process("oven", "bread", 1, Map.of("grain", 1), 0, Map.of(), 0, 1, 1, 1);
        var stock = Map.of("bread", 0L, "grain", 0L, "hoe", 0L, "board", 1L);
        var basis = new Basis(List.of(field, forge, oven), stock, Map.of(), Map.of("farmer", 100L), Map.of(), stock, Map.of());
        var bread = new Goal("bread", 1, 100, Set.of("oven"), false, List.of(), Purpose.PROTECTED);
        var grain = new Goal("grain", 1, 100, Set.of("field"), false);
        var protectedOnly = BatchProductionPlanning.calculate(new BatchProductionPlanning.Query(basis, List.of(), List.of(bread),
                List.of(0), Map.of(), Map.of(), false), 12000);
        assertEquals(0L, protectedOnly.quantities().get("bread"));
        var mixed = BatchProductionPlanning.calculate(new BatchProductionPlanning.Query(basis, List.of(), List.of(grain, bread),
                List.of(0, 1), Map.of(), Map.of(), false), 12000);
        assertEquals(1L, mixed.quantities().get("grain"));
        assertEquals(1L, mixed.quantities().get("bread"));
        assertEquals(1L, mixed.outcome().planned().stream().filter(process -> process.product().equals("hoe"))
                .mapToLong(PlannedProcess::batches).sum());
    }
}
