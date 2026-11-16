package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.ExactEquipmentGenesis;
import java.util.*;
import net.minecraft.server.MinecraftServer;

/** Arranged worn capital and finite ready materials for the manufacture/use
 * boundary. This cannot establish raw-material self-supply or steady-state balance. */
final class FrontierV3ToolRenewalFixture {
    static final String PROPERTY = "pale_mirror.frontier_v3.pilot.tool_renewal_input";
    private FrontierV3ToolRenewalFixture() { }
    static void start(MinecraftServer server, FrontierRuleset rules) {
        var genesis = FrontierV3WorldGenesis.prepare(FrontierV3PhysicalWorld.require(server), rules);
        var home = genesis.bootstrap().settlements().getFirst().id();
        var additions = Map.of("minecraft:wheat", 24, "minecraft:coal", 1, "minecraft:iron_ingot", 12,
                "minecraft:cobblestone", 4, "minecraft:stick", 16);
        var initial = FrontierV3PilotStockInputs.prepare(FrontierV3WorldGenesis.initialResources(genesis), home,
                Set.of(FoodCatalog.BREAD), additions, "tool-renewal-input");
        var equipment = new ArrayList<ExactEquipmentGenesis>(); var changed = new TreeMap<String, Integer>();
        for (var source : initial.equipment()) {
            String kind = source.item().itemKind();
            int remaining = kind.endsWith("_axe") ? 3 : kind.endsWith("_pickaxe") || kind.endsWith("_shovel") ? 1 : 0;
            if (remaining > 0 && source.item().economicOwnerId().equals(home)) {
                var condition = source.item().condition(); remaining = Math.min(remaining, condition.remaining());
                equipment.add(new ExactEquipmentGenesis(source.item().withCondition(new ItemCondition(condition.maximumDamage(), condition.maximumDamage() - remaining)),
                        source.container(), source.surface(), source.custody())); changed.merge(kind, 1, Math::addExact);
            } else equipment.add(source);
        }
        if (changed.keySet().stream().noneMatch(value -> value.endsWith("_pickaxe")) || changed.keySet().stream().noneMatch(value -> value.endsWith("_shovel")))
            throw new IllegalArgumentException("tool renewal fixture has no declared mining capital");
        FrontierV3PersistentHosts.start(server, genesis, equipment, initial.stock());
        io.farfrontier.palemirror.PaleMirrorMod.LOGGER.info("PMV3_TOOL_RENEWAL_INPUT home={} wornEquipment={} axeRemaining=3 miningRemaining=1 materials={} forcedJobs=false replacementTools=false rawMaterialSelfSupplyAcceptance=false",
                home, changed, additions);
    }
}
