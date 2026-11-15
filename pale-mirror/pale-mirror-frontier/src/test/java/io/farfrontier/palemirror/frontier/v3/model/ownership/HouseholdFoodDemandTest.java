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
        var demand = HouseholdFoodDemand.calculate(RULES, living, home, stock(1), 1, 0);
        assertTrue(demand.breadMissing() > 0, "one loaf cannot cover the declared supply horizon of 37 residents");
        var supplied = HouseholdFoodDemand.calculate(RULES, living, home, stock(demand.breadTarget()), 1, 0);
        assertEquals(0, supplied.breadMissing()); assertEquals(0, supplied.bakers(), "covered demand must not create an artificial production order");
    }
    @Test void currentNutritionIsAccruedAndOnlyLivingMembersGenerateDemand() {
        var living = residents(); long now = RULES.residentLife().dayTicks() * 4L;
        var hungry = SettlementActivityState.fresh(HOUSE, living.stream().map(ResidentProfile::id).toList(), RULES.residentLife());
        var fedPeople = new LinkedHashMap<SubjectId, SettlementActivityState.Person>();
        for (var person : living) fedPeople.put(person.id(), new SettlementActivityState.Person(ResidentNutrition.nourishedAtTick(now, RULES.residentLife()), Optional.empty(), 1));
        var fed = new SettlementActivityState(HOUSE, 1, fedPeople, Optional.empty());
        var before = HouseholdFoodDemand.calculate(RULES, living, hungry, stock(0), 1, now);
        var after = HouseholdFoodDemand.calculate(RULES, living, fed, stock(0), 1, now);
        assertTrue(before.breadMissing() >= after.breadMissing() + living.size(), "unpublished hunger still creates real current food need");
        assertTrue(before.wheatMissing() >= before.breadMissing() * 3, "current hunger must reach the upstream grain requirement");
        var none = HouseholdFoodDemand.calculate(RULES, List.of(), hungry, stock(0), 1, now);
        assertEquals(0, none.breadTarget()); assertEquals(0, none.wheatTarget());
        assertThrows(IllegalArgumentException.class, () -> HouseholdFoodDemand.calculate(RULES, living,
                SettlementActivityState.fresh(HOUSE, List.of(living.getFirst().id()), RULES.residentLife()), stock(0), 1, now));
    }
}
