package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.expedition.*;
import io.farfrontier.palemirror.frontier.v3.model.group.UnitGroup;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.persistence.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static io.farfrontier.palemirror.frontier.v3.model.ownership.TradeJourneyTest.*;
import static org.junit.jupiter.api.Assertions.*;

/** Real finance, seller, resource and mission transitions, restored between
 * messages. Positive COLD arrival is an input, not native route evidence. */
class TransportPurchaseJourneyTest {
    private static final SubjectId BREAD = new SubjectId("lot:road-bread"), ACCOUNT = new SubjectId("custody:road-personal");
    private static final CanonicalOwnerId TRANSPORT = owner(CanonicalOwnerId.Kind.TRANSPORT, BUYER);
    private static final class Journey {
        final TradeJourneyTest.Journey basis = new TradeJourneyTest.Journey();
        final FinanceChange.Hold primary;
        ResidentAuthorityState authority;
        TransportOwnerState state;
        TransportPurchase offer;
        Optional<ResourceStockChange> refused = Optional.empty();
        boolean transferred, denyStock, deferMoney, deferSale, contactUnavailable;
        SurfaceAnchor position = FROM;
        long tick;
        Journey() {
            primary = new FinanceChange.Hold(FINANCE, new OwnerOperationId(TRADE, OwnerOperationId.Kind.FINANCE_HOLD, 1), basis.offer.agreement().funds());
            basis.finance = basis.finance.apply(primary); basis.seller = basis.seller.sale(new TradeSaleChange(basis.offer.agreement(), TradeSaleChange.Action.RESERVE, 1));
            basis.seller = basis.seller.quoted(basis.seller.participant().reviewed("ACTUAL_FOOD_SURPLUS", 1),
                    List.of(new GoodsParticipantPolicy.Intent(FoodCatalog.BREAD, GoodsTradeOrder.Side.SELL, 4, FixedScalar.whole(4))), 10000);
            var original = basis.offer; var acquire = new ResidentAuthorityChange.Acquire(basis.authority.owner(), new OwnerOperationId(TRANSPORT, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1),
                    0, Optional.empty(), new ResidentAuthorityChange.Activity(ActorActivityKind.GROUP_MEMBER, original.id(), ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                    ResidentAuthorityChange.Admission.VACANT, Optional.empty());
            authority = ResidentAuthorityState.vacant(acquire.target(), Map.of(TRANSPORT, Set.of(ActorActivityKind.GROUP_MEMBER), HOUSE, Set.of(ActorActivityKind.MEAL))).withInitialProfile(PERSON).opened(acquire).completed();
            var grant = new ResidentAuthorityState.Grant(acquire, acquire.successor());
            var main = new ResourceCargoPermit(original.id(), FROM_OWNER, TO_OWNER, grant, original.cargo().sourceAccount(), original.cargo().cargoAccount(), original.cargo().claim(),
                    original.cargo().pickup(), original.cargo().receiving(), original.cargo().splitLots());
            var group = new UnitGroup(new SubjectId("group:road-purchase"), new UnitGroup.Mission(UnitGroup.MissionKind.TRANSPORT, original.id()),
                    List.of(new UnitGroup.Member(ACTOR, UnitGroup.Role.CARRIER, ActorActivityKind.GROUP_MEMBER, original.id())), UnitGroup.Formation.COLUMN, UnitGroup.Phase.READY, 1, 0, Optional.empty());
            var forecast = new ExpeditionProvisioning.Plan(FoodCatalog.BREAD, 100, Map.of(ACTOR, new ExpeditionProvisioning.PersonalSupply(ACTOR, 0, 0)), 0, 1,
                    ExpeditionProvisioning.Transport.WALKING, ExpeditionProvisioning.Refusal.NONE);
            var mission = new TransportJob(original.id(), TRADE, original.id(), TransportOrganization.Itinerary.DESTINATION_COLLECTION, group, Map.of(ACTOR, acquire), Map.of(), Optional.empty(),
                    TO, FROM, TO, forecast, List.of(), List.of(main), Map.of(main.delivery(), new ActorItemSlot.Pocket(0)), TransportJob.Phase.ADMITTING, 0, 1);
            state = TransportOwnerState.fresh(TRANSPORT, Set.of(ACTOR), Map.of()).admit(mission, 1); state = state.working(mission.phase(TransportJob.Phase.REPLENISHING), Optional.empty());
            var lots = new HashMap<>(basis.source.resources().lots()); lots.put(BREAD, new ResourceLot(BREAD, SELLER, FoodCatalog.BREAD, 4, "finite supplier food", List.of()));
            var account = basis.source.resources().accounts().get(main.sourceAccount()); var amounts = new HashMap<>(account.lotQuantities()); amounts.put(BREAD, 4);
            var resources = new FungibleResourceLedger(lots, Map.of(), Map.of(account.id(), account.withQuantities(amounts, Map.of())), Map.of());
            basis.source = ResourceStockState.fresh(FROM_OWNER, resources, basis.source.controllers(), basis.source.sources());
            long sequence = state.revision() + 1; var id = new SubjectId("trade:road-food"); var parcel = new SubjectId("parcel:road-food");
            var claim = new ClaimAllocation(new SubjectId("claim:road-food"), mission.id(), SELLER, FoodCatalog.BREAD, 2, Map.of(BREAD, 2), ClaimPurpose.GOODS_TRADE);
            var permit = new ResourceCargoPermit(parcel, FROM_OWNER, TO_OWNER, grant, main.sourceAccount(), ACCOUNT, claim, main.pickup(), new ResourceCargoPermit.Carried(ACTOR, new ActorItemSlot.Pocket(1)),
                    Map.of(BREAD, new SubjectId("lot:bought-road-food")), Optional.empty());
            var take = new ActorContainerItemOrder(mission.id(), ACTOR, ActorContainerItemOrder.Direction.TAKE, new ActorContainerItemOrder.Portion.Fungible(permit.sourceAccount(), permit.pickup().custody(), ACCOUNT,
                    new ResourceCustody.Actor(ACTOR), Optional.of(claim.id()), FoodCatalog.BREAD, claim.lotQuantities()), main.pickup().pickupPort(), FROM, new ActorItemSlot.Pocket(1), sequence, 1);
            var agreement = new TradeAgreement(id, TRANSPORT, basis.buyer.participant().party(), SELLING, basis.seller.participant().party(), FoodCatalog.BREAD, 2, FixedScalar.whole(4), FixedScalar.ZERO,
                    sequence, 1, 10000, new TradeAgreement.Provisions(mission.id(), parcel, ACTOR, new ActorItemSlot.Pocket(1)));
            offer = new TransportPurchase(agreement, permit, take, TransportPurchase.Phase.FUNDING, 0, 1);
        }
        TransportReview.Input input() {
            var body = new ActorBodyOwnerState(new ActorBodyState(BODY, ActorLocation.standingOn(position, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty()), Optional.empty());
            var actor = new ResourceStockColdChange.Actor(body, new ActorBodyTravel.Vacancy(BODY, ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0));
            var inventory = TransportReview.Inventory.waiting();
            if (position.equals(FROM) && state.resource().orElse(null) instanceof ResourceStockChange.Borrow access && basis.source.accepted(access)) {
                var order = state.job().orElseThrow().purchase().orElseThrow().take();
                var change = new ResourceStockColdChange.Transfer(FROM_OWNER, new OwnerOperationId(TRANSPORT, OwnerOperationId.Kind.RESOURCE_TRANSFER,
                        basis.source.operationSequences().getOrDefault(new ResourceStockState.Requester(TRANSPORT, OwnerOperationId.Kind.RESOURCE_TRANSFER), 0L) + 1), access, actor, order,
                        basis.source.sources().containers().get(SOURCE), Optional.empty());
                inventory = new TransportReview.Inventory(Optional.empty(), Optional.empty(), Optional.of(change), false);
            }
            if (contactUnavailable) inventory = new TransportReview.Inventory(Optional.empty(), Optional.empty(), Optional.empty(), true);
            var candidate = state.job().orElseThrow().purchase().filter(value -> value.agreement().sequence() >= offer.agreement().sequence()).isEmpty() ? Optional.of(offer) : Optional.<TransportPurchase>empty();
            var commercial = new TransportPurchaseReview.Input(basis.finance, basis.seller, candidate, false,
                    Optional.empty(), Optional.empty(), FixedScalar.whole(20).raw());
            return new TransportReview.Input(Map.of(ACTOR, new TransportReview.Member(authority, body, Optional.empty(), Optional.of(actor))),
                    Map.of(FROM_OWNER, basis.source, TO_OWNER, basis.destination), Optional.empty(), inventory, refused, ++tick, Optional.empty(), Optional.empty(), Optional.empty(), false, true, Optional.of(commercial));
        }
        void step() {
            var physical = input(); TransportReview.review(state, physical).ifPresent(change -> state = TransportOwnerCodec.event(TransportOwnerCodec.event(change)).apply(state));
            state = TransportOwnerCodec.snapshot(TransportOwnerCodec.snapshot(state));
            state.resource().ifPresent(request -> {
                var before = request.target().equals(FROM_OWNER) ? basis.source : basis.destination;
                try {
                    var after = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(before.apply(ResourceStockCodec.event(ResourceStockCodec.event(request)))));
                    assertSame(after, after.apply(request)); if (request.target().equals(FROM_OWNER)) basis.source = after; else basis.destination = after; refused = Optional.empty();
                    if (request instanceof ResourceCargoChange.Import) assertThrows(IllegalArgumentException.class, () -> after.apply(new ResourceCargoChange.Complete(TO_OWNER,
                            new OwnerOperationId(TRANSPORT, OwnerOperationId.Kind.CARGO_COMPLETE, 999), state.job().orElseThrow().purchase().orElseThrow().permit())));
                    transferred |= request instanceof ResourceStockColdChange.Transfer;
                } catch (IllegalArgumentException unavailable) { if (!denyStock || !(request instanceof ResourceCargoChange.Admit admission) || admission.role() != ResourceCargoChange.Role.SOURCE) throw unavailable; refused = Optional.of(request); }
            });
            state.job().orElseThrow().purchase().filter(TransportPurchase::active).ifPresent(purchase -> {
                if (!deferMoney && (purchase.phase() == TransportPurchase.Phase.FUNDING || purchase.phase() == TransportPurchase.Phase.PAYING
                        || purchase.phase() == TransportPurchase.Phase.REFUNDING && basis.finance.ledger().reservations().containsKey(purchase.agreement().funds().id())))
                    basis.finance = FinanceOwnerCodec.snapshot(FinanceOwnerCodec.snapshot(basis.finance.apply(purchase.money(FINANCE))));
                var current = input(); var peer = current.procurement().orElseThrow();
                if (!deferSale) TransportPurchaseReview.sellerRequest(purchase, peer, current).ifPresent(request -> basis.seller = TradeOwnerCodec.snapshot(TradeOwnerCodec.snapshot(basis.seller.sale(request))));
            });
            assertEquals(primary, basis.finance.receipts().get(TRADE)); assertTrue(basis.finance.ledger().reservations().containsKey(primary.reservation().id()));
            assertEquals(TradeSaleChange.Action.RESERVE, basis.seller.sales().get(TRADE).action());
            var currentAccount = state.job().orElseThrow().purchase().map(value -> value.permit().cargoAccount()).orElse(ACCOUNT);
            if (basis.destination.resources().accounts().containsKey(currentAccount) && basis.destination.resources().unclaimedQuantity(currentAccount, BUYER, FoodCatalog.BREAD) > 0)
                assertInstanceOf(FinanceChange.Settle.class, basis.finance.receipts().get(TRANSPORT));
        }
        void advanceToAccepted(Class<? extends ResourceStockChange> type) {
            for (int n = 0; n < 100; n++) {
                var request = state.resource().orElse(null);
                if (type.isInstance(request) && basis.source.accepted(request)) return;
                step();
            }
            fail("purchase never reached accepted " + type.getSimpleName());
        }
        void finish() { for (int n = 0; n < 100 && state.job().orElseThrow().phase() == TransportJob.Phase.REPLENISHING; n++) step(); }
    }
    @Test void roadPurchaseRestoresBetweenOwnersAndPaysBeforePersonalFoodBecomesUsableWithoutReplacingPrimaryDeal() {
        var journey = new Journey();
        var buyerBefore = journey.basis.finance.ledger().require(BUYER).balance();
        var sellerBefore = journey.basis.finance.ledger().require(SELLER).balance();
        journey.finish();
        assertEquals(buyerBefore.minus(FixedScalar.whole(8)), journey.basis.finance.ledger().require(BUYER).balance());
        assertEquals(sellerBefore.plus(FixedScalar.whole(8)), journey.basis.finance.ledger().require(SELLER).balance());
        assertTrue(journey.transferred); assertEquals(TransportJob.Phase.RESERVING, journey.state.job().orElseThrow().phase());
        assertEquals(TransportPurchase.Phase.COMPLETE, journey.state.job().orElseThrow().purchase().orElseThrow().phase());
        assertEquals(2, journey.basis.destination.resources().unclaimedQuantity(ACCOUNT, BUYER, FoodCatalog.BREAD));
        assertEquals(2, journey.basis.source.resources().totalQuantity(SELLER, FoodCatalog.BREAD));
        assertTrue(journey.basis.source.access().isEmpty()); assertTrue(journey.basis.destination.access().isEmpty());
        assertEquals(FixedScalar.whole(8).raw(), journey.state.job().orElseThrow().purchase().orElseThrow().spent());
        assertFalse(journey.basis.finance.ledger().reservations().containsKey(journey.offer.agreement().funds().id()));
        assertEquals(TradeSaleChange.Action.COMPLETE, journey.basis.seller.sales().get(TRANSPORT).action());
        assertThrows(IllegalStateException.class, journey.offer.permit()::receiving);

    }
    @Test void sourceClaimedBeforePickupRefundsOnlyRoadEscrowAndResumesTheOriginalMission() {
        var journey = new Journey(); journey.denyStock = true;
        var accountsBefore = journey.basis.finance.ledger().accounts();
        var holdsBefore = journey.basis.finance.ledger().reservations();
        var resources = journey.basis.source.resources().reserve(new ClaimAllocation(new SubjectId("claim:another-actual-purchase"), new SubjectId("test:other-consumer"), SELLER,
                FoodCatalog.BREAD, 4, Map.of(BREAD, 4), ClaimPurpose.GOODS_TRADE), journey.offer.permit().sourceAccount());
        journey.basis.source = ResourceStockState.fresh(FROM_OWNER, resources, journey.basis.source.controllers(), journey.basis.source.sources());
        journey.finish();
        assertFalse(journey.transferred); assertEquals(TransportJob.Phase.RESERVING, journey.state.job().orElseThrow().phase());
        assertEquals(TransportPurchase.Phase.CANCELLED, journey.state.job().orElseThrow().purchase().orElseThrow().phase());
        assertEquals(4, journey.basis.source.resources().totalQuantity(SELLER, FoodCatalog.BREAD)); assertEquals(0, journey.basis.destination.resources().totalQuantity(BUYER, FoodCatalog.BREAD));
        assertEquals(0, journey.state.job().orElseThrow().purchase().orElseThrow().spent());
        assertInstanceOf(FinanceChange.Cancel.class, journey.basis.finance.receipts().get(TRANSPORT));
        assertEquals(accountsBefore, journey.basis.finance.ledger().accounts(), "failed pickup cannot pay or invent a refund");
        assertEquals(holdsBefore, journey.basis.finance.ledger().reservations(), "only the unrelated primary deal stays reserved");
        assertEquals(TradeSaleChange.Action.CANCEL, journey.basis.seller.sales().get(TRANSPORT).action());
    }
    @Test void suspendedPaidPickupReleasesAccessAndResumesItsExactClaimUnderTheNewGrant() {
        var journey = new Journey(); journey.advanceToAccepted(ResourceStockChange.Borrow.class);
        var original = journey.authority.current().orElseThrow();
        var claim = journey.state.job().orElseThrow().purchase().orElseThrow().permit().claim();
        var held = journey.basis.finance.ledger().reservations();
        var meal = new ResidentAuthorityChange.Acquire(journey.authority.owner(), new OwnerOperationId(HOUSE, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1),
                journey.authority.generation(), Optional.of(original.execution()), new ResidentAuthorityChange.Activity(ActorActivityKind.MEAL,
                    new SubjectId("meal:paused-paid-pickup"), ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.MEAL).interruption()),
                ResidentAuthorityChange.Admission.SUSPEND, Optional.empty());
        journey.authority = ResidentAuthorityCodec.snapshot(ResidentAuthorityCodec.snapshot(journey.authority.opened(meal)));
        journey.step(); journey.step();
        assertTrue(journey.basis.source.access().isEmpty(), "suspension must release its short service loan before granting another activity");
        assertFalse(journey.transferred);
        assertEquals(held, journey.basis.finance.ledger().reservations());
        assertEquals(claim, journey.basis.source.resources().claims().get(claim.id()));
        journey.authority = journey.authority.checkpointed(new ResidentAuthorityChange.Checkpoint(meal, ResidentAuthorityChange.Party.ACTIVITY, TRANSPORT))
                .checkpointed(new ResidentAuthorityChange.Checkpoint(meal, ResidentAuthorityChange.Party.PHYSICAL, BODY)).completed();
        journey.step();
        assertEquals(TransportPurchase.Phase.TAKE, journey.state.job().orElseThrow().purchase().orElseThrow().phase());
        assertTrue(journey.basis.source.access().isEmpty());
        var release = new ResidentAuthorityChange.Release(journey.authority.owner(), new OwnerOperationId(HOUSE, OwnerOperationId.Kind.ACTIVITY_RELEASE, 2),
                journey.authority.generation(), journey.authority.current().orElseThrow().execution());
        journey.authority = journey.authority.opened(release).checkpointed(new ResidentAuthorityChange.Checkpoint(release, ResidentAuthorityChange.Party.ACTIVITY, HOUSE))
                .checkpointed(new ResidentAuthorityChange.Checkpoint(release, ResidentAuthorityChange.Party.PHYSICAL, BODY)).completed();
        var resume = journey.authority.resumption(TRANSPORT, original.execution()).orElseThrow();
        journey.authority = ResidentAuthorityCodec.snapshot(ResidentAuthorityCodec.snapshot(journey.authority.opened(resume)
                .checkpointed(new ResidentAuthorityChange.Checkpoint(resume, ResidentAuthorityChange.Party.RESUMING_ACTIVITY, TRANSPORT)).completed()));
        assertFalse(journey.authority.permitsActuation(original.execution()));
        journey.finish();
        var purchase = journey.state.job().orElseThrow().purchase().orElseThrow();
        assertEquals(TransportPurchase.Phase.COMPLETE, purchase.phase());
        assertEquals(claim, purchase.permit().claim());
        assertEquals(journey.authority.current().orElseThrow().execution(), purchase.permit().carrier().execution());
        assertTrue(purchase.permit().carrier().execution().generation() > original.execution().generation());
        assertEquals(2, journey.basis.source.resources().totalQuantity(SELLER, FoodCatalog.BREAD));
        assertEquals(2, journey.basis.destination.resources().unclaimedQuantity(ACCOUNT, BUYER, FoodCatalog.BREAD));
        assertEquals(Map.of(journey.primary.reservation().id(), journey.primary.reservation()), journey.basis.finance.ledger().reservations());
    }

    @Test void confirmedUnavailableSupplierRefundsTheUnperformedPurchaseWhilePendingContactRetainsIt() {
        var journey = new Journey(); journey.position = TO;
        for (int n = 0; n < 100 && journey.state.job().orElseThrow().purchase()
                .filter(value -> value.phase() == TransportPurchase.Phase.TAKE).isEmpty(); n++) journey.step();
        assertEquals(TransportPurchase.Phase.TAKE, journey.state.job().orElseThrow().purchase().orElseThrow().phase());
        var accountsBefore = journey.basis.finance.ledger().accounts();
        var held = journey.basis.finance.ledger().reservations();
        assertTrue(held.containsKey(journey.offer.agreement().funds().id()));
        assertFalse(journey.basis.source.resources().claims().isEmpty());
        // Pending route preparation has no refusal witness and cannot revoke this purchase.
        journey.step();
        assertEquals(TransportPurchase.Phase.TAKE, journey.state.job().orElseThrow().purchase().orElseThrow().phase());
        assertEquals(held, journey.basis.finance.ledger().reservations());
        journey.contactUnavailable = true; journey.finish();
        assertEquals(TransportPurchase.Phase.CANCELLED, journey.state.job().orElseThrow().purchase().orElseThrow().phase());
        assertEquals(TransportJob.Phase.RESERVING, journey.state.job().orElseThrow().phase());
        assertFalse(journey.transferred);
        assertEquals(4, journey.basis.source.resources().totalQuantity(SELLER, FoodCatalog.BREAD));
        assertEquals(0, journey.basis.destination.resources().totalQuantity(BUYER, FoodCatalog.BREAD));
        assertTrue(journey.basis.source.resources().claims().isEmpty());
        assertTrue(journey.basis.destination.resources().claims().isEmpty());
        assertEquals(accountsBefore, journey.basis.finance.ledger().accounts());
        assertEquals(Map.of(journey.primary.reservation().id(), journey.primary.reservation()), journey.basis.finance.ledger().reservations());
        assertEquals(TradeSaleChange.Action.CANCEL, journey.basis.seller.sales().get(TRANSPORT).action());
    }

    @Test void acceptedStockBorrowIsReleasedBeforeTheUnavailablePurchaseCancels() {
        var journey = new Journey(); journey.advanceToAccepted(ResourceStockChange.Borrow.class);
        assertFalse(journey.basis.source.access().isEmpty());
        journey.position = TO; journey.contactUnavailable = true;
        journey.finish();
        assertEquals(TransportPurchase.Phase.CANCELLED, journey.state.job().orElseThrow().purchase().orElseThrow().phase());
        assertTrue(journey.state.resource().isEmpty());
        assertTrue(journey.basis.source.access().isEmpty());
        assertTrue(journey.basis.destination.access().isEmpty());
        assertFalse(journey.transferred);
        assertEquals(4, journey.basis.source.resources().totalQuantity(SELLER, FoodCatalog.BREAD));
        assertEquals(0, journey.basis.destination.resources().totalQuantity(BUYER, FoodCatalog.BREAD));
        assertTrue(journey.basis.source.resources().claims().isEmpty());
        assertTrue(journey.basis.destination.resources().claims().isEmpty());
        assertEquals(Map.of(journey.primary.reservation().id(), journey.primary.reservation()), journey.basis.finance.ledger().reservations());
    }

    @Test void appliedTakeStillExportsAndPaysWhenContactIsRejectedBeforeAcknowledgement() {
        var journey = new Journey();
        var buyerBefore = journey.basis.finance.ledger().require(BUYER).balance();
        var sellerBefore = journey.basis.finance.ledger().require(SELLER).balance();
        journey.advanceToAccepted(ResourceStockColdChange.Transfer.class);
        assertTrue(journey.transferred, "the exact take has applied before its caller observes the receipt");
        journey.position = TO; journey.contactUnavailable = true;
        journey.finish();
        assertEquals(TransportPurchase.Phase.COMPLETE, journey.state.job().orElseThrow().purchase().orElseThrow().phase());
        assertEquals(buyerBefore.minus(FixedScalar.whole(8)), journey.basis.finance.ledger().require(BUYER).balance());
        assertEquals(sellerBefore.plus(FixedScalar.whole(8)), journey.basis.finance.ledger().require(SELLER).balance());
        assertEquals(2, journey.basis.source.resources().totalQuantity(SELLER, FoodCatalog.BREAD));
        assertEquals(2, journey.basis.destination.resources().unclaimedQuantity(ACCOUNT, BUYER, FoodCatalog.BREAD));
        assertTrue(journey.basis.source.access().isEmpty());
        assertTrue(journey.basis.source.resources().claims().isEmpty());
        assertTrue(journey.basis.destination.resources().claims().isEmpty());
        assertEquals(Map.of(journey.primary.reservation().id(), journey.primary.reservation()), journey.basis.finance.ledger().reservations());
    }

    @Test void lateHoldAndSaleAcknowledgementsAfterDeathCannotLeaveOrphanEscrowOrSellerConsent() {
        for (boolean delayHold : List.of(true, false)) {
            var journey = new Journey(); journey.deferMoney = delayHold; journey.deferSale = !delayHold;
            journey.step(); if (!delayHold) journey.step();
            var pending = journey.state.job().orElseThrow().purchase().orElseThrow();
            assertEquals(delayHold ? TransportPurchase.Phase.FUNDING : TransportPurchase.Phase.CONSENT, pending.phase());
            journey.authority = journey.authority.died(new ResidentDeathNotice(journey.authority.owner(), BODY, 1, new ActorBodyId(ACTOR, 1)));
            journey.step(); assertEquals(pending.phase(), journey.state.job().orElseThrow().purchase().orElseThrow().phase(), "unknown acknowledgement must survive death/recovery");
            if (delayHold) journey.basis.finance = journey.basis.finance.apply(pending.money(FINANCE));
            else journey.basis.seller = journey.basis.seller.sale(pending.sale());
            journey.deferMoney = false; journey.deferSale = false; journey.finish();
            assertEquals(TransportPurchase.Phase.CANCELLED, journey.state.job().orElseThrow().purchase().orElseThrow().phase());
            assertFalse(journey.basis.finance.ledger().reservations().containsKey(journey.offer.agreement().funds().id()));
            assertFalse(journey.transferred); assertEquals(4, journey.basis.source.resources().totalQuantity(SELLER, FoodCatalog.BREAD));
            var sale = journey.basis.seller.sales().get(TRANSPORT); assertTrue(sale == null || sale.action() == TradeSaleChange.Action.CANCEL);
        }
    }
    @Test void secondRoadPurchaseUsesANewerSequenceAndCumulativeBudgetWhilePrimaryEscrowRemainsHeld() {
        var journey = new Journey();
        for (int n = 0; n < 100 && journey.state.job().orElseThrow().purchase().filter(value -> value.phase() == TransportPurchase.Phase.COMPLETE).isEmpty(); n++) journey.step();
        var first = journey.state.job().orElseThrow().purchase().orElseThrow(); assertEquals(TransportPurchase.Phase.COMPLETE, first.phase());
        long sequence = journey.state.revision() + 1; var id = new SubjectId("trade:second-road-food"); var parcel = new SubjectId("parcel:second-road-food");
        var account = new SubjectId("custody:second-road-food"); var pocket = new ActorItemSlot.Pocket(2);
        var claim = new ClaimAllocation(new SubjectId("claim:second-road-food"), first.take().ownerId(), SELLER, FoodCatalog.BREAD, 2, Map.of(BREAD, 2), ClaimPurpose.GOODS_TRADE);
        var permit = new ResourceCargoPermit(parcel, FROM_OWNER, TO_OWNER, first.permit().carrier(), first.permit().sourceAccount(), account, claim, first.permit().pickup(),
                new ResourceCargoPermit.Carried(ACTOR, pocket), Map.of(BREAD, new SubjectId("lot:second-road-food")), Optional.empty());
        var take = new ActorContainerItemOrder(first.take().ownerId(), ACTOR, ActorContainerItemOrder.Direction.TAKE, new ActorContainerItemOrder.Portion.Fungible(permit.sourceAccount(), permit.pickup().custody(),
                account, permit.carriedCustody(), Optional.of(claim.id()), FoodCatalog.BREAD, claim.lotQuantities()), first.take().containerEndpoint(), FROM, pocket, sequence, 1);
        var deal = new TradeAgreement(id, TRANSPORT, first.agreement().buyingParty(), SELLING, first.agreement().sellingParty(), FoodCatalog.BREAD, 2, FixedScalar.whole(4), FixedScalar.ZERO,
                sequence, journey.tick, 10000, new TradeAgreement.Provisions(first.take().ownerId(), parcel, ACTOR, pocket));
        journey.offer = new TransportPurchase(deal, permit, take, TransportPurchase.Phase.FUNDING, first.spent(), journey.tick);
        var physical = journey.input();
        var underfunded = new TransportPurchaseReview.Input(journey.basis.finance, journey.basis.seller, Optional.of(journey.offer),
                false, Optional.empty(), Optional.empty(), FixedScalar.whole(15).raw());
        var exactlyFunded = new TransportPurchaseReview.Input(journey.basis.finance, journey.basis.seller, Optional.of(journey.offer),
                false, Optional.empty(), Optional.empty(), FixedScalar.whole(16).raw());
        assertTrue(TransportPurchaseReview.review(journey.state, physical, underfunded).isEmpty(),
                "previously spent eight and another eight cannot fit a fifteen-unit authorization");
        assertTrue(TransportPurchaseReview.review(journey.state, physical, exactlyFunded).isPresent(),
                "the same valid second purchase must be admissible at its exact cumulative budget");
        journey.finish();
        assertEquals(TransportPurchase.Phase.COMPLETE, journey.state.job().orElseThrow().purchase().orElseThrow().phase());
        assertEquals(FixedScalar.whole(16).raw(), journey.state.job().orElseThrow().purchase().orElseThrow().spent());
        assertEquals(4, journey.basis.destination.resources().totalQuantity(BUYER, FoodCatalog.BREAD));
        assertEquals(0, journey.basis.source.resources().totalQuantity(SELLER, FoodCatalog.BREAD));
        assertEquals(deal, journey.basis.seller.sales().get(TRANSPORT).agreement());
    }
    @Test void returnFoodPurchaseAndItsAcknowledgementPreserveTheBillableOriginalWarehouseReceipt() {
        var journey = new Journey(); var mission = journey.state.job().orElseThrow(); var oldLot = new SubjectId("lot:original-home-coal");
        var receiptId = new SubjectId("parcel:already-delivered-coal");
        var home = SurfaceAnchor.at(10, 70, 0);
        var permit = new ResourceCargoPermit(receiptId, TO_OWNER, FROM_OWNER, mission.grant(ACTOR), new SubjectId("custody:past-home-stock"), new SubjectId("custody:past-carried-coal"),
                new ClaimAllocation(new SubjectId("claim:past-coal"), mission.id(), BUYER, "minecraft:coal", 2, Map.of(oldLot, 2), ClaimPurpose.GOODS_TRADE),
                new ShipmentEndpoint.Storage(BUYER, RECEIVER, TO, Optional.empty(), TO), new ShipmentEndpoint.Storage(SELLER, SOURCE, FROM, Optional.empty(), FROM), Map.of(oldLot, LOT));
        // This fixture starts after an accepted warehouse delivery. It tests
        // lifetime under subsidiary handoff, not the earlier physical delivery.
        var admission = new ResourceCargoChange.Admit(FROM_OWNER, new OwnerOperationId(TRANSPORT, OwnerOperationId.Kind.CARGO_ADMIT, 1), permit, ResourceCargoChange.Role.DESTINATION);
        var completed = new ResourceCargoState.Entry(admission, ResourceCargoState.Phase.FINISHED, Optional.empty(),
                new ResourceCargoChange.Complete(FROM_OWNER, new OwnerOperationId(TRANSPORT, OwnerOperationId.Kind.CARGO_COMPLETE, 2), permit));
        var before = journey.basis.source;
        journey.basis.source = new ResourceStockState(before.owner(), before.revision(), before.resources(), before.sources(), before.controllers(), before.access(), before.accessSequences(),
                before.operationSequences(), before.pending(), before.closed(), before.unattempted(), before.cold(), before.stationUses(), before.nativeEffects(), before.extractions(),
                new ResourceCargoState(Map.of(ResourceCargoState.Key.of(permit), completed), Map.of(TRANSPORT, 1L)), before.mobile());
        var declared = new TransportJob(mission.id(), SELLING, new SubjectId("trade:original-delivery"), TransportOrganization.Itinerary.SOURCE_DELIVERY, mission.group(), mission.admissions(), Map.of(), Optional.empty(),
                home, TO, FROM, mission.provisions(), List.of(), List.of(permit), Map.of(receiptId, new ActorItemSlot.Pocket(0)), TransportJob.Phase.ADMITTING, 0, 1);
        journey.state = TransportOwnerState.fresh(TRANSPORT, Set.of(ACTOR), Map.of()).admit(declared, 1).working(declared.phase(TransportJob.Phase.REPLENISHING), Optional.empty());
        journey.finish(); assertEquals(completed, journey.basis.source.cargo().entry(TRANSPORT, receiptId));
        var returning = journey.state.job().orElseThrow();
        assertEquals(TransportJob.Phase.RETURNING, returning.phase());
        assertInstanceOf(ResourceCargoPermit.Carried.class, returning.purchase().orElseThrow().permit().receipt());
        assertTrue(returning.cargoAt(returning.home()).isEmpty(), "a distinct home staging point is not a warehouse receipt");
        assertEquals(permit, returning.cargoAt(permit.pickup().station()).orElseThrow());
        assertEquals(permit, returning.cargoAt(permit.receiving().station()).orElseThrow());
        assertEquals(1, journey.basis.source.cargo().entries().size(), "acknowledge only the subsidiary receipt");
        var deal = new TradeAgreement(new SubjectId("trade:original-delivery"), SELLING, journey.basis.seller.participant().party(), TRADE, journey.basis.buyer.participant().party(),
                "minecraft:coal", 2, FixedScalar.whole(1), FixedScalar.ZERO, 1, 1, 10000, new TradeAgreement.Group(TRANSPORT, mission.id(), List.of(receiptId)));
        var proposal = new TransportJob(mission.id(), SELLING, deal.id(), TransportOrganization.Itinerary.SOURCE_DELIVERY, mission.group(), mission.admissions(), Map.of(), Optional.empty(),
                home, TO, FROM, mission.provisions(), List.of(), List.of(permit), Map.of(receiptId, new ActorItemSlot.Pocket(0)), TransportJob.Phase.ADMITTING, 0, 1);
        var transport = TransportOwnerState.fresh(TRANSPORT, Set.of(ACTOR), Map.of()).admit(proposal, 1);
        transport = transport.working(proposal.phase(TransportJob.Phase.COMPLETE), Optional.empty());
        var parent = journey.basis.seller.grouped(Optional.of(new GroupTradeJob(deal, proposal, GroupTradeJob.Phase.WAITING, 0, 1, 1)), Optional.empty(), Optional.empty());
        var dispatchEconomy = SettlementEconomyState.fresh(owner(CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, BUYER), new ResidentWorkPermissions(Map.of()));
        var buyingEconomy = SettlementEconomyState.fresh(owner(CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, SELLER), new ResidentWorkPermissions(Map.of()));
        var input = new GroupTradeReview.Input(transport, journey.basis.finance, journey.basis.buyer, journey.basis.source,
                dispatchEconomy, buyingEconomy, Optional.empty(), Optional.empty(), Optional.empty(), false, journey.tick, Optional.empty());
        var next = GroupTradeReview.review(parent, input).orElseThrow().next();
        assertEquals(2, next.group().orElseThrow().acquired()); assertEquals(GroupTradeJob.Phase.PAYING, next.group().orElseThrow().phase());
    }
    @Test void generationChangeAfterAcknowledgementCannotInvalidateRetirementOfItsHistoricalReceipt() {
        for (var boundary : List.of(TransportPurchase.Phase.PAYING, TransportPurchase.Phase.SALE_RECEIPT)) {
            var journey = new Journey();
            for (int n = 0; n < 100 && journey.state.job().orElseThrow().purchase().filter(value -> value.phase() == boundary).isEmpty(); n++) journey.step();
            var before = journey.state.job().orElseThrow().purchase().orElseThrow(); assertEquals(boundary, before.phase());
            var old = journey.authority.current().orElseThrow(); long sequence = journey.authority.acceptedSequences().get(TRANSPORT) + 1;
            var release = new ResidentAuthorityChange.Release(journey.authority.owner(), new OwnerOperationId(TRANSPORT, OwnerOperationId.Kind.ACTIVITY_RELEASE, sequence), old.execution().generation(), old.execution());
            journey.authority = journey.authority.opened(release).checkpointed(new ResidentAuthorityChange.Checkpoint(release, ResidentAuthorityChange.Party.ACTIVITY, TRANSPORT))
                    .checkpointed(new ResidentAuthorityChange.Checkpoint(release, ResidentAuthorityChange.Party.PHYSICAL, BODY)).completed();
            var acquire = new ResidentAuthorityChange.Acquire(journey.authority.owner(), new OwnerOperationId(TRANSPORT, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, sequence + 1),
                    journey.authority.generation(), Optional.empty(), old.request().activity(), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
            journey.authority = journey.authority.opened(acquire).completed(); journey.finish();
            assertEquals(TransportPurchase.Phase.COMPLETE, journey.state.job().orElseThrow().purchase().orElseThrow().phase());
            assertTrue(journey.state.job().orElseThrow().grant(ACTOR).execution().generation() > old.execution().generation());
            assertEquals(old, journey.basis.source.cargo().retirements().get(TRANSPORT).permit().carrier());
            assertEquals(2, journey.basis.destination.resources().unclaimedQuantity(ACCOUNT, BUYER, FoodCatalog.BREAD));
        }
    }
}
