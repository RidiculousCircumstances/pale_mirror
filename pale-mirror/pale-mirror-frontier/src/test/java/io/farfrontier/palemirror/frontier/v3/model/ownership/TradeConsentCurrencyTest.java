package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.expedition.*;
import io.farfrontier.palemirror.frontier.v3.model.group.UnitGroup;
import io.farfrontier.palemirror.frontier.v3.model.supply.SourcingMarket;
import java.util.*;
import org.junit.jupiter.api.Test;
import static io.farfrontier.palemirror.frontier.v3.model.ownership.TradeJourneyTest.*;
import static org.junit.jupiter.api.Assertions.*;

/** Current admission uses exact selected-lot consent, including a one-person expedition. */
class TradeConsentCurrencyTest {
    private static final class Opening {
        final TradeJourneyTest.Journey basis = new TradeJourneyTest.Journey();
        final TransportOwnerState transport;
        final GroupTradeJob offer;
        final SettlementEconomyState economy;
        final TradeMarketPricing.PurchaseConsent consent;
        Opening() {
            var original = basis.offer; var owner = owner(CanonicalOwnerId.Kind.TRANSPORT, BUYER);
            var acquire = new ResidentAuthorityChange.Acquire(basis.authority.owner(), new OwnerOperationId(owner, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                    new ResidentAuthorityChange.Activity(ActorActivityKind.GROUP_MEMBER, original.id(), ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.GROUP_MEMBER).interruption()),
                    ResidentAuthorityChange.Admission.VACANT, Optional.empty());
            var prior = original.cargo();
            var parcel = new ResourceCargoPermit(prior.delivery(), prior.source(), prior.destination(), new ResidentAuthorityState.Grant(acquire, acquire.successor()),
                    prior.sourceAccount(), prior.cargoAccount(), prior.claim(), prior.pickup(), prior.receiving(), prior.splitLots());
            var group = new UnitGroup(new SubjectId("group:consent"), new UnitGroup.Mission(UnitGroup.MissionKind.TRANSPORT, original.id()),
                    List.of(new UnitGroup.Member(ACTOR, UnitGroup.Role.CARRIER, ActorActivityKind.GROUP_MEMBER, original.id())), UnitGroup.Formation.COLUMN, UnitGroup.Phase.READY, 1, 0, Optional.empty());
            var provisions = new ExpeditionProvisioning.Plan(FoodCatalog.BREAD, 100, Map.of(ACTOR, new ExpeditionProvisioning.PersonalSupply(ACTOR, 0, 0)), 0, 1,
                    ExpeditionProvisioning.Transport.WALKING, ExpeditionProvisioning.Refusal.NONE);
            var proposal = new TransportJob(original.id(), TRADE, original.agreement().id(), TransportOrganization.Itinerary.DESTINATION_COLLECTION, group,
                    Map.of(ACTOR, acquire), Map.of(), Optional.empty(), original.returnTo(), prior.pickup().station(), prior.receiving().station(), provisions,
                    List.of(), List.of(parcel), Map.of(parcel.delivery(), new ActorItemSlot.Pocket(0)), TransportJob.Phase.ADMITTING, 0, 1);
            var deal = original.agreement();
            deal = new TradeAgreement(deal.id(), deal.buyer(), deal.buyingParty(), deal.seller(), deal.sellingParty(), deal.item(), deal.quantity(), deal.unitPrice(), deal.transportCost(),
                    deal.sequence(), deal.quotedAt(), deal.expiresAt(), new TradeAgreement.Group(owner, proposal.id(), List.of(parcel.delivery()), OptionalLong.of(50)));
            offer = new GroupTradeJob(deal, proposal, GroupTradeJob.Phase.RESERVING_TRANSPORT, 0, 1, 1);
            transport = TransportOwnerState.fresh(owner, Set.of(ACTOR), Map.of());
            var dispatch = SettlementEconomyState.fresh(owner(CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, BUYER), new ResidentWorkPermissions(Map.of(ResidentWorkKind.LOGISTICS, Set.of(ACTOR))));
            economy = GroupTradeJourneyTest.economyWithPurchase(dispatch, deal, deal.price().raw());
            var lane = new TradeMarketPricing.Offer(new SubjectId("trade:consented-lane"), BUYER, SELLER, BUYER, deal.item(), deal.quantity(), deal.unitPrice(),
                    new io.farfrontier.palemirror.frontier.v3.model.market.DeliveryCost(FixedScalar.ZERO, 0), true, 50, 1, 10000);
            consent = new TradeMarketPricing.PurchaseConsent(lane, new SourcingMarket.Selection(lane.reference().value(), deal.item(), deal.quantity(), deal.price().raw(),
                    50, io.farfrontier.palemirror.frontier.v3.model.market.ProcurementSelection.Departure.READY, Optional.of(BUYER)));
        }
        GroupTradeReview.Input input() {
            return new GroupTradeReview.Input(transport, basis.finance, basis.seller, basis.destination, economy, economy,
                    Optional.of(offer), Optional.empty(), Optional.empty(), false, basis.tick, Optional.of(consent));
        }
    }
    @Test void aPreparedCourierCannotAdoptWithdrawnReducedOrExpiredBuyerConsent() {
        for (int change = 0; change < 3; change++) {
            var f = new Opening();
            assertTrue(GroupTradeReview.review(f.basis.buyer, f.input()).isPresent(), "the original proposal was admissible");
            var intents = switch (change) {
                case 0 -> List.<GoodsParticipantPolicy.Intent>of();
                case 1 -> List.of(new GoodsParticipantPolicy.Intent("minecraft:coal", GoodsTradeOrder.Side.BUY, 1, FixedScalar.whole(2)));
                default -> f.basis.buyer.intents();
            };
            f.basis.buyer = f.basis.buyer.quoted(f.basis.buyer.participant().reviewed("CURRENT_NEED", f.basis.tick), intents, change == 2 ? f.basis.tick : 20000);
            assertTrue(GroupTradeReview.review(f.basis.buyer, f.input()).isEmpty(), "stale economic consent must not acquire a courier: " + change);
            assertTrue(f.basis.buyer.group().isEmpty()); assertTrue(f.basis.buyer.job().isEmpty());
            assertTrue(f.transport.job().isEmpty()); assertTrue(f.basis.authority.current().isEmpty());
        }
    }
    @Test void quoteRenewalKeepsValidConsentButWithdrawnOrWrongSellerCannotBeAdopted() {
        var f = new Opening();
        f.basis.buyer = f.basis.buyer.quoted(f.basis.buyer.participant().reviewed("RENEWED", f.basis.tick), f.basis.buyer.intents(), 20000);
        f.basis.seller = f.basis.seller.quoted(f.basis.seller.participant().reviewed("RENEWED", f.basis.tick), f.basis.seller.intents(), 20000);
        assertTrue(GroupTradeReview.review(f.basis.buyer, f.input()).isPresent());
        var seller = f.basis.seller;
        f.basis.seller = seller.quoted(seller.participant().reviewed("NO_SURPLUS", f.basis.tick), List.of(), 20000);
        assertTrue(GroupTradeReview.review(f.basis.buyer, f.input()).isEmpty());
        f.basis.seller = f.basis.buyer;
        assertTrue(GroupTradeReview.review(f.basis.buyer, f.input()).isEmpty(), "consent to another seller cannot authorize this agreement");
    }
    @Test void aLowIndicativeBidDoesNotVetoTheExactFundedPurchaseConsent() {
        var f = new Opening();
        f.basis.buyer = f.basis.buyer.quoted(f.basis.buyer.participant(),
                List.of(new GoodsParticipantPolicy.Intent("minecraft:coal", GoodsTradeOrder.Side.BUY, 2, new FixedScalar(1))), 10000);
        var accepted = GroupTradeReview.review(f.basis.buyer, f.input()).orElseThrow().next();
        assertEquals(Optional.of(f.offer), accepted.group());
        assertTrue(accepted.job().isEmpty(), "new admission cannot revive the historical courier path");
    }
}
