package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.ExactEquipmentGenesis;
import java.util.*;
import net.minecraft.server.MinecraftServer;

/** Explicit test-only capital pressure. The renewal basis adds finite materials;
 * the self-supply basis removes materials and relies on ordinary resource work.
 * Neither setup alone establishes a lifecycle or long-term balance. */
final class FrontierV3ToolRenewalFixture {
    static final String PROPERTY = "pale_mirror.frontier_v3.pilot.tool_renewal_input";
    static final String SELF_SUPPLY_PROPERTY = "pale_mirror.frontier_v3.pilot.self_supply_input";
    private FrontierV3ToolRenewalFixture() { }
    static void start(MinecraftServer server, FrontierRuleset rules) {
        var genesis = FrontierV3WorldGenesis.prepare(FrontierV3PhysicalWorld.require(server), rules);
        var home = genesis.bootstrap().settlements().getFirst().id();
        boolean selfSupply = Boolean.getBoolean(SELF_SUPPLY_PROPERTY);
        if (selfSupply && Boolean.getBoolean(PROPERTY)) throw new IllegalArgumentException("select one tool input basis");
        var ordinary = FrontierV3WorldGenesis.initialResources(genesis);
        var removals = selfSupply ? ordinary.stock().stream().filter(value -> value.settlement().equals(home))
                .flatMap(value -> value.resources().lots().values().stream()).map(ResourceLot::itemKind).filter(kind -> !kind.equals(FoodCatalog.BREAD))
                    .collect(java.util.stream.Collectors.toSet()) : Set.of(FoodCatalog.BREAD);
        var additions = selfSupply ? Map.<String, Integer>of() : Map.of("minecraft:wheat", 24, "minecraft:coal", 1, "minecraft:iron_ingot", 12,
                "minecraft:cobblestone", 4, "minecraft:stick", 16);
        var initial = FrontierV3PilotStockInputs.prepare(ordinary, home,
                removals, additions, selfSupply ? "self-supply-input" : "tool-renewal-input");
        var equipment = new ArrayList<ExactEquipmentGenesis>(); var changed = new TreeMap<String, Integer>();
        for (var source : initial.equipment()) {
            String kind = source.item().itemKind();
            int remaining = kind.endsWith("_axe") ? (selfSupply ? 32 : 3) : kind.endsWith("_pickaxe") ? (selfSupply ? 24 : 1) : kind.endsWith("_shovel") ? (selfSupply ? 32 : 1) : 0;
            if (remaining > 0 && source.item().economicOwnerId().equals(home)) {
                var condition = source.item().condition(); remaining = Math.min(remaining, condition.remaining());
                equipment.add(new ExactEquipmentGenesis(source.item().withCondition(new ItemCondition(condition.maximumDamage(), condition.maximumDamage() - remaining)),
                        source.container(), source.surface(), source.custody())); changed.merge(kind, 1, Math::addExact);
            } else equipment.add(source);
        }
        if (changed.keySet().stream().noneMatch(value -> value.endsWith("_pickaxe")) || changed.keySet().stream().noneMatch(value -> value.endsWith("_shovel")))
            throw new IllegalArgumentException("tool renewal fixture has no declared mining capital");
        FrontierV3PersistentHosts.start(server, genesis, equipment, initial.stock());
        if (selfSupply) io.farfrontier.palemirror.PaleMirrorMod.LOGGER.info(
                "PMV3_SELF_SUPPLY_INPUT home={} wornEquipment={} axeRemaining=32 pickRemaining=24 shovelRemaining=32 removedMaterialKinds={} materialsAdded=false forcedJobs=false replacementTools=false", home, changed, removals);
        else io.farfrontier.palemirror.PaleMirrorMod.LOGGER.info("PMV3_TOOL_RENEWAL_INPUT home={} wornEquipment={} axeRemaining=3 miningRemaining=1 materials={} forcedJobs=false replacementTools=false rawMaterialSelfSupplyAcceptance=false",
                home, changed, additions);
    }
}
