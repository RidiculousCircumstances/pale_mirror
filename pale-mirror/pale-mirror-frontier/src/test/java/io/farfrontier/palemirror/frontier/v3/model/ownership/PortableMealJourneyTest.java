package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.persistence.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.Arguments;
import static org.junit.jupiter.api.Assertions.*;

/** COLD composition with current stock and activity owners.
 * SettlementMealConsequenceTest covers the retained debit/receipt protocol;
 * neither pure model suite establishes native movement or packet behavior. */
class PortableMealJourneyTest {
    private static final FrontierBootstrap BOOTSTRAP = FrontierBootstrapper.create(new WorldId("test:portable-meals"), 140);
    private static final Settlement HOME = BOOTSTRAP.settlements().getFirst();
    private static final ResidentProfile PERSON = HumanPopulation.initialProfile(BOOTSTRAP, HOME.residents().getFirst(), 0);
    private static final FrontierRuleset.ResidentLife LIFE = BOOTSTRAP.ruleset().residentLife();
    private static final FrontierRuleset.ResidentLife FOOD_LIFE = foodRules();
    private static final SubjectId ACTOR = PERSON.id(), ACCOUNT = new SubjectId("test:travel-food"), LOT = new SubjectId("test:bread"), MISSION = new SubjectId("test:journey");
    private static final CanonicalOwnerId HOUSEHOLD = owner(CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, HOME.id()), TRANSPORT = owner(CanonicalOwnerId.Kind.TRANSPORT, HOME.id());
    private static final CanonicalOwnerId STOCK = owner(CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME.id()), BODY = owner(CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, ACTOR);
    private static final SurfaceAnchor ORIGIN = SurfaceAnchor.at(0, 64, 0), STOPPED = SurfaceAnchor.at(3, 64, 0);
    private static final long NOW = LIFE.dayTicks() * 4L;
    private static CanonicalOwnerId owner(CanonicalOwnerId.Kind kind, SubjectId id) { return new CanonicalOwnerId(BOOTSTRAP.worldId(), kind, id); }
    private static ResidentAuthorityState authority() {
        var authority = ResidentAuthorityState.vacant(owner(CanonicalOwnerId.Kind.ACTOR_EXECUTION, ACTOR),
                Map.of(HOUSEHOLD, Set.of(ActorActivityKind.MEAL), TRANSPORT, Set.of(ActorActivityKind.GROUP_MEMBER))).withInitialProfile(PERSON);
        var acquire = new ResidentAuthorityChange.Acquire(authority.owner(), new OwnerOperationId(TRANSPORT, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.GROUP_MEMBER, MISSION, ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.GROUP_MEMBER).interruption()),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        return authority.opened(acquire).completed();
    }
    private static ResidentAuthorityState handoff(ResidentAuthorityState state, ResidentAuthorityChange change) {
        var old = state.current(); state = state.opened(change);
        if (change.predecessor().isPresent()) state = state.checkpointed(new ResidentAuthorityChange.Checkpoint(change, ResidentAuthorityChange.Party.ACTIVITY, old.orElseThrow().controller()))
                .checkpointed(new ResidentAuthorityChange.Checkpoint(change, ResidentAuthorityChange.Party.PHYSICAL, BODY));
        if (change instanceof ResidentAuthorityChange.Acquire acquire && acquire.admission() == ResidentAuthorityChange.Admission.RESUME)
            state = state.checkpointed(new ResidentAuthorityChange.Checkpoint(change, ResidentAuthorityChange.Party.RESUMING_ACTIVITY, acquire.operation().producer()));
        return ResidentAuthorityCodec.snapshot(ResidentAuthorityCodec.snapshot(state.completed()));
    }
    private static ResourceStockState stock() { return stock(FoodCatalog.BREAD, Map.of(LOT, 2)); }
    private static ResourceStockState stock(String food, Map<SubjectId, Integer> quantities) {
        var lots = new LinkedHashMap<SubjectId, ResourceLot>();
        quantities.forEach((id, quantity) -> lots.put(id, new ResourceLot(id, HOME.id(), food, quantity, "finite personal provisions", List.of())));
        var resources = new FungibleResourceLedger(lots, Map.of(), Map.of(ACCOUNT,
                new CustodyAccount(ACCOUNT, new ResourceCustody.Actor(ACTOR), quantities, Map.of(), Optional.of(new ActorItemSlot.Pocket(2)))), Map.of());
        return ResourceStockState.fresh(STOCK, resources, Map.of(HOUSEHOLD, Set.of(ActorActivityKind.MEAL)), ResourceStockSources.fresh(List.of()));
    }
    private static FrontierRuleset.ResidentLife foodRules() {
        return new FrontierRuleset.ResidentLife(LIFE.dayTicks(), LIFE.workTicks(), LIFE.satietyUnitTicks(), LIFE.eatBelowUnits(), LIFE.mealTargetUnits(),
                new FoodCatalog(Map.of(FoodCatalog.BREAD, LIFE.foods().require(FoodCatalog.BREAD), "minecraft:carrot", new FoodCatalog.Food("minecraft:carrot", 100, 64))),
                LIFE.satietyCapacityUnits(), LIFE.metabolismDefaultPermille(), LIFE.metabolismMinPermille(), LIFE.metabolismMaxPermille(),
                LIFE.metabolismBaselineSpreadPermille(), LIFE.starvation(), LIFE.routines());
    }
    private static java.util.stream.Stream<Arguments> portions() {
        var second = new SubjectId("test:second-food-lot");
        return java.util.stream.Stream.of(Arguments.of(FoodCatalog.BREAD, Map.of(LOT, 2), Map.of(LOT, 1)),
                Arguments.of("minecraft:carrot", Map.of(LOT, 3, second, 2), Map.of(LOT, 3, second, 2)),
                Arguments.of("minecraft:carrot", Map.of(LOT, 3, second, 8), Map.of(LOT, 3, second, 6)));
    }
    private static SettlementActivityState home() {
        var hungry = ResidentNutrition.nourishedAtTick(0, LIFE).accrueThrough(NOW, LIFE, PERSON.characteristics().effectiveMetabolismPermille(NOW));
        return new SettlementActivityState(HOUSEHOLD, 0, Map.of(ACTOR, new SettlementActivityState.Person(hungry, ResidentStarvation.NONE, Optional.empty(), 0, Optional.empty())), Optional.empty());
    }
    private static ResourceStockColdChange.Actor cold(SurfaceAnchor point) {
        var body = new ActorBodyOwnerState(new ActorBodyState(BODY, ActorLocation.standingOn(point, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty()), Optional.empty());
        return new ResourceStockColdChange.Actor(body, new ActorBodyTravel.Vacancy(BODY, ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0));
    }
    private static SettlementMealReview.Input input(SettlementActivityState home, ResourceStockState stock, ResidentAuthorityState authority, SurfaceAnchor point,
            Optional<SettlementMealReview.Offer> offer, Optional<ResourceStockColdChange> action, long tick) {
        var body = cold(point);
        return new SettlementMealReview.Input(home.revision(), home.people().get(ACTOR), authority, body.state(), stock, Optional.empty(), Optional.empty(), Optional.of(body), action, Optional.empty(), offer, Optional.empty(), false, tick);
    }
    private static SettlementActivityState advance(SettlementActivityState home, SettlementMealReview.Input input) {
        var event = SettlementMealReview.review(home, input, FOOD_LIFE, java.util.Set.of()).orElseThrow(); var restored = SettlementActivityCodec.event(SettlementActivityCodec.event(event)).apply(home);
        var snapshot = SettlementActivityCodec.snapshot(SettlementActivityCodec.snapshot(restored)); assertEquals(restored, snapshot); return snapshot;
    }
    @ParameterizedTest @MethodSource("portions")
    void carriedFoodSuspendsJourneyConsumesOnceAndResumesAtTheActualHandoffPoint(String food, Map<SubjectId, Integer> available, Map<SubjectId, Integer> selected) {
        var authority = authority(); var original = authority.current().orElseThrow(); var stock = stock(food, available); var home = home();
        var before = home.people().get(ACTOR);
        home = new SettlementActivityState(HOUSEHOLD, home.revision(), Map.of(ACTOR,
                new SettlementActivityState.Person(before.nutrition(), new ResidentStarvation(50, 0, 0), before.meal(), before.mealsConsumed(), before.production())), home.stock());
        var offer = SettlementMealReview.personal(HOUSEHOLD, authority, stock, ORIGIN, home.people().get(ACTOR).nutrition(), FOOD_LIFE, NOW).orElseThrow();
        assertEquals(selected, offer.meal().portion().lotQuantities());
        assertEquals(ResidentAuthorityChange.Admission.SUSPEND, offer.admission().admission()); assertTrue(offer.storageSupply().isEmpty());
        home = advance(home, input(home, stock, authority, ORIGIN, Optional.of(offer), Optional.empty(), NOW));
        authority = handoff(authority, offer.admission()); assertEquals(List.of(original), authority.continuations());
        home = advance(home, input(home, stock, authority, STOPPED, Optional.empty(), Optional.empty(), NOW));
        assertEquals(STOPPED, home.people().get(ACTOR).meal().orElseThrow().station());
        long eatingDone = NOW + LIFE.routines().eatingTicks();
        home = advance(home, input(home, stock, authority, STOPPED, Optional.empty(), Optional.empty(), eatingDone));
        var access = (ResourceStockChange.Borrow) home.stock().orElseThrow().request(); stock = stock.apply(access);
        var consume = new ResourceStockColdChange.Consume(STOCK, new OwnerOperationId(HOUSEHOLD, OwnerOperationId.Kind.RESOURCE_CONSUME, 1), access, cold(STOPPED),
                stock.resources().accounts().get(ACCOUNT), home.people().get(ACTOR).meal().orElseThrow().activity().portion().lotQuantities());
        home = advance(home, input(home, stock, authority, STOPPED, Optional.empty(), Optional.of(consume), eatingDone));
        stock = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(stock.apply(consume))); assertSame(stock, stock.apply(consume));
        home = advance(home, input(home, stock, authority, STOPPED, Optional.empty(), Optional.empty(), eatingDone));
        assertEquals(1, home.people().get(ACTOR).mealsConsumed()); assertEquals(available.values().stream().mapToInt(Integer::intValue).sum() - selected.values().stream().mapToInt(Integer::intValue).sum(),
                stock.resources().totalQuantity(HOME.id(), food));
        assertEquals(before.nutrition().consumeNutritionAt(eatingDone, offer.meal().portion().nutritionUnits(), FOOD_LIFE,
                PERSON.characteristics().effectiveMetabolismPermille(eatingDone)), home.people().get(ACTOR).nutrition());
        for (var entry : available.entrySet()) {
            int remaining = entry.getValue() - selected.getOrDefault(entry.getKey(), 0);
            assertEquals(remaining, stock.resources().lots().containsKey(entry.getKey()) ? stock.resources().lots().get(entry.getKey()).quantity() : 0);
        }
        assertTrue(home.people().get(ACTOR).nutrition().satietyUnits() > 0);
        assertTrue(home.people().get(ACTOR).starvation().severityUnits() >= 50, "COLD food cannot erase existing severity while closing its empty-stomach interval");
        stock = stock.apply(home.stock().orElseThrow().request());
        home = advance(home, input(home, stock, authority, STOPPED, Optional.empty(), Optional.empty(), eatingDone));
        home = advance(home, input(home, stock, authority, STOPPED, Optional.empty(), Optional.empty(), eatingDone));
        authority = handoff(authority, home.people().get(ACTOR).meal().orElseThrow().release().orElseThrow());
        home = advance(home, input(home, stock, authority, STOPPED, Optional.empty(), Optional.empty(), eatingDone));
        var resuming = authority.resumption(TRANSPORT, original.execution()).orElseThrow(); authority = handoff(authority, resuming);
        assertTrue(home.people().get(ACTOR).meal().isEmpty()); assertEquals(1, home.people().get(ACTOR).mealsConsumed());
        assertEquals(MISSION, authority.current().orElseThrow().execution().activityOwnerId()); assertEquals(TRANSPORT, authority.current().orElseThrow().controller());
        assertTrue(authority.continuations().isEmpty()); assertTrue(authority.current().orElseThrow().execution().generation() > original.execution().generation());
    }
    @Test void reservedCargoCannotBeConsumedAsPersonalFood() {
        for (int reserved : List.of(1, 2)) {
            var before = stock(); var claim = new ClaimAllocation(new SubjectId("test:sale"), MISSION, HOME.id(), FoodCatalog.BREAD, reserved, Map.of(LOT, reserved), ClaimPurpose.GOODS_TRADE);
            var ledger = before.resources().reserve(claim, ACCOUNT);
            var stock = ResourceStockState.fresh(STOCK, ledger, before.controllers(), before.sources()); var home = home();
            assertTrue(SettlementMealReview.personal(HOUSEHOLD, authority(), stock, ORIGIN, home.people().get(ACTOR).nutrition(), LIFE, NOW).isEmpty());
            assertEquals(2, stock.resources().totalQuantity(HOME.id(), FoodCatalog.BREAD)); assertEquals(0, home.people().get(ACTOR).mealsConsumed());
        }
    }
}
