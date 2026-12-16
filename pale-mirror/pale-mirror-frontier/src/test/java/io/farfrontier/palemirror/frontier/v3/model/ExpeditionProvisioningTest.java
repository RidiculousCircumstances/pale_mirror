package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.expedition.*;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class ExpeditionProvisioningTest {
    private static final SubjectId CARRIER = new SubjectId("resident:carrier"), COMPANION = new SubjectId("resident:companion");
    private static final FrontierRuleset.ResidentLife LIFE = FrontierRuleset.ResidentLife.initial();
    private static final FoodCatalog.Food FOOD = LIFE.foods().require(FoodCatalog.BREAD);
    private static final ExpeditionRules RULES = ExpeditionRules.initial();

    @Test void aReturnedAssetsActualFoodCoversTheNextJourneyWithoutLoadingItAgain() {
        var crew = List.of(new ExpeditionProvisioning.Member(CARRIER, 0, 1000, 0, 0));
        var empty = ExpeditionProvisioning.planWithAsset(crew, 500, 500, 1, 4096, 15, FOOD, LIFE, RULES);
        assertTrue(empty.foodItems() > 1);
        var stocked = ExpeditionProvisioning.planWithAsset(crew, 500, 500, 1, 0, 14, empty.foodItems(), FOOD, LIFE, RULES);
        assertTrue(stocked.feasible()); assertEquals(0, stocked.foodToLoad());
        assertEquals(empty.foodItems(), stocked.foodItems(), "existing food does not erase nutritional need");
        var shortStock = ExpeditionProvisioning.planWithAsset(crew, 500, 500, 1, 0, 14, empty.foodItems() - 1, FOOD, LIFE, RULES);
        assertEquals(ExpeditionProvisioning.Refusal.FOOD_STOCK, shortStock.refusal());
        var completed = ExpeditionProvisioning.planWithAsset(crew, 500, 500, 1, 1, 14, empty.foodItems() - 1, FOOD, LIFE, RULES);
        assertTrue(completed.feasible()); assertEquals(1, completed.foodToLoad());
    }
    @Test void starvationWithoutProvisionsCannotBecomeFeasibleByChoosingAnotherRouteOrAnAnimal() {
        var empty = new ExpeditionProvisioning.Member(CARRIER, 0, 1000, 0, 0);
        for (long edges : new long[] {0, 1, 1000}) {
            assertEquals(ExpeditionProvisioning.Refusal.FOOD_STOCK,
                    ExpeditionProvisioning.plan(List.of(empty), edges, edges, 0, 0, false, FOOD, LIFE, RULES).refusal());
            assertEquals(ExpeditionProvisioning.Refusal.FOOD_STOCK,
                    ExpeditionProvisioning.planWithAsset(List.of(empty), edges, edges, 0, 0, 15, FOOD, LIFE, RULES).refusal());
        }
        int required = ExpeditionProvisioning.plan(List.of(empty), 0, 0, 0, 1000, false, FOOD, LIFE, RULES).foodItems();
        var carrying = new ExpeditionProvisioning.Member(CARRIER, 0, 1000, 1, 0, required, 0);
        assertTrue(ExpeditionProvisioning.plan(List.of(carrying), 0, 0, 0, 0, false, FOOD, LIFE, RULES).feasible(),
                "an empty warehouse cannot reject provisions already carried by the actual crew");
        assertTrue(ExpeditionProvisioning.plan(List.of(empty), 0, 0, 0, required, false, FOOD, LIFE, RULES).feasible(),
                "arrival of real food must reopen the minimum preparation");
    }
    @Test void firstMealUsesActualEmptyStomachAndRemainingJourneyStillHasEnoughFood() {
        var life = FrontierRulesets.marketQuarryGraybox().residentLife();
        var food = life.foods().require(FoodCatalog.BREAD);
        int first = Math.ceilDiv(life.mealTargetUnits(), food.nutritionPerItem());
        assertEquals(first, ExpeditionProvisioning.requiredFoodItems(0, 0, 1000, food, life));
        for (int speed : new int[] {life.metabolismMinPermille(), 1000, life.metabolismMaxPermille()}) {
            long end = 200_000;
            int stock = ExpeditionProvisioning.requiredFoodItems(end, 0, speed, food, life);
            var nutrition = new ResidentNutrition(ResidentNutritionStatus.STARVING, 0, 0, 0);
            long tick = 0;
            while (true) {
                while (nutrition.wantsFood(life)) {
                    int count = food.portionFor(nutrition.nutritionWanted(life), food.maxPortionItems());
                    stock -= count;
                    assertTrue(stock >= 0, "forecast must fund every actual meal including return/margin");
                    nutrition = nutrition.consumeNutritionAt(tick, count * food.nutritionPerItem(), life, speed);
                }
                long next = nutrition.nextThresholdTick(life, speed);
                if (next > end) break;
                tick = next;
                nutrition = nutrition.accrueThrough(tick, life, speed);
            }
            assertFalse(nutrition.accrueThrough(end, life, speed).wantsFood(life));
        }
    }

    @Test void departureNeedsOnlyMealsThatFallWithinTheJourney() {
        var life = FrontierRuleset.ResidentLife.dailyBreadMeals();
        var food = life.foods().require(FoodCatalog.BREAD);
        var nourished = new ExpeditionProvisioning.Member(CARRIER, 1477, 968, 2, 0);
        var departure = ExpeditionProvisioning.plan(List.of(nourished), 0, 0, 0, 0, false, food, life, RULES);
        assertTrue(departure.feasible(), "the crew can finish the approach before the next meal even with an empty store");
        assertEquals(0, departure.foodToLoad());
        assertEquals(0, ExpeditionProvisioning.requiredFoodItems(24, 1002, 1000, food, life));
        assertEquals(2, ExpeditionProvisioning.requiredFoodItems(48, 1002, 1000, food, life));
        var hungry = new ExpeditionProvisioning.Member(CARRIER, 0, 1044, 2, 0);
        assertEquals(ExpeditionProvisioning.Refusal.FOOD_STOCK,
                ExpeditionProvisioning.plan(List.of(hungry), 0, 0, 0, 3, false, food, life, RULES).refusal());
        assertEquals(4, ExpeditionProvisioning.plan(List.of(hungry), 0, 0, 0, 4, false, food, life, RULES).foodToLoad());
    }

    @Test void survivingActualAnimalDoesNotAcquireFoodNeedsForDeadHumanMembers() {
        var plan = ExpeditionProvisioning.planWithAsset(List.of(), 500, 500, 1, 0, 15, FOOD, LIFE, RULES);
        assertTrue(plan.feasible());
        assertEquals(ExpeditionProvisioning.Transport.PACK_ANIMAL, plan.transport());
        assertEquals(0, plan.foodToLoad());
        assertEquals(ExpeditionProvisioning.Refusal.CAPACITY,
                ExpeditionProvisioning.planWithAsset(List.of(), 500, 500, 16, 0, 15, FOOD, LIFE, RULES).refusal());
        assertThrows(IllegalArgumentException.class, () -> ExpeditionProvisioning.plan(List.of(), 500, 500, 0,
                0, false, FOOD, LIFE, RULES), "no surviving human or real asset means no expedition carrier");
    }

    @Test void forecastCountsReturnAndMarginAndVariedMetabolismNotJustOutwardDistance() {
        var slow = new ExpeditionProvisioning.Member(CARRIER, LIFE.eatBelowUnits(), LIFE.metabolismMinPermille(), 0, 1);
        var fast = new ExpeditionProvisioning.Member(COMPANION, LIFE.eatBelowUnits(), LIFE.metabolismMaxPermille(), 0, 0);
        var plan = ExpeditionProvisioning.plan(List.of(slow, fast), 500, 500, 1, 1000, false, FOOD, LIFE, RULES);
        assertEquals(RULES.plannedDuration(500, 500), plan.durationTicks());
        assertTrue(plan.feasible());
        assertTrue(plan.members().get(COMPANION).requiredFoodItems() > plan.members().get(CARRIER).requiredFoodItems());
        var longer = ExpeditionProvisioning.plan(List.of(slow, fast), 500, 1500, 1, 1000, false, FOOD, LIFE, RULES);
        assertTrue(longer.foodItems() > plan.foodItems());
        assertEquals(ExpeditionProvisioning.Refusal.FOOD_STOCK, ExpeditionProvisioning.plan(
                List.of(slow, fast), 500, 500, 1, plan.foodItems() - 1, false, FOOD, LIFE, RULES).refusal());
    }

    @Test void shortTripWithFullActualCarrierNeedsAnimalEvenWhenCompanionHasSparePockets() {
        var carrier = new ExpeditionProvisioning.Member(CARRIER, LIFE.satietyCapacityUnits(), 1000, 10, 1);
        var companion = new ExpeditionProvisioning.Member(COMPANION, LIFE.satietyCapacityUnits(), 1000, 0, 0);
        var carriedByAnimal = new ExpeditionProvisioning.Member(CARRIER, LIFE.satietyCapacityUnits(), 1000, 10, 0);
        var plan = ExpeditionProvisioning.planWithAsset(List.of(carriedByAnimal, companion), 1, 1, 1, 100, 15, FOOD, LIFE, RULES);
        assertEquals(ExpeditionProvisioning.Transport.PACK_ANIMAL, plan.transport());
        assertTrue(plan.feasible());
        assertEquals(ExpeditionProvisioning.Refusal.NO_TRANSPORT, ExpeditionProvisioning.plan(
                List.of(carrier, companion), 1, 1, 1, 100, false, FOOD, LIFE, RULES).refusal());
        assertThrows(IllegalArgumentException.class, () -> ExpeditionProvisioning.plan(
                List.of(carrier, companion), 1, 1, 2, 100, false, FOOD, LIFE, RULES));
    }

    @Test void longerWalkDoesNotRequireAnAnimalIfItsActualLoadFits() {
        var carrier = new ExpeditionProvisioning.Member(CARRIER, LIFE.satietyCapacityUnits(), 1000, 0, 1);
        var plan = ExpeditionProvisioning.plan(List.of(carrier), 1000, 1000, 1, 1000, false, FOOD, LIFE, RULES);
        assertEquals(ExpeditionProvisioning.Transport.WALKING, plan.transport());
        assertTrue(plan.feasible());
        assertEquals(0, plan.sharedFoodItems());
        assertEquals(plan.foodItems(), plan.members().get(CARRIER).carriedFoodItems());
    }

    @Test void existingPersonalFoodDoesNotRequireDuplicateWarehouseStockOrAnotherStackSlot() {
        var empty = new ExpeditionProvisioning.Member(CARRIER, LIFE.eatBelowUnits(), 1000, 0, 1);
        var initial = ExpeditionProvisioning.plan(List.of(empty), 500, 500, 1, 1000, false, FOOD, LIFE, RULES);
        int required = initial.foodItems();
        assertTrue(required > 0 && required < 64);
        var loaded = new ExpeditionProvisioning.Member(CARRIER, LIFE.eatBelowUnits(), 1000, 9, 1,
                required, 64 - required);
        var plan = ExpeditionProvisioning.plan(List.of(loaded), 500, 500, 1, 0, false, FOOD, LIFE, RULES);
        assertTrue(plan.feasible()); assertEquals(ExpeditionProvisioning.Transport.WALKING, plan.transport());
        assertEquals(0, plan.foodToLoad());
        var partial = new ExpeditionProvisioning.Member(CARRIER, LIFE.eatBelowUnits(), 1000, 9, 1,
                required - 1, 64 - required + 1);
        var refill = ExpeditionProvisioning.plan(List.of(partial), 500, 500, 1, 1, false, FOOD, LIFE, RULES);
        assertTrue(refill.feasible()); assertEquals(1, refill.foodToLoad());
        assertThrows(IllegalArgumentException.class, () -> new ExpeditionProvisioning.Member(CARRIER, 0, 1000, 0, 0, 1, 63));
    }

    @Test void personalFoodSurplusCannotProvisionAnotherMemberButActualAssetFoodCan() {
        var provisioned = new ExpeditionProvisioning.Member(CARRIER, 0, 1000, 1, 0, 64, 0);
        var empty = new ExpeditionProvisioning.Member(COMPANION, 0, 1000, 0, 0);
        var alone = ExpeditionProvisioning.plan(List.of(provisioned), 0, 0, 0, 0, false, FOOD, LIFE, RULES);
        assertTrue(alone.feasible());
        assertEquals(0, alone.foodToLoad());
        var crew = List.of(provisioned, empty);
        assertEquals(ExpeditionProvisioning.Refusal.FOOD_STOCK,
                ExpeditionProvisioning.plan(crew, 0, 0, 0, 0, false, FOOD, LIFE, RULES).refusal());
        int required = ExpeditionProvisioning.requiredFoodItems(RULES.plannedDuration(0, 0), 0, 1000, FOOD, LIFE);
        assertTrue(required > 0 && required < 64, "the first member has enough personal surplus for both");
        var shortAsset = ExpeditionProvisioning.planWithAsset(crew, 0, 0, 0, 0, 14, required - 1, FOOD, LIFE, RULES);
        assertEquals(ExpeditionProvisioning.Refusal.FOOD_STOCK, shortAsset.refusal());
        var stockedAsset = ExpeditionProvisioning.planWithAsset(crew, 0, 0, 0, 0, 14, required, FOOD, LIFE, RULES);
        assertTrue(stockedAsset.feasible());
        assertEquals(0, stockedAsset.foodToLoad());
        assertEquals(required, stockedAsset.members().get(CARRIER).existingFoodItems());
        assertEquals(0, stockedAsset.members().get(COMPANION).existingFoodItems());
    }
}
