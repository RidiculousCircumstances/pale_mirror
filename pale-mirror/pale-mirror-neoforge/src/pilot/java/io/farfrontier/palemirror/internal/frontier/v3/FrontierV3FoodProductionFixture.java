package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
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
        var initial = FrontierV3WorldGenesis.initialResources(genesis); var home = genesis.bootstrap().settlements().getFirst();
        var stocks = new ArrayList<ResourceStockGenesis>();
        for (var seed : initial.stock()) {
            if (!seed.settlement().equals(home.id())) { stocks.add(seed); continue; }
            var ledger = seed.resources();
            for (var account : List.copyOf(ledger.accounts().values())) {
                var bread = new TreeMap<SubjectId,Integer>();
                account.lotQuantities().forEach((id, count) -> { if (seed.resources().lots().get(id).itemKind().equals(FoodCatalog.BREAD)) bread.put(id, count); });
                if (!bread.isEmpty()) ledger = ledger.destroy(account.id(), bread, Map.of());
            }
            var store = seed.sources().stream().filter(value -> ResourceStorageSelection.permits(value.container(), home.id(), "minecraft:wheat", Set.of(ResourceStorageRole.WAREHOUSE)))
                    .min(Comparator.comparing(value -> value.container().id())).orElseThrow();
            var custody = new ResourceCustody.Container(store.container().id()); var destination = ContainerResourceAccounts.id(custody);
            for (var material : new TreeMap<>(Map.of("minecraft:wheat", 24, "minecraft:coal", 4)).entrySet()) {
                if (!ResourceStorageSelection.permits(store.container(), home.id(), material.getKey(), Set.of(ResourceStorageRole.WAREHOUSE)))
                    throw new IllegalArgumentException("production fixture warehouse refuses its finite input");
                var suffix = material.getKey().replace(':', '-');
                var staging = new SubjectId("custody:food-production-input-" + suffix); var lot = new SubjectId("lot:food-production-input-" + suffix);
                ledger = ledger.issue(new ResourceLot(lot, home.id(), material.getKey(), material.getValue(), "explicit-pilot-production-input", List.of()),
                        new CustodyAccount(staging, custody, Map.of(lot, material.getValue()), Map.of()));
                ledger = ledger.accounts().containsKey(destination) ? ledger.transfer(staging, destination, Map.of(lot, material.getValue()), Map.of())
                        : ledger.transferToNewAccount(staging, new CustodyAccount(destination, custody, Map.of(lot, material.getValue()), Map.of()));
            }
            stocks.add(new ResourceStockGenesis(home.id(), ledger, seed.sources()));
        }
        return new FrontierV3InitialResources(initial.equipment(), stocks);
    }
}
