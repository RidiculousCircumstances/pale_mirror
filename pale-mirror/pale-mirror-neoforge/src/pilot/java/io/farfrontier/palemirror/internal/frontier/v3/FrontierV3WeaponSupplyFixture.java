package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import net.minecraft.server.MinecraftServer;

/** Finite workshop inputs and one unserviceable returned sword. No usable weapon,
 * appointment, worker, manufacturing result or journey is arranged. */
final class FrontierV3WeaponSupplyFixture {
    static final String PROPERTY = "pale_mirror.frontier_v3.pilot.weapon_supply_input";
    private FrontierV3WeaponSupplyFixture() { }
    static void start(MinecraftServer server, FrontierRuleset rules) {
        var level = FrontierV3PhysicalWorld.require(server); var genesis = FrontierV3WorldGenesis.prepare(level, rules);
        var home = genesis.bootstrap().settlements().getFirst().id();
        var initial = FrontierV3PilotStockInputs.prepare(FrontierV3WorldGenesis.initialResources(genesis), home, Set.of(),
                Map.of("minecraft:iron_ingot", 16, "pale_mirror:cotton", 32, "minecraft:spruce_log", 32,
                        "minecraft:coal", 32, GuardAmmunition.ARROW, 128, "minecraft:stick", 16,
                        "minecraft:spruce_planks", 4, "minecraft:string", 4, rules.clinical().bandage(), 4), "weapon-input");
        var equipment = new ArrayList<>(initial.equipment());
        var layout = new FrontierV3InitialSourceContent(level, genesis.bootstrap().worldId(), equipment, initial.stock());
        ResourceStockGenesis.Source selected = null; int slot = -1;
        for (var source : initial.stock().stream().filter(value -> value.settlement().equals(home)).findFirst().orElseThrow().sources()) {
            if (source.container().storage().filter(value -> value.role() == ResourceStorageRole.WAREHOUSE).isEmpty()) continue;
            var occupied = layout.occupiedSlots(source.container().id());
            for (int candidate : source.container().compartmentLayout().slots(ContainerSectionId.STOCK).stream().sorted().toList())
                if (!occupied.contains(candidate)) { selected = source; slot = candidate; break; }
            if (selected != null) break;
        }
        if (selected == null) throw new IllegalStateException("weapon input has no free warehouse slot");
        var definition = rules.tools().require("minecraft:iron_sword");
        equipment.add(new ExactEquipmentGenesis(new ExactItemStack(new SubjectId("item:weapon-input-worn"), home, definition.itemKind(), 1,
                new InventoryCustody.ContainerSlot(selected.container().id(), slot), new ItemCondition(definition.pristine().maximumDamage(), 249)),
                selected.container(), selected.surface(), selected.custody()));
        FrontierV3PersistentHosts.start(server, genesis, equipment, initial.stock());
        io.farfrontier.palemirror.PaleMirrorMod.LOGGER.info("PMV3_WEAPON_INPUT home={} usableWeapons=0 wornSword=249 finiteWorkshopInputs=true forcedJobs=false forcedOutput=false", home);
    }
}
