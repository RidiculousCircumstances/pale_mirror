package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.market.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static io.farfrontier.palemirror.frontier.v3.model.ownership.ResourceConsumptionStockTest.*;
import static io.farfrontier.palemirror.frontier.v3.model.ownership.TransportJourneyTest.HOME;
import static io.farfrontier.palemirror.frontier.v3.model.ownership.TransportJourneyTest.OTHER;
import static org.junit.jupiter.api.Assertions.*;

class ConditionalProcurementTest {
    @Test void roundedFreightUsesOneInvoiceForSelectionFundingAndTheFinalAgreement() {
        var lane = new TradeMarketPricing.Offer(new SubjectId("test:rounded-freight"), OTHER, HOME, HOME, "minecraft:coal", 5,
                new FixedScalar(1), new DeliveryCost(new FixedScalar(10), 0), false, 100, 0, 1000);
        var sourcing = lane.sourcing(0);
        assertTrue(sourcing.exactQuantity(), "organizer approval belongs to the whole captured lot");
        assertTrue(new ProductionPurchaseOptions.Lot(sourcing).exactQuantity());
        assertThrows(IllegalArgumentException.class, () -> new ProductionPurchaseOptions.Lot(sourcing, false));
        var tariff = sourcing.transport();
        assertEquals(16, 4 * sourcing.cashPerItem() + tariff.quote(4).cash());
        assertEquals(15, 5 * sourcing.cashPerItem() + tariff.quote(5).cash());
        var bought = tariff.funded(0, new LotTransportCost.Cost(0, 0), 5, 1, 15).orElseThrow();
        assertEquals(5, bought.added(), "a binary monotone search would reject the affordable five-unit lot after the unaffordable four");
        assertEquals(lane.invoice(5), 5 + bought.totalTransport().cash());
        assertEquals(5, ReplenishmentLot.choose(5, 15, 1, tariff));
        var allocation = new SourcingMarket(15, 0, Map.of(), List.of(sourcing)).allocate();
        assertEquals(3, allocation.purchase(lane.item(), 3, 100));
        assertEquals(2, allocation.purchase(lane.item(), 2, 100), "a prior rounded allocation can expand without extra money");
        assertEquals(15L, allocation.spending().get(lane.item()));
        var smaller = tariff.funded(0, new LotTransportCost.Cost(0, 0), 4, 1, 16).orElseThrow();
        assertEquals(4, smaller.added());
        var selected = new SourcingMarket.Selection(lane.reference().value(), lane.item(), 4, lane.invoice(4), 100,
                ProcurementSelection.Departure.READY, Optional.of(HOME));
        assertTrue(TradeMarketPricing.matchesSelection(lane, selected));
        var underfunded = new SourcingMarket.Selection(lane.reference().value(), lane.item(), 4, 14, 100,
                ProcurementSelection.Departure.READY, Optional.of(HOME));
        assertFalse(TradeMarketPricing.matchesSelection(lane, underfunded), "the old unrounded budget cannot consent to the actual per-unit invoice");
        var parcel = new TradeAgreement.Group(new CanonicalOwnerId(TransportJourneyTest.WORLD, CanonicalOwnerId.Kind.TRANSPORT, HOME),
                new SubjectId("test:rounded-mission"), List.of(new SubjectId("test:rounded-parcel")), OptionalLong.of(100));
        var agreement = new TradeAgreement(new SubjectId("test:rounded-agreement"),
                new CanonicalOwnerId(TransportJourneyTest.WORLD, CanonicalOwnerId.Kind.TRADE, OTHER), new GoodsTradeParty(OTHER, EconomicOwnerKind.SETTLEMENT_TREASURY),
                new CanonicalOwnerId(TransportJourneyTest.WORLD, CanonicalOwnerId.Kind.TRADE, HOME), new GoodsTradeParty(HOME, EconomicOwnerKind.SETTLEMENT_TREASURY),
                lane.item(), 4, new FixedScalar(4), new FixedScalar(10), 1, 1, 1000, parcel);
        var resized = lane.lot(4);
        assertFalse(new TradeMarketPricing.PurchaseConsent(resized, selected).covers(agreement, 1), "a resized lot needs its organizer's new consent");
        assertTrue(new TradeMarketPricing.PurchaseConsent(resized.organizationApproved(true), selected).covers(agreement, 1));
    }
    private static final String COAL = "minecraft:coal";
    private static TradeMarketPricing.Offer offer() {
        var intent = commitment();
        return new TradeMarketPricing.Offer(intent.justification(), OTHER, HOME, HOME, COAL, 4,
                new FixedScalar(10), new DeliveryCost(new FixedScalar(20), 100), false, 100, 0, 1000,
                ProcurementSelection.Departure.DEFERRED).preparing(intent, 100);
    }
    private static SupplyPlanner.Stock need(String item) {
        return new SupplyPlanner.Stock(0, 0, 0, 4, 0, 0, 100,
                new SupplyPolicy(1000, 1, 64, 100, 500, false));
    }
    @Test void conditionalOfferCannotBorrowTheReadySuppliersEarlierDateOrQuantity() {
        var conditional = new SourcingMarket.Selection("conditional", COAL, 8, 80, 10,
                ProcurementSelection.Departure.DEFERRED, Optional.of(HOME));
        var ready = new SourcingMarket.Selection("ready", COAL, 3, 30, 100,
                ProcurementSelection.Departure.READY, Optional.empty());
        var projection = SourcingMarket.readyArrivals(List.of(conditional, ready), Map.of(COAL, 3L));
        assertEquals(Map.of(COAL, List.of(new SupplyPlanner.Arrival(3, 100))), projection);
        var bake = new SupplyPlanner.Process("bake", "bread", 1, Map.of(COAL, 1), 0, Map.of(), 0, 1, 1, 3);
        var inventory = new ProductionChainAllocation(List.of(bake), Map.of(COAL, 0L, "bread", 0L),
                Map.of(), Map.of(), Map.of(), Map.of(COAL, 1L, "bread", 1L)).withArrivals(projection);
        assertEquals(0, inventory.allocate("bread", 3, 50, Set.of("bake")).quantity());
        assertEquals(3, inventory.allocate("bread", 3, 103, Set.of("bake")).quantity());
        assertEquals(Map.of(COAL, List.of(new SupplyPlanner.Arrival(3, 100))),
                SourcingMarket.readyArrivals(List.of(conditional, ready), Map.of(COAL, 10L)),
                "an unmatched aggregate never fabricates a second confirmed source");
    }
    @Test void buyerSelectionStartsOnePreparationWithoutInventingDeliveredGoodsAndWithdrawalReleasesOnlyTheHold() {
        var quote = offer(); var facts = Map.of(COAL, need(COAL)); var planner = new SupplyPlanner();
        var baseline = planner.plan(facts, List.of(), List.of());
        var quotes = TradeMarketPricing.sourcingOffers(baseline, OTHER, List.of(quote), 0, 1);
        var chosen = planner.assess(facts, List.of(), List.of(), new SourcingMarket(60, 0, Map.of(), quotes));
        assertEquals(1, chosen.sourcingSelections().size());
        var selected = chosen.sourcingSelections().getFirst();
        assertEquals(quote.reference().value(), selected.offer()); assertEquals(4, selected.quantity()); assertEquals(60, selected.cash());
        assertTrue(chosen.plan().preferredPurchaseQuantities().isEmpty());
        assertEquals(4, chosen.plan().require(COAL).purchase());
        assertTrue(chosen.plan().backedRecipes().isEmpty()); assertEquals(0, facts.get(COAL).incoming());
        assertTrue(TradeMarketPricing.selectedPreparation(HOME, List.of(quote), Map.of(), List.of(), 0, 1).isEmpty());
        var preparation = TradeMarketPricing.selectedPreparation(HOME, List.of(quote), Map.of(OTHER, chosen.sourcingSelections()), List.of(), 0, 1).orElseThrow();
        var held = plan(stock(6), 1, List.of(preparation.preparation().orElseThrow().consumption()));
        assertEquals(0, held.resources().unclaimedQuantity(ACCOUNT, HOME, FoodCatalog.BREAD));
        var released = plan(held, 2, List.of());
        assertEquals(6, released.resources().unclaimedQuantity(ACCOUNT, HOME, FoodCatalog.BREAD));
        assertEquals(6, released.resources().totalQuantity(HOME, FoodCatalog.BREAD));
        // The same preparation remains attributable when accumulated food makes
        // the quote READY, before an actual mission takes over its custody.
        var ready = new TradeMarketPricing.Offer(quote.reference(), OTHER, HOME, HOME, COAL, 4, quote.goods(), quote.delivery(),
                false, 100, 0, 1000).preparing(commitment(), 100);
        var readyChoice = planner.assess(facts, List.of(), List.of(), new SourcingMarket(60, 0, Map.of(), List.of(ready.sourcing(0))));
        assertEquals(4L, readyChoice.plan().preferredPurchaseQuantities().get(COAL));
        assertTrue(TradeMarketPricing.selectedPreparation(HOME, List.of(ready), Map.of(OTHER, readyChoice.sourcingSelections()), List.of(), 0, 1).isPresent());
    }
    @Test void foreignOrganizersCannotUseTheBuyersUnusedCashAsTheirNewApproval() {
        var original = offer();
        var cheaper = new TradeMarketPricing.Offer(original.reference(), original.buyer(), original.seller(), original.organizer(), original.item(),
                original.quantity(), new FixedScalar(9), original.delivery(), false, original.deliveryTicks(), original.atTick(), original.expires(),
                original.departure(), original.preparation(), original.requirements(), false);
        var selection = new SourcingMarket.Selection(original.reference().value(), COAL, 4, 60, 100,
                ProcurementSelection.Departure.DEFERRED, Optional.of(HOME));
        assertFalse(cheaper.purchasePriceCoveredBy(original), "a smaller seller invoice reduces the foreign organizer's income");
        assertTrue(TradeMarketPricing.selectedOperation(HOME, List.of(cheaper), Map.of(OTHER, List.of(selection)), List.of(), 0, 1).isEmpty());
    }
    @Test void movingSixFoodIntoAnIncompleteTwelveFoodHoldCannotCountItTwice() {
        var old = commitment();
        var twelve = new ResourceConsumptionCommitment(old.id(), old.justification(), old.consumer(), old.item(),
                12, old.sources(), old.executionPurpose());
        var before = stock(6);
        var advice = IndependentFoodSupply.read(Map.of(FoodCatalog.BREAD, 6L), before);
        var partial = plan(before, 1, List.of(twelve));
        assertEquals(0, partial.resources().unclaimedQuantity(ACCOUNT, HOME, FoodCatalog.BREAD));
        assertFalse(advice.supports(twelve), "a new receipt cannot be added to this earlier free capacity");
        assertFalse(IndependentFoodSupply.read(Map.of(FoodCatalog.BREAD, 0L), partial).supports(twelve));
        var complete = plan(stock(12), 1, List.of(twelve));
        assertTrue(IndependentFoodSupply.read(Map.of(FoodCatalog.BREAD, 0L), complete).supports(twelve),
                "a fully assigned portion remains supported without any free food");
    }
    @Test void twoReadyTripsCannotSimultaneouslyUseOneOrganizersFleet() {
        var coal = new TradeMarketPricing.Offer(new SubjectId("test:ready-coal"), OTHER, HOME, HOME, COAL, 4,
                new FixedScalar(1), new DeliveryCost(FixedScalar.ZERO, 0), false, 100, 0, 1000);
        var iron = new TradeMarketPricing.Offer(new SubjectId("test:ready-iron"), OTHER, HOME, HOME, "minecraft:iron_ingot", 4,
                new FixedScalar(1), new DeliveryCost(FixedScalar.ZERO, 0), false, 100, 0, 1000);
        var awaiting = coal.organizationApproved(false);
        assertEquals(ProcurementSelection.Departure.DEFERRED, awaiting.sourcing(0).departure(),
                "a physical ready quote is not an arrival until the independent organizer accepts the crew and cargo cost");
        assertEquals(ProcurementSelection.Departure.READY, awaiting.organizationApproved(true).sourcing(0).departure());
        var allocation = new SourcingMarket(100, 0, Map.of(), List.of(coal.sourcing(0), iron.sourcing(0))).allocate();
        assertEquals(4, allocation.purchase(COAL, 4, 100));
        assertEquals(0, allocation.purchase("minecraft:iron_ingot", 4, 100));
        assertEquals(1, allocation.selections().size());
        assertTrue(coal.withoutPreparation().requirements().consumption().isEmpty());
    }
    @Test void conditionalCapacityAndReadyPurchaseShareTheSameCashWithoutBackingTheConditionalMaterial() {
        var conditional = offer().sourcing(0);
        var competing = new SourcingMarket.Offer("test:other-trip", "minecraft:iron_ingot", 4, 1, 1, 100,
                LotTransportCost.fixed(4, 0, 0), ProcurementSelection.Departure.DEFERRED, Optional.of(HOME));
        var ready = new SourcingMarket.Offer("test:ready", "minecraft:wheat", 4, 10, 10, 100, 0);
        var facts = Map.of(COAL, need(COAL), "minecraft:iron_ingot", need("minecraft:iron_ingot"), "minecraft:wheat", need("minecraft:wheat"));
        var chosen = new SupplyPlanner().assess(facts, List.of(), List.of(), new SourcingMarket(100, 0, Map.of(), List.of(conditional, competing, ready)));
        assertEquals(1, chosen.sourcingSelections().stream().filter(value -> value.departure() == ProcurementSelection.Departure.DEFERRED).count());
        assertEquals(100, chosen.sourcingSelections().stream().mapToLong(SourcingMarket.Selection::cash).sum());
        assertEquals(Map.of("minecraft:wheat", 4L), chosen.plan().preferredPurchaseQuantities());
    }
}
