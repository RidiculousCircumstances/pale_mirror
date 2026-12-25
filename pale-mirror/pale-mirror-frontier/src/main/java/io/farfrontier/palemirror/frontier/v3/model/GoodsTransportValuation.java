package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.FixedScalar;
import io.farfrontier.palemirror.frontier.v3.model.expedition.ExpeditionProvisioning;
import io.farfrontier.palemirror.frontier.v3.model.market.DeliveryCost;
import java.util.*;

/** Shared commercial valuation of provisioning facts. No cash, cargo or route authority. */
public final class GoodsTransportValuation {
    private GoodsTransportValuation() { }
    /** Value consumed supplies at the organizer's assessed unit cost. A selling
     * limit can include scarcity or a merchant margin; it is not a production cost. */
    public static FixedScalar replacement(GoodsParticipant organizer, GoodsTradeRules.Commodity ration,
            Optional<GoodsProductionPricing.Assessment> assessment) {
        return assessment.map(value -> value.opportunities().get(ration.itemKind())).filter(value -> value.raw() > 0)
                .orElseGet(() -> Optional.ofNullable(organizer.prices().get(ration.itemKind()))
                        .map(quote -> quote.reference()).orElse(ration.minimumSellPrice()));
    }
    public static DeliveryCost estimate(FrontierWorldState state, GoodsParticipant organizer, long duration, int workers, long now) {
        var life = state.bootstrap().ruleset().residentLife();
        var food = life.foods().foods().values().stream().min(Comparator.comparing(FoodCatalog.Food::itemKind)).orElseThrow();
        return estimate(life, food, GoodsResourceValuation.replacement(state, organizer, food.itemKind(), now), now, duration, workers);
    }
    public static DeliveryCost estimate(FrontierRuleset.ResidentLife life, FoodCatalog.Food food, FixedScalar replacement, long departureTick, long duration, int workers) {
        if (departureTick < 0 || duration < 0 || workers < 1 || replacement.raw() < 0) throw new IllegalArgumentException("invalid transport valuation inputs");
        int items = ExpeditionProvisioning.requiredFoodItems(duration, life.mealTargetUnits(), life.metabolismDefaultPermille(), food, life);
        return new DeliveryCost(replacement.multiply(Math.multiplyExact(items, workers)), workerTicks(life, departureTick, duration, workers));
    }
    /** Lost production uses the same WORK calendar as crew absence budgets.
     * Full journey time still determines provisions and transport occupancy. */
    public static long workerTicks(FrontierRuleset.ResidentLife life, long departureTick, long duration, int workers) {
        if (workers < 1) throw new IllegalArgumentException("empty transport crew");
        return Math.multiplyExact(SettlementDailySchedule.from(life).workTicksBetween(departureTick, duration), workers);
    }
    /** Optimistic duration of a collection that must visit pickup and return to
     * origin. Receiver choice, obstacles and vertical travel can only add work.
     * For rejecting unaffordable advice only; never a route/provisioning proof. */
    public static long minimumReturnTicks(SurfaceAnchor origin, SurfaceAnchor pickup, double blocksPerTick) {
        if (!Double.isFinite(blocksPerTick) || blocksPerTick <= 0)
            throw new IllegalArgumentException("invalid collection pace");
        long horizontal = Math.abs((long) origin.x() - pickup.x()) + Math.abs((long) origin.z() - pickup.z());
        return Math.max(1L, (long) Math.ceil(2D * horizontal / blocksPerTick));
    }
    /** Best possible interaction contact, including elevated/reachable edges.
     * A container centre is not a lower bound on its collection journey. */
    public static long minimumReturnTicks(SurfaceAnchor origin, Collection<SurfaceAnchor> pickupContacts, double blocksPerTick) {
        return pickupContacts.stream().mapToLong(point -> minimumReturnTicks(origin, point, blocksPerTick)).min()
                .orElseThrow(() -> new IllegalArgumentException("collection has no declared interaction contacts"));
    }
    public static DeliveryCost exact(FrontierWorldState state, GoodsParticipant organizer, TransportMission mission, long now) {
        var load = mission.supplies().orElseThrow();
        var life = state.bootstrap().ruleset().residentLife();
        var food = life.foods().foods().get(load.foodKind());
        int items = 0;
        for (var actor : load.foodTargets().keySet()) {
            var resident = Objects.requireNonNull(state.humanPopulation().residents().get(actor), "declared provisioned person");
            items = Math.addExact(items, ExpeditionProvisioning.requiredFoodItems(load.forecastDurationTicks(),
                    life.mealTargetUnits(), resident.characteristics().effectiveMetabolismPermille(now), food, life));
        }
        var planned = load.purchase();
        var carriedCost = GoodsResourceValuation.replacement(state, organizer, load.foodKind(), now)
                .multiply(Math.max(0, items - planned.map(p -> p.quantity()).orElse(0)));
        return new DeliveryCost(carriedCost.plus(planned.map(p -> p.amount()).orElse(FixedScalar.ZERO)),
                workerTicks(life, load.calculatedAtTick(), load.forecastDurationTicks(), load.foodTargets().size()));
    }
}
