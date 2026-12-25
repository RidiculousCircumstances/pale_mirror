package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.persistence.TradeOwnerCodec;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TradeExchangeContinuationTest {
    @Test void quoteAndRestartPreserveTheGoalButOnlySettledSaleAllowsItsPurchase() {
        var f = new TradeJourneyTest.Journey();
        var purchase = f.offer.agreement();
        var goal = new TradeExchangeIntent(purchase.seller().subject(), "minecraft:oak_log", 2, purchase.seller().subject(), purchase.item(),
                1, 0, 10000, 20, 100, Optional.empty(), false, Optional.empty(), 0, 0);
        var selling = new TradeAgreement(new SubjectId("trade:preceding-sale"), purchase.seller(), f.seller.participant().party(), purchase.buyer(),
                f.buyer.participant().party(), "minecraft:oak_log", 2, FixedScalar.ONE, FixedScalar.ZERO, 1, 1, 10000);
        var intents = List.of(new GoodsParticipantPolicy.Intent(selling.item(), GoodsTradeOrder.Side.SELL, 2, FixedScalar.ONE),
                new GoodsParticipantPolicy.Intent(purchase.item(), GoodsTradeOrder.Side.BUY, 2, FixedScalar.whole(2)));
        var buyer = f.buyer.quoted(f.buyer.participant().reviewed("EXCHANGE", 2), intents, 10000, Optional.of(goal));
        assertFalse(buyer.permitsPurchaseFrom(f.seller, purchase.item()));
        buyer = buyer.sale(new TradeSaleChange(selling, TradeSaleChange.Action.RESERVE, 3));
        buyer = TradeOwnerCodec.snapshot(TradeOwnerCodec.snapshot(buyer));
        buyer = buyer.quoted(buyer.participant().reviewed("NEW_QUOTE", 4), intents, 10000);
        assertEquals(Optional.of(selling.id()), buyer.exchange().orElseThrow().sale());
        assertFalse(buyer.exchange().orElseThrow().settled());
        // The ordinary financial owner settles actual proceeds, not the
        // original forecast quantity. Even a partial payment is not a grant.
        var before = f.finance.ledger().require(purchase.buyer().subject()).balance();
        var hold = new FinanceChange.Hold(f.finance.owner(), new OwnerOperationId(selling.buyer(), OwnerOperationId.Kind.FINANCE_HOLD, 1), selling.funds());
        f.finance = f.finance.apply(hold);
        var payment = new FinanceChange.Settle(f.finance.owner(), new OwnerOperationId(selling.buyer(), OwnerOperationId.Kind.FINANCE_SETTLE, 1), selling.funds(), FixedScalar.ONE);
        f.finance = f.finance.apply(payment);
        assertEquals(before.plus(FixedScalar.ONE), f.finance.ledger().require(purchase.buyer().subject()).balance());
        buyer = buyer.sale(new TradeSaleChange(selling, TradeSaleChange.Action.COMPLETE, 5));
        buyer = TradeOwnerCodec.snapshot(TradeOwnerCodec.snapshot(buyer));
        assertTrue(buyer.exchange().orElseThrow().settled());
        assertTrue(buyer.permitsPurchaseFrom(f.seller, purchase.item()));
        buyer = buyer.working(Optional.of(f.offer), Optional.empty(), Optional.empty(), Optional.empty());
        buyer = buyer.working(Optional.of(f.offer.phase(TradeJob.Phase.PAYING)), Optional.empty(), Optional.empty(), Optional.empty(), OptionalInt.of(2));
        buyer = TradeOwnerCodec.snapshot(TradeOwnerCodec.snapshot(buyer));
        assertTrue(buyer.exchange().orElseThrow().complete(), "a larger normal purchase can complete a smaller retained goal");
        assertEquals(2, buyer.exchange().orElseThrow().purchaseReceived());
        assertEquals(1, buyer.exchange().orElseThrow().received());
    }
    @Test void failedSaleWithdrawsItsContinuationAndSeparatedLoadsKeepTheirDates() {
        var goal = new TradeExchangeIntent(TradeJourneyTest.SELLER, "wood", 256, TradeJourneyTest.SELLER, "grain", 10,
                0, 1000, 100, 200, Optional.empty(), false, Optional.empty(), 0, 0);
        var first = new ProductionCommitments(Map.of("bread", 128L), Map.of(), Set.of(), Map.of("bread", 0L), Map.of(), Map.of(), Map.of());
        var next = new ProductionCommitments(Map.of("bread", 128L), Map.of(), Set.of(), Map.of("bread", 100L), Map.of(), Map.of(), Map.of());
        var combined = first.plus(next);
        assertEquals(256L, combined.inputs().get("bread"));
        assertEquals(List.of(0L, 100L), combined.loading().stream().map(ProductionCommitments.Loading::afterTicks).toList());
        var f = new TradeJourneyTest.Journey(); var old = f.offer.agreement();
        var sale = new TradeAgreement(new SubjectId("trade:cancel-exchange"), old.seller(), old.sellingParty(), old.buyer(), old.buyingParty(), "wood", 256,
                FixedScalar.ONE, FixedScalar.ZERO, 1, 1, 1000, new TradeAgreement.Group(new CanonicalOwnerId(old.buyer().world(), CanonicalOwnerId.Kind.TRANSPORT,
                        old.buyer().subject()), new SubjectId("mission:cancel-exchange"), List.of(new SubjectId("parcel:1"),new SubjectId("parcel:2"),new SubjectId("parcel:3"),new SubjectId("parcel:4"))));
        goal = goal.sale(new TradeSaleChange(sale, TradeSaleChange.Action.RESERVE, 2)).orElseThrow();
        assertTrue(goal.sale(new TradeSaleChange(sale, TradeSaleChange.Action.CANCEL, 3)).isEmpty());
    }
}
