package io.farfrontier.palemirror.frontier.v3.model.supply;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.tooling.*;
import org.junit.jupiter.api.Test;

class EquipmentTimelineTest {
    @Test void twoConcurrentHarvestsCanExhaustPositionsWithoutExhaustingWear() {
        var rules = FrontierRulesets.installed("frontier-v3-natural-resources-r41");
        var hoe = "minecraft:stone_hoe";
        long lead = rules.goodsTrade().supplyPlanning().commodities().get(hoe).leadTicks();
        long harvest = lead + 149;
        var field = new EquipmentDemand("field", List.of(new ToolRequirement(ToolAbilities.TILL, 0, 1)), 2, 2, 8)
                .supporting(Set.of("minecraft:wheat"), ActorActivityKind.FIELD_HARVEST);
        var tool = new EquipmentTimeline.Item("hoe", "store", 1250, 0);
        var finite = new FiniteProductionCapacity(Map.of("hoe", 20L), List.of(
                new FiniteProductionCapacity.Limit(1, 1), new FiniteProductionCapacity.Limit(2, 2)))
                .timed(new EquipmentTimeline.Use(List.of(tool), false, OptionalLong.empty()));
        var crop = new SupplyPlanner.Process("crop", "minecraft:wheat", 1, Map.of(), 0, Map.of(), 0, harvest, 8, 2, 8,
                Map.of("one", 8L, "two", 8L), 1, List.of(new SupplyPlanner.OutputRelease(harvest, 2)), Optional.of(finite));
        var deficit = new EquipmentStockProjection.Deficit(field, 1, 0);
        var first = EquipmentWearValuation.firstShortage(deficit, List.of(crop), harvest + 400);
        assertEquals(new EquipmentWearValuation.Shortage(harvest, true, false), first.orElseThrow());
        assertEquals(149, EquipmentWearValuation.serviceDeadline(first, rules, hoe, harvest + 400, 149));
        assertEquals(harvest + 400, EquipmentWearValuation.serviceDeadline(first, rules, hoe, harvest + 400, 150));
        assertTrue(EquipmentWearValuation.firstShortage(deficit, List.of(crop), harvest - 1).isEmpty());
        assertTrue(EquipmentWearValuation.firstShortage(deficit, List.of(), harvest + 400).isEmpty());
    }

    private static SupplyPlanner.Process visit(String product, long at) {
        var axe = new EquipmentTimeline.Item("axe", "worker", 900, 0);
        var finite = new FiniteProductionCapacity(Map.of("axe", 4L), List.of(new FiniteProductionCapacity.Limit(3, 3)))
                .timed(new EquipmentTimeline.Use(List.of(axe), false, OptionalLong.empty()));
        return new SupplyPlanner.Process("tree-" + product, product, 1, Map.of(), 0, Map.of(), 0, at, 8, 3, 8,
                Map.of("worker", 32L), 1, List.of(new SupplyPlanner.OutputRelease(at, 3)), Optional.of(finite));
    }

    @Test void twoKindsOfLogConsumeOneSharedAxeAcrossDatedVisits() {
        var axe = new EquipmentDemand("forestry", List.of(new ToolRequirement(ToolAbilities.CHOP, 0, 3)), 1, 6, 8);
        var gap = new EquipmentStockProjection.Deficit(axe, 0, 3);
        var visits = List.of(visit("oak", 120), visit("birch", 70));
        assertEquals(new EquipmentWearValuation.Shortage(120, false, true),
                EquipmentWearValuation.firstShortage(gap, visits, 120).orElseThrow());
        var exhausted = new EquipmentStockProjection.Deficit(axe, 1, 6);
        assertEquals(new EquipmentWearValuation.Shortage(70, true, true),
                EquipmentWearValuation.firstShortage(exhausted, visits, 120).orElseThrow());
    }

    @Test void aForecastIsNotASecondAxeAndTheTwoPhysicalLimitsHaveIndependentDates() {
        var activity = new EquipmentDemand("supplier", List.of(new ToolRequirement(ToolAbilities.CHOP, 0, 3)), 2, 9, 8);
        var stock = new EquipmentStockProjection.Deficit(activity, 1, 3);
        var birch = visit("first", 70);
        var schedule = EquipmentWearValuation.forecast(stock, List.of(birch, visit("second", 70), visit("third", 170)), 180);
        assertEquals(OptionalLong.of(70), schedule.positions());
        assertEquals(OptionalLong.of(170), schedule.wear());
        var alternative = EquipmentWearValuation.forecast(stock, List.of(birch, birch, visit("third", 170)), 180);
        assertEquals(OptionalLong.empty(), alternative.positions());
        assertEquals(OptionalLong.empty(), alternative.wear());
    }

    @Test void exhaustedOrAlreadyLateIsDifferentFromNoDatedGapAndKeepsRecoveryOpen() {
        var rules = FrontierRulesets.installed("frontier-v3-natural-twelve-r43");
        var axe = new EquipmentDemand("forestry", List.of(new ToolRequirement(ToolAbilities.CHOP, 0, 3)), 1, 6, 8);
        var pick = new EquipmentDemand("mining", List.of(new ToolRequirement(ToolAbilities.MINE, 0, 3)), 1, 6, 8);
        for (var need : List.of(axe, pick)) {
            String kind = need == axe ? "minecraft:stone_axe" : "minecraft:stone_pickaxe";
            long lead = rules.goodsTrade().supplyPlanning().commodities().get(kind).leadTicks();
            long end = lead + 900;
            var exhausted = new EquipmentStockProjection.Deficit(need, 1, 6);
            var onTime = EquipmentWearValuation.firstShortage(exhausted, List.of(visit("first", lead + 1)), end);
            assertEquals(1, EquipmentWearValuation.serviceDeadline(onTime, rules, kind, end, 1));
            var late = EquipmentWearValuation.firstShortage(exhausted, List.of(visit("first", lead)), end);
            assertEquals(lead, late.orElseThrow().tick());
            assertEquals(end, EquipmentWearValuation.serviceDeadline(late, rules, kind, end, 1));
            assertTrue(EquipmentWearValuation.firstShortage(exhausted, List.of(), end).isEmpty());
        }
    }
    @Test void oneToolWaitsForDeliveryAndRepairAndARejectedBranchDoesNotLockIt() {
        var item = new EquipmentTimeline.Item("hoe", "store", 1250, 10);
        var use = new EquipmentTimeline.Use(List.of(item), false, OptionalLong.empty());
        var times = new EquipmentTimeline();
        assertFalse(times.occupy(use, 9, 15));
        assertTrue(times.occupy(use, 10, 20));
        assertFalse(times.occupy(use, 17, 22));
        var branch = new EquipmentTimeline(times);
        assertTrue(branch.occupy(EquipmentTimeline.Use.repair("hoe"), 20, 30));
        assertFalse(branch.occupy(use, 120, 121));
        assertTrue(times.occupy(new EquipmentTimeline.Use(List.of(item), true, OptionalLong.of(5)), 20, 30));
        assertFalse(times.occupy(use, 31, 35));
        assertTrue(times.occupy(use, 35, 40));
    }
}
