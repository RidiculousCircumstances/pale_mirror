package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationFacts;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** No selected option exists before the first worker slice or after market withdrawal. */
class FrontierV3TradePlanningStartupTest {
    @Test void anEmptyMarketCanBeReconciledBeforeAnyCursorHasRun() {
        var boot = FrontierBootstrapper.create(new WorldId("test:trade-startup"), 140);
        var home = boot.settlements().getFirst().id();
        var participant = GoodsParticipantDeclarations.initial(boot).participants().get(home);
        var buyer = TradeOwnerState.fresh(new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.TRADE, home), Set.of(boot.settlements().getFirst().residents().getFirst().id()), participant);
        var group = new FrontierV3OwnedGroupTradePlanning(() -> {}, ignored -> {});
        var groupInput = new FrontierV3OwnedGroupTradePlanning.Input(null, buyer, null, Map.of(), null, null, List.of(), 0, List.of());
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
                null, store, Map.of(), List.of(worker), Map.of(), Map.of(), false);
        var geometry = FrontierWorldState.initial(boot);
        var group = new FrontierV3OwnedGroupTradePlanning(() -> {}, ignored -> {});
        group.reconcile(new FrontierV3OwnedGroupTradePlanning.Input(geometry, buyer, store, Map.of(), finance, null,
                List.of(new FrontierV3OwnedTrade.Seller(seller, store, Map.of(), Set.of())), 0, List.of(home)));
        assertTrue(group.complete());

        var affordable = new GoodsParticipantPolicy.Intent("minecraft:wheat", GoodsTradeOrder.Side.SELL, 20, funds);
        seller = seller.quoted(seller.participant(), List.of(affordable), 100);
        group.reconcile(new FrontierV3OwnedGroupTradePlanning.Input(geometry, buyer, store, Map.of(), finance, null,
                List.of(new FrontierV3OwnedTrade.Seller(seller, store, Map.of(), Set.of())), 0, List.of(home)));
        assertFalse(group.complete(), "a genuine offer retains its study while provisions can still be produced");

        seller = seller.quoted(seller.participant(), List.of(), 100);
        var harvest = new FrontierV3OwnedTrade.Seller(seller, store, Map.of(), Set.of("minecraft:wheat"));
        group.reconcile(new FrontierV3OwnedGroupTradePlanning.Input(geometry, buyer, store, Map.of(), finance, null,
                List.of(harvest), 0, List.of(home)));
        assertTrue(group.complete(), "a forecast harvest has no route study while the crew cannot feed itself");
        var fedHome = new FrontierV3OwnedGroupTradePlanning.Home(home.transport(), null, store, Map.of(),
                List.of(worker), Map.of(), Map.of(), true);
        group.reconcile(new FrontierV3OwnedGroupTradePlanning.Input(geometry, buyer, store, Map.of(), finance, null,
                List.of(harvest), 0, List.of(fedHome)));
        assertFalse(group.complete(), "the speculative study becomes eligible when the crew can depart");
    }
}
