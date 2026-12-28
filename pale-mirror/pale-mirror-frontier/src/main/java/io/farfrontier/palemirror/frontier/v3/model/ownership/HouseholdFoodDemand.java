package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import java.util.*;

/** Actual resident metabolism supplies the same reserve arithmetic used by
 * procurement. No initial human population or artificial production order. */
public final class HouseholdFoodDemand {
    public record Demand(long breadTarget, long breadMissing, long wheatTarget, long wheatMissing, SupplyReservePlanner.Rate wheatConsumption, long wheatSafety, long breadImmediate, long breadUrgent, long breadSafety) {
        public Demand(long breadTarget, long breadMissing, long wheatTarget, long wheatMissing, SupplyReservePlanner.Rate wheatConsumption, long wheatSafety, long breadImmediate) {
            this(breadTarget, breadMissing, wheatTarget, wheatMissing, wheatConsumption, wheatSafety, breadImmediate, breadImmediate, 0);
        }
        public Demand(long breadTarget, long breadMissing, long wheatTarget, long wheatMissing, SupplyReservePlanner.Rate wheatConsumption, long wheatSafety) {
            this(breadTarget, breadMissing, wheatTarget, wheatMissing, wheatConsumption, wheatSafety, 0);
        }
    }
    /** A dated physical prospect. Port output is separately visible and does
     * not cover a meal until a current delivery supplies a date. */
    public record ReplenishmentRisk(long availableNow, long mealReserved, long finishedOutput,
            Map<Long, Long> incoming, long minimumBalance, long horizon, long required) {
        public ReplenishmentRisk { incoming = Map.copyOf(incoming); }
    }
    public static ReplenishmentRisk risk(Demand food, SupplyReservePlanner.Rate consumption, long available,
            long assignedMeals, long output, Map<Long, Long> incoming, long horizon) {
        var arrivals = new TreeMap<Long, Long>();
        incoming.forEach((date, quantity) -> {
            if (date < 0 || quantity < 0) throw new IllegalArgumentException("invalid food receipt date or quantity");
            if (date <= horizon && quantity > 0) arrivals.merge(date, quantity, Math::addExact);
        });
        long opening = Math.addExact(available, assignedMeals);
        long supplied = opening;
        long minimum = supplied - food.breadImmediate();
        for (var receipt : arrivals.entrySet()) {
            minimum = Math.min(minimum, supplied - food.breadImmediate() - consumption.over(receipt.getKey()));
            supplied = Math.addExact(supplied, receipt.getValue());
        }
        long required = Math.addExact(food.breadImmediate(), consumption.over(horizon));
        minimum = Math.min(minimum, supplied - required);
        return new ReplenishmentRisk(available, assignedMeals, output, arrivals, minimum, horizon, required);
    }
    private HouseholdFoodDemand() { }
    /** Real distinct work positions for the adopted attended bread recipe.
     * A forge, automatic machine or duplicate publication is not a baker's slot. */
    public static int attendedBakeries(FrontierRuleset rules, Collection<ProductionStationOwnerState> stations) {
        var recipe = rules.production().require(BakeryRecipes.BREAD);
        if (recipe.processingMode() != ProductionRecipe.ProcessingMode.ATTENDED) return 0;
        return Math.toIntExact(stations.stream().map(ProductionStationOwnerState::station)
                .filter(station -> rules.production().supports(station, recipe))
                .map(ProductionStationSpec::id).distinct().count());
    }
    /** The same real metabolism rate drives reserve sizing and competition for
     * production capacity. Passing only a target erases the shortage deadline. */
    public static SupplyReservePlanner.Rate breadConsumption(FrontierRuleset rules, Collection<ResidentProfile> living, long tick) {
        var life = rules.residentLife(); var food = life.foods().require(FoodCatalog.BREAD);
        var yield = FoodConsumptionForecast.atThreshold(food, life);
        var nutrition = SupplyReservePlanner.Rate.ZERO;
        for (var resident : living) nutrition = nutrition.plus(SupplyReservePlanner.Rate.of(
                resident.characteristics().effectiveMetabolismPermille(tick), Math.multiplyExact(life.satietyUnitTicks(), 1000L)));
        return nutrition.times(SupplyReservePlanner.Rate.of(yield.items(), yield.usefulNutrition()));
    }
    public static Demand calculate(FrontierRuleset rules, List<ResidentProfile> living, SettlementActivityState household, ResourceStockState stock, long tick) {
        var life = rules.residentLife(); var food = life.foods().require(FoodCatalog.BREAD);
        if (!household.owner().subject().equals(stock.owner().subject()) || !household.owner().world().equals(stock.owner().world()))
            throw new IllegalArgumentException("food demand lost its actual household/stock owner");
        long immediate = 0;
        var seen = new HashSet<io.farfrontier.palemirror.frontier.v3.api.SubjectId>();
        for (var resident : living) {
            var person = household.people().get(resident.id());
            if (person == null || !resident.settlementId().equals(household.owner().subject()) || !seen.add(resident.id()))
                throw new IllegalArgumentException("food demand lacks its exact living household member");
            int rate = resident.characteristics().effectiveMetabolismPermille(tick);
            var current = person.nutrition().accrueThrough(tick, life, rate);
            immediate = Math.addExact(immediate, Math.ceilDiv(current.nutritionWanted(life), food.nutritionPerItem()));
        }
        var bread = breadConsumption(rules, living, tick);
        var recipe = rules.production().require(BakeryRecipes.BREAD);
        var inputs = ProductionRecipeInputs.select(recipe, kind -> 0L);
        if (!inputs.keySet().equals(Set.of("minecraft:wheat"))) throw new IllegalArgumentException("adopted food chain requires its explicit wheat recipe");
        long workPerBread = rules.workCatalog().require(FoodCatalog.BREAD, WorkOperation.PRODUCE).workUnits() / recipe.product().quantity();
        var needs = Map.of(FoodCatalog.BREAD, new SupplyReservePlanner.Need(bread, immediate), "minecraft:wheat", new SupplyReservePlanner.Need(SupplyReservePlanner.Rate.ZERO, 0));
        // Until the owner has measured a complete supply journey, retain the
        // registered replenishment estimate. Baking work alone excludes both
        // input collection and output delivery and is not a reserve lead time.
        long lead = Math.max(workPerBread, rules.goodsTrade().supplyPlanning().require(FoodCatalog.BREAD).leadTicks());
        var timings = Map.of(FoodCatalog.BREAD, new SupplyReservePlanner.Timing(lead, SupplyReservePlanner.TimingBasis.INITIAL_ESTIMATE),
                "minecraft:wheat", new SupplyReservePlanner.Timing(life.dayTicks(), SupplyReservePlanner.TimingBasis.INITIAL_ESTIMATE));
        var targets = new SupplyReservePlanner().plan(needs, List.of(bakingFlow(recipe)), timings,
                rules.goodsTrade().supplyPlanning().reserves().orElseThrow(() -> new IllegalArgumentException("food production requires its declared reserve policy")));
        // The reserve follows owned food between storage, output and delivery.
        // A road ration or a sold allocation is no longer a household reserve,
        // even while the physical lots are still under the settlement's title.
        long ownedBread = householdStock(stock, FoodCatalog.BREAD);
        long ownedWheat = householdStock(stock, "minecraft:wheat");
        long breadMissing = Math.max(0, targets.get(FoodCatalog.BREAD).quantity() - ownedBread);
        long wheatTarget = Math.max(targets.get("minecraft:wheat").quantity(), Math.multiplyExact(
                Math.ceilDiv(breadMissing, recipe.product().quantity()), inputs.get("minecraft:wheat")));
        long wheatMissing = Math.max(0, wheatTarget - ownedWheat);
        long urgent = Math.addExact(immediate, bread.over(lead));
        long emergencyBread = Math.max(0, immediate - ownedBread);
        long wheatSafety = Math.max(0, Math.multiplyExact(Math.ceilDiv(emergencyBread, recipe.product().quantity()), inputs.get("minecraft:wheat"))
                - ownedWheat);
        return new Demand(targets.get(FoodCatalog.BREAD).quantity(), breadMissing, wheatTarget, wheatMissing,
                targets.get("minecraft:wheat").consumption(), wheatSafety, immediate, urgent,
                targets.get(FoodCatalog.BREAD).protectedQuantity() - immediate);
    }
    /** Grain that stays in store beside what the planned baking takes, by the settlement's one reserve formula.
     * Ripe grain waits in the field, so its replacement time is the declared one, not a whole growth. */
    public static long grainReserve(FrontierRuleset rules, Collection<ResidentProfile> living, long tick) {
        var supply = rules.goodsTrade().supplyPlanning();
        if (supply.inputReserveLotTicks() == 0) return 0;
        var recipe = rules.production().require(BakeryRecipes.BREAD); String grain = "minecraft:wheat";
        var bread = new SupplyReservePlanner.Need(breadConsumption(rules, living, tick), 0);
        var timing = new SupplyReservePlanner.Timing(rules.residentLife().dayTicks(), SupplyReservePlanner.TimingBasis.INITIAL_ESTIMATE);
        var policy = new ReservePolicy(supply.inputReserveLotTicks(), supply.reserves().orElseThrow().safetyPermille());
        return new SupplyReservePlanner().plan(Map.of(FoodCatalog.BREAD, bread, grain, new SupplyReservePlanner.Need(SupplyReservePlanner.Rate.ZERO, 0)),
                List.of(bakingFlow(recipe)), Map.of(FoodCatalog.BREAD, timing, grain, timing), policy).get(grain).quantity();
    }
    private static long householdStock(ResourceStockState stock, String item) {
        long reserved = stock.resources().claims().values().stream()
                .filter(claim -> claim.economicOwnerId().equals(stock.owner().subject()) && claim.itemKind().equals(item))
                .filter(claim -> switch (claim.purpose()) {
                    case GOODS_TRADE, SETTLEMENT_RATION, EXPEDITION_SUPPLY, EXTERNAL_RESERVATION -> true;
                    default -> false;
                }).mapToLong(ClaimAllocation::quantity).sum();
        return Math.max(0, stock.resources().totalQuantity(stock.owner().subject(), item) - reserved);
    }

    static SupplyReservePlanner.Flow bakingFlow(ProductionRecipe recipe) {
        var inputs = ProductionRecipeInputs.select(recipe, ignored -> 0L);
        return new SupplyReservePlanner.Flow(recipe.product().itemKind(), Map.of("minecraft:wheat",
                SupplyReservePlanner.Rate.of(inputs.get("minecraft:wheat"), recipe.product().quantity())));
    }

}
