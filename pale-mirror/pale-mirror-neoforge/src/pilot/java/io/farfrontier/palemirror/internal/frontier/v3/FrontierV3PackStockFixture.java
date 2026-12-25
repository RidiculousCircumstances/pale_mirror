package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import net.minecraft.server.MinecraftServer;

/** Finite initial carried stock. Birth, unload/rebirth, harm and ground effects
 * are ordinary owners/native actions; none of their outcomes is arranged here. */
final class FrontierV3PackStockFixture {
    static final String PROPERTY = "pale_mirror.frontier_v3.pilot.pack_stock_input";
    private FrontierV3PackStockFixture() { }
    static void start(MinecraftServer server, FrontierRuleset rules) {
        var genesis = FrontierV3WorldGenesis.prepare(FrontierV3PhysicalWorld.require(server), rules); var initial = FrontierV3WorldGenesis.initialResources(genesis);
        var home = genesis.bootstrap().settlements().getFirst().id();
        var asset = OwnedActorDeclaration.of(genesis.bootstrap()).values().stream().flatMap(actor -> actor.attachedStorage().stream())
                .filter(value -> value.homeSettlementId().equals(home)).findFirst().orElseThrow();
        var stock = new ArrayList<ResourceStockGenesis>();
        for (var seed : initial.stock()) {
            if (!seed.settlement().equals(home)) { stock.add(seed); continue; }
            var wheat = new ResourceLot(new SubjectId("lot:pilot-pack-wheat"), home, "minecraft:wheat", 80, "explicit-pilot-finite-pack-input", List.of());
            var bread = new ResourceLot(new SubjectId("lot:pilot-pack-bread"), home, "minecraft:bread", 2, "explicit-pilot-finite-pack-input", List.of());
            var custody = new ResourceCustody.Container(asset.containerId()); var account = new CustodyAccount(new SubjectId("custody:pilot-pack-input"), custody, Map.of(wheat.id(), 80), Map.of());
            var food = new CustodyAccount(new SubjectId("custody:pilot-pack-food"), custody, Map.of(bread.id(), 2), Map.of());
            var resources = seed.resources().issue(wheat, account).issue(bread, food);
            stock.add(new ResourceStockGenesis(home, resources, seed.sources(), seed.mobile(), seed.personal()));
        }
        FrontierV3PersistentHosts.start(server, genesis, initial.equipment(), stock);
        io.farfrontier.palemirror.PaleMirrorMod.LOGGER.info("PMV3_PACK_INPUT actor={} container={} finiteWheat=80 finiteBread=2 forcedMovement=false forcedDeath=false forcedGround=false", asset.actorId(), asset.containerId());
    }
}
