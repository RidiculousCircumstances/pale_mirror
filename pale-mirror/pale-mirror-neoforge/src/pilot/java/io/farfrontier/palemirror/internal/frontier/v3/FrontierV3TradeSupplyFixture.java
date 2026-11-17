package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import net.minecraft.server.MinecraftServer;

/** Finite seller harvest and buyer baking inputs. No trade, price, permission,
 * worker, route, delivery, payment or produced bread is arranged. */
final class FrontierV3TradeSupplyFixture {
    static final String PROPERTY = "pale_mirror.frontier_v3.pilot.trade_supply_input";
    private FrontierV3TradeSupplyFixture() { }
    static void start(MinecraftServer server, FrontierRuleset rules) {
        var level = FrontierV3PhysicalWorld.require(server); var genesis = FrontierV3WorldGenesis.prepare(level, rules);
        var buyer = genesis.bootstrap().settlements().getFirst().id(); var seller = genesis.bootstrap().settlements().get(1).id();
        var initial = FrontierV3PilotStockInputs.prepare(FrontierV3WorldGenesis.initialResources(genesis), buyer, Set.of("minecraft:wheat", "minecraft:bread"),
                Map.of("minecraft:bread", 16, "minecraft:spruce_log", 64, rules.clinical().bandage(), 4), "trade-buyer-input");
        initial = FrontierV3PilotStockInputs.prepare(initial, seller, Set.of("minecraft:wheat", "minecraft:bread"), Map.of("minecraft:wheat", 768, "minecraft:bread", 16), "trade-seller-harvest");
        FrontierV3PersistentHosts.start(server, genesis, initial.equipment(), initial.stock());
        io.farfrontier.palemirror.PaleMirrorMod.LOGGER.info("PMV3_TRADE_INPUT buyer={} seller={} finiteHarvest=768 forcedTrade=false forcedJobs=false forcedOutput=false", buyer, seller);
    }
}
