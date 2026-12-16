package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class OrdinaryWorkReadinessTest {
    private static final FrontierRuleset RULES = FrontierRulesets.installed("frontier-v3-natural-twelve-r42");
    private static final FrontierBootstrap BOOTSTRAP = FrontierBootstrapper.create(new WorldId("test:ordinary-readiness"), 140);
    private static final ResidentProfile PERSON = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
    private static final CanonicalOwnerId HOUSE = new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, PERSON.settlementId());
    private static SettlementActivityState household(long fedAt) {
        return new SettlementActivityState(HOUSE, 0, Map.of(PERSON.id(), new SettlementActivityState.Person(
                ResidentNutrition.nourishedAtTick(fedAt, RULES.residentLife()), ResidentStarvation.NONE, Optional.empty(), 0, Optional.empty())), Optional.empty());
    }
    private static FungibleResourceLedger food() {
        var lot = new SubjectId("lot:personal-bread"); var account = new SubjectId("custody:personal-bread");
        return new FungibleResourceLedger(Map.of(lot, new ResourceLot(lot, PERSON.settlementId(), FoodCatalog.BREAD, 1, "finite-input", List.of())), Map.of(),
                Map.of(account, new CustodyAccount(account, new ResourceCustody.Actor(PERSON.id()), Map.of(lot, 1), Map.of(), Optional.of(new ActorItemSlot.Pocket(0)))), Map.of());
    }
    @Test void selectionMustAccrueHungerEvenWhenTheHouseholdPublicationHasNotChanged() {
        long now = RULES.residentLife().dayTicks() * 3L + 1;
        var unchanged = household(0);
        var hungry = OrdinaryWorkReadiness.read(RULES, unchanged, PERSON, food(), List.of(), now);
        assertTrue(hungry.hungry()); assertFalse(hungry.foodStockAbsent());
        assertTrue(hungry.permitted(), "positive food stock without an admitted meal must not freeze the work that makes it available");
        var authority = ResidentAuthorityState.vacant(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, PERSON.id()),
                Map.of(HOUSE, Set.of(ActorActivityKind.MEAL))).withInitialProfile(PERSON);
        var stock = OwnedStockFixtures.fresh(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.RESOURCE_CUSTODY, PERSON.settlementId()), food(), Map.of(HOUSE, Set.of(ActorActivityKind.MEAL)));
        var offer = SettlementMealReview.personal(HOUSE, authority, stock, SurfaceAnchor.at(0, 63, 0),
                unchanged.people().get(PERSON.id()).nutrition().accrueThrough(now, RULES.residentLife()), RULES.residentLife(), now).orElseThrow();
        var meal = new SettlementActivityState.Meal(offer.admission(), offer.meal(), offer.storageSupply(), SettlementActivityState.Stage.ADMITTING,
                now, offer.dining(), offer.returnTo(), Optional.empty());
        var admitted = new SettlementActivityState(HOUSE, 1, Map.of(PERSON.id(), unchanged.people().get(PERSON.id()).withMeal(Optional.of(meal))), Optional.empty());
        assertFalse(OrdinaryWorkReadiness.read(RULES, admitted, PERSON, food(), List.of(), now).permitted(),
                "an actual retained meal must keep priority while its authority handoff completes");
        assertTrue(OrdinaryWorkReadiness.read(RULES, household(now), PERSON, food(), List.of(), now).permitted(), "an actual meal makes the same candidate eligible again");
        assertFalse(unchanged.people().get(PERSON.id()).nutrition().wantsFood(RULES.residentLife()), "readiness cannot mutate or rely only on the stored nutrition snapshot");
    }
    @Test void foodAbsenceAllowsProducingFoodButCannotOverrideTheWorkWindowOrMissingHousehold() {
        long now = RULES.residentLife().dayTicks() * 3L + 1;
        assertTrue(OrdinaryWorkReadiness.read(RULES, household(0), PERSON, FungibleResourceLedger.empty(), List.of(), now).permitted());
        long free = RULES.residentLife().dayTicks() * 3L + SettlementDailySchedule.from(RULES.residentLife()).segments().stream()
                .filter(s -> s.window() == SettlementDailySchedule.Window.FREE).findFirst().orElseThrow().startInclusive();
        assertFalse(OrdinaryWorkReadiness.read(RULES, household(0), PERSON, FungibleResourceLedger.empty(), List.of(), free).permitted());
        assertFalse(OrdinaryWorkReadiness.read(RULES, null, PERSON, FungibleResourceLedger.empty(), List.of(), now).permitted());
    }
}
