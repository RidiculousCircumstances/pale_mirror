package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import net.minecraft.server.MinecraftServer;

/** Finite seller harvest and buyer baking inputs. No trade, price, permission,
 * worker, route, delivery, payment or produced bread is arranged. */
final class FrontierV3TradeSupplyFixture {
    static final String PROPERTY = "pale_mirror.frontier_v3.pilot.trade_supply_input";
    static final String TREASURY_PROPERTY = "pale_mirror.frontier_v3.pilot.trade_initial_treasury";
    static final String CARRIED_PROPERTY = "pale_mirror.frontier_v3.pilot.trade_carried_input";
    private FrontierV3TradeSupplyFixture() { }
    static void start(MinecraftServer server, FrontierRuleset rules) {
        var level = FrontierV3PhysicalWorld.require(server); var genesis = FrontierV3WorldGenesis.prepare(level, rules);
        var buyer = genesis.bootstrap().settlements().getFirst().id(); var seller = genesis.bootstrap().settlements().get(1).id();
        var initial = FrontierV3PilotStockInputs.prepare(FrontierV3WorldGenesis.initialResources(genesis), buyer, Set.of("minecraft:wheat", "minecraft:bread"),
                Map.of("minecraft:bread", 8, "minecraft:spruce_log", 64, rules.clinical().bandage(), 4), "trade-buyer-input");
        initial = FrontierV3PilotStockInputs.prepare(initial, seller, Set.of("minecraft:wheat", "minecraft:bread"), Map.of("minecraft:wheat", 768, "minecraft:bread", 16), "trade-seller-harvest");
        if (Boolean.getBoolean(CARRIED_PROPERTY)) initial = FrontierV3PilotStockInputs.carried(initial,
                OwnedActorDeclaration.of(genesis.bootstrap()).values().stream().filter(actor -> actor.initialLocation().kind() == ActorKind.RESIDENT).toList(),
                List.of("minecraft:cobblestone", "minecraft:spruce_log", "minecraft:coal", "minecraft:raw_iron", "minecraft:string", "minecraft:stick"), "trade-carried-input");
        var money = EconomicLedger.bootstrap(genesis.bootstrap()); var amount = System.getProperty(TREASURY_PROPERTY);
        if (amount != null) {
            long whole = Long.parseLong(amount); if (whole < 0 || whole > 1000000) throw new IllegalArgumentException("finite trade treasury input outside fixture range");
            var accounts = new LinkedHashMap<>(money.accounts());
            for (var home : genesis.bootstrap().settlements()) {
                var before = money.require(home.id());
                accounts.put(home.id(), new EconomicAccount(before.ownerId(), before.ownerKind(), before.status(),
                        io.farfrontier.palemirror.frontier.v3.api.FixedScalar.whole(whole), io.farfrontier.palemirror.frontier.v3.api.FixedScalar.ZERO));
            }
            money = new EconomicLedger(accounts, Map.of());
        }
        var nutrition = new LinkedHashMap<io.farfrontier.palemirror.frontier.v3.api.SubjectId, ResidentNutrition>();
        var satiety = System.getProperty("pale_mirror.frontier_v3.pilot.trade_buyer_satiety");
        if (satiety != null) {
            int units = Integer.parseInt(satiety);
            if (units < 0 || units > rules.residentLife().satietyCapacityUnits()) throw new IllegalArgumentException("finite buyer stomach input outside capacity");
            var status = units == 0 ? ResidentNutritionStatus.STARVING : units < rules.residentLife().eatBelowUnits() ? ResidentNutritionStatus.HUNGRY : ResidentNutritionStatus.NOURISHED;
            for (var person : genesis.bootstrap().settlements().stream().filter(home -> home.id().equals(buyer)).findFirst().orElseThrow().residents())
                nutrition.put(person.id(), new ResidentNutrition(status, units, 0, 0));
        }
        FrontierV3PersistentHosts.start(server, genesis, initial.equipment(), initial.stock(), money, nutrition);
        io.farfrontier.palemirror.PaleMirrorMod.LOGGER.info("PMV3_TRADE_INPUT buyer={} seller={} finiteHarvest=768 initialBuyerTreasury={} carriedInput={} forcedTrade=false forcedJobs=false forcedOutput=false", buyer, seller,
                money.require(buyer).balance().raw(), Boolean.getBoolean(CARRIED_PROPERTY));
    }
}
