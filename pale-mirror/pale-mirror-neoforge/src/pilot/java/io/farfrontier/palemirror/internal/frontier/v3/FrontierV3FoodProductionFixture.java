package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import net.minecraft.server.MinecraftServer;

/** Explicit finite fresh-world setup for the production/delivery boundary.
 * No worker, job, route, machine progress or resource result is arranged. This
 * is not acceptance of renewable cultivation in an ordinary natural world. */
final class FrontierV3FoodProductionFixture {
    static final String PROPERTY = "pale_mirror.frontier_v3.pilot.food_production_input";
    private FrontierV3FoodProductionFixture() { }
    static void start(MinecraftServer server, FrontierRuleset rules) {
        var level = FrontierV3PhysicalWorld.require(server); var genesis = FrontierV3WorldGenesis.prepare(level, rules);
        var initial = inputs(genesis);
        FrontierV3PersistentHosts.start(server, genesis, initial.equipment(), initial.stock());
        io.farfrontier.palemirror.PaleMirrorMod.LOGGER.info("PMV3_FOOD_PRODUCTION_INPUT home={} bread=0 addedWheat=24 addedCoal=4 forcedJobs=false renewableFieldAcceptance=false", genesis.bootstrap().settlements().getFirst().id());
    }
    static FrontierV3InitialResources inputs(FrontierV3WorldGenesis.Prepared genesis) {
        return FrontierV3PilotStockInputs.prepare(FrontierV3WorldGenesis.initialResources(genesis),
                genesis.bootstrap().settlements().getFirst().id(), Set.of(FoodCatalog.BREAD),
                Map.of("minecraft:wheat", 24, "minecraft:coal", 4), "food-production-input");
    }
}
