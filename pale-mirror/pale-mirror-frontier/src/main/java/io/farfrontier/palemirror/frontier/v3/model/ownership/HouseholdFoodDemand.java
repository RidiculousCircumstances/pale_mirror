package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import java.util.*;

/** Actual resident metabolism supplies the same reserve arithmetic used by
 * procurement. No initial human population or artificial production order. */
public final class HouseholdFoodDemand {
    public record Demand(long breadTarget, long breadMissing, long wheatTarget, long wheatMissing, SupplyReservePlanner.Rate wheatConsumption, long wheatSafety, long breadImmediate) {
        public Demand(long breadTarget, long breadMissing, long wheatTarget, long wheatMissing, SupplyReservePlanner.Rate wheatConsumption, long wheatSafety) {
            this(breadTarget, breadMissing, wheatTarget, wheatMissing, wheatConsumption, wheatSafety, 0);
        }
    }
    private HouseholdFoodDemand() { }
    /** Real distinct work positions for the adopted attended bread recipe.
     * A forge, automatic machine or duplicate publication is not a baker's slot. */
    public static int attendedBakeries(FrontierRuleset rules, Collection<ProductionStationOwnerState> stations) {
        var recipe = rules.production().require(BakeryRecipes.BREAD);
        if (recipe.processingMode() != ProductionRecipe.ProcessingMode.ATTENDED) return 0;
        return Math.toIntExact(stations.stream().map(ProductionStationOwnerState::station)
                .filter(station -> OwnedProductionDemand.supports(rules.production(), station, recipe))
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
        var home = stock.owner().subject(); long breadMissing = Math.max(0, targets.get(FoodCatalog.BREAD).quantity() - stock.resources().totalQuantity(home, FoodCatalog.BREAD));
        long wheatTarget = Math.max(targets.get("minecraft:wheat").quantity(), Math.multiplyExact(
                Math.ceilDiv(breadMissing, recipe.product().quantity()), inputs.get("minecraft:wheat")));
        long wheatMissing = Math.max(0, wheatTarget - stock.resources().totalQuantity(home, "minecraft:wheat"));
        long emergencyBread = Math.max(0, immediate - stock.resources().totalQuantity(home, FoodCatalog.BREAD));
        long wheatSafety = Math.max(0, Math.multiplyExact(Math.ceilDiv(emergencyBread, recipe.product().quantity()), inputs.get("minecraft:wheat"))
                - stock.resources().totalQuantity(home, "minecraft:wheat"));
        return new Demand(targets.get(FoodCatalog.BREAD).quantity(), breadMissing, wheatTarget, wheatMissing, targets.get("minecraft:wheat").consumption(), wheatSafety, immediate);
    }
    static SupplyReservePlanner.Flow bakingFlow(ProductionRecipe recipe) {
        var inputs = ProductionRecipeInputs.select(recipe, ignored -> 0L);
        return new SupplyReservePlanner.Flow(recipe.product().itemKind(), Map.of("minecraft:wheat",
                SupplyReservePlanner.Rate.of(inputs.get("minecraft:wheat"), recipe.product().quantity())));
    }

}
