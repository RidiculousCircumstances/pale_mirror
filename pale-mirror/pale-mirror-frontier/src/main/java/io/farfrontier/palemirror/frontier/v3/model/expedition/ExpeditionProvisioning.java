package io.farfrontier.palemirror.frontier.v3.model.expedition;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.FoodCatalog;
import io.farfrontier.palemirror.frontier.v3.model.FoodConsumptionForecast;
import io.farfrontier.palemirror.frontier.v3.model.FrontierRuleset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Pure provisioning forecast. Reservations, transfers, spending and movement are separate owners. */
public final class ExpeditionProvisioning {
    private ExpeditionProvisioning() { }
    public record Member(SubjectId actorId, int satiety, int metabolismPermille, int occupiedStackSlots, int cargoStackSlots,
                         int existingFoodItems, int existingFoodStackRoom) {
        public Member(SubjectId actorId, int satiety, int metabolismPermille, int occupiedStackSlots, int cargoStackSlots) {
            this(actorId, satiety, metabolismPermille, occupiedStackSlots, cargoStackSlots, 0, 0);
        }
        public Member {
            Objects.requireNonNull(actorId);
            if (satiety < 0 || metabolismPermille < 1 || occupiedStackSlots < 0 || cargoStackSlots < 0
                    || existingFoodItems < 0 || existingFoodStackRoom < 0
                    || existingFoodItems + (long) existingFoodStackRoom > occupiedStackSlots * 64L
                    || existingFoodItems == 0 && existingFoodStackRoom != 0)
                throw new IllegalArgumentException("invalid provisioning member inputs");
        }
    }
    /** Requested allocation, not a receipt that food has been loaded. */
    public record PersonalSupply(SubjectId actorId, int requiredFoodItems, int carriedFoodItems, int existingFoodItems) {
        public PersonalSupply(SubjectId actorId, int requiredFoodItems, int carriedFoodItems) {
            this(actorId, requiredFoodItems, carriedFoodItems, 0);
        }
        public PersonalSupply {
            Objects.requireNonNull(actorId);
            if (requiredFoodItems < 0 || carriedFoodItems < 0 || carriedFoodItems > requiredFoodItems
                    || existingFoodItems < 0 || existingFoodItems > carriedFoodItems)
                throw new IllegalArgumentException("invalid personal supply allocation");
        }
        public int loadFoodItems() { return carriedFoodItems - existingFoodItems; }
    }
    public enum Transport { WALKING, PACK_ANIMAL }
    public enum Refusal { NONE, FOOD_STOCK, NO_TRANSPORT, CAPACITY }
    public record Plan(String foodKind, long durationTicks, Map<SubjectId, PersonalSupply> members,
                       int sharedFoodItems, int cargoStackSlots, Transport transport, Refusal refusal) {
        public Plan {
            Objects.requireNonNull(foodKind); Objects.requireNonNull(transport); Objects.requireNonNull(refusal);
            members = Map.copyOf(members);
            if (members.isEmpty() && transport != Transport.PACK_ANIMAL || durationTicks < 0 || sharedFoodItems < 0 || cargoStackSlots < 0
                    || members.entrySet().stream().anyMatch(entry -> !entry.getKey().equals(entry.getValue().actorId())))
                throw new IllegalArgumentException("invalid expedition provisioning plan");
        }
        public int foodItems() { return members.values().stream().mapToInt(PersonalSupply::requiredFoodItems)
                .reduce(0, Math::addExact); }
        public boolean feasible() { return refusal == Refusal.NONE; }
        public int foodToLoad() { return Math.addExact(sharedFoodItems, members.values().stream()
                .mapToInt(PersonalSupply::loadFoodItems).reduce(0, Math::addExact)); }
    }

    public static Plan plan(List<Member> roster, long outboundEdges, long returnEdges,
                            int cargoStackSlots, int availableFood, boolean animalAvailable,
                            FoodCatalog.Food food, FrontierRuleset.ResidentLife life, ExpeditionRules policy) {
        return plan(roster, outboundEdges, returnEdges, cargoStackSlots, availableFood, animalAvailable,
                food, life, policy, false, policy.packAnimalStackSlots(), 0);
    }
    /** A chosen real transport asset owns cargo capacity, never a fictitious resident's pockets. */
    public static Plan planWithAsset(List<Member> roster, long outboundEdges, long returnEdges,
            int cargoStackSlots, int availableFood, int actualAssetSlots,
            FoodCatalog.Food food, FrontierRuleset.ResidentLife life, ExpeditionRules policy) {
        return planWithAsset(roster, outboundEdges, returnEdges, cargoStackSlots, availableFood, actualAssetSlots, 0, food, life, policy);
    }
    /** Remaining food in this exact asset is usable on the next journey; its
     * occupied slots have already been removed from actualAssetSlots. */
    public static Plan planWithAsset(List<Member> roster, long outboundEdges, long returnEdges,
            int cargoStackSlots, int availableFood, int actualAssetSlots, int existingSharedFood,
            FoodCatalog.Food food, FrontierRuleset.ResidentLife life, ExpeditionRules policy) {
        if (actualAssetSlots < 1 || existingSharedFood < 0) throw new IllegalArgumentException("provisioning lacks actual transport capacity or food");
        return plan(roster, outboundEdges, returnEdges, cargoStackSlots, availableFood, true,
                food, life, policy, true, actualAssetSlots, existingSharedFood);
    }
    private static Plan plan(List<Member> roster, long outboundEdges, long returnEdges,
            int cargoStackSlots, int availableFood, boolean animalAvailable,
            FoodCatalog.Food food, FrontierRuleset.ResidentLife life, ExpeditionRules policy,
            boolean carriedByAnimal, int actualAssetSlots, int existingSharedFood) {
        if (roster.isEmpty() && !carriedByAnimal || roster.size() > 32 || cargoStackSlots < 0 || availableFood < 0
                || roster.stream().map(Member::actorId).distinct().count() != roster.size())
            throw new IllegalArgumentException("invalid expedition load inputs");
        if (!carriedByAnimal && roster.stream().mapToInt(Member::cargoStackSlots).reduce(0, Math::addExact) != cargoStackSlots
                || carriedByAnimal && roster.stream().anyMatch(member -> member.cargoStackSlots() != 0))
            throw new IllegalArgumentException("cargo capacity must belong to the declared actual carriers");
        long duration = policy.plannedDuration(outboundEdges, returnEdges);
        var supplies = new LinkedHashMap<SubjectId, PersonalSupply>();
        boolean walkingFoodFits = true;
        for (var member : roster) {
            if (member.satiety() > life.satietyCapacityUnits() || member.metabolismPermille() > life.metabolismMaxPermille()
                    || member.metabolismPermille() < life.metabolismMinPermille())
                throw new IllegalArgumentException("provisioning member differs from life policy");
            int required = requiredFoodItems(duration, member.satiety(), member.metabolismPermille(), food, life);
            int freeSlots = Math.max(0, policy.personalStackSlots() - member.occupiedStackSlots());
            int existing = Math.min(required, member.existingFoodItems());
            int foodSlots = Math.ceilDiv(Math.max(0, required - existing - member.existingFoodStackRoom()), 64);
            walkingFoodFits &= Math.addExact(foodSlots, member.cargoStackSlots()) <= freeSlots
                    && required <= Math.max(policy.personalFoodItems(), member.existingFoodItems());
            supplies.put(member.actorId(), new PersonalSupply(member.actorId(), required, required, existing));
        }
        Transport transport = walkingFoodFits && !carriedByAnimal ? Transport.WALKING : Transport.PACK_ANIMAL;
        int shared = 0;
        if (transport == Transport.PACK_ANIMAL) {
            for (var member : roster) {
                var supply = supplies.get(member.actorId());
                int personal = Math.max(supply.existingFoodItems(), Math.min(supply.requiredFoodItems(),
                        Math.min(policy.personalFoodItems(), Math.addExact(member.existingFoodItems(),
                                Math.addExact(member.existingFoodStackRoom(),
                                        Math.max(0, policy.personalStackSlots() - member.occupiedStackSlots()) * 64)))));
                supplies.put(member.actorId(), new PersonalSupply(member.actorId(), supply.requiredFoodItems(), personal, supply.existingFoodItems()));
                shared = Math.addExact(shared, supply.requiredFoodItems() - personal);
            }
        }
        if (carriedByAnimal && existingSharedFood > 0) {
            int credited = Math.min(shared, existingSharedFood); shared -= credited;
            int remaining = existingSharedFood - credited;
            for (var member : roster) {
                var supply = supplies.get(member.actorId()); int credit = Math.min(remaining, supply.loadFoodItems());
                if (credit > 0) supplies.put(member.actorId(), new PersonalSupply(member.actorId(), supply.requiredFoodItems(), supply.carriedFoodItems() - credit, supply.existingFoodItems()));
                remaining -= credit;
            }
        }
        int animalSlots = Math.addExact(cargoStackSlots, Math.ceilDiv(shared, 64));
        Refusal refusal = Math.addExact(shared, supplies.values().stream().mapToInt(PersonalSupply::loadFoodItems)
                .reduce(0, Math::addExact)) > availableFood
                ? Refusal.FOOD_STOCK : transport == Transport.PACK_ANIMAL && !animalAvailable
                ? Refusal.NO_TRANSPORT : transport == Transport.PACK_ANIMAL && animalSlots > policy.packLoadSlots(actualAssetSlots)
                ? Refusal.CAPACITY : Refusal.NONE;
        return new Plan(food.itemKind(), duration, supplies, shared, cargoStackSlots, transport, refusal);
    }
    public static int foodToCollect(long duration, int satiety, int metabolismPermille,
            FoodCatalog.Food food, FrontierRuleset.ResidentLife life, long carried) {
        if (carried < 0) throw new IllegalArgumentException("negative personal provisions");
        return Math.toIntExact(Math.max(0L, requiredFoodItems(duration, satiety, metabolismPermille, food, life) - carried));
    }

    /** Same nutritional estimate for departure and purchases for the remaining journey. */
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
}
