package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.market.*;
import static io.farfrontier.palemirror.frontier.v3.process.AcceptedEconomyFixture.publish;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class GoodsProcurementTransportTest {
    @Test void replacementUsesCurrentCapabilityAndPriceHistoryRatherThanTheQueryDateAcrossRecovery() {
        var state = GoodsTradeTest.initial(); var trade = state.companies().goodsTrade();
        var owner = trade.participants().participants().get(new SubjectId("settlement:1"));
        var original = GoodsResourceValuation.replacement(state, owner, "minecraft:bread", 0);
        assertEquals(original, GoodsResourceValuation.replacement(state, owner, "minecraft:bread", Long.MAX_VALUE));
        var history = MarketPriceHistory.empty().record("minecraft:bread", new MarketPriceHistory.Sale(
                new SubjectId("receipt:replacement-history"), new SubjectId("settlement:2"), owner.party().id(),
                100, 1, FixedScalar.whole(17)));
        var changed = state.withCompanies(state.companies().withGoodsTrade(new GoodsTradeState(trade.orders(),
                trade.contracts(), trade.participants(), history, trade.demandHistory())));
        assertEquals(FixedScalar.whole(17), GoodsResourceValuation.replacement(changed, owner, "minecraft:bread", 0),
                "a changed history on a profile without local sourcing must supply the new reference");
        assertEquals(original, GoodsResourceValuation.replacement(state, owner, "minecraft:bread", 100),
                "a later immutable branch cannot alter the earlier cost basis");
        var codec = new io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec();
        var restored = codec.decode(codec.encode(changed));
        var recoveredOwner = restored.companies().goodsTrade().participants().participants().get(owner.party().id());
        assertEquals(FixedScalar.whole(17), GoodsResourceValuation.replacement(restored, recoveredOwner, "minecraft:bread", 100));
        assertThrows(IllegalArgumentException.class, () -> GoodsResourceValuation.replacement(state, owner, "minecraft:bread", -1));
    }
    @Test void hungryBuyerCanQuoteProvisionedSellerButCannotInventItsOwnProvisionsOrUnfundedFreight() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:funded-delivery"),
                125L, FrontierRulesets.marketQuarryGraybox()));
        var seller = state.companies().goodsTrade().participants().participants().get(new SubjectId("settlement:6"));
        var buyer = state.companies().goodsTrade().participants().participants().get(new SubjectId("settlement:7"));
        var source = FrontierWorldState.depotId(seller.settlementId());
        var empty = state.withInventory(state.inventory().withFungibleResources(FungibleResourceLedger.empty()));
        long now = 1_000_000;
        assertTrue(GoodsProcurementTransport.best(empty, seller, source, buyer, "minecraft:coal", 16, 1_000_000, 100_000_000, now).isEmpty());
        var lot = new SubjectId("lot:seller-provisions");
        var pantry = CommunalDiningPlan.initialFoodStorage(state.bootstrap(), seller.settlementId());
        var resources = FungibleResourceLedger.empty().issue(new ResourceLot(lot, seller.party().id(), "minecraft:bread", 64,
                "fixture:provisions", List.of()), new CustodyAccount(ReferenceContainerCustody.scopeId(pantry),
                new ResourceCustody.Container(pantry), Map.of(lot, 64), Map.of()));
        var stocked = empty.withInventory(empty.inventory().withFungibleResources(resources));
        var quote = GoodsProcurementTransport.best(stocked, seller, source, buyer, "minecraft:coal", 16, 1_000_000, 100_000_000, now).orElseThrow();
        assertEquals(GoodsTradeFulfillment.Mode.SELLER_DELIVERY, quote.mode());
        assertEquals(seller, quote.organizer()); assertTrue(quote.cashFreight() > 0);
        assertTrue(quote.quantity() * 1_000_000L + quote.cashFreight() <= 100_000_000);
        long partialBudget = Math.addExact(3_000_000L, quote.cashFreight());
        var preparation = GoodsProcurementTransport.prepare(stocked, seller, source, buyer, "minecraft:coal",
                GoodsTransportOptions.maximumQuantity(stocked, "minecraft:coal"), 1_000_000, partialBudget, now);
        boolean done = false;
        for (int turn = 0; turn < 16384 && !done; turn++) done = preparation.advance(
                io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget.bounded(1));
        assertTrue(done, "a one-step grant must resume cargo-size/mode/option/shrink progress");
        var read = preparation.result(); var partial = read.quote().orElseThrow();
        assertTrue(read.current(stocked, now)); assertFalse(read.current(empty, now), "losing actual provisions invalidates the quotation");
        var foreign = stocked.bootstrap().settlements().getFirst().residents().getFirst().id();
        var moved = stocked.withActorBody(foreign, stocked.actorLocations().get(foreign).body().offset(1, 0, 0));
        assertTrue(read.current(moved, now), "unrelated resident motion is not a quotation dependency");
        var capped = GoodsProcurementTransport.best(stocked, seller, source, buyer, "minecraft:coal",
                Math.toIntExact(partialBudget / 1_000_000), 1_000_000, partialBudget, now).orElseThrow();
        assertEquals(3, partial.quantity(), "a large request must retain the affordable small delivery including its freight");
        assertEquals(capped.quantity(), partial.quantity()); assertEquals(capped.mode(), partial.mode());
        assertEquals(capped.expense(), partial.expense()); assertEquals(capped.deliveryTicks(), partial.deliveryTicks());
        assertEquals(capped.workerTicks(), partial.workerTicks());
        assertTrue(GoodsProcurementTransport.best(stocked, seller, source, buyer, "minecraft:coal", 16, 1_000_000, 1_000_000, now).isEmpty());
        assertTrue(GoodsProcurementTransport.best(stocked, seller, source, buyer, "minecraft:coal", 16, 1_000_000, 999_999, now).isEmpty(),
                "funding below one item must not become a speculative transport offer");
        assertSame(resources, stocked.inventory().fungibleResources(), "a quote cannot reserve or consume stock");
        assertTrue(stocked.shipments().missions().isEmpty());
    }
    @Test void pastExpensiveFoodDoesNotBecomeTheCostOfLocallyReproducibleJourneyProvisions() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:provision-value"),
                125L, FrontierRulesets.marketQuarryGraybox()));
        var owner = state.companies().goodsTrade().participants().participants().get(new SubjectId("settlement:6"));
        var trade = state.companies().goodsTrade();
        var history = trade.priceHistory().record("minecraft:bread", new MarketPriceHistory.Sale(new SubjectId("receipt:expensive-food"),
                new SubjectId("settlement:7"), owner.party().id(), 100, 1, FixedScalar.whole(40)));
        state = state.withCompanies(state.companies().withGoodsTrade(new GoodsTradeState(trade.orders(), trade.contracts(),
                trade.participants(), history, trade.demandHistory())));
        var seller = trade.participants().participants().get(new SubjectId("settlement:7"));
        var offer = new GoodsTradeOrder(new SubjectId("order:valuation-live-offer"), seller.party(),
                GoodsTradeOrder.Side.SELL, FrontierWorldState.depotId(seller.settlementId()), "minecraft:bread", 32, 0,
                FixedScalar.ONE, 10000);
        state = state.withCompanies(state.companies().withGoodsTrade(state.companies().goodsTrade().place(offer)));
        var resident = state.humanPopulation().residents().values().stream()
                .filter(r -> r.settlementId().equals(owner.settlementId())).findFirst().orElseThrow();
        state = state.withHumanPopulation(state.humanPopulation().accrueHunger(resident.id(), 100, state.bootstrap().ruleset().residentLife()));
        assertFalse(GoodsParticipantView.observe(state, owner).stocks().isEmpty(),
                "retained reserves with live offers must not recursively re-enter market/valuation or rewind nutrition");
        var price = GoodsResourceValuation.replacement(state, owner, "minecraft:bread", 100);
        assertTrue(price.raw() > 0 && price.compareTo(FixedScalar.whole(40)) < 0, price.toString());
        assertEquals(FixedScalar.whole(40), state.companies().goodsTrade().priceHistory().reference("minecraft:bread", 24000).orElseThrow());
        var cheapHistory = MarketPriceHistory.empty().record("minecraft:bread", new MarketPriceHistory.Sale(
                new SubjectId("receipt:cheap-food"), seller.party().id(), owner.party().id(), 100, 1, new FixedScalar(1)));
        var currentTrade = state.companies().goodsTrade();
        var cheapPast = state.withCompanies(state.companies().withGoodsTrade(new GoodsTradeState(currentTrade.orders(),
                currentTrade.contracts(), currentTrade.participants(), cheapHistory, currentTrade.demandHistory())));
        assertEquals(price, GoodsResourceValuation.replacement(cheapPast, owner, "minecraft:bread", 100),
                "a cheap historical receipt cannot replace the cost of a current local capability");
        var view = SettlementEconomicEvaluation.domestic(state, owner, 100).view();
        var economic = GoodsEconomicPricing.assess(state, view, "minecraft:bread", Map.of("minecraft:bread", FixedScalar.whole(40)),
                new GoodsProductionPricing.Assessment(Map.of(), Map.of(), List.of()),
                Optional.of(new AcquisitionQuote(FixedScalar.ONE, FixedScalar.ONE)), 100);
        assertTrue(economic.acquisition().compareTo(FixedScalar.whole(2)) <= 0,
                "a currently cheaper acquisition must bound willingness, not inflate it from history");
    }
}
