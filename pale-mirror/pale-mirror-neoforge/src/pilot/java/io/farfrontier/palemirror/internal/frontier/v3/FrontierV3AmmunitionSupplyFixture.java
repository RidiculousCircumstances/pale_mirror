package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import net.minecraft.server.MinecraftServer;

/** Finite equipment, one initial magazine and raw stock; all employment, production and combat remain ordinary owner work. */
final class FrontierV3AmmunitionSupplyFixture {
    static final String PROPERTY = "pale_mirror.frontier_v3.pilot.ammunition_supply_input";
    private FrontierV3AmmunitionSupplyFixture() { }
    static void start(MinecraftServer server, FrontierRuleset rules) {
        var level = FrontierV3PhysicalWorld.require(server); var genesis = FrontierV3WorldGenesis.prepare(level, rules);
        var home = genesis.bootstrap().settlements().getFirst().id();
        var initial = FrontierV3PilotStockInputs.prepare(FrontierV3WorldGenesis.initialResources(genesis), home, Set.of(GuardAmmunition.ARROW),
                Map.of(GuardAmmunition.ARROW, 32, "pale_mirror:cotton", 32, "minecraft:raw_iron", 16, "minecraft:spruce_log", 32, "minecraft:coal", 32), "ammunition-input");
        var equipment = new ArrayList<>(initial.equipment());
        for (int ordinal = 0; ordinal < 3; ordinal++) {
            var layout = new FrontierV3InitialSourceContent(level, genesis.bootstrap().worldId(), equipment, initial.stock());
            ResourceStockGenesis.Source selected = null; int slot = -1;
            for (var source : initial.stock().stream().filter(value -> value.settlement().equals(home)).findFirst().orElseThrow().sources()) {
                if (source.container().storage().filter(value -> value.role() == ResourceStorageRole.WAREHOUSE).isEmpty()) continue;
                var occupied = layout.occupiedSlots(source.container().id());
                for (int candidate : source.container().compartmentLayout().slots(ContainerSectionId.STOCK).stream().sorted().toList())
                    if (!occupied.contains(candidate)) { selected = source; slot = candidate; break; }
                if (selected != null) break;
            }
            if (selected == null) throw new IllegalStateException("ammunition input has no free real warehouse slot");
            var definition = rules.tools().require(ordinal == 2 ? "minecraft:crossbow" : "minecraft:iron_sword");
            equipment.add(new ExactEquipmentGenesis(new ExactItemStack(new SubjectId("item:ammunition-input-" + ordinal), home, definition.itemKind(), 1,
                    new InventoryCustody.ContainerSlot(selected.container().id(), slot), definition.pristine()), selected.container(), selected.surface(), selected.custody()));
        }
        FrontierV3PersistentHosts.start(server, genesis, equipment, initial.stock());
        io.farfrontier.palemirror.PaleMirrorMod.LOGGER.info("PMV3_AMMUNITION_INPUT home={} arrows=32 weapons=3 finiteRawStock=true forcedJobs=false forcedOutput=false", home);
    }
}
