package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static io.farfrontier.palemirror.frontier.v3.model.ownership.TradeJourneyTest.*;

class TradeProvisioningFailureTest {
    @Test void anUnprovisionedPrePickupCourierCanRefundWhileItsMealKeepsRunning() {
        var f = new Journey(); var opening = f.finance.ledger().require(BUYER).balance();
        while (f.buyer.job().map(job -> job.phase() != TradeJob.Phase.TO_SOURCE).orElse(true) || f.buyer.resource().isPresent()) {
            assertTrue(f.tick < 80); f.step(false);
        }
        var trade = f.authority.current().orElseThrow();
        var meal = new ResidentAuthorityChange.Acquire(f.authority.owner(), new OwnerOperationId(HOUSE, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), f.authority.generation(),
                Optional.of(trade.execution()), new ResidentAuthorityChange.Activity(ActorActivityKind.MEAL, new SubjectId("meal:far-away-food"), ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                ResidentAuthorityChange.Admission.SUSPEND, Optional.empty());
        f.authority = f.authority.opened(meal).checkpointed(new ResidentAuthorityChange.Checkpoint(meal, ResidentAuthorityChange.Party.ACTIVITY, TRADE))
                .checkpointed(new ResidentAuthorityChange.Checkpoint(meal, ResidentAuthorityChange.Party.PHYSICAL, BODY)).completed();
        var currentMeal = f.authority.current();
        f.buyer = TradeReview.review(f.buyer, withoutTravelFood(f.input())).orElseThrow().apply(f.buyer);
        f.finish(false);
        assertEquals(currentMeal, f.authority.current(), "trade cannot release or restart somebody else's current meal");
        assertTrue(f.authority.continuations().isEmpty());
        assertEquals(opening, f.finance.ledger().require(BUYER).balance());
        assertTrue(f.finance.ledger().reservations().isEmpty());
        assertEquals(TradeSaleChange.Action.CANCEL, f.seller.sales().get(TRADE).action());
        assertTrue(f.source.resources().claims().isEmpty());
        assertEquals(6, f.source.resources().totalQuantity(SELLER, "minecraft:coal"));
        assertEquals(0, f.destination.resources().totalQuantity(BUYER, "minecraft:coal"));
    }

    @Test void aCompletedPickupMustBeReconciledBeforeConsideringAProvisioningFailure() {
        var f = new Journey();
        while (!f.source.resources().accounts().containsKey(f.offer.cargo().cargoAccount())) { assertTrue(f.tick < 80); f.step(false); }
        assertTrue(f.buyer.resource().isPresent());
        f.buyer = TradeReview.review(f.buyer, withoutTravelFood(f.input())).orElseThrow().apply(f.buyer);
        assertFalse(f.buyer.job().orElseThrow().cancelled());
        f.finish(false);
        assertEquals(2, f.destination.resources().totalQuantity(BUYER, "minecraft:coal"));
    }

    private static TradeReview.Input withoutTravelFood(TradeReview.Input in) {
        return new TradeReview.Input(in.authority(), in.body(), in.source(), in.destination(), in.finance(), in.seller(), in.economy(),
                in.actuation(), in.arrival(), in.coldActor(), in.coldAction(), in.transfer(), in.offer(), in.receiving(), in.receivingEndpoint(),
                in.refusedResource(), in.refusedMoney(), in.refusedSale(), in.unavailable(), true, in.tick());
    }
}
