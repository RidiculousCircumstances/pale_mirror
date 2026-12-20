package io.farfrontier.palemirror.frontier.v3.model.supply;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import org.junit.jupiter.api.Test;

class EquipmentRecoveryOutputTest {
    private ProductionChainAllocation.Selection plan(int coal, long labour, long delivery, int ripe, boolean cycle) {
        var use = new EquipmentTimeline.Use(List.of(new EquipmentTimeline.Item("existing", "field", 1000, 0)), false, OptionalLong.empty());
        var wear = new FiniteProductionCapacity(Map.of("existing", 10L), java.util.stream.IntStream.rangeClosed(1, 18)
                .mapToObj(n -> new FiniteProductionCapacity.Limit(n, n)).toList()).timed(use);
        var field = new SupplyPlanner.Process("field", "grain", 1, Map.of(), 0, Map.of(), 0, 100, 10, 18, 10,
                Map.of("farmer", labour), 1, List.of(new SupplyPlanner.OutputRelease(100, 10),
                new SupplyPlanner.OutputRelease(ripe, 18)), Optional.of(wear));
        var bakery = new SupplyPlanner.Process("bakery", "bread", 1, Map.of("grain", 3), 0, Map.of(), 0, 5, 5, 6);
        var forge = new SupplyPlanner.Process("forge", "hoe", 1, Map.of("iron", 1), 1, Map.of(cycle ? "grain" : "coal", 50L), 0, 120, 120, 1);
        var stock = Map.of("iron", 1L, "coal", (long) coal, "grain", 0L, "hoe", 1L, "bread", 0L);
        var planner = new ProductionChainAllocation(List.of(field, bakery, forge), stock, Map.of(), Map.of("farmer", labour), Map.of(), stock)
                .withRecovery(Map.of("field", List.of(new EquipmentTimeline.Recovery("hoe", 8, 1000, delivery))));
        return planner.allocate("bread", 6, 1000, Set.of("bakery"));
    }

    @Test void toolReceiptChangesTheForecastButDoesNotReleaseUnconfirmedWork() {
        var choice = plan(1, 1000, 50, 180, false);
        assertEquals(6, choice.quantity());
        var execution = choice.next().executable(Map.of("field", 18L));
        var releases = execution.current().plannedProcesses();
        assertEquals(Map.of("field", 10L, "forge", 1L, "bakery", 3L), releases.stream().collect(
                java.util.stream.Collectors.toMap(p -> p.process(), p -> p.batches())));
        assertEquals(Map.of("bread", 3L), execution.conditionalDemand());
        var witness = choice.next().materialWitness().orElseThrow();
        var second = witness.events().stream().filter(e -> e.process().equals("field") && execution.deferred().contains(e.id())).findFirst().orElseThrow();
        assertTrue(second.startsAt() >= 170);
        assertTrue(witness.transfers().stream().anyMatch(t -> witness.supplies().get(t.source()).item().equals("hoe")
                && witness.supplies().get(t.source()).event().isPresent()
                && witness.requirements().get(t.consumer()).event().equals(Optional.of(second.id()))));
        assertTrue(choice.next().executable(Map.of("field", 0L)).current().plannedProcesses().stream()
                .noneMatch(p -> p.process().equals("field") || p.process().equals("bakery")));
    }

    @Test void repairMustFollowPhysicalUseAndItsReturnCannotMeetAProtectedMinimum() {
        var use = new EquipmentTimeline.Use(List.of(new EquipmentTimeline.Item("hoe", "worker", 1000, 0)), false, OptionalLong.empty());
        var wear = new FiniteProductionCapacity(Map.of("hoe", 1L), List.of(
                new FiniteProductionCapacity.Limit(1, 1), new FiniteProductionCapacity.Limit(2, 2))).timed(use);
        var source = new SupplyPlanner.Process("field", "grain", 1, Map.of(), 0, Map.of(), 0, 10, 10, 2, 10,
                Map.of("farmer", 100L), 1, List.of(), Optional.of(wear));
        var target = new FiniteProductionCapacity(Map.of("maintenance:hoe", 1L),
                List.of(new FiniteProductionCapacity.Limit(1, 1))).timed(EquipmentTimeline.Use.repair("hoe"));
        var repair = new SupplyPlanner.Process("forge", "service:hoe", 1, Map.of("wood", 1), 0, Map.of(), 0, 20, 20, 1, 0,
                Map.of(), 1, List.of(), Optional.of(target));
        var stock = Map.of("grain", 0L, "wood", 1L);
        var planner = new ProductionChainAllocation(List.of(source), stock, Map.of(), Map.of("farmer", 100L), Map.of(), stock)
                .withServices(List.of(new FiniteProductionService("service:hoe", List.of(repair), Map.of(), 100)))
                .withRecovery(Map.of("field", List.of(new EquipmentTimeline.Recovery("service:hoe", 1, 1000, 5))));
        var result = planner.allocate("grain", 2, 100, Set.of("field"));
        assertEquals(2, result.quantity());
        var releases = result.next().releases();
        assertEquals(3, releases.size());
        assertEquals("forge", releases.get(1).process());
        assertTrue(releases.get(1).startsAt() >= releases.getFirst().releasedAt());
        assertTrue(releases.getLast().startsAt() >= releases.get(1).releasedAt() + 5);
        assertEquals(2, result.next().executable(Map.of("field", 2L)).current().releases().size());
        var mandatory = planner.allocateRequiredAll(List.of(new ProductionChainAllocation.Request("grain", 2, 100, Set.of("field"), 0)));
        assertFalse(mandatory.requestedCoverageComplete());
    }

    @Test void aFuturePickCannotMineItsOwnStartingFuel() {
        var use = new EquipmentTimeline.Use(List.of(new EquipmentTimeline.Item("old", "shaft", 1000, 0)), false, OptionalLong.empty());
        var wear = new FiniteProductionCapacity(Map.of("old", 0L), List.of(new FiniteProductionCapacity.Limit(1, 1))).timed(use);
        var mine = new SupplyPlanner.Process("mine", "coal", 1, Map.of(), 0, Map.of(), 0, 10, 10, 1, 10,
                Map.of("miner", 100L), 1, List.of(), Optional.of(wear));
        var forge = new SupplyPlanner.Process("forge", "pick", 1, Map.of(), 1, Map.of("coal", 50L), 0, 10, 10, 1);
        for (long seed : List.of(0L, 1L)) {
            var stock = Map.of("coal", seed, "pick", 0L);
            var result = new ProductionChainAllocation(List.of(mine, forge), stock, Map.of(), Map.of("miner", 100L), Map.of(), stock)
                    .withRecovery(Map.of("mine", List.of(new EquipmentTimeline.Recovery("pick", 1, 1000, 1))))
                    .allocateNewOutput("coal", 1, 100, Set.of("mine"));
            assertEquals(seed, result.quantity());
        }
    }

    @Test void existingStockCannotFundTheReplacementAndOwnerLimitsRemainBinding() {
        assertEquals(3, plan(0, 1000, 50, 180, false).quantity());
        assertEquals(3, plan(1, 100, 50, 180, false).quantity());
        assertEquals(3, plan(1, 1000, 900, 180, false).quantity());
        assertEquals(3, plan(1, 1000, 50, 1100, false).quantity());
        // One of ten physically available units can seed the forge, leaving 17.
        assertEquals(5, plan(0, 1000, 50, 180, true).quantity());
    }
}
