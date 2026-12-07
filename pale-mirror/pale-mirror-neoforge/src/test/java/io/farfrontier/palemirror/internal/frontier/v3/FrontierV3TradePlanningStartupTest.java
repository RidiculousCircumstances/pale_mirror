package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationFacts;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** No selected option exists before the first worker slice or after market withdrawal. */
class FrontierV3TradePlanningStartupTest {
    @Test void aPreparedRoadWaitsForCurrentCrewWithoutAuthorizingItsHistoricalCrew() throws Exception {
        var boot = FrontierBootstrapper.create(new WorldId("test:trade-dispatch-wait"), 140);
        var geometry = FrontierWorldState.initial(boot);
        var seeds = FrontierV3InitialResources.from(boot, geometry.inventory()).stock();
        var town = boot.settlements().getFirst(); var neighbour = boot.settlements().get(1);
        var person = town.residents().getFirst().id();
        var buyerSeed = seeds.stream().filter(seed -> seed.settlement().equals(town.id())).findFirst().orElseThrow();
        var sellerSeed = seeds.stream().filter(seed -> seed.settlement().equals(neighbour.id())).findFirst().orElseThrow();
        var store = buyerSeed.initial(boot.worldId());
        var participants = GoodsParticipantDeclarations.initial(boot).participants();
        var buyer = TradeOwnerState.fresh(new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.TRADE, town.id()),
                Set.of(person), participants.get(town.id())).quoted(participants.get(town.id()), List.of(
                    new GoodsParticipantPolicy.Intent("minecraft:wheat", GoodsTradeOrder.Side.BUY, 20, FixedScalar.whole(10))), 100);
        var seller = TradeOwnerState.fresh(new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.TRADE, neighbour.id()),
                Set.of(neighbour.residents().getFirst().id()), participants.get(neighbour.id())).quoted(participants.get(neighbour.id()), List.of(
                    new GoodsParticipantPolicy.Intent("minecraft:wheat", GoodsTradeOrder.Side.SELL, 20, FixedScalar.whole(1))), 100);
        var finance = new FinanceOwnerState(new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.FINANCE,
                new SubjectId("world:finance")), 0, EconomicLedger.bootstrap(boot), Map.of());
        var carrier = new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.TRANSPORT, town.id());
        var authority = ResidentAuthorityState.vacant(new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, person),
                Map.of(carrier, Set.of(ActorActivityKind.TRADE_TRANSPORT)));
        var point = new SurfaceAnchor(town.anchor());
        var worker = new FrontierV3OwnedGroupTradePlanning.Participant(authority,
                new ActorActuationFacts(boot.worldId(), person, ActorLocation.standingOn(point, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER),
                    Optional.empty(), Optional.empty(), false), Optional.of(ResidentNutrition.nourishedAtTick(0)));
        var home = new FrontierV3OwnedGroupTradePlanning.Home(TransportOwnerState.fresh(carrier, Set.of(person), Map.of()),
                null, store, Map.of(), List.of(worker), Map.of(), true, FixedScalar.whole(4), IndependentFoodSupply.EMPTY);
        var sellers = List.of(new FrontierV3OwnedTrade.Seller(seller, sellerSeed.initial(boot.worldId()), Map.of(), Map.of(), List.of()));
        var initial = new FrontierV3OwnedGroupTradePlanning.Input(geometry, buyer, store, Map.of(), finance, null, sellers, 0, List.of(home), 0, List.of());
        var group = new FrontierV3OwnedGroupTradePlanning(() -> {}, ignored -> {}); group.reconcile(initial);
        // Seed the post-road boundary directly; this check is about late crew
        // availability, not another terrain-search integration campaign.
        var tasks = (List<?>) read(group, "tasks"); assertEquals(1, tasks.size()); var task = tasks.getFirst();
        var choice = ((List<?>) read(task, "candidates")).getFirst();
        var pickup = sellerSeed.sources().stream().flatMap(source -> source.container().storage().stream()).findFirst().orElseThrow().endpoint();
        var receiving = buyerSeed.sources().stream().flatMap(source -> source.container().storage().stream()).findFirst().orElseThrow().endpoint();
        var pathType = Arrays.stream(FrontierV3OwnedGroupTradePlanning.class.getDeclaredClasses()).filter(type -> type.getSimpleName().equals("SelectedPath")).findFirst().orElseThrow();
        var constructor = pathType.getDeclaredConstructors()[0]; constructor.setAccessible(true);
        var path = constructor.newInstance(choice, pickup, receiving, point, List.of(pickup.station()), List.of(receiving.station()));
        write(task, "selectedPath", path); write(task, "candidate", 1);
        var busy = new FrontierV3OwnedGroupTradePlanning.Home(home.transport(), null, store, Map.of(), List.of(), Map.of(), false, FixedScalar.whole(4), IndependentFoodSupply.EMPTY);
        write(task, "latestInput", new FrontierV3OwnedGroupTradePlanning.Input(geometry, buyer, store, Map.of(), finance, null, sellers, 1, List.of(busy), 0, List.of()));
        var waiting = ((Optional<?>) call(task, "onePrepared")).orElseThrow();
        assertFalse((boolean) call(waiting, "exhausted"), "temporary crew use must not retire the prepared road");
        assertTrue((boolean) call(waiting, "waitingDispatch"));
        assertTrue(((Optional<?>) call(waiting, "job")).isEmpty(), "the historical crew grants no departure");
        assertSame(path, read(task, "selectedPath"));
        write(task, "latestInput", initial);
        var refreshed = ((Optional<?>) call(task, "onePrepared")).orElseThrow();
        assertFalse((boolean) call(refreshed, "waitingDispatch"), "current crew resumes final validation");
        assertSame(path, read(task, "selectedPath"));
        // Even a busy dispatch cannot keep an expired commercial agreement alive.
        write(task, "latestInput", new FrontierV3OwnedGroupTradePlanning.Input(geometry, buyer, store, Map.of(), finance, null, sellers, 101, List.of(busy), 0, List.of()));
        var expired = ((Optional<?>) call(task, "onePrepared")).orElseThrow();
        assertTrue((boolean) call(expired, "exhausted"));
        assertFalse((boolean) call(expired, "waitingDispatch"));
        assertTrue(((Optional<?>) call(expired, "job")).isEmpty());
    }
    @Test void completedPurchaseAdviceSurvivesOwnerProgressButNotChangedTripTerms() throws Exception {
        var boot = FrontierBootstrapper.create(new WorldId("test:purchase-continuation"), 140,
                FrontierRulesets.installed("frontier-v3-clinical-care-r35"));
        var geometry = FrontierWorldState.initial(boot);
        var seeds = FrontierV3InitialResources.from(boot, geometry.inventory()).stock();
        var town = boot.settlements().getFirst(); var neighbour = boot.settlements().get(1);
        var person = town.residents().getFirst().id();
        var buyerSeed = seeds.stream().filter(seed -> seed.settlement().equals(town.id())).findFirst().orElseThrow();
        var sellerSeed = seeds.stream().filter(seed -> seed.settlement().equals(neighbour.id())).findFirst().orElseThrow();
        var store = buyerSeed.initial(boot.worldId());
        var participants = GoodsParticipantDeclarations.initial(boot).participants();
        var buyer = TradeOwnerState.fresh(new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.TRADE, town.id()),
                Set.of(person), participants.get(town.id())).quoted(participants.get(town.id()), List.of(
                    new GoodsParticipantPolicy.Intent("minecraft:wheat", GoodsTradeOrder.Side.BUY, 20, FixedScalar.whole(10))), 100);
        var seller = TradeOwnerState.fresh(new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.TRADE, neighbour.id()),
                Set.of(neighbour.residents().getFirst().id()), participants.get(neighbour.id())).quoted(participants.get(neighbour.id()), List.of(
                    new GoodsParticipantPolicy.Intent("minecraft:wheat", GoodsTradeOrder.Side.SELL, 20, FixedScalar.whole(1))), 100);
        var finance = new FinanceOwnerState(new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.FINANCE,
                new SubjectId("world:finance")), 0, EconomicLedger.bootstrap(boot), Map.of());
        var carrier = new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.TRANSPORT, town.id());
        var authority = ResidentAuthorityState.vacant(new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, person),
                Map.of(carrier, Set.of(ActorActivityKind.TRADE_TRANSPORT)));
        var point = new SurfaceAnchor(town.anchor());
        var worker = new FrontierV3OwnedGroupTradePlanning.Participant(authority,
                new ActorActuationFacts(boot.worldId(), person, ActorLocation.standingOn(point, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER),
                    Optional.empty(), Optional.empty(), false), Optional.of(ResidentNutrition.nourishedAtTick(0)));
        var home = new FrontierV3OwnedGroupTradePlanning.Home(TransportOwnerState.fresh(carrier, Set.of(person), Map.of()),
                null, store, Map.of(), List.of(worker), Map.of(), true, FixedScalar.whole(4), IndependentFoodSupply.EMPTY);
        var sellers = List.of(new FrontierV3OwnedTrade.Seller(seller, sellerSeed.initial(boot.worldId()), Map.of(), Map.of(), List.of()));
        var initial = new FrontierV3OwnedGroupTradePlanning.Input(geometry, buyer, store, Map.of(), finance, null, sellers, 0, List.of(home), 0, List.of());
        var group = new FrontierV3OwnedGroupTradePlanning(() -> {}, ignored -> {}); group.reconcile(initial);

        var task = ((List<?>) read(group, "tasks")).getFirst();
        var profile = HumanPopulation.initialProfile(boot, town.residents().getFirst(), 0);
        var homeId = town.id();
        var rules = boot.ruleset();
        var house = SettlementActivityState.fresh(new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, homeId),
                List.of(profile.id()), rules.residentLife());
        var economy = SettlementEconomyState.fresh(new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, homeId), ResidentWorkPermissions.none());
        var clinical = ClinicalOwnerState.fresh(new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.CLINICAL, homeId), List.of(profile.id()));
        var security = GuardRecruitmentState.fresh(new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, homeId), rules);
        var captured = new FrontierV3OwnedManufacturing.Input(boot, homeId, store, List.of(), List.of(), house, List.of(), List.of(profile),
                clinical, economy, security, Optional.empty(), Optional.empty(), Optional.empty(), 0, Map.of());
        var changed = new FrontierV3OwnedManufacturing.Input(boot, homeId, store, List.of(), List.of(), house, List.of(), List.of(profile),
                clinical, economy, security, Optional.empty(), Optional.empty(), Optional.empty(), rules.residentLife().dayTicks() * 4L, Map.of("minecraft:wheat", 10L));
        assertNotEquals(captured.economicBasis(), changed.economicBasis());
        var market = new SourcingMarket(1000, 10, Map.of(), List.of(
                new SourcingMarket.Offer("trip", "minecraft:wheat", 20, 1, 1, 100, 10, 2)));
        var current = new SourcingMarket(500, 10, Map.of(), List.of(
                new SourcingMarket.Offer("trip", "minecraft:wheat", 10, 1, 1, 100, 10, 2)));
        var plan = new SupplyPlanner.Plan(Map.of());
        var result = new OwnedProductionDemand.Result(List.of(), Map.of(), Map.of(), List.of(), plan,
                new GoodsProductionPricing.Assessment(Map.of(), Map.of(), List.of()), List.of(), Map.of());
        var assessmentClass = Arrays.stream(task.getClass().getDeclaredClasses())
                .filter(type -> type.getSimpleName().equals("PurchaseAssessment")).findFirst().orElseThrow();
        var constructor = assessmentClass.getDeclaredConstructors()[0]; constructor.setAccessible(true);
        var assessment = constructor.newInstance(captured, market);
        var continuation = new ProductionPlanningContinuation();
        assertSame(result, continuation.advance(() -> result).orElseThrow());
        write(task, "input", new FrontierV3OwnedGroupTradePlanning.Input(geometry, buyer, store, Map.of(), finance, changed, sellers, 1, List.of(home), 0, List.of()));
        write(task, "purchaseInput", assessment); write(task, "purchaseContinuation", continuation); write(task, "purchaseResult", Optional.of(result));
        var consume = task.getClass().getDeclaredMethod("assessPurchase", SourcingMarket.class);
        consume.setAccessible(true);
        assertSame(result, consume.invoke(task, current), "completed advice survives changing owners, cash and available lot size");
        assertEquals(0L, read(task, "purchaseTick"), "consuming an old proposal must not renew its demand deadline");
        assertEquals(captured.window().ticks(), read(task, "purchaseHorizon"), "preparation uses the captured horizon, never a refreshed window");
        assertTrue(buyer.job().isEmpty()); assertTrue(buyer.group().isEmpty(), "advice cannot grant a trip or funding");
        write(task, "purchaseInput", assessment); write(task, "purchaseContinuation", continuation); write(task, "purchaseResult", Optional.of(result));
        var repriced = new SourcingMarket(500, 10, Map.of(), List.of(
                new SourcingMarket.Offer("trip", "minecraft:wheat", 10, 1, 1, 100, 12, 3)));
        var refusal = assertThrows(java.lang.reflect.InvocationTargetException.class, () -> consume.invoke(task, repriced));
        assertEquals("EconomicYield", refusal.getCause().getClass().getSimpleName());
        assertNull(read(task, "purchaseInput"), "a changed freight tariff needs a fresh comparison");
    }
    private static Object read(Object target, String name) throws Exception {
        var field = target.getClass().getDeclaredField(name); field.setAccessible(true); return field.get(target);
    }
    private static void write(Object target, String name, Object value) throws Exception {
        var field = target.getClass().getDeclaredField(name); field.setAccessible(true); field.set(target, value);
    }
    private static Object call(Object target, String name) throws Exception {
        var method = target.getClass().getDeclaredMethod(name); method.setAccessible(true); return method.invoke(target);
    }
    @Test void anEmptyMarketCanBeReconciledBeforeAnyCursorHasRun() {
        var boot = FrontierBootstrapper.create(new WorldId("test:trade-startup"), 140);
        var home = boot.settlements().getFirst().id();
        var participant = GoodsParticipantDeclarations.initial(boot).participants().get(home);
        var buyer = TradeOwnerState.fresh(new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.TRADE, home), Set.of(boot.settlements().getFirst().residents().getFirst().id()), participant);
        var group = new FrontierV3OwnedGroupTradePlanning(() -> {}, ignored -> {});
        var groupInput = new FrontierV3OwnedGroupTradePlanning.Input(null, buyer, null, Map.of(), null, null, List.of(), 0, List.of(), 0, List.of());
        assertDoesNotThrow(() -> { group.reconcile(groupInput); });
        assertTrue(group.complete());
    }

    @Test void anOfferGetsRoutePreparationOnceOneUnitCanBeFunded() {
        var boot = FrontierBootstrapper.create(new WorldId("test:trade-funding"), 140);
        var town = boot.settlements().getFirst();
        var neighbour = boot.settlements().get(1);
        var neighboursPeople = Set.of(neighbour.residents().getFirst().id());
        var person = town.residents().getFirst().id();
        var participants = GoodsParticipantDeclarations.initial(boot).participants();
        var buyer = TradeOwnerState.fresh(new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.TRADE, town.id()),
                Set.of(person), participants.get(town.id()));
        var seller = TradeOwnerState.fresh(new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.TRADE, neighbour.id()),
                neighboursPeople, participants.get(neighbour.id()));
        var finance = new FinanceOwnerState(new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.FINANCE,
                new SubjectId("world:finance")), 0, EconomicLedger.bootstrap(boot), Map.of());
        var funds = finance.ledger().availableToReserve(town.id());
        var expensive = new FixedScalar(funds.raw() + 1);
        buyer = buyer.quoted(buyer.participant(), List.of(new GoodsParticipantPolicy.Intent("minecraft:wheat",
                GoodsTradeOrder.Side.BUY, 20, expensive)), 100);
        var ask = new GoodsParticipantPolicy.Intent("minecraft:wheat", GoodsTradeOrder.Side.SELL, 20, expensive);
        seller = seller.quoted(seller.participant(), List.of(ask), 100);
        var carrier = new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.TRANSPORT, town.id());
        var activities = Map.of(carrier, Set.of(ActorActivityKind.TRADE_TRANSPORT));
        var store = ResourceStockState.fresh(new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.RESOURCE_CUSTODY,
                town.id()), FungibleResourceLedger.empty(), activities, ResourceStockSources.fresh(List.of()));
        var authority = ResidentAuthorityState.vacant(new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, person),
                activities);
        var location = ActorLocation.standingOn(new SurfaceAnchor(town.anchor()), ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER);
        var actuation = new ActorActuationFacts(boot.worldId(), person, location, Optional.empty(), Optional.empty(), false);
        var worker = new FrontierV3OwnedGroupTradePlanning.Participant(authority, actuation, Optional.of(ResidentNutrition.nourishedAtTick(0)));
        var home = new FrontierV3OwnedGroupTradePlanning.Home(TransportOwnerState.fresh(carrier, Set.of(person), Map.of()),
                null, store, Map.of(), List.of(worker), Map.of(), false, FixedScalar.whole(4), IndependentFoodSupply.EMPTY);
        var geometry = FrontierWorldState.initial(boot);
        var group = new FrontierV3OwnedGroupTradePlanning(() -> {}, ignored -> {});
        group.reconcile(new FrontierV3OwnedGroupTradePlanning.Input(geometry, buyer, store, Map.of(), finance, null,
                List.of(new FrontierV3OwnedTrade.Seller(seller, store, Map.of(), Map.of(), List.of())), 0, List.of(home), 0, List.of()));
        assertFalse(group.complete(), "an unfunded ordinary ask still needs physical advice for price discovery");
        assertTrue(buyer.group().isEmpty(), "advisory eligibility cannot fund a departure");

        group.reconcile(new FrontierV3OwnedGroupTradePlanning.Input(geometry, buyer, store, Map.of(), finance, null,
                List.of(new FrontierV3OwnedTrade.Seller(seller, store, Map.of(), Map.of(), List.of())), 0, List.of(home), funds.raw(), List.of()));
        assertFalse(group.complete(), "an expected receipt can justify asking a price above current cash");
        assertEquals(funds, finance.ledger().availableToReserve(buyer.owner().subject()));

        var affordable = new GoodsParticipantPolicy.Intent("minecraft:wheat", GoodsTradeOrder.Side.SELL, 20, funds);
        seller = seller.quoted(seller.participant(), List.of(affordable), 100);
        group.reconcile(new FrontierV3OwnedGroupTradePlanning.Input(geometry, buyer, store, Map.of(), finance, null,
                List.of(new FrontierV3OwnedTrade.Seller(seller, store, Map.of(), Map.of(), List.of())), 0, List.of(home), 0, List.of()));
        assertFalse(group.complete(), "a genuine offer retains its study while provisions can still be produced");

        seller = seller.quoted(seller.participant(), List.of(), 100);
        var harvest = new FrontierV3OwnedTrade.Seller(seller, store, Map.of(), Map.of("minecraft:wheat", 20), List.of());
        group.reconcile(new FrontierV3OwnedGroupTradePlanning.Input(geometry, buyer, store, Map.of(), finance, null,
                List.of(harvest), 0, List.of(home), 0, List.of()));
        assertTrue(group.complete(), "a forecast harvest has no route study while the crew cannot feed itself");
        var fedHome = new FrontierV3OwnedGroupTradePlanning.Home(home.transport(), null, store, Map.of(),
                List.of(worker), Map.of(), true, FixedScalar.whole(4), IndependentFoodSupply.EMPTY);
        group.reconcile(new FrontierV3OwnedGroupTradePlanning.Input(geometry, buyer, store, Map.of(), finance, null,
                List.of(harvest), 0, List.of(fedHome), 0, List.of()));
        assertFalse(group.complete(), "the speculative study becomes eligible when the crew can depart");
    }
}
