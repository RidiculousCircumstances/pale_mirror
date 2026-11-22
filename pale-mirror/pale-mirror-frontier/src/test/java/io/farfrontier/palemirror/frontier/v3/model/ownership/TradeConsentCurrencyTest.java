package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.FixedScalar;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Prepared transport can wait for staffing while the actual market changes. */
class TradeConsentCurrencyTest {
    @Test void aPreparedCourierCannotAdoptWithdrawnReducedOrExpiredBuyerConsent() {
        for (int change = 0; change < 4; change++) {
            var f = new TradeJourneyTest.Journey();
            assertTrue(TradeReview.review(f.buyer, f.input()).isPresent(), "the original proposal was admissible");
            var intents = switch (change) {
                case 0 -> List.<GoodsParticipantPolicy.Intent>of();
                case 1 -> List.of(new GoodsParticipantPolicy.Intent("minecraft:coal", GoodsTradeOrder.Side.BUY, 1, FixedScalar.whole(2)));
                case 2 -> List.of(new GoodsParticipantPolicy.Intent("minecraft:coal", GoodsTradeOrder.Side.BUY, 2, new FixedScalar(1)));
                default -> f.buyer.intents();
            };
            f.buyer = f.buyer.quoted(f.buyer.participant().reviewed("CURRENT_NEED", f.tick), intents, change == 3 ? f.tick : 20000);
            assertTrue(TradeReview.review(f.buyer, f.input()).isEmpty(), "stale economic consent must not acquire a courier: " + change);
            assertTrue(f.buyer.job().isEmpty());
            assertTrue(f.authority.current().isEmpty());
        }
    }

    @Test void quoteRenewalKeepsValidConsentButAChangedSellerCannotBeAdopted() {
        var f = new TradeJourneyTest.Journey();
        f.buyer = f.buyer.quoted(f.buyer.participant().reviewed("RENEWED", f.tick), f.buyer.intents(), 20000);
        f.seller = f.seller.quoted(f.seller.participant().reviewed("RENEWED", f.tick), f.seller.intents(), 20000);
        assertTrue(TradeReview.review(f.buyer, f.input()).isPresent());
        f.seller = f.seller.quoted(f.seller.participant().reviewed("NO_SURPLUS", f.tick), List.of(), 20000);
        assertTrue(TradeReview.review(f.buyer, f.input()).isEmpty());
    }
}
