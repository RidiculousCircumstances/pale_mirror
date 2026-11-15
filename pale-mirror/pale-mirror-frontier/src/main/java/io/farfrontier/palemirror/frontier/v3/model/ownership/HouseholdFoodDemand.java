package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import java.util.*;

/** Actual resident metabolism supplies the same reserve arithmetic used by
 * procurement. No initial human population or artificial production order. */
public final class HouseholdFoodDemand {
    public record Demand(long breadTarget, long breadMissing, long wheatTarget, long wheatMissing, int bakers) { }
    private HouseholdFoodDemand() { }
    public static Demand calculate(FrontierRuleset rules, List<ResidentProfile> living, ResourceStockState stock, int attendedBakeries, long tick) {
        var life = rules.residentLife(); var food = life.foods().require(FoodCatalog.BREAD); var yield = FoodConsumptionForecast.atThreshold(food, life);
        var nutrition = SupplyReservePlanner.Rate.ZERO;
        for (var resident : living) nutrition = nutrition.plus(SupplyReservePlanner.Rate.of(resident.characteristics().effectiveMetabolismPermille(tick), Math.multiplyExact(life.satietyUnitTicks(), 1000L)));
        var bread = nutrition.times(SupplyReservePlanner.Rate.of(yield.items(), yield.usefulNutrition()));
        var recipe = rules.production().require(BakeryRecipes.BREAD);
        var inputs = ProductionRecipeInputs.select(recipe, kind -> 0L);
        if (!inputs.keySet().equals(Set.of("minecraft:wheat"))) throw new IllegalArgumentException("adopted food chain requires its explicit wheat recipe");
        long workPerBread = rules.workCatalog().require(FoodCatalog.BREAD, WorkOperation.PRODUCE).workUnits() / recipe.product().quantity();
        var needs = Map.of(FoodCatalog.BREAD, new SupplyReservePlanner.Need(bread, 0), "minecraft:wheat", new SupplyReservePlanner.Need(SupplyReservePlanner.Rate.ZERO, 0));
        var timings = Map.of(FoodCatalog.BREAD, new SupplyReservePlanner.Timing(Math.max(1, workPerBread), SupplyReservePlanner.TimingBasis.LOCAL_ESTIMATE),
                "minecraft:wheat", new SupplyReservePlanner.Timing(life.dayTicks(), SupplyReservePlanner.TimingBasis.INITIAL_ESTIMATE));
        var targets = new SupplyReservePlanner().plan(needs, List.of(new SupplyReservePlanner.Flow(FoodCatalog.BREAD,
                Map.of("minecraft:wheat", SupplyReservePlanner.Rate.of(inputs.get("minecraft:wheat"), recipe.product().quantity())))), timings,
                rules.goodsTrade().supplyPlanning().reserves().orElseThrow(() -> new IllegalArgumentException("food production requires its declared reserve policy")));
        var home = stock.owner().subject(); long breadMissing = Math.max(0, targets.get(FoodCatalog.BREAD).quantity() - stock.resources().totalQuantity(home, FoodCatalog.BREAD));
        long wheatMissing = Math.max(0, targets.get("minecraft:wheat").quantity() - stock.resources().totalQuantity(home, "minecraft:wheat"));
        int workers = 0;
        boolean input = stock.resources().totalQuantity(home, "minecraft:wheat") >= recipe.inputUnitsPerBatch()
                && (!recipe.requiresCombustion() || rules.production().fuels().stream().anyMatch(fuel -> stock.resources().totalQuantity(home, fuel.itemKind()) > 0));
        if (breadMissing > 0 && input && attendedBakeries > 0) {
            long dailyWork = Math.multiplyExact(bread.over(life.dayTicks()), workPerBread);
            workers = Math.min(attendedBakeries, Math.toIntExact(Math.max(1, Math.ceilDiv(dailyWork, Math.max(1, life.workTicks())))));
        }
        boolean collect = stock.resources().accounts().values().stream().filter(account -> account.custody() instanceof ResourceCustody.Container container
                && container.section().equals(ContainerSectionId.OUTPUT)).anyMatch(account -> account.lotQuantities().keySet().stream().anyMatch(id -> stock.resources().lots().get(id).itemKind().equals(FoodCatalog.BREAD)));
        if (collect && attendedBakeries > 0) workers = Math.max(1, workers);
        return new Demand(targets.get(FoodCatalog.BREAD).quantity(), breadMissing, targets.get("minecraft:wheat").quantity(), wheatMissing, workers);
    }
}
