package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SupplyResourcesFuelTest {
    private static final SupplyPolicy POLICY = new SupplyPolicy(1000, 1, 64, 100, 100, false);
    private static SupplyPlanner.Stock stock(long held) {
        return new SupplyPlanner.Stock(held, 0, 0, 0, 0, 0, 1, POLICY);
    }
    private static SupplyPlanner.Process oven(String id) {
        return new SupplyPlanner.Process(id, "bread", 1, Map.of("wheat", 3), 320,
                Map.of("coal", 1600L, "plank", 300L), 0, 1, 1, 51);
    }
    @Test void heldPrefixAndRecoveryConserveHeatAndCannotBeSpentByAnotherOven() {
        var first = oven("first"); var second = oven("second");
        var local = new ProductionChainAllocation.ProcessStock("first", Map.of(), Map.of(), 0);
        var resources = new SupplyResources(Map.of("wheat", stock(153), "coal", stock(0), "plank", stock(16)),
                List.of(first, second), Map.of(), Map.of(first.id(), local), Map.of(
                        first.id(), new SupplyPlanner.ProcessLimit("bread", 51, Set.of("coal")),
                        second.id(), new SupplyPlanner.ProcessLimit("bread", 51, Set.of("coal"))));
        assertEquals(OptionalLong.of(0), resources.readyAt(first, 15, 0));
        assertTrue(resources.readyAt(first, 16, 0).isEmpty(), "4800 held heat cannot cover 5120 required heat");
        var intended = resources.requirements(first, 51, 0).fuelQuantities();
        assertEquals(Map.of("plank", 16L, "coal", 8L), intended);
        resources.commit(first, 15, 15, 0);
        resources.allocateLabour(first, 15, 0);
        assertTrue(resources.readyAt(second, 1, 0).isEmpty(), "the other oven cannot spend the first oven's sixteen planks");
        assertEquals(Map.of("coal", 8L), resources.requirements(first, 36, 15).fuelQuantities());
    }
    @Test void fallbackFuelLeavesTheSelectedToolFeedstockForItsReadyRecipe() {
        var bakery = new SupplyPlanner.Process("bakery", "bread", 1, Map.of("wheat", 3), 300,
                Map.of("birch", 300L, "oak", 300L), 0, 1, 1, 4);
        var sticks = new SupplyPlanner.Process("sticks", "stick", 4, Map.of("oak", 2), 0, Map.of(), 0, 1, 1, 1);
        var reserve = Map.of(bakery.id(), new SupplyPlanner.ProcessLimit("bread", 4, Set.of("birch")),
                sticks.id(), new SupplyPlanner.ProcessLimit("sticks", 1));
        var stock = Map.of("wheat", stock(12), "birch", stock(0), "oak", stock(4), "stick", stock(1));
        var resources = new SupplyResources(stock, List.of(bakery, sticks), Map.of(), Map.of(), reserve);
        assertEquals(OptionalLong.of(0), resources.readyAt(bakery, 2, 0));
        assertTrue(resources.readyAt(bakery, 3, 0).isEmpty());
        assertEquals(Map.of("oak", 2L, "birch", 2L), resources.requirements(bakery, 4, 0).fuelQuantities());
        resources.commit(bakery, 2, 2, 0);
        resources.allocateLabour(bakery, 2, 0);
        assertEquals(OptionalLong.of(0), resources.readyAt(sticks, 1, 0));
        resources.commit(sticks, 1, 1, 0);
        resources.allocateLabour(sticks, 1, 0);
        assertTrue(resources.readyAt(bakery, 1, 2).isEmpty());

        var unselected = new SupplyResources(stock, List.of(bakery, sticks), Map.of(), Map.of(),
                Map.of(bakery.id(), reserve.get(bakery.id())));
        assertEquals(OptionalLong.of(0), unselected.readyAt(bakery, 4, 0));
    }

    @Test void unavailableOrAlreadyProvisionedInputsDoNotWithholdFallbackFuel() {
        var bakery = new SupplyPlanner.Process("bakery", "bread", 1, Map.of("wheat", 3), 300,
                Map.of("birch", 300L, "oak", 300L), 0, 1, 1, 4);
        var tool = new SupplyPlanner.Process("tool", "hoe", 1, Map.of("oak", 2, "stone", 1), 0, Map.of(), 0, 1, 1, 1);
        var reserve = Map.of(bakery.id(), new SupplyPlanner.ProcessLimit("bread", 4, Set.of("birch")),
                tool.id(), new SupplyPlanner.ProcessLimit("tool", 1));
        var stock = Map.of("wheat", stock(12), "birch", stock(0), "oak", stock(4), "stone", stock(0), "hoe", stock(0));
        var resources = new SupplyResources(stock, List.of(bakery, tool), Map.of(), Map.of(), reserve);
        assertEquals(OptionalLong.of(0), resources.readyAt(bakery, 4, 0));

        var port = new ProductionChainAllocation.ProcessStock("forge", Map.of("oak", 2L, "stone", 1L), Map.of(), 0);
        var delivered = new SupplyResources(stock, List.of(bakery, tool), Map.of(), Map.of(tool.id(), port), reserve);
        assertEquals(OptionalLong.of(0), delivered.readyAt(bakery, 4, 0));
        assertEquals(OptionalLong.of(0), delivered.readyAt(tool, 1, 0));
    }

    @Test void delayedFuelKeepsItsDateAndRoundedHeatBelongsToTheSameStation() {
        var first = oven("first");
        var laterCoal = new SupplyPlanner.Stock(0, 1, 0, 0, 0, 0, 1, POLICY, List.of(new SupplyPlanner.Arrival(1, 500)));
        var resources = new SupplyResources(Map.of("wheat", stock(6), "coal", laterCoal, "plank", stock(2)),
                List.of(first), Map.of(), Map.of(first.id(), new ProductionChainAllocation.ProcessStock("first", Map.of(), Map.of(), 0)),
                Map.of(first.id(), new SupplyPlanner.ProcessLimit("bread", 2, Set.of("coal"))));
        assertEquals(OptionalLong.of(0), resources.readyAt(first, 1, 0));
        assertEquals(OptionalLong.of(500), resources.readyAt(first, 2, 0), "tomorrow's coal is not today's inventory");
        resources.commit(first, 1, 1, 0);
        resources.allocateLabour(first, 1, 0);
        assertEquals(OptionalLong.of(500), resources.readyAt(first, 1, 1), "280 surplus heat is below one full 320-heat batch");
        assertEquals(Map.of("coal", 1L), resources.requirements(first, 1, 1).fuelQuantities());
    }

    @Test void aCombustibleIngredientCannotEraseTheSecuredFuelPrefixFromThePublishedPlan() {
        var recipe = new SupplyPlanner.Process("dryer", "product", 1, Map.of("wood", 1), 1,
                Map.of("coal", 1L, "wood", 1L), 0, 1, 1, 4);
        var resources = new SupplyResources(Map.of("wood", stock(4), "coal", stock(0)), List.of(recipe), Map.of(), Map.of(),
                Map.of(recipe.id(), new SupplyPlanner.ProcessLimit("product", 4, Set.of("coal"))));
        assertEquals(OptionalLong.of(0), resources.readyAt(recipe, 2, 0));
        assertTrue(resources.readyAt(recipe, 3, 0).isEmpty());
        resources.commit(recipe, 4, 2, 0);
        var planned = resources.plannedProcesses().getFirst();
        assertEquals(Map.of("wood", 4L), planned.inputs());
        assertEquals(Map.of("wood", 2L, "coal", 2L), planned.fuels(),
                "the plan must retain the actual two wood fuel plus recovery for the other two batches");
        assertTrue(resources.readyAt(recipe, 1, 2).isEmpty(), "all four physical wood units were spent exactly once");
    }
}
