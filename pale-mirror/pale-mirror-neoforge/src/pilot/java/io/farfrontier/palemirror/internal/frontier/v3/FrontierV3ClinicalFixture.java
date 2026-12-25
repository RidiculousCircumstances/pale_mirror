package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import net.minecraft.server.MinecraftServer;

/** Finite first-aid supplies only. Appointment, travel, injury, labour and outcomes are real runtime work. */
final class FrontierV3ClinicalFixture {
    static final String PROPERTY = "pale_mirror.frontier_v3.pilot.clinical_input";
    private FrontierV3ClinicalFixture() { }
    static void start(MinecraftServer server, FrontierRuleset rules) {
        var genesis = FrontierV3WorldGenesis.prepare(FrontierV3PhysicalWorld.require(server), rules);
        var home = genesis.bootstrap().settlements().getFirst().id();
        var initial = FrontierV3PilotStockInputs.prepare(FrontierV3WorldGenesis.initialResources(genesis), home,
                Set.of(), Map.of(rules.clinical().bandage(), 8), "clinical-input");
        FrontierV3PersistentHosts.start(server, genesis, initial.equipment(), initial.stock());
        io.farfrontier.palemirror.PaleMirrorMod.LOGGER.info("PMV3_CLINICAL_INPUT home={} bandages=8 forcedJobs=false forcedDamage=false textileProductionAcceptance=false", home);
    }
}
