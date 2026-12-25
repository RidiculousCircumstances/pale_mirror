package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.ExactEquipmentGenesis;
import java.util.*;
import net.minecraft.server.MinecraftServer;

/** Explicit worn starting capital, not a manufactured outcome or economic order.
 * Reuses finite food inputs; only home-one's existing starter axes are worn. */
final class FrontierV3ForestryRenewalFixture {
    static final String PROPERTY = "pale_mirror.frontier_v3.pilot.forestry_renewal_input";
    private FrontierV3ForestryRenewalFixture() { }
    static void start(MinecraftServer server, FrontierRuleset rules) {
        var genesis = FrontierV3WorldGenesis.prepare(FrontierV3PhysicalWorld.require(server), rules);
        var initial = FrontierV3FoodProductionFixture.inputs(genesis); var home = genesis.bootstrap().settlements().getFirst().id();
        var axes = new ArrayList<ExactEquipmentGenesis>(); int changed = 0;
        for (var source : initial.equipment()) {
            if (source.item().economicOwnerId().equals(home) && source.item().id().value().startsWith("item:bootstrap-forestry-axe-")) {
                var condition = source.item().condition(); int remaining = Math.min(32, condition.remaining());
                axes.add(new ExactEquipmentGenesis(source.item().withCondition(new ItemCondition(condition.maximumDamage(), condition.maximumDamage() - remaining)),
                        source.container(), source.surface(), source.custody())); changed++;
            } else axes.add(source);
        }
        if (changed == 0) throw new IllegalArgumentException("renewal fixture has no declared starter axes");
        FrontierV3PersistentHosts.start(server, genesis, axes, initial.stock());
        io.farfrontier.palemirror.PaleMirrorMod.LOGGER.info("PMV3_FORESTRY_RENEWAL_INPUT home={} wornAxes={} remainingEach=32 addedWheat=24 addedCoal=4 forcedJobs=false replacementTools=false metalInput=false dayTicks={} workTicks={}",
                home, changed, rules.residentLife().dayTicks(), rules.residentLife().workTicks());
    }
}
