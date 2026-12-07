package io.farfrontier.palemirror.frontier.v3.model;

/** Pure appetite forecast shared by reserves, procurement and travel provisioning.
 * Eating at the hunger threshold is the conservative cadence: later meals waste
 * no more nutrition. Food above stomach capacity is not stored endurance.
 */
public final class FoodConsumptionForecast {
    private FoodConsumptionForecast() { }
    public record MealYield(int items, int usefulNutrition) {
        public MealYield {
            if (items < 1 || usefulNutrition < 1) throw new IllegalArgumentException("empty meal yield");
        }
        public long itemsFor(long nutrition) {
            if (nutrition < 0) throw new IllegalArgumentException("negative nutrition demand");
            return Math.ceilDiv(Math.multiplyExact(nutrition, (long) items), usefulNutrition);
        }
    }
    /** Actual meals required through a calendar interval, including initial hunger. */
    public static int requiredFoodItems(long duration, int satiety, int metabolismPermille,
            FoodCatalog.Food food, FrontierRuleset.ResidentLife life) {
        if (duration < 0 || satiety < 0 || satiety > life.satietyCapacityUnits()
                || metabolismPermille < life.metabolismMinPermille() || metabolismPermille > life.metabolismMaxPermille())
            throw new IllegalArgumentException("invalid remaining provisioning inputs");
        long loss = Math.ceilDiv(Math.multiplyExact(duration, (long) metabolismPermille),
                Math.multiplyExact(life.satietyUnitTicks(), 1_000L));
        long provisions = 0;
        if (satiety < life.eatBelowUnits()) {
            // Initially hungry residents may eat consecutive capped portions.
            // Skip the full portions that still leave them below the threshold.
            long portionNutrition = (long) food.maxPortionItems() * food.nutritionPerItem();
            long stillHungryPortions = (life.eatBelowUnits() - satiety - 1L) / portionNutrition;
            satiety += Math.toIntExact(stillHungryPortions * portionNutrition);
            int lastPortion = food.portionFor(life.mealTargetUnits() - satiety, food.maxPortionItems());
            provisions = stillHungryPortions * food.maxPortionItems() + lastPortion;
            satiety = (int) Math.min(life.satietyCapacityUnits(), satiety + (long) lastPortion * food.nutritionPerItem());
        }
        // Count meals at hunger crossings. Returning below the meal target
        // is normal when the next meal falls after the end of the journey.
        long untilMeal = satiety - life.eatBelowUnits() + 1L;
        if (loss < untilMeal) return Math.toIntExact(provisions);
        var meal = FoodConsumptionForecast.atThreshold(food, life);
        long meals = 1L + (loss - untilMeal) / meal.usefulNutrition();
        return Math.toIntExact(Math.addExact(provisions, Math.multiplyExact(meals, meal.items())));
    }
    public static MealYield atThreshold(FoodCatalog.Food food, FrontierRuleset.ResidentLife life) {
        int start = life.eatBelowUnits() - 1;
        int items = food.portionFor(life.mealTargetUnits() - start, food.maxPortionItems());
        int useful = Math.toIntExact(Math.min(life.satietyCapacityUnits() - (long) start,
                Math.multiplyExact((long) items, food.nutritionPerItem())));
        return new MealYield(items, useful);
    }
}
