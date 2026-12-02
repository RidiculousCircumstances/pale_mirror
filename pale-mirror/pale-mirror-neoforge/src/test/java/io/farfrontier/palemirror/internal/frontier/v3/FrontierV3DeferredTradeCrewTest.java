package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.market.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3DeferredTradeCrewTest {
    @Test void futurePurchaseSurvivesCrewReplacementButReadyDepartureCannotBorrowThatReplacement() {
        var f = new Fixture();
        var deferred = f.quote(ProcurementSelection.Departure.DEFERRED);
        assertTrue(deferred.current(f.input(List.of(f.original), f.homeStock), 0));
        assertTrue(deferred.current(f.input(List.of(f.replacement), f.homeStock), 0),
                "future provisioning belongs to a feasible trip, not its historical worker");
        assertFalse(deferred.current(f.input(List.of(), f.homeStock), 0));
        var ready = f.quote(ProcurementSelection.Departure.READY);
        assertTrue(ready.current(f.input(List.of(f.original), f.homeStock), 0));
        assertFalse(ready.current(f.input(List.of(f.replacement), f.homeStock), 0),
                "actual supplies and departure still require the exact prepared participants");
    }
    @Test void replacementMustHaveRoomForBothProvisionsAndCargo() {
        var f = new Fixture();
        var ledger = f.homeStock.resources();
        for (int slot = 0; slot < 7; slot++) {
            var lot = new SubjectId("test:occupied-lot-" + slot); var account = new SubjectId("test:occupied-account-" + slot);
            ledger = ledger.issue(new ResourceLot(lot, f.town.id(), "minecraft:stone", 1,
                    "test:carried", List.of()), new CustodyAccount(account, new ResourceCustody.Actor(f.replacement.authority().owner().subject()),
                    Map.of(lot, 1), Map.of(), Optional.of(new ActorItemSlot.Pocket(slot))));
        }
        var full = new ResourceStockGenesis(f.town.id(), ledger, f.homeSeed.sources(), f.homeSeed.mobile(), f.homeSeed.personal()).initial(f.boot.worldId());
        var hungry = new FrontierV3OwnedGroupTradePlanning.Participant(f.replacement.authority(), f.replacement.body(),
                Optional.of(new ResidentNutrition(ResidentNutritionStatus.STARVING, 0, 0, 0)));
        var quote = f.quote(ProcurementSelection.Departure.DEFERRED);
        assertTrue(quote.current(f.input(List.of(hungry), f.homeStock), 0));
        assertFalse(quote.current(f.input(List.of(hungry), full), 0), "the last pocket is for food, not cargo");
    }
    @Test void changedBodyEnvelopeRequiresAnotherRouteBeforeTheQuoteCanBeReused() {
        var f = new Fixture(); var old = f.replacement;
        var wide = new UnitNavigationProfile(1_000_000, 1_950_000, 1, 1, Set.of(TraversalCapability.PEDESTRIAN), true);
        var replacement = new FrontierV3OwnedGroupTradePlanning.Participant(old.authority(),
                new ActorActuationFacts(f.boot.worldId(), old.authority().owner().subject(),
                        ActorLocation.standingOn(new SurfaceAnchor(f.town.anchor()), ActorKind.RESIDENT, wide),
                        Optional.empty(), Optional.empty(), false), old.nutrition());
        assertFalse(f.quote(ProcurementSelection.Departure.DEFERRED).current(f.input(List.of(replacement), f.homeStock), 0));
    }
    private static final class Fixture {
        final FrontierBootstrap boot = FrontierBootstrapper.create(new WorldId("test:deferred-crew"), 140);
        final FrontierWorldState geometry = FrontierWorldState.initial(boot);
        final Settlement town = boot.settlements().getFirst();
        final Settlement neighbour = boot.settlements().get(1);
        final CanonicalOwnerId transport = new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.TRANSPORT, town.id());
        final ResourceStockGenesis homeSeed = FrontierV3InitialResources.from(boot, geometry.inventory()).stock().stream().filter(v -> v.settlement().equals(town.id())).findFirst().orElseThrow();
        final ResourceStockGenesis sellerSeed = FrontierV3InitialResources.from(boot, geometry.inventory()).stock().stream().filter(v -> v.settlement().equals(neighbour.id())).findFirst().orElseThrow();
        final ResourceStockState homeStock = homeSeed.initial(boot.worldId());
        final Map<SubjectId, ResourceStockGenesis.Source> stores = index(homeSeed), sources = index(sellerSeed);
        final SubjectId account = new SubjectId("test:merchandise"), lot = new SubjectId("test:grain");
        final SubjectId receiver = stores.keySet().iterator().next();
        final SubjectId pickup = sellerSeed.sources().stream().filter(v -> v.container().storage().isPresent()).findFirst().orElseThrow().container().id();
        final ResourceStockState sellerStock = new ResourceStockGenesis(neighbour.id(), sellerSeed.resources().issue(
                new ResourceLot(lot, neighbour.id(), "minecraft:wheat", 20, "test:merchandise", List.of()),
                new CustodyAccount(account, new ResourceCustody.Container(pickup), Map.of(lot, 20), Map.of())),
                sellerSeed.sources(), sellerSeed.mobile(), sellerSeed.personal()).initial(boot.worldId());
        final GoodsParticipantPolicy.Intent bid = new GoodsParticipantPolicy.Intent("minecraft:wheat", GoodsTradeOrder.Side.BUY, 20, FixedScalar.whole(10));
        final GoodsParticipantPolicy.Intent ask = new GoodsParticipantPolicy.Intent("minecraft:wheat", GoodsTradeOrder.Side.SELL, 20, FixedScalar.whole(1));
        final Map<SubjectId, GoodsParticipant> participants = GoodsParticipantDeclarations.initial(boot).participants();
        final TradeOwnerState buyer = TradeOwnerState.fresh(new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.TRADE, town.id()), Set.of(town.residents().getFirst().id()), participants.get(town.id())).quoted(participants.get(town.id()), List.of(bid), 1000);
        final TradeOwnerState seller = TradeOwnerState.fresh(new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.TRADE, neighbour.id()), Set.of(neighbour.residents().getFirst().id()), participants.get(neighbour.id())).quoted(participants.get(neighbour.id()), List.of(ask), 1000);
        final FrontierV3OwnedGroupTradePlanning.Participant original = person(town.residents().getFirst().id()), replacement = person(town.residents().get(1).id());
        FrontierV3OwnedGroupTradePlanning.Participant person(SubjectId id) {
            var authority = ResidentAuthorityState.vacant(new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, id), Map.of(transport, Set.of(ActorActivityKind.TRADE_TRANSPORT)))
                    .withInitialProfile(OwnedActorDeclaration.of(boot).get(id).profile().orElseThrow());
            return new FrontierV3OwnedGroupTradePlanning.Participant(authority,
                    new ActorActuationFacts(boot.worldId(), id, ActorLocation.standingOn(new SurfaceAnchor(town.anchor()), ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER), Optional.empty(), Optional.empty(), false), Optional.of(ResidentNutrition.nourishedAtTick(0)));
        }
        FrontierV3OwnedGroupTradePlanning.Input input(List<FrontierV3OwnedGroupTradePlanning.Participant> people, ResourceStockState stock) {
            var home = new FrontierV3OwnedGroupTradePlanning.Home(TransportOwnerState.fresh(transport, Set.of(original.authority().owner().subject(), replacement.authority().owner().subject()), Map.of()), null, stock, stores, people, Map.of(), false, FixedScalar.whole(4), IndependentFoodSupply.EMPTY);
            return new FrontierV3OwnedGroupTradePlanning.Input(geometry, buyer, stock, stores, null, null, List.of(new FrontierV3OwnedTrade.Seller(seller, sellerStock, sources, Map.of(), List.of())), 0, List.of(home), 0, List.of());
        }
        FrontierV3OwnedGroupTradePlanning.Priced quote(ProcurementSelection.Departure departure) {
            var offer = new TradeMarketPricing.Offer(new SubjectId("test:quote"), town.id(), neighbour.id(), town.id(), "minecraft:wheat", 20, ask.limit(), new DeliveryCost(FixedScalar.ZERO, 100), true, 100, 0, 1000, departure);
            return new FrontierV3OwnedGroupTradePlanning.Priced(offer, ask, bid, List.of(original.authority().owner().subject()), Optional.empty(), account, receiver, List.of(), buyer.sequence(), false, pickup, Optional.empty(), UnitNavigationProfile.VILLAGER, 100, 100, Long.MAX_VALUE, FixedScalar.whole(4));
        }
        static Map<SubjectId, ResourceStockGenesis.Source> index(ResourceStockGenesis seed) {
            var out = new HashMap<SubjectId, ResourceStockGenesis.Source>(); for (var source : seed.sources()) out.put(source.container().id(), source); return Map.copyOf(out);
        }
    }
}
