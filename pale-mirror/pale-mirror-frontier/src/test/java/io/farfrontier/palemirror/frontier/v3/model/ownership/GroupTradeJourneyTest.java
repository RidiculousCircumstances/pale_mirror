package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.expedition.*;
import io.farfrontier.palemirror.frontier.v3.model.group.UnitGroup;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner;
import io.farfrontier.palemirror.frontier.v3.persistence.*;
import java.util.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;

/** Connected stock/authority/commerce protocol with positive COLD arrival inputs.
 * These input ports isolate conservation/recovery; they do not prove native movement. */
class GroupTradeJourneyTest {
    static SettlementEconomyState economyWithPurchase(SettlementEconomyState economy, TradeAgreement deal, long cash) {
        var demand = new SupplyPlanner.Demand(deal.quantity(), 0, 0, Long.MAX_VALUE, Set.of(), Optional.empty());
        var supply = new SupplyPlanner.Plan(Map.of(deal.item(), demand), Map.of(), Map.of(deal.item(), cash),
                Map.of(deal.item(), (long) deal.quantity()), Map.of(), Optional.empty());
        var plan = new SettlementProductionPlan(economy.owner(), 1, Set.of(), Set.of(), List.of(), Map.of(), List.of(), supply, Map.of(), List.of());
        return new SettlementEconomyState(economy.owner(), 1, economy.permissions(), 0, 0, Optional.empty(), Optional.empty(), Optional.of(plan), 1);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2})
    void consentedTwoParcelMissionRestoresBetweenOwnersAndClosesGoodsMoneyAndParticipants(int receivingScenario) {
        boolean blockSecondReceipt = receivingScenario != 0;
        boolean alternateReceiver = receivingScenario == 2;
        var basis = new TradeJourneyTest.Journey(); var original = basis.offer; var actor = original.actor();
        // A previous paid transport expense exhausted this supplier's treasury.
        // The present buyer's funded sale must not require cash from its payee.
        var priorDispatcher = new CanonicalOwnerId(basis.finance.owner().world(), CanonicalOwnerId.Kind.TRANSPORT, original.agreement().seller().subject());
        long budget = TradeJourneyTest.BOOT.ruleset().expedition().replenishmentBudget().raw();
        if (budget == 0) throw new IllegalStateException("cashless fixture requires an enabled prior road expense");
        for (long sequence = 1; basis.finance.ledger().availableToReserve(priorDispatcher.subject()).raw() > 0; sequence++) {
            var amount = new FixedScalar(Math.min(budget, basis.finance.ledger().availableToReserve(priorDispatcher.subject()).raw()));
            var priorBill = new FinancialReservation(new SubjectId("reservation:prior-supplier-expense/" + sequence), priorDispatcher.subject(),
                    original.agreement().buyer().subject(), new SubjectId("trade:prior-supplier-expense/" + sequence), amount);
            basis.finance = FinanceOwnerCodec.snapshot(FinanceOwnerCodec.snapshot(basis.finance.apply(new FinanceChange.Hold(basis.finance.owner(),
                    new OwnerOperationId(priorDispatcher, OwnerOperationId.Kind.FINANCE_HOLD, sequence), priorBill))));
            basis.finance = FinanceOwnerCodec.snapshot(FinanceOwnerCodec.snapshot(basis.finance.apply(new FinanceChange.Settle(basis.finance.owner(),
                    new OwnerOperationId(priorDispatcher, OwnerOperationId.Kind.FINANCE_SETTLE, sequence), priorBill))));
        }
        assertEquals(FixedScalar.ZERO, basis.finance.ledger().require(priorDispatcher.subject()).balance());
        basis.buyer = basis.buyer.quoted(basis.buyer.participant().reviewed("REAL_NEED_GROUP", 1),
                List.of(new GoodsParticipantPolicy.Intent("minecraft:coal", GoodsTradeOrder.Side.BUY, 2, FixedScalar.whole(2))), 10000);
        var owner = new CanonicalOwnerId(original.agreement().buyer().world(), CanonicalOwnerId.Kind.TRANSPORT, original.agreement().buyer().subject());
        var acquire = new ResidentAuthorityChange.Acquire(basis.authority.owner(), new OwnerOperationId(owner, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.GROUP_MEMBER, original.id(), ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.GROUP_MEMBER).interruption()),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var authority = ResidentAuthorityState.vacant(acquire.target(), Map.of(owner, Set.of(ActorActivityKind.GROUP_MEMBER))).withInitialProfile(TradeJourneyTest.PERSON);
        var permits = new ArrayList<ResourceCargoPermit>(); var slots = new HashMap<SubjectId, ActorItemSlot>();
        for (int i = 0; i < 2; i++) {
            var id = new SubjectId("parcel:group-coal-" + i); var template = original.cargo();
            var permit = new ResourceCargoPermit(id, template.source(), template.destination(), new ResidentAuthorityState.Grant(acquire, acquire.successor()), template.sourceAccount(),
                    new SubjectId("custody:group-coal-" + i), new ClaimAllocation(new SubjectId("claim:group-coal-" + i), original.id(), template.source().subject(), "minecraft:coal", 1,
                        Map.of(TradeJourneyTest.LOT, 1), ClaimPurpose.GOODS_TRADE), template.pickup(), template.receiving(), Map.of(TradeJourneyTest.LOT, new SubjectId("lot:group-coal-" + i)));
            permits.add(permit); slots.put(id, new ActorItemSlot.Pocket(i));
        }
        var group = new UnitGroup(new SubjectId("group:coal"), new UnitGroup.Mission(UnitGroup.MissionKind.TRANSPORT, original.id()),
                List.of(new UnitGroup.Member(actor, UnitGroup.Role.CARRIER, ActorActivityKind.GROUP_MEMBER, original.id())), UnitGroup.Formation.COLUMN, UnitGroup.Phase.READY, 1, 0, Optional.empty());
        var forecast = new ExpeditionProvisioning.Plan("minecraft:bread", 100, Map.of(actor, new ExpeditionProvisioning.PersonalSupply(actor, 0, 0)), 0, 2,
                ExpeditionProvisioning.Transport.WALKING, ExpeditionProvisioning.Refusal.NONE);
        var proposal = new TransportJob(original.id(), original.agreement().buyer(), original.agreement().id(), TransportOrganization.Itinerary.DESTINATION_COLLECTION, group,
                Map.of(actor, acquire), Map.of(), Optional.empty(), original.returnTo(), original.cargo().pickup().station(), original.cargo().receiving().station(), forecast, List.of(), permits,
                slots, TransportJob.Phase.ADMITTING, 0, 1);
        var deal = original.agreement();
        deal = new TradeAgreement(deal.id(), deal.buyer(), deal.buyingParty(), deal.seller(), deal.sellingParty(), deal.item(), deal.quantity(), deal.unitPrice(), deal.transportCost(),
                deal.sequence(), deal.quotedAt(), deal.expiresAt(), new TradeAgreement.Group(owner, proposal.id(), permits.stream().map(ResourceCargoPermit::delivery).toList(), OptionalLong.of(50)));
        var offer = new GroupTradeJob(deal, proposal, GroupTradeJob.Phase.RESERVING_TRANSPORT, 0, 1, 1);
        var transport = TransportOwnerState.fresh(owner, Set.of(actor), Map.of());
        var economy = SettlementEconomyState.fresh(new CanonicalOwnerId(owner.world(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, owner.subject()),
                new ResidentWorkPermissions(Map.of(ResidentWorkKind.LOGISTICS, Set.of(actor))));
        var opening = basis.finance.ledger().require(deal.buyer().subject()).balance(); int tick = 1;
        assertTrue(opening.compareTo(deal.price()) > 0);
        var lane = new TradeMarketPricing.Offer(new SubjectId("trade:selected-coal-lane"), deal.buyer().subject(), deal.seller().subject(),
                owner.subject(), deal.item(), deal.quantity(), deal.unitPrice(),
                new io.farfrontier.palemirror.frontier.v3.model.market.DeliveryCost(FixedScalar.ZERO, 0), true, 50, 1, 10000);
        var selection = new io.farfrontier.palemirror.frontier.v3.model.supply.SourcingMarket.Selection(lane.reference().value(), deal.item(),
                deal.quantity(), deal.price().raw(), 50, io.farfrontier.palemirror.frontier.v3.model.market.ProcurementSelection.Departure.READY, Optional.of(owner.subject()));
        var consent = Optional.of(new TradeMarketPricing.PurchaseConsent(lane, selection));
        // The indicative price is not a second veto on the exact selected lot.
        basis.buyer = basis.buyer.quoted(basis.buyer.participant(),
                List.of(new GoodsParticipantPolicy.Intent(deal.item(), GoodsTradeOrder.Side.BUY, deal.quantity(), new FixedScalar(1))), 10000);
        var underfunded = economyWithPurchase(economy, deal, deal.price().raw() - 1);
        assertTrue(GroupTradeReview.review(basis.buyer, new GroupTradeReview.Input(transport, basis.finance, basis.seller,
                basis.destination, economy, underfunded, Optional.of(offer), Optional.empty(), Optional.empty(), false, tick, consent)).isEmpty());
        var buyingEconomy = economyWithPurchase(economy, deal, deal.price().raw());
        assertTrue(GroupTradeReview.review(basis.buyer, new GroupTradeReview.Input(transport, basis.finance, basis.seller,
                basis.destination, economy, buyingEconomy, Optional.of(offer), Optional.empty(), Optional.empty(), false, tick, Optional.empty())).isEmpty(),
                "aggregate item funding alone is not consent to this seller and lane");
        var other = new io.farfrontier.palemirror.frontier.v3.model.supply.SourcingMarket.Selection("trade:another-lane", selection.item(),
                selection.quantity(), selection.cash(), selection.deliveryTicks(), selection.departure(), selection.preparationGroup());
        assertFalse(new TradeMarketPricing.PurchaseConsent(lane, other).covers(deal, tick), "another funded route cannot authorize this one");
        var smaller = new TradeAgreement(deal.id(), deal.buyer(), deal.buyingParty(), deal.seller(), deal.sellingParty(), deal.item(),
                deal.quantity() - 1, deal.unitPrice(), deal.transportCost(), deal.sequence(), deal.quotedAt(), deal.expiresAt(), deal.delivery());
        assertFalse(consent.orElseThrow().covers(smaller, tick), "fixed trip cost makes consent to a larger lot insufficient for a smaller shipment");
        assertFalse(consent.orElseThrow().covers(deal, lane.expires()), "an old selection cannot revive an expired offer");
        var withdrawn = basis.buyer.quoted(basis.buyer.participant(), List.of(), 10000);
        assertTrue(GroupTradeReview.review(withdrawn, new GroupTradeReview.Input(transport, basis.finance, basis.seller,
                basis.destination, economy, buyingEconomy, Optional.of(offer), Optional.empty(), Optional.empty(), false, tick, consent)).isEmpty(),
                "exact portfolio consent cannot revive withdrawn buyer interest");
        boolean requoted = false;
        int blockedReceipts = 0;
        var overflow = new SubjectId("container:overflow");
        boolean retargetedRemainder = false;
        for (; tick < 240 && (basis.buyer.group().isPresent() || basis.buyer.sequence() == 0); tick++) {
            boolean openingPurchase = basis.buyer.sequence() == 0;
            var input = new GroupTradeReview.Input(transport, basis.finance, basis.seller, basis.destination, economy,
                    openingPurchase ? buyingEconomy : economy, openingPurchase ? Optional.of(offer) : Optional.empty(),
                    Optional.empty(), Optional.empty(), false, tick, consent);
            var decision = GroupTradeReview.review(basis.buyer, input);
            if (decision.isPresent()) basis.buyer = TradeOwnerCodec.event(TradeOwnerCodec.event(decision.orElseThrow())).apply(basis.buyer);
            basis.buyer = TradeOwnerCodec.snapshot(TradeOwnerCodec.snapshot(basis.buyer));
            if (basis.buyer.money().isPresent()) basis.finance = FinanceOwnerCodec.snapshot(FinanceOwnerCodec.snapshot(basis.finance.apply(basis.buyer.money().orElseThrow())));
            if (basis.buyer.counterparty().isPresent()) basis.seller = basis.seller.sale(basis.buyer.counterparty().orElseThrow());
            var purchase = basis.buyer.group().orElse(null); if (purchase == null) continue;
            if (purchase.phase() == GroupTradeJob.Phase.RESERVING_TRANSPORT && transport.job().isEmpty()) {
                transport = transport.admit(proposal, deal.sequence()); authority = authority.opened(acquire).completed();
            }
            if (purchase.phase() == GroupTradeJob.Phase.DISPATCHING && transport.job().filter(value -> value.phase() == TransportJob.Phase.WAITING_FUNDING).isPresent())
                transport = transport.approve(new TransportAdmission(proposal, deal, basis.finance, basis.seller));
            if (purchase.phase() == GroupTradeJob.Phase.CLEARING && transport.job()
                    .filter(value -> value.phase() == TransportJob.Phase.COMPLETE || value.phase() == TransportJob.Phase.LOST).isPresent()) {
                transport = transport.acknowledged(deal.id()); continue;
            }
            if (purchase.phase() == GroupTradeJob.Phase.PAYING) assertTrue(basis.buyer.incoming().isEmpty());
            if (transport.job().isEmpty()) continue;
            var mission = transport.job().orElseThrow(); var stocks = Map.of(basis.source.owner(), basis.source, basis.destination.owner(), basis.destination);
            if (purchase.phase() == GroupTradeJob.Phase.WAITING && mission.phase() == TransportJob.Phase.TO_SOURCE) {
                var expected = basis.buyer.shipment(Optional.of(mission), basis.destination, tick);
                assertEquals((long) deal.quantity(), expected.quantities().get(deal.item()));
                assertEquals(OptionalLong.of(deal.quotedAt() + 50), expected.expectedAt());
                assertTrue(basis.buyer.shipment(Optional.of(mission.phase(TransportJob.Phase.CANCELLING)), basis.destination, tick).quantities().isEmpty());
                assertTrue(basis.buyer.shipment(Optional.empty(), basis.destination, tick).quantities().isEmpty());
                var delayed = basis.buyer.shipment(Optional.of(mission), basis.destination, Long.MAX_VALUE);
                assertEquals(expected.quantities(), delayed.quantities());
                assertTrue(delayed.expectedAt().isEmpty());
            }
            var at = mission.target(actor).orElse(mission.home());
            if (mission.phase() == TransportJob.Phase.TAKE || mission.phase() == TransportJob.Phase.EXPORTING || mission.phase() == TransportJob.Phase.IMPORTING
                    || mission.phase() == TransportJob.Phase.ACKNOWLEDGING) at = mission.source();
            if ((mission.phase() == TransportJob.Phase.PLACE || mission.phase() == TransportJob.Phase.RECEIPT) && mission.item() < mission.cargo().size())
                at = mission.cargo().get(mission.item()).receiving().station();
            var physical = TradeJourneyTest.BODY;
            var body = new ActorBodyOwnerState(new ActorBodyState(physical, ActorLocation.standingOn(at, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty()), Optional.empty());
            var coldActor = new ResourceStockColdChange.Actor(body, new ActorBodyTravel.Vacancy(physical, ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0));
            var members = Map.of(actor, new TransportReview.Member(authority, body, Optional.empty(), Optional.of(coldActor)));
            var read = new TransportReview.Input(members, stocks, Optional.empty(), TransportReview.Inventory.waiting(), Optional.empty(), tick);
            var journey = Optional.<UnitGroup.Journey>empty();
            // The crew cannot find a return route until the seller is paid.
            // Forward delivery still has to reach the exact warehouse receipt.
            boolean sellerPaid = basis.finance.ledger().require(deal.seller().subject()).turnover().received().raw() > 0;
            if (mission.travelling() && mission.group().journey().isEmpty()
                    && (mission.phase() != TransportJob.Phase.RETURNING || sellerPaid)) {
                var target = TransportReview.target(mission); journey = Optional.of(new UnitGroup.Journey(target, List.of(target), 0, Map.of(actor, target)));
            }
            var inventory = TransportReview.Inventory.waiting();
            if (transport.resource().orElse(null) instanceof ResourceStockChange.Borrow borrow && stocks.get(borrow.target()).accepted(borrow)) {
                var order = TransportReview.order(mission, read); var stock = stocks.get(borrow.target()); var source = stock.sources().containers().get(order.containerEndpoint().containerId());
                var capacity = order.direction() == ActorContainerItemOrder.Direction.PLACE ? Optional.of(new ColdContainerCapacity(
                        new CanonicalOwnerId(owner.world(), CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, stock.owner().subject()), source, ContainerCompartmentLayout.stock(2), Set.of()))
                        : Optional.<ColdContainerCapacity>empty();
                var transfer = new ResourceStockColdChange.Transfer(stock.owner(), new OwnerOperationId(owner, OwnerOperationId.Kind.RESOURCE_TRANSFER,
                        stock.operationSequences().getOrDefault(new ResourceStockState.Requester(owner, OwnerOperationId.Kind.RESOURCE_TRANSFER), 0L) + 1), borrow, coldActor, order, source, capacity);
                if (blockSecondReceipt && mission.phase() == TransportJob.Phase.PLACE && mission.item() == 1 && blockedReceipts < 2) {
                    var completed = stock.cargo().entry(owner, mission.cargo().getFirst().delivery());
                    var remainder = stock.cargo().entry(owner, mission.cargo().get(1).delivery());
                    assertEquals(ResourceCargoState.Phase.FINISHED, completed.phase());
                    assertEquals(ResourceCargoState.Phase.IMPORTED, remainder.phase());
                    assertEquals(remainder.parcel().orElseThrow().account().lotQuantities(),
                            stock.resources().accounts().get(remainder.permit().cargoAccount()).lotQuantities(),
                            "the first receipt cannot take custody of the second parcel");
                    assertEquals(FixedScalar.ZERO, basis.finance.ledger().require(deal.seller().subject()).balance(),
                            "a blocked partial shipment cannot be settled as the full sale");
                    assertTrue(basis.finance.ledger().reservations().containsKey(deal.funds().id()));
                    inventory = new TransportReview.Inventory(Optional.empty(), Optional.empty(), Optional.empty(), true);
                    blockedReceipts++;
                } else {
                    inventory = new TransportReview.Inventory(Optional.empty(), Optional.empty(), Optional.of(transfer), false);
                }
            }
            Optional<ShipmentEndpoint> replacement = Optional.empty();
            if (alternateReceiver && blockedReceipts == 2 && mission.phase() == TransportJob.Phase.PLACE && mission.item() == 1) {
                var retained = mission.cargo().get(1);
                if (retained.receiving().containerId().equals(overflow)) {
                    retargetedRemainder = true;
                    assertEquals(TradeJourneyTest.RECEIVER, mission.cargo().getFirst().receiving().containerId());
                    assertEquals(permits.get(1).delivery(), retained.delivery());
                    assertEquals(permits.get(1).cargoAccount(), retained.cargoAccount());
                    assertEquals(permits.get(1).claim(), retained.claim());
                } else if (transport.resource().isEmpty()) {
                    var station = new SurfaceAnchor(mission.destination().support().offset(1, 0, 0));
                    replacement = Optional.of(new ShipmentEndpoint.Storage(deal.buyer().subject(), overflow, station, Optional.empty(), station));
                }
            }
            var next = TransportReview.review(transport, new TransportReview.Input(members, stocks, journey, inventory, Optional.empty(), tick,
                    Optional.empty(), replacement));
            if (next.isPresent()) transport = TransportOwnerCodec.event(TransportOwnerCodec.event(next.orElseThrow())).apply(transport);
            transport = TransportOwnerCodec.snapshot(TransportOwnerCodec.snapshot(transport));
            if (transport.resource().isPresent()) {
                var request = transport.resource().orElseThrow();
                if (request.target().equals(basis.source.owner())) basis.source = basis.source.apply(ResourceStockCodec.event(ResourceStockCodec.event(request)));
                else basis.destination = basis.destination.apply(ResourceStockCodec.event(ResourceStockCodec.event(request)));
            }
            if (!requoted && basis.finance.ledger().reservations().containsKey(deal.funds().id()) && !basis.source.resources().claims().isEmpty()) {
                assertEquals(deal, basis.seller.sales().get(deal.buyer()).agreement());
                var committed = basis.buyer.group(); var sales = basis.seller.sales();
                basis.buyer = TradeOwnerCodec.snapshot(TradeOwnerCodec.snapshot(basis.buyer.quoted(basis.buyer.participant(), List.of(), 20000)));
                basis.seller = TradeOwnerCodec.snapshot(TradeOwnerCodec.snapshot(basis.seller.quoted(basis.seller.participant(),
                        List.of(new GoodsParticipantPolicy.Intent(deal.item(), GoodsTradeOrder.Side.SELL, 1, FixedScalar.whole(100))), 20000)));
                assertEquals(committed, basis.buyer.group(), "withdrawn public interest cannot rewrite an admitted agreement");
                assertEquals(sales, basis.seller.sales(), "a new public ask cannot erase the accepted seller obligation");
                requoted = true;
            }
            var release = transport.job().orElseThrow().releases().get(actor);
            if (release != null && !authority.lastCompleted().equals(Optional.of(release))) authority = authority.opened(release)
                    .checkpointed(new ResidentAuthorityChange.Checkpoint(release, ResidentAuthorityChange.Party.ACTIVITY, owner))
                    .checkpointed(new ResidentAuthorityChange.Checkpoint(release, ResidentAuthorityChange.Party.PHYSICAL, physical)).completed();
        }
        assertTrue(requoted, "requote must happen after real finance, seller and resource commitments");
        assertEquals(blockSecondReceipt ? 2 : 0, blockedReceipts, "exercise the unavailable receiving continuation after the first receipt");
        assertTrue(tick < 240, () -> basis.buyer.toString()); assertTrue(basis.buyer.group().isEmpty()); assertTrue(transport.job().isEmpty());
        assertEquals(opening.minus(deal.price()), basis.finance.ledger().require(deal.buyer().subject()).balance()); assertTrue(basis.finance.ledger().reservations().isEmpty());
        assertEquals(deal.price(), basis.finance.ledger().require(deal.seller().subject()).balance(), "a cashless supplier receives only the actual accepted sale");
        assertEquals(2, basis.destination.resources().totalQuantity(deal.buyer().subject(), "minecraft:coal"));
        assertEquals(alternateReceiver, retargetedRemainder);
        if (alternateReceiver) {
            var firstAccount = basis.destination.resources().accounts().get(ContainerResourceAccounts.id(new ResourceCustody.Container(TradeJourneyTest.RECEIVER)));
            var overflowAccount = basis.destination.resources().accounts().get(ContainerResourceAccounts.id(new ResourceCustody.Container(overflow)));
            assertEquals(Map.of(new SubjectId("lot:group-coal-0"), 1), firstAccount.lotQuantities());
            assertEquals(Map.of(new SubjectId("lot:group-coal-1"), 1), overflowAccount.lotQuantities());
        }
        assertEquals(4, basis.source.resources().totalQuantity(deal.seller().subject(), "minecraft:coal"));
        assertTrue(basis.source.resources().claims().isEmpty()); assertTrue(basis.destination.resources().claims().isEmpty());
        assertTrue(authority.current().isEmpty()); assertTrue(authority.continuations().isEmpty());
        var terminal = transport; assertThrows(IllegalArgumentException.class, () -> terminal.admit(proposal, 1));
    }
}
