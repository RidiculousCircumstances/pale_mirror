package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPriority;
import io.farfrontier.palemirror.frontier.v3.model.tooling.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class StoppedTradePriorityTest {
    private static final FrontierRuleset RULES = FrontierRulesets.installed("frontier-v3-natural-solo-30-r18");
    private static final String PICKAXE = "minecraft:stone_pickaxe";

    private static EquipmentStockProjection.Deficit miners(int needed, int missing, long wear) {
        var operation = RULES.tools().require(PICKAXE).abilities().entrySet().stream().sorted(Map.Entry.comparingByKey())
                .map(entry -> new ToolRequirement(entry.getKey(), entry.getValue(), 1)).filter(value -> !RULES.tools().require(PICKAXE).makeshift(value)).findFirst().orElseThrow();
        return new EquipmentStockProjection.Deficit(new EquipmentDemand("mining", List.of(new EquipmentRequirement.Operation(operation)), needed,
                wear == 0 ? Optional.empty() : Optional.of(new EquipmentDemand.Wear(wear, 10)), EquipmentDemand.Acquisition.PRODUCE_OR_BUY), missing, wear);
    }
    private static EquipmentStockProjection.Deficit farmers(int needed, int missing, long wear, long lacking) {
        var hoe = RULES.tools().require("minecraft:stone_hoe");
        var operation = hoe.abilities().entrySet().stream().map(entry -> new ToolRequirement(entry.getKey(), entry.getValue(), 1))
                .filter(value -> !hoe.makeshift(value)).findFirst().orElseThrow();
        return new EquipmentStockProjection.Deficit(new EquipmentDemand("field", List.of(new EquipmentRequirement.Operation(operation)), needed,
                Optional.of(new EquipmentDemand.Wear(wear, 10)), EquipmentDemand.Acquisition.PRODUCE_OR_BUY), missing, lacking);
    }
    @Test void aNearlySpentPickaxeGoesBeforeOneMoreHoe() {
        var pick = miners(7, 6, 620);
        var some = SettlementProductionPlanning.scarceTools(RULES, List.of(farmers(20, 13, 700, 217), pick));
        assertTrue(some.get(PICKAXE).compareTo(some.get("minecraft:stone_hoe")) < 0, some.toString());
        assertFalse(SettlementProductionPlanning.scarceTools(RULES, List.of(farmers(20, 13, 700, 0))).containsKey("minecraft:stone_hoe"), "spare hands can wait");
        var worse = SettlementProductionPlanning.scarceTools(RULES, List.of(farmers(20, 20, 700, 700), new EquipmentStockProjection.Deficit(pick.demand(), 0, 60)));
        assertTrue(worse.get("minecraft:stone_hoe").compareTo(worse.get(PICKAXE)) < 0, "the worse shortage goes first");
        assertFalse(RULES.labour().commonWork().orElseThrow().scarceToolsFirst());
        assertTrue(FrontierRulesets.installed("frontier-v3-natural-solo-30-r19").labour().commonWork().orElseThrow().scarceToolsFirst());
    }
    @Test void onlyATradeWithoutAnyUsableToolComesFirst() {
        var stopped = SettlementProductionPlanning.stoppedTrades(RULES, List.of(miners(2, 2, 75)));
        assertTrue(stopped.containsKey(PICKAXE), stopped.toString());
        assertTrue(stopped.get(PICKAXE).compareTo(new SupplyPriority(SupplyPriority.Tier.RESERVE, 0, 128, 128)) < 0, "before goods for the store");
        assertTrue(stopped.get(PICKAXE).compareTo(new SupplyPriority(SupplyPriority.Tier.CRITICAL, 9000, 1, 300)) > 0, "after urgent food");
        assertEquals(Map.of(), SettlementProductionPlanning.stoppedTrades(RULES, List.of(miners(2, 1, 75))), "one miner still works");
        assertEquals(Map.of(), SettlementProductionPlanning.stoppedTrades(RULES, List.of(miners(2, 2, 0))), "arms are not a trade");
    }
}
