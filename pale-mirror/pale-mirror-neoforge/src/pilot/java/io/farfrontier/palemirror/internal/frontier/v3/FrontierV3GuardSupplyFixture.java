package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import net.minecraft.server.MinecraftServer;
import java.util.*;

/** One explicit finite stock input. Ordinary economy selects workers, duties, routes and posts. */
final class FrontierV3GuardSupplyFixture {
    static final String PROPERTY = "pale_mirror.frontier_v3.pilot.guard_supply_input";
    static void start(MinecraftServer server, FrontierRuleset rules) {
        var level = FrontierV3PhysicalWorld.require(server);
        var genesis = FrontierV3WorldGenesis.prepare(level, rules);
        var initial = FrontierV3WorldGenesis.initialResources(genesis); var home = genesis.bootstrap().settlements().getFirst();
        var layout = new FrontierV3InitialSourceContent(level, genesis.bootstrap().worldId(), initial.equipment(), initial.stock());
        ResourceStockGenesis.Source selected = null; int free = -1;
        for (var source : initial.stock().stream().filter(stock -> stock.settlement().equals(home.id())).findFirst().orElseThrow().sources()) {
            if (source.container().storage().filter(policy -> policy.role() == ResourceStorageRole.WAREHOUSE).isEmpty()) continue;
            var occupied = layout.occupiedSlots(source.container().id());
            for (int slot : source.container().compartmentLayout().slots(ContainerSectionId.STOCK).stream().sorted().toList())
                if (!occupied.contains(slot)) { selected = source; free = slot; break; }
            if (selected != null) break;
        }
        if (selected == null) throw new IllegalStateException("guard supply input has no real free warehouse slot");
        var definition = Objects.requireNonNull(rules.tools().definitions().get("minecraft:iron_sword"), "guard supply requires its installed weapon definition");
        var sword = new ExactEquipmentGenesis(new ExactItemStack(new SubjectId("item:guard-supply-input"), home.id(), definition.itemKind(), 1,
                new InventoryCustody.ContainerSlot(selected.container().id(), free), definition.pristine()), selected.container(), selected.surface(), selected.custody());
        if (!GuardEquipment.REQUIREMENTS.serviceable(rules.tools(), sword.item())) throw new IllegalStateException("guard supply has no melee capability");
        var equipment = new ArrayList<>(initial.equipment()); equipment.add(sword);
        FrontierV3PersistentHosts.start(server, genesis, equipment, initial.stock());
        io.farfrontier.palemirror.PaleMirrorMod.LOGGER.info("PMV3_GUARD_SUPPLY_INPUT home={} item={} container={} slot={} position={} forcedAppointment=false",
                home.id(), sword.item().id(), selected.container().id(), free, selected.surface().position());
    }
    private FrontierV3GuardSupplyFixture() { }
}
