package io.farfrontier.palemirror.frontier.v3.model;

import org.junit.jupiter.api.Test;
import io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.ResidentAuthorityState;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.persistence.ResidentAuthorityCodec;
import io.farfrontier.palemirror.frontier.v3.api.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class ResidentNutritionNeedTest {
    @Test void declaredResidentsKeepDistinctPersonalRatesAndTheirActualOwnerPreservesModifiers() {
        var bootstrap = FrontierBootstrapper.create(new WorldId("test:personal-nutrition"), 419L);
        var home = bootstrap.settlements().getFirst(); var life = bootstrap.ruleset().residentLife();
        var profiles = new ArrayList<ResidentProfile>();
        for (int index = 0; index < home.residents().size(); index++)
            profiles.add(HumanPopulation.initialProfile(bootstrap, home.residents().get(index), index));
        assertTrue(profiles.size() > 1, "the scenario needs distinct declared residents");
        var rates = profiles.stream().map(profile -> profile.characteristics().baseMetabolismPermille()).toList();
        assertTrue(rates.stream().distinct().count() > 1, "neighbours must not acquire one synchronized hunger clock");
        assertTrue(rates.stream().allMatch(rate -> Math.abs(rate - life.metabolismDefaultPermille()) <= life.metabolismBaselineSpreadPermille()));
        var original = profiles.getFirst();
        assertEquals(original, HumanPopulation.initialProfile(bootstrap, home.residents().getFirst(), 0), "redeclaring the same resident cannot reroll its personal hunger rate");
        var source = new SubjectId("condition:personal-nutrition");
        var modified = original.withCharacteristics(original.characteristics().withBaseMetabolism(2_000)
                .withModifier(new ResidentCharacteristics.MetabolismModifier(source, -500)));
        var owner = new CanonicalOwnerId(bootstrap.worldId(),
                CanonicalOwnerId.Kind.ACTOR_EXECUTION, original.id());
        var controller = new CanonicalOwnerId(bootstrap.worldId(),
                CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, home.id());
        var state = ResidentAuthorityState.vacant(owner,
                Map.of(controller, Set.of(ActorActivityKind.MEAL)))
                .withInitialProfile(modified);
        var restored = ResidentAuthorityCodec.snapshot(
                ResidentAuthorityCodec.snapshot(state));
        assertEquals(modified, restored.profile().orElseThrow());
        assertEquals(1_500, restored.profile().orElseThrow().characteristics().effectiveMetabolismPermille(10_000));
        assertEquals(2_000, restored.profile().orElseThrow().characteristics().withoutModifier(source).effectiveMetabolismPermille(11_000));
    }

    @Test void changingTheRatePreservesEarlierFractionalNutritionAndTheNextThreshold() {
        var life = FrontierRuleset.ResidentLife.initial();
        var base = ResidentCharacteristics.initial().withBaseMetabolism(1_000);
        var full = ResidentNutrition.nourishedAtTick(0, life);
        var before = full.accrueThrough(6_000, life, base.effectiveMetabolismPermille(0));
        var faster = base.withBaseMetabolism(2_000);
        var middle = before.accrueThrough(10_000, life, faster.effectiveMetabolismPermille(6_000));
        var source = new SubjectId("condition:nutrition-interval");
        var slowed = faster.withModifier(new ResidentCharacteristics.MetabolismModifier(source, -500));
        var after = middle.accrueThrough(11_000, life, slowed.effectiveMetabolismPermille(10_000));
        long unit = life.satietyUnitTicks() * 1_000L;
        long progress = 6_000_000L + 8_000_000L + 1_500_000L;
        assertEquals(life.satietyCapacityUnits() - progress / unit, after.satietyUnits());
        assertEquals(progress % unit, after.fractionalProgress());
        long threshold = 11_000 + Math.ceilDiv((life.satietyCapacityUnits() - life.eatBelowUnits() + 1L) * unit - progress,
                slowed.withoutModifier(source).effectiveMetabolismPermille(11_000));
        assertEquals(threshold, after.nextThresholdTick(life, 2_000));
        assertFalse(after.accrueThrough(threshold - 1, life, 2_000).wantsFood(life));
        assertTrue(after.accrueThrough(threshold, life, 2_000).wantsFood(life));
        assertThrows(IllegalArgumentException.class, () -> after.accrueThrough(10_999, life, 2_000));
    }

    @Test void geographicMealReplacesOneDayWithTwoLoavesAndKeepsStarvationRecoveryBounded() {
        var rules = FrontierRulesets.installed("frontier-v3-natural-twelve-r42").residentLife();
        var food = rules.foods().require(FoodCatalog.BREAD);
        var nutrition = ResidentNutrition.nourishedAtTick(0, rules);
        for (int day = 1; day <= 30; day++) {
            long tick = day * 24_000L;
            assertEquals(tick, nutrition.nextThresholdTick(rules, 1000));
            nutrition = nutrition.accrueThrough(tick, rules);
            assertTrue(nutrition.wantsFood(rules));
            int portion = food.portionFor(nutrition.nutritionWanted(rules), 64);
            assertEquals(2, portion);
            nutrition = nutrition.consumeNutritionAt(tick, portion * food.nutritionPerItem(), rules, 1000);
            assertFalse(nutrition.wantsFood(rules));
            assertEquals(rules.satietyCapacityUnits(), nutrition.satietyUnits());
        }
        var empty = nutrition.accrueThrough(24_000L * 10_000, rules);
        assertEquals(0, empty.satietyUnits());
        int recovery = food.portionFor(empty.nutritionWanted(rules), 64);
        assertEquals(2, recovery, "a long shortage cannot create an unlimited serving");
        var first = empty.consumeNutritionAt(empty.lastEvaluatedTick(), recovery * food.nutritionPerItem(), rules, 1000);
        assertTrue(first.wantsFood(rules), "a starved resident still needs its finite reserve restored");
        assertFalse(first.consumeNutritionAt(first.lastEvaluatedTick(), recovery * food.nutritionPerItem(), rules, 1000).wantsFood(rules));
        assertEquals(new FoodConsumptionForecast.MealYield(2, 1000), FoodConsumptionForecast.atThreshold(food, rules));
    }
    @Test void consumptionForecastCountsClippedNutritionAndSmallFoodPortions() {
        for (var rules : java.util.List.of(FrontierRuleset.ResidentLife.initial(),
                new FrontierRuleset.ResidentLife(24_000, 12_000, 100L, 30, 90, 50, 100))) {
            var food = rules.foods().require(FoodCatalog.BREAD);
            var forecast = FoodConsumptionForecast.atThreshold(food, rules);
            var before = ResidentNutrition.nourishedAtTick(0, rules);
            long tick = before.nextThresholdTick(rules, 1000);
            var hungry = before.accrueThrough(tick, rules);
            var after = hungry;
            for (int item = 0; item < forecast.items(); item++) after = after.consumeBreadAt(tick, rules);
            assertEquals(forecast.usefulNutrition(), after.satietyUnits() - hungry.satietyUnits());
            assertEquals(Math.multiplyExact(forecast.usefulNutrition(), rules.satietyUnitTicks()),
                    after.nextThresholdTick(rules, 1000) - tick);
            assertEquals(forecast.items() * 10L, forecast.itemsFor(forecast.usefulNutrition() * 10L));
        }
        var life = FrontierRuleset.ResidentLife.initial();
        assertEquals(new FoodConsumptionForecast.MealYield(1, 333),
                FoodConsumptionForecast.atThreshold(life.foods().require(FoodCatalog.BREAD), life));
    }

    @Test void nutritionUsesBoundedContentsAndConsumptionNotMovement() {
        var rules = FrontierRuleset.ResidentLife.initial();
        var full = ResidentNutrition.nourishedAtTick(0, rules);
        var onset = full.nextThresholdTick(rules, 1_000);
        assertEquals(23_976L, onset);
        assertFalse(full.accrueThrough(onset - 1, rules).wantsFood(rules));
        var hungry = full.accrueThrough(onset, rules);
        assertEquals(667, hungry.satietyUnits());
        assertTrue(hungry.wantsFood(rules));
        assertEquals(233, hungry.nutritionWanted(rules));
        var fed = hungry.consumeBreadAt(onset, rules);
        assertEquals(1_000, fed.satietyUnits());
        assertFalse(fed.wantsFood(rules));
        assertEquals(fed, fed.accrueThrough(onset, rules));
        assertThrows(IllegalArgumentException.class, () -> full.consumeBreadAt(0));
        assertThrows(IllegalArgumentException.class, () -> hungry.accrueThrough(onset - 1));
        assertThrows(IllegalArgumentException.class, () -> new ResidentNutrition(
                ResidentNutritionStatus.HUNGRY, rules.satietyCapacityUnits(), 0, 0).accrueThrough(0, rules));
        assertThrows(IllegalArgumentException.class, () -> new ResidentNutrition(
                ResidentNutritionStatus.STARVING, 0, 0, 1));
    }

    @Test void differentRatesAndSplitIntegrationHaveTheSameResult() {
        var rules = FrontierRuleset.ResidentLife.initial();
        var full = ResidentNutrition.nourishedAtTick(0, rules);
        var slow = full.accrueThrough(6_001, rules, 500);
        assertEquals(959, slow.satietyUnits());
        assertEquals(48_500L, slow.fractionalProgress());
        assertEquals(917, full.accrueThrough(3_000, rules, 2_000).satietyUnits());
        var split = full.accrueThrough(3_000, rules, 500).accrueThrough(6_001, rules, 500);
        assertEquals(slow, split);
        assertEquals(47_952L, full.nextThresholdTick(rules, 500));
        assertEquals(26_977L, slow.nextThresholdTick(rules, 1_000));
    }

    @Test void longStarvationDoesNotBecomeAnUnboundedMealDebt() {
        var rules = FrontierRuleset.ResidentLife.initial();
        var full = ResidentNutrition.nourishedAtTick(0, rules);
        var empty = full.accrueThrough(24_000L * 10_000L);
        assertEquals(0, empty.satietyUnits());
        assertEquals(0L, empty.fractionalProgress());
        assertEquals(ResidentNutritionStatus.STARVING, empty.status());
        assertEquals(rules.mealTargetUnits(), empty.nutritionWanted(rules));
        assertEquals(1_000, empty.consumeBreadAt(empty.lastEvaluatedTick()).satietyUnits());
        assertEquals(empty.consumeBreadAt(empty.lastEvaluatedTick()).satietyUnits(),
                full.accrueThrough(24_000).consumeBreadAt(24_000).satietyUnits());
        assertEquals(empty.lastEvaluatedTick() + rules.dayTicks(), empty.nextThresholdTick(rules, 1_000));
        assertEquals(0, full.accrueThrough(Long.MAX_VALUE, rules, 4_000).satietyUnits());
    }

    @Test void selectedRulesControlCapacityHysteresisAndFoodValue() {
        var rules = new FrontierRuleset.ResidentLife(24_000, 12_000, 100L, 30, 90, 50, 100);
        var full = ResidentNutrition.nourishedAtTick(0, rules);
        assertEquals(100, full.satietyUnits());
        assertEquals(7_100L, full.nextThresholdTick(rules, 1_000));
        var hungry = full.accrueThrough(7_100, rules);
        assertEquals(29, hungry.satietyUnits());
        assertEquals(61, hungry.nutritionWanted(rules));
        var once = hungry.consumeBreadAt(7_100, rules);
        assertEquals(79, once.satietyUnits());
        assertEquals(100, once.consumeBreadAt(7_100, rules).satietyUnits());
        assertThrows(IllegalArgumentException.class, () -> once.consumeNutritionAt(7_100, 0, rules, 1_000));
    }
    @Test void independentFoodAbsenceTracksDeliveriesReservationsForeignTitleAndPersonalCustody() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("test:food-absence"), 140L, FrontierRulesets.marketQuarryGraybox()));
        var home = state.bootstrap().settlements().getFirst(); var actor = home.residents().getFirst().id();
        var pantry = CommunalDiningPlan.initialFoodStorage(state.bootstrap(), home.id()); var sources = state.inventory().containers().values();
        var accountId = new SubjectId("custody:food-absence"); var lot = new SubjectId("lot:food-absence");
        var empty = new FungibleResourceLedger(Map.of(), Map.of(), Map.of(), Map.of()); var foods = state.bootstrap().ruleset().residentLife().foods();
        assertTrue(ResidentMealOpportunity.foodStockAbsent(empty, home.id(), actor, foods, sources), "missing food cannot block the work which obtains it");
        var title = new ResourceLot(lot, home.id(), FoodCatalog.BREAD, 1, "real-delivery", List.of());
        var account = new CustodyAccount(accountId, new ResourceCustody.Container(pantry), Map.of(lot, 1), Map.of());
        var delivered = new FungibleResourceLedger(Map.of(lot, title), Map.of(), Map.of(accountId, account), Map.of());
        assertFalse(ResidentMealOpportunity.foodStockAbsent(delivered, home.id(), actor, foods, sources), "actual local delivery restores meal priority");
        var allocation = new ClaimAllocation(new SubjectId("claim:someone-else-meal"), home.residents().getLast().id(), home.id(), FoodCatalog.BREAD, 1, Map.of(lot, 1), ClaimPurpose.EXTERNAL_RESERVATION);
        var reserved = delivered.reserve(allocation, accountId);
        assertTrue(ResidentMealOpportunity.foodStockAbsent(reserved, home.id(), actor, foods, sources), "another resident's reserved food is not available lunch");
        var released = reserved.releaseClaim(accountId, allocation.id());
        assertFalse(ResidentMealOpportunity.foodStockAbsent(released, home.id(), actor, foods, sources), "a prior absence cannot survive release or a fresh delivery");
        var foreign = new ResourceLot(lot, state.bootstrap().settlements().getLast().id(), FoodCatalog.BREAD, 1, "foreign-title", List.of());
        assertTrue(ResidentMealOpportunity.foodStockAbsent(new FungibleResourceLedger(Map.of(lot, foreign), Map.of(), Map.of(accountId, account), Map.of()), home.id(), actor, foods, sources));
        var personal = new CustodyAccount(accountId, new ResourceCustody.Actor(actor), Map.of(lot, 1), Map.of());
        var carried = new FungibleResourceLedger(Map.of(lot, title), Map.of(), Map.of(accountId, personal), Map.of());
        assertFalse(ResidentMealOpportunity.foodStockAbsent(carried, home.id(), actor, foods, List.of()));
        assertTrue(ResidentMealOpportunity.foodStockAbsent(carried, home.id(), home.residents().getLast().id(), foods, List.of()), "another actor's pocket is not a communal pantry");
    }

}
