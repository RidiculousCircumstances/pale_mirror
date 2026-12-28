package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** A populated home must not mistake one freshly baked loaf for its whole food need. */
class HouseholdFoodDemandTest {
    private static final FrontierBootstrap BOOTSTRAP = FrontierBootstrapper.create(new WorldId("test:food-demand"), 140);
    private static final FrontierRuleset RULES = FrontierRulesets.installed("frontier-v3-natural-resources-r41");
    private static final SubjectId HOME = BOOTSTRAP.settlements().getFirst().id();
    private static final CanonicalOwnerId HOUSE = new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, HOME);
    private static final CanonicalOwnerId STOCK = new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME);
    private static List<ResidentProfile> residents() {
        var template = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var result = new ArrayList<ResidentProfile>();
        for (int i = 0; i < 37; i++) result.add(new ResidentProfile(new SubjectId("resident:demand-" + i), template.householdId(), HOME,
                template.role(), template.name(), template.birthTick(), template.skills(), template.capabilities(), template.characteristics(), template.combatStyle(), template.combatProfile()));
        return List.copyOf(result);
    }
    private static ResourceStockState stock(long bread) {
        var lot = new SubjectId("lot:finite-food"); var account = new SubjectId("custody:finite-food");
        var resources = bread == 0 ? FungibleResourceLedger.empty() : new FungibleResourceLedger(
                Map.of(lot, new ResourceLot(lot, HOME, FoodCatalog.BREAD, Math.toIntExact(bread), "finite-test-input", List.of())), Map.of(),
                Map.of(account, new CustodyAccount(account, new ResourceCustody.Container(new SubjectId("container:food")), Map.of(lot, Math.toIntExact(bread)), Map.of())), Map.of());
        return OwnedStockFixtures.fresh(STOCK, resources, Map.of(HOUSE, Set.of(io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.PRODUCTION)));
    }
    @Test void reserveCoversReplenishmentAndStopsOnceFiniteFoodCoversDemand() {
        var living = residents(); var home = SettlementActivityState.fresh(HOUSE, living.stream().map(ResidentProfile::id).toList(), RULES.residentLife());
        var demand = HouseholdFoodDemand.calculate(RULES, living, home, stock(1), 0);
        assertTrue(demand.breadMissing() > 0, "one loaf cannot cover the declared supply horizon of 37 residents");
        var supplied = HouseholdFoodDemand.calculate(RULES, living, home, stock(demand.breadTarget()), 0);
        assertEquals(0, supplied.breadMissing());
    }
    @Test void currentNutritionIsAccruedAndOnlyLivingMembersGenerateDemand() {
        var living = residents(); long now = RULES.residentLife().dayTicks() * 4L;
        var hungry = SettlementActivityState.fresh(HOUSE, living.stream().map(ResidentProfile::id).toList(), RULES.residentLife());
        var fedPeople = new LinkedHashMap<SubjectId, SettlementActivityState.Person>();
        for (var person : living) fedPeople.put(person.id(), new SettlementActivityState.Person(ResidentNutrition.nourishedAtTick(now, RULES.residentLife()), ResidentStarvation.NONE, Optional.empty(), 1, Optional.empty()));
        var fed = new SettlementActivityState(HOUSE, 1, fedPeople, Optional.empty());
        var before = HouseholdFoodDemand.calculate(RULES, living, hungry, stock(0), now);
        var after = HouseholdFoodDemand.calculate(RULES, living, fed, stock(0), now);
        assertTrue(before.breadMissing() >= after.breadMissing() + living.size(), "unpublished hunger still creates real current food need");
        assertTrue(before.wheatMissing() >= before.breadMissing() * 3, "current hunger must reach the upstream grain requirement");
        var none = HouseholdFoodDemand.calculate(RULES, List.of(), hungry, stock(0), now);
        assertEquals(0, none.breadTarget()); assertEquals(0, none.wheatTarget());
        assertThrows(IllegalArgumentException.class, () -> HouseholdFoodDemand.calculate(RULES, living,
                SettlementActivityState.fresh(HOUSE, List.of(living.getFirst().id()), RULES.residentLife()), stock(0), now));
    }
    @Test void foodNeededBeforeReplenishmentIncludesContinuingConsumptionAndCommittedExportLeavesTheReserve() {
        var living = residents();
        var home = SettlementActivityState.fresh(HOUSE, living.stream().map(ResidentProfile::id).toList(), RULES.residentLife());
        var free = stock(5);
        var before = HouseholdFoodDemand.calculate(RULES, living, home, free, 0);
        assertTrue(before.breadUrgent() > before.breadImmediate(), "the next replenishment must cover meals due while it is prepared");
        var account = free.resources().accounts().values().iterator().next();
        var lot = free.resources().lots().values().iterator().next();
        var export = new ClaimAllocation(new SubjectId("claim:export-food"), new SubjectId("trade:buyer"), HOME, FoodCatalog.BREAD,
                4, Map.of(lot.id(), 4), ClaimPurpose.GOODS_TRADE);
        var reserved = free.resources().reserve(export, account.id());
        var after = HouseholdFoodDemand.calculate(RULES, living, home, OwnedStockFixtures.fresh(STOCK, reserved, free.controllers()), 0);
        assertEquals(before.breadMissing() + 4, after.breadMissing());
        assertEquals(before.breadTarget(), after.breadTarget());
        assertEquals(before.breadUrgent(), after.breadUrgent(), "stock ownership cannot alter household metabolism");
        var actor = living.getFirst().id();
        var cargo = new ResourceCustody.Actor(actor);
        var source = (ResourceCustody.Container) account.custody();
        var take = new ActorContainerItemOrder(new SubjectId("job:food-delivery"), actor, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(account.id(), source, new SubjectId("custody:food-delivery"), cargo,
                        Optional.empty(), FoodCatalog.BREAD, Map.of(lot.id(), 5)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(source.containerId()),
                new SurfaceAnchor(BOOTSTRAP.settlements().getFirst().anchor()), new ActorItemSlot.Pocket(0), 1, 1);
        var carried = free.resources().transferActorOrderCold(take);
        assertEquals(before.breadMissing(), HouseholdFoodDemand.calculate(RULES, living, home,
                OwnedStockFixtures.fresh(STOCK, carried, free.controllers()), 0).breadMissing(), "moving owned food cannot erase the physical reserve");
    }
    @Test void aFullOutputPortOrALateReceiptCannotHideTheMinimumMealBalance() {
        var rate = io.farfrontier.palemirror.frontier.v3.model.supply.SupplyReservePlanner.Rate.of(1, 10);
        var demand = new HouseholdFoodDemand.Demand(20, 10, 60, 60, rate, 0, 2);
        var late = HouseholdFoodDemand.risk(demand, rate, 3, 1, 16, Map.of(50L, 5L), 60);
        assertEquals(-3, late.minimumBalance());
        assertEquals(16, late.finishedOutput());
        var ready = HouseholdFoodDemand.risk(demand, rate, 3, 1, 16, Map.of(20L, 5L), 60);
        assertEquals(0, ready.minimumBalance());
        assertEquals(8, ready.required());
        var withdrawn = HouseholdFoodDemand.risk(demand, rate, 3, 1, 16, Map.of(), 60);
        assertEquals(-4, withdrawn.minimumBalance());
        var duplicateStage = HouseholdFoodDemand.risk(demand, rate, 8, 1, 11, Map.of(), 60);
        assertEquals(1, duplicateStage.minimumBalance(), "once delivered, the same units leave the incoming stage");
    }
    @Test void fuelDemandRequiresRealAccessibleGrainAndDeductsExistingHeatInsteadOfOrderingAWoodReserve() {
        var living = residents(); var household = SettlementActivityState.fresh(HOUSE, living.stream().map(ResidentProfile::id).toList(), RULES.residentLife());
        var food = HouseholdFoodDemand.calculate(RULES, living, household, stock(0), 0);
        assertEquals(0, HouseholdFuelDemand.missingBurnTicks(RULES, food, stock(0), List.of(), List.of(), Set.of(), Map.of(), 0), "hunger without grain is not a logging order");
        var depot = new SubjectId("container:ingredients"); var at = new SurfaceAnchor(BOOTSTRAP.settlements().getFirst().anchor());
        var container = ContainerRecord.storage(depot, HOME, 27, StorageBlockKind.BARREL, new ResourceStoragePolicy(
                new ShipmentEndpoint.Storage(HOME, depot, at, Optional.empty(), at), ResourceStorageFilter.all(), 0, ResourceStorageRole.WAREHOUSE));
        var wheat = new SubjectId("lot:grain"); var coal = new SubjectId("lot:fuel"); var account = ContainerResourceAccounts.id(new ResourceCustody.Container(depot));
        var grain = new FungibleResourceLedger(Map.of(wheat, new ResourceLot(wheat, HOME, "minecraft:wheat", 6, "harvested", List.of())), Map.of(),
                Map.of(account, new CustodyAccount(account, new ResourceCustody.Container(depot), Map.of(wheat, 6), Map.of())), Map.of());
        var input = OwnedStockFixtures.fresh(STOCK, grain, stock(0).controllers());
        assertEquals(640, HouseholdFuelDemand.missingBurnTicks(RULES, food, input, List.of(), List.of(container), Set.of(), Map.of(), 0),
                "six real wheat back two loaves at the agreed 320 units of baking per loaf");
        assertEquals(0, HouseholdFuelDemand.missingBurnTicks(RULES, food, input, List.of(), List.of(), Set.of(), Map.of(), 0), "an undeclared source cannot back a fuel order");
        var lots = new HashMap<>(grain.lots()); lots.put(coal, new ResourceLot(coal, HOME, "minecraft:coal", 1, "mined", List.of()));
        var supplied = new FungibleResourceLedger(lots, Map.of(), Map.of(account, new CustodyAccount(account, new ResourceCustody.Container(depot), Map.of(wheat, 6, coal, 1), Map.of())), Map.of());
        assertEquals(0, HouseholdFuelDemand.missingBurnTicks(RULES, food, OwnedStockFixtures.fresh(STOCK, supplied, input.controllers()), List.of(), List.of(container), Set.of(), Map.of(), 0));
    }

    /** Use a day times one day to replace, half of that for safety and a lot of one day. */
    @Test void grainIsKeptInStoreByTheReserveFormulaAndOnlyUnderTheNewestRules() {
        var rules = FrontierRulesets.installed("frontier-v3-natural-solo-30-r18"); var living = residents();
        long day = rules.residentLife().dayTicks(), reserve = HouseholdFoodDemand.grainReserve(rules, living, 0);
        long used = HouseholdFoodDemand.breadConsumption(rules, living, 0).over(day * 10) * 3;
        assertTrue(Math.abs(reserve * 4 - used) <= 12, reserve + " for " + used + " in ten days");
        assertTrue(HouseholdFoodDemand.grainReserve(rules, living.subList(0, 10), 0) < reserve, "fewer eaters keep less");
        assertEquals(0, HouseholdFoodDemand.grainReserve(rules, List.of(), 0));
        assertEquals(0, HouseholdFoodDemand.grainReserve(FrontierRulesets.installed("frontier-v3-natural-solo-30-r17"), living, 0));
    }
}
