package io.farfrontier.palemirror.frontier.v3.model;

import static org.junit.jupiter.api.Assertions.*;

import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class CharcoalBurningTest {
    private final FrontierRuleset before = FrontierRulesets.installed("frontier-v3-natural-solo-30-r3");
    private final FrontierRuleset rules = FrontierRulesets.installed("frontier-v3-natural-solo-30-r4");

    @Test void everyHarvestedSpeciesCharsOneLogIntoOnePiece() {
        var recipes = rules.production().recipes().stream().filter(recipe -> recipe.product().itemKind().equals("minecraft:charcoal")).toList();
        assertEquals(before.forestry().harvests().size(), recipes.size());
        assertEquals(before.forestry().harvests().stream().map(harvest -> harvest.outputItem()).collect(Collectors.toSet()),
                recipes.stream().flatMap(recipe -> recipe.ingredients().stream().flatMap(input -> input.acceptedItems().stream())).collect(Collectors.toSet()));
        assertTrue(recipes.stream().allMatch(recipe -> recipe.product().quantity() == 1 && recipe.requiresCombustion()));
    }

    @Test void charcoalNeverFiresItsOwnBurningButFiresOtherRecipes() {
        var catalog = rules.production();
        for (var recipe : catalog.recipes()) {
            boolean own = recipe.product().itemKind().equals("minecraft:charcoal");
            assertEquals(!own, catalog.fuelsFor(recipe).stream().anyMatch(fuel -> fuel.itemKind().equals("minecraft:charcoal")), recipe.id().value());
        }
        assertEquals(1600, catalog.requireFuel("minecraft:charcoal").burnTicks());
    }

    @Test void earlierRulesKeepTheirContent() {
        assertNotEquals(before.contentSha256(), rules.contentSha256());
        assertTrue(before.production().fuels().stream().noneMatch(fuel -> fuel.itemKind().equals("minecraft:charcoal")));
        assertEquals(before.initialSettlementStocks(), rules.initialSettlementStocks());
        assertEquals(before.tools(), rules.tools());
    }

    @Test void onlyTheNewestRulesKeepFuelAhead() {
        var next = FrontierRulesets.installed("frontier-v3-natural-solo-30-r7");
        assertEquals(java.util.Map.of("minecraft:charcoal", 1), next.goodsTrade().supplyPlanning().fuelPerResident());
        assertTrue(rules.goodsTrade().supplyPlanning().fuelPerResident().isEmpty());
        assertNotEquals(FrontierRulesets.installed("frontier-v3-natural-solo-30-r6").contentSha256(), next.contentSha256());
        assertEquals(rules.production(), next.production());
    }

    @Test void stagedReservesAreARuleOfTheirOwnProfile() {
        var before = FrontierRulesets.installed("frontier-v3-natural-solo-30-r7");
        var staged = FrontierRulesets.installed("frontier-v3-natural-solo-30-r9");
        assertEquals(0, before.goodsTrade().supplyPlanning().urgentFoodTicks());
        assertEquals(48_000, staged.goodsTrade().supplyPlanning().urgentFoodTicks());
        assertFalse(before.goodsTrade().supplyPlanning().canonicalText().contains("urgentFood"));
        assertNotEquals(before.contentSha256(), staged.contentSha256());
        assertEquals(before.production(), staged.production());
        assertEquals(before.goodsTrade().supplyPlanning(), staged.goodsTrade().supplyPlanning().stagingReserves(0));
    }

    @Test void anotherPlaceGetsExactlyTheSameEconomy() {
        var home = new io.farfrontier.palemirror.frontier.v3.api.SubjectId("settlement:1");
        var r12 = FrontierRulesets.installed("frontier-v3-natural-solo-30-r12");
        assertEquals(r12.contentSha256(), FrontierRulesets.withSettlementEconomy(FrontierRulesets.installed("frontier-v3-natural-solo-30"),
                r12.id(), home, 30).contentSha256());
        var place = FrontierRulesets.installed("frontier-v3-independent-scaling-r1-control-4");
        var other = FrontierRulesets.installed("frontier-v3-independent-scaling-r1-control-4-economy-r12");
        assertEquals(FrontierRulesets.withSettlementEconomy(place, other.id(), home, 30).contentSha256(), other.contentSha256());
        assertEquals(place.worldLayout(), other.worldLayout());
        assertEquals(r12.goodsTrade().supplyPlanning(), other.goodsTrade().supplyPlanning());
        assertEquals(r12.production(), other.production());
    }

    @Test void mendingAWorkingToolRestoresAllOfItOnlyUnderItsOwnProfile() {
        var before = FrontierRulesets.installed("frontier-v3-natural-solo-30-r11");
        var renewing = FrontierRulesets.installed("frontier-v3-natural-solo-30-r12");
        assertFalse(before.goodsTrade().supplyPlanning().canonicalText().contains("renewsWornTools"));
        assertTrue(renewing.goodsTrade().supplyPlanning().renewsWornTools());
        assertNotEquals(before.contentSha256(), renewing.contentSha256());
        for (var tool : java.util.List.of("wooden_hoe", "stone_hoe", "stone_axe", "stone_pickaxe")) {
            var id = new ProductionRecipe.Id("pale_mirror:repair_" + tool);
            int whole = renewing.tools().require("minecraft:" + tool).durability();
            assertEquals(new ProductionRecipeOutcome.Repair(whole), renewing.production().require(id).outcome());
            assertEquals(new ProductionRecipeOutcome.Repair(whole / 2), before.production().require(id).outcome());
        }
    }

    @Test void bareLogsStopBeingFuelButKeepTheHeatOfWhatIsMadeOfThem() {
        var refined = FrontierRulesets.installed("frontier-v3-natural-solo-30-r8");
        for (var harvest : rules.forestry().harvests()) {
            var log = harvest.outputItem();
            assertEquals(300, rules.production().requireHeat(log));
            assertThrows(IllegalArgumentException.class, () -> refined.production().requireFuel(log));
            assertEquals(1600, refined.production().requireHeat(log));
        }
        assertEquals(1600, refined.production().requireFuel("minecraft:charcoal").burnTicks());
        assertThrows(IllegalArgumentException.class, () -> refined.production().requireHeat("minecraft:stone"));
        assertEquals(rules.production().recipes(), refined.production().recipes());
    }

    @Test void r19BakesOnCoalAndLeavesWoodToKindleTheCharcoal() {
        var before = FrontierRulesets.installed("frontier-v3-natural-solo-30-r18").production();
        var keeping = FrontierRulesets.installed("frontier-v3-natural-solo-30-r19").production();
        assertTrue(before.kindling().isEmpty());
        assertFalse(before.canonicalText().contains("kindling"));
        assertEquals(before, new ProductionCatalog(keeping.recipes(), keeping.fuels(), keeping.equipment(), keeping.automaticPolicies(), keeping.stockPolicies()));
        var better = java.util.Set.of("minecraft:charcoal", "minecraft:coal");
        for (var fuel : keeping.fuels()) assertEquals(!better.contains(fuel.itemKind()), keeping.kindling().contains(fuel.itemKind()), fuel.itemKind());
        for (var recipe : keeping.recipes()) if (recipe.requiresCombustion()) {
            var kinds = keeping.fuelsFor(recipe).stream().map(ProductionCatalog.Fuel::itemKind).collect(java.util.stream.Collectors.toSet());
            if (recipe.product().itemKind().equals("minecraft:charcoal")) assertEquals(before.fuelsFor(recipe), keeping.fuelsFor(recipe));
            else assertEquals(better, kinds, recipe.id().value());
            assertEquals(before.fuelsFor(recipe), keeping.fuelsFor(recipe, keeping.kindling()), "a plan may still admit wood");
        }
    }

    @Test void theLabourBehindTheHeatDecidesWhatIsKindling() {
        var rules = FrontierRulesets.installed("frontier-v3-natural-solo-30-r18"); var work = rules.workCatalog();
        assertTrue(rules.production().weighingFuelByLabour(work).kindling().contains("minecraft:oak_log"));
        var charring = work.require("minecraft:charcoal", WorkOperation.PRODUCE);
        // Were charring very laborious, a log would warm for less work as it is, and planks would still waste the sawing.
        var laborious = work.replaceDefinition(new WorkCatalog.Definition(charring.resourceKind(), charring.operation(), charring.capability(), 5_000));
        var weighed = rules.production().weighingFuelByLabour(laborious).kindling();
        assertFalse(weighed.contains("minecraft:oak_log"), weighed.toString());
    }

    @Test void onlyR13LetsAWoodcutterClearLeavesAndNothingElseChanges() {
        var r12 = FrontierRulesets.installed("frontier-v3-natural-solo-30-r12"); var r13 = FrontierRulesets.installed("frontier-v3-natural-solo-30-r13");
        assertTrue(r12.forestry().clearing().isEmpty());
        assertTrue(r13.forestry().clearing().isPresent());
        assertNotEquals(r12.contentSha256(), r13.contentSha256());
        assertEquals(r12.production(), r13.production());
        assertEquals(r12.goodsTrade().supplyPlanning(), r13.goodsTrade().supplyPlanning());
    }

    @Test void onlyR14SizesCrewsByWorkAndFillsMiningLots() {
        var r13 = FrontierRulesets.installed("frontier-v3-natural-solo-30-r13"); var r14 = FrontierRulesets.installed("frontier-v3-natural-solo-30-r14");
        assertFalse(r13.labour().crewsFollowWork()); assertTrue(r14.labour().crewsFollowWork());
        assertNull(r13.goodsTrade().supplyPlanning().collectionLots().get("minecraft:coal"));
        assertEquals(16, r14.goodsTrade().supplyPlanning().collectionLots().get("minecraft:coal"));
        assertNotEquals(r13.contentSha256(), r14.contentSha256());
        assertFalse(r13.goodsTrade().supplyPlanning().canonicalText().contains("keepsStationOrders"));
        assertTrue(r14.goodsTrade().supplyPlanning().keepsStationOrders());
        assertFalse(r13.goodsTrade().supplyPlanning().canonicalText().contains("stationFuelLot"));
        assertEquals(8, r14.goodsTrade().supplyPlanning().stationFuelLot());
        assertEquals(r13.production(), r14.production());
        for (var kind : java.util.List.of(ResidentWorkKind.FORESTRY, ResidentWorkKind.EXTRACTION)) {
            assertEquals(2, r13.labour().equippedHands(kind, 200)); assertEquals(2, r14.labour().equippedHands(kind, 0));
            assertEquals(4, r14.labour().equippedHands(kind, 100)); assertEquals(8, r14.labour().equippedHands(kind, 5_000));
        }
        assertEquals(r13.forestry().starterEquipment(), r14.forestry().starterEquipment());
        assertEquals(r13.extraction().nativeSources(), r14.extraction().nativeSources());
        assertEquals("frontier-v3-independent-scaling-r1-control-7-economy-r14",
                FrontierRulesets.installed("frontier-v3-independent-scaling-r1-control-7-economy-r14").id());
        var r15 = FrontierRulesets.installed("frontier-v3-natural-solo-30-r15");
        assertTrue(r14.labour().commonWork().isEmpty()); assertTrue(r15.labour().commonWork().isPresent());
        assertEquals(r15.labour(), FrontierRulesets.installed("frontier-v3-independent-scaling-r1-control-7-economy-r15").labour());
    }

    @Test void sawnWoodBurnsNoLongerThanItsLog() {
        var r14 = FrontierRulesets.installed("frontier-v3-natural-solo-30-r14").production();
        var r15 = FrontierRulesets.installed("frontier-v3-natural-solo-30-r15").production();
        var planks = r15.fuels().stream().filter(fuel -> fuel.itemKind().endsWith("_planks")).toList();
        assertTrue(planks.size() > 1);
        for (var fuel : planks) {
            assertEquals(75, fuel.burnTicks(), fuel.itemKind());
            assertEquals(300, r14.requireFuel(fuel.itemKind()).burnTicks());
        }
        for (var fuel : r15.fuels()) if (!fuel.itemKind().endsWith("_planks")) assertEquals(r14.requireFuel(fuel.itemKind()), fuel);
        assertEquals(r15, r15.conservingFuelHeat());
    }
}
