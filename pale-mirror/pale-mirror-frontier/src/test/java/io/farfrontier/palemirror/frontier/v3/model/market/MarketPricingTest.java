package io.farfrontier.palemirror.frontier.v3.model.market;

import io.farfrontier.palemirror.frontier.v3.api.*;
import org.junit.jupiter.api.Test;
import io.farfrontier.palemirror.frontier.v3.model.ownership.TradeMarketPricing;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class MarketPricingTest {
    @Test void twoExportersCannotCommitTheSameBuyersLastFreightPayment() {
        var buyer = new SubjectId("settlement:importer");
        var oak = new SubjectId("settlement:forest");
        var wheat = new SubjectId("settlement:farms");
        var freight = new DeliveryCost(new FixedScalar(5), 0);
        var timber = new TradeMarketPricing.Offer(new SubjectId("quote:timber"), buyer, oak, oak, "timber",
                3, new FixedScalar(10), freight, false, 1, 0, 100);
        var grain = new TradeMarketPricing.Offer(new SubjectId("quote:grain"), buyer, wheat, wheat, "grain",
                3, new FixedScalar(10), freight, false, 1, 0, 100);
        var limit = new FixedScalar(20);
        var a = new TradeMarketPricing.ProspectiveExport(timber, limit, 50, 50);
        var b = new TradeMarketPricing.ProspectiveExport(grain, limit, 50, 5);
        var selected = TradeMarketPricing.preferredProspective(List.of(a, b), 0, 0);
        assertEquals(List.of("grain"), selected.stream().map(q -> q.lane().item()).toList());
        assertEquals(36, selected.getFirst().budgetCost(3));
        var nearDeadline = TradeMarketPricing.preferredProspective(List.of(a, b), 0, 4);
        assertEquals(List.of("timber"), nearDeadline.stream().map(q -> q.lane().item()).toList(),
                "a cargo that cannot be produced before departure must release the shared budget");
    }

    @Test void priceAdviceUsesTimelinessRecoveryRateAndDeliberateWaitFromActualBuyerSelection() {
        var slow = new SellerPriceDiscovery.Offer(new SubjectId("seller:slow"), 10, FixedScalar.ONE,
                FixedScalar.ZERO, FixedScalar.ZERO, 200, 0, 1, ProcurementSelection.Departure.READY);
        var timely = new SellerPriceDiscovery.Demand(new SubjectId("buyer:timed"), 10, FixedScalar.whole(100), FixedScalar.whole(10),
                FixedScalar.ZERO, List.of(slow), FixedScalar.ZERO, 1, FixedScalar.ZERO, 100, 50, 0, 0, ProcurementSelection.Departure.READY);
        assertEquals(10, SellerPriceDiscovery.sold(FixedScalar.whole(5).raw(), 10, market(timely)),
                "a cheap late offer cannot make a timely offer appear unsaleable");
        var late = new SellerPriceDiscovery.Demand(timely.buyer(), 10, timely.budget(), timely.landedLimit(), FixedScalar.ZERO,
                List.of(slow), FixedScalar.ZERO, 1, FixedScalar.ZERO, 0, 100, 0, 0, ProcurementSelection.Departure.READY);
        assertEquals(10, SellerPriceDiscovery.sold(FixedScalar.whole(5).raw(), 10, market(late)), "late recovery rate precedes price");
        var wait = new SellerPriceDiscovery.Offer(slow.seller(), 10, FixedScalar.ONE, FixedScalar.ZERO, FixedScalar.ZERO,
                50, 0, 1, ProcurementSelection.Departure.DEFERRED);
        var waiting = new SellerPriceDiscovery.Demand(timely.buyer(), 10, timely.budget(), timely.landedLimit(), FixedScalar.ZERO,
                List.of(wait), FixedScalar.ZERO, 1, FixedScalar.ZERO, 100, 50, 0, 0, ProcurementSelection.Departure.READY);
        assertEquals(0, SellerPriceDiscovery.sold(FixedScalar.whole(5).raw(), 10, market(waiting)), "preferred waiting remains an alternative");
    }
    @Test void operatingRecoveryFinancesAWholeShortfallWithAnEconomicalExistingStockLot() {
        var buyer = new SellerPriceDiscovery.Demand(new SubjectId("buyer:83"), 83, FixedScalar.whole(300), FixedScalar.whole(3),
                FixedScalar.ZERO, List.of(), FixedScalar.whole(104));
        assertEquals(0, SellerPriceDiscovery.sold(new FixedScalar(1_500_000).raw(), 64, market(buyer)));
        assertEquals(83, SellerPriceDiscovery.sold(new FixedScalar(1_500_000).raw(), 83, market(buyer)));
        var context = new MarketPricePolicy.Context(FixedScalar.ZERO, Optional.empty(), 0, market(buyer), Optional.empty(),
                Optional.of(new ResourceEconomicValue(FixedScalar.whole(2), FixedScalar.whole(3))), FixedScalar.whole(100).raw());
        var quote = new MarketPricePolicy().review(FixedScalar.whole(2), FixedScalar.whole(3), FixedScalar.whole(2), 83,
                Optional.empty(), Optional.empty(), 0, MarketPricingRules.adaptive(), context);
        assertEquals(StockSalePlan.Kind.OPERATING_RECOVERY, quote.salePlan().kind());
        assertTrue(quote.salePlan().quantityLimit() > 64 && quote.salePlan().quantityLimit() <= 83);
        assertTrue(quote.ask().multiply(quote.salePlan().quantityLimit()).raw() >= context.recoveryCash());
        assertTrue(quote.ask().compareTo(FixedScalar.whole(2)) < 0);
        assertEquals(FixedScalar.whole(2), SellerPriceDiscovery.ask(FixedScalar.whole(2), 83, market(buyer), FixedScalar.whole(2)),
                "a stock recovery sale does not lower new production's retained-value gate");
        var poor = new SellerPriceDiscovery.Demand(buyer.buyer(), 83, FixedScalar.whole(10), FixedScalar.whole(3), FixedScalar.ZERO, List.of());
        assertTrue(SellerRecoveryPricing.select(FixedScalar.whole(2), 83, market(poor), FixedScalar.whole(100).raw()).isEmpty(),
                "pennies unable to finance the declared cycle do not authorize liquidation");
    }
    @Test void fixedFreightUsesCandidateAffordableLotRatherThanUnfundedDesiredQuantity() {
        assertEquals(4, FundedCargoLot.quantity(64, 2, 6, 14));
        assertEquals(0, FundedCargoLot.quantity(64, 2, 6, 6));
        var buyer = new SellerPriceDiscovery.Demand(new SubjectId("buyer:funded"), 64,
                new FixedScalar(14), new FixedScalar(4), FixedScalar.ZERO, List.of(), new FixedScalar(6));
        var ask = SellerPriceDiscovery.ask(new FixedScalar(2), 64, market(buyer));
        int count = FundedCargoLot.quantity(64, ask.raw(), 6, 14);
        assertTrue(count > 0);
        assertTrue(ask.raw() + Math.ceilDiv(6L, count) <= 4);
        assertTrue((long) count * ask.raw() + 6 <= 14);
        var rival = new SellerPriceDiscovery.Offer(new SubjectId("seller:rival"), 10, FixedScalar.whole(3));
        var competed = new SellerPriceDiscovery.Demand(new SubjectId("buyer:competed"), 10,
                FixedScalar.whole(100), FixedScalar.whole(10), FixedScalar.ZERO, List.of(rival), FixedScalar.whole(6));
        assertEquals(new FixedScalar(2_399_999), SellerPriceDiscovery.ask(FixedScalar.whole(9), 10, market(competed)),
                "competition includes fixed freight at the selected lot, not an arbitrary liquidation floor");
    }
    @Test void recurringProductionValuesRetentionAndDoesNotLiquidateWithoutGain() {
        var cost = new FixedScalar(1_340_000);
        var rival = new SellerPriceDiscovery.Offer(new SubjectId("seller:rival"), 8, new FixedScalar(400));
        var demand = new SellerPriceDiscovery.Demand(new SubjectId("buyer:one"), 2, FixedScalar.whole(10),
                FixedScalar.whole(2), FixedScalar.ZERO, List.of(rival));
        assertEquals(cost, SellerPriceDiscovery.ask(new FixedScalar(398), 8, market(demand), cost),
                "a tiny rival liquidation is not authority to discard recurring production value");
        var atCost = new SellerPriceDiscovery.Demand(demand.buyer(), 2, FixedScalar.whole(10), cost, FixedScalar.ZERO, List.of());
        assertEquals(FixedScalar.whole(20), SellerPriceDiscovery.ask(FixedScalar.whole(20), 8, market(atCost), cost),
                "without additional benefit retaining useful stock is an admissible choice");
        var cheapHistory = new FixedScalar(2420);
        var context = new MarketPricePolicy.Context(FixedScalar.ZERO, Optional.empty(), 1000, market(atCost), Optional.empty(),
                Optional.of(new ResourceEconomicValue(cost, FixedScalar.whole(3))));
        var quote = new MarketPricePolicy().review(FixedScalar.whole(20), FixedScalar.whole(20), cheapHistory,
                8, Optional.empty(), Optional.empty(), 0, MarketPricingRules.adaptive(), context);
        assertEquals(FixedScalar.whole(3), quote.bid());
        assertEquals(cheapHistory, quote.reference(), "economic value must not fabricate completed sale history");
    }
    @Test void ingredientAndFuelValueComesFromOutputMinusOtherInputsAndLabour() {
        var recipe = new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Process("recipe", "food", 1,
                Map.of("grain", 3), 80, Map.of("fuel", 1600L), 0, 0, 40, 64, 20);
        var prices = Map.of("food", 4_000_000L, "grain", 1_000_000L, "fuel", 1_000_000L);
        assertEquals(16_000_000, ProductionInputValue.assess("fuel", List.of(recipe), prices, 10000));
        assertEquals(1_250_000, ProductionInputValue.assess("grain", List.of(recipe), prices, 10000));
        assertEquals(0, ProductionInputValue.assess("unused", List.of(recipe), prices, 10000));
        var loss = Map.of("food", 2_000_000L, "grain", 1_000_000L, "fuel", 1_000_000L);
        assertEquals(0, ProductionInputValue.assess("fuel", List.of(recipe), loss, 10000));
    }
    @Test void purchaseConsentUsesFullTargetWithDeliveryAndAlternativeWithoutPercentageSteps() {
        var policy = new MarketPricePolicy(); var rules = MarketPricingRules.adaptive();
        var reference = new FixedScalar(16000);
        var previous = new MarketPricePolicy.Quote(reference, new FixedScalar(32000), reference, 0, 0, Optional.empty(), StockSalePlan.retained());
        var acquisition = new AcquisitionQuote(new FixedScalar(13600), new FixedScalar(23507));
        var context = new MarketPricePolicy.Context(FixedScalar.ZERO, Optional.empty(), 1000,
                SellerPriceDiscovery.Market.empty(), Optional.of(acquisition));
        var quote = policy.review(reference, reference, reference, 0, Optional.empty(), Optional.of(previous), rules.reviewTicks(), rules, context);
        assertEquals(new FixedScalar(32000).plus(acquisition.delivery()), quote.bid());
        assertEquals(reference, quote.reference()); assertEquals(reference, quote.ask());
        var ceiling = new FixedScalar(30000);
        var alternative = new MarketPricePolicy.Context(FixedScalar.ZERO, Optional.of(ceiling), 1000,
                SellerPriceDiscovery.Market.empty(), Optional.of(acquisition));
        assertEquals(ceiling, policy.review(reference, reference, reference, 0, Optional.empty(), Optional.of(previous),
                rules.reviewTicks(), rules, alternative).bid());
        var excessiveAsk = new MarketPricePolicy.Context(FixedScalar.ZERO, Optional.empty(), 1000,
                SellerPriceDiscovery.Market.empty(), Optional.of(new AcquisitionQuote(FixedScalar.whole(10), acquisition.delivery())));
        assertEquals(quote.bid(), policy.review(reference, reference, reference, 0, Optional.empty(), Optional.of(previous),
                rules.reviewTicks(), rules, excessiveAsk).bid(), "an arbitrary supplier ask is not buyer willingness");
    }
    @Test void calculatedAskCanRiseOrFallImmediatelyWithoutAMaterialFloorForExistingStock() {
        var policy = new MarketPricePolicy(); var rules = MarketPricingRules.adaptive();
        var quote = policy.review(FixedScalar.whole(20), FixedScalar.whole(30), FixedScalar.whole(20), 10,
                Optional.empty(), Optional.empty(), 0, rules);
        var context = new MarketPricePolicy.Context(FixedScalar.whole(19), Optional.empty(), 0,
                market(demand(1, 10, 100, 1)), Optional.empty());
        quote = policy.review(FixedScalar.whole(20), FixedScalar.whole(30), FixedScalar.whole(20), 10,
                Optional.empty(), Optional.of(quote), 2400, rules, context);
        assertEquals(FixedScalar.ONE, quote.ask());
        var increased = new MarketPricePolicy.Context(FixedScalar.ZERO, Optional.empty(), 0,
                market(demand(1, 10, 100, 6)), Optional.empty());
        quote = policy.review(FixedScalar.whole(20), FixedScalar.whole(30), FixedScalar.whole(20), 10,
                Optional.empty(), Optional.of(quote), 4800, rules, increased);
        assertEquals(FixedScalar.whole(6), quote.ask());
        assertTrue(quote.lastSale().isEmpty(), "a quote is not a completed sale");
    }
    @Test void priceChoosesQuantityAndCompetitionRatherThanTheHighestBid() {
        var market = market(demand(1, 1, 10, 10), demand(2, 100, 200, 2));
        assertEquals(FixedScalar.whole(2), SellerPriceDiscovery.ask(FixedScalar.ONE, 101, market));
        var competitor = new SellerPriceDiscovery.Offer(new SubjectId("settlement:rival"), 100, FixedScalar.whole(3));
        var buyer = new SellerPriceDiscovery.Demand(new SubjectId("settlement:1"), 10, FixedScalar.whole(100),
                FixedScalar.whole(10), FixedScalar.ONE, List.of(competitor));
        assertEquals(new FixedScalar(1_999_999), SellerPriceDiscovery.ask(FixedScalar.whole(9), 10, market(buyer)),
                "goods price competes against landed cost, not against the buyer ceiling alone");
        assertEquals(FixedScalar.whole(10), SellerPriceDiscovery.ask(FixedScalar.ONE, 10, market(demand(1, 10, 100, 10))),
                "without extra volume, a lower price only reduces proceeds");
    }
    @Test void emptyInterestCompletedReceiptsAndElapsedTimeDoNotManufactureDiscountsOrMarkups() {
        var policy = new MarketPricePolicy(); var rules = MarketPricingRules.adaptive();
        var quote = policy.review(FixedScalar.whole(2), FixedScalar.whole(3), FixedScalar.whole(2), 64,
                Optional.empty(), Optional.empty(), 0, rules);
        for (long tick = 2400; tick <= 96000; tick += 2400)
            quote = policy.review(FixedScalar.whole(2), FixedScalar.whole(3), FixedScalar.whole(2), 128,
                    Optional.of(new SubjectId("receipt:sold")), Optional.of(quote), tick, rules);
        assertEquals(FixedScalar.whole(2), quote.ask());
        assertEquals(quote, policy.review(FixedScalar.whole(2), FixedScalar.whole(3), FixedScalar.whole(8), 128,
                quote.lastSale(), Optional.of(quote), 96001, rules));
    }
    @Test void budgetStockAndAlternativeWarehouseIdentityAreFinite() {
        assertEquals(new FixedScalar(30_000), SellerPriceDiscovery.ask(FixedScalar.ONE, 100, market(demand(1, 100, 3, 10))),
                "the same funded proceeds should move the released surplus rather than just one item");
        var same = demand(1, 100, 3, 10);
        assertThrows(IllegalArgumentException.class, () -> market(same, same));
        assertEquals(FixedScalar.whole(10), SellerPriceDiscovery.ask(FixedScalar.ONE, 1, market(demand(1, 100, 100, 10))));
        assertEquals(FixedScalar.ONE, SellerPriceDiscovery.ask(FixedScalar.ONE, 0, market(demand(1, 100, 100, 10))));
    }
    @Test void releasedSurplusFundsAWholeShipmentDespiteIndivisibleUnitQuoteRounding() {
        var buyer = demand(1, 147, 100, 10);
        var ask = SellerPriceDiscovery.ask(FixedScalar.whole(9), FixedScalar.ONE, 147, market(buyer), FixedScalar.ZERO);
        assertEquals(147, SellerPriceDiscovery.sold(ask.raw(), 147, market(buyer)),
                "sixteen micro-units of quote rounding must not turn the whole load into one expensive item");
        assertTrue(ask.multiply(147).compareTo(buyer.budget()) <= 0);
        assertTrue(buyer.budget().raw() - ask.multiply(147).raw() < 147);
    }
    @Test void anUnsoldReleasedStockQuoteUsesCurrentReferenceWithoutInventingDemand() {
        var policy = new MarketPricePolicy();
        var previous = new MarketPricePolicy.Quote(FixedScalar.whole(40), FixedScalar.whole(50), FixedScalar.ONE,
                0, 147, Optional.empty(), StockSalePlan.retained());
        var quote = policy.review(FixedScalar.ONE, FixedScalar.ONE, FixedScalar.ONE, 147, Optional.empty(),
                Optional.of(previous), 2400, MarketPricingRules.adaptive(), MarketPricePolicy.Context.empty());
        assertEquals(FixedScalar.ONE, quote.ask());
        assertEquals(0, SellerPriceDiscovery.sold(quote.ask().raw(), 147, SellerPriceDiscovery.Market.empty()));
        assertTrue(quote.lastSale().isEmpty());
        var unfunded = new SellerPriceDiscovery.Demand(new SubjectId("buyer:unfunded"), 147, FixedScalar.whole(100),
                FixedScalar.whole(10), FixedScalar.ZERO, List.of(), FixedScalar.whole(100));
        assertEquals(FixedScalar.ONE, SellerPriceDiscovery.ask(previous.ask(), FixedScalar.ONE, 147, market(unfunded), FixedScalar.ZERO),
                "an unfunded inquiry must neither sustain the old ask nor manufacture a sale");
    }
    @Test void completedVolumeAndRecencySetReferenceWithoutTimeOnlyDriftOrDuplicateSales() {
        var first = sale(1, 100, 1, 10);
        var history = MarketPriceHistory.empty().record("grain", first).record("grain", sale(2, 100, 9, 2));
        assertEquals(new FixedScalar(2_800_000), history.reference("grain", 1000).orElseThrow());
        var before = history;
        assertThrows(IllegalArgumentException.class, () -> before.record("grain", first));
        history = history.record("grain", sale(3, 1100, 10, 4));
        assertTrue(history.reference("grain", 1000).orElseThrow().raw() > 3_900_000);
        var changedReference = history.reference("grain", 1000);
        assertEquals(new FixedScalar(3_400_000), history.reference("grain", 1).orElseThrow(),
                "a different horizon cannot reuse the last query's weighted price");
        assertEquals(changedReference, history.reference("grain", 1000));
        assertEquals(new FixedScalar(2_800_000), before.reference("grain", 1000).orElseThrow(),
                "a later completed sale cannot contaminate an older history branch");
        var otherCommodity = history.record("coal", sale(61, 1101, 1, 9));
        assertEquals(changedReference, otherCommodity.reference("grain", 1000));
        assertThrows(IllegalArgumentException.class, () -> before.reference("grain", 0));
        for (int i = 4; i <= 60; i++) history = history.record("grain", sale(i, 1100 + i, 1, 4));
        assertEquals(MarketPriceHistory.MAX_SALES, history.commodities().get("grain").size());
    }
    @Test void buyerCollectionDoesNotDeductOwnedProvisionsFromItsCashBudget() {
        var buyer = new SellerPriceDiscovery.Demand(new SubjectId("settlement:9"), 41,
                new FixedScalar(4_000_008), FixedScalar.whole(4), FixedScalar.ZERO, List.of(),
                FixedScalar.whole(4), 1, FixedScalar.ZERO);
        var ask = SellerPriceDiscovery.ask(new FixedScalar(11_642_314), 41, market(buyer), FixedScalar.ZERO);
        assertTrue(ask.raw() >= 90_000, "existing supplies must not turn four coins into microcoins");
        int bought = (int) Math.min(41, 4_000_008 / ask.raw());
        assertTrue(bought > 0 && ask.raw() * bought <= 4_000_008);
        assertTrue(ask.raw() + Math.ceilDiv(4_000_000, bought) <= buyer.landedLimit().raw(),
                "noncash supplies still contribute to the buyer's economic valuation");
        assertEquals(new FixedScalar(11_642_314), SellerPriceDiscovery.ask(new FixedScalar(11_642_314),
                41, market(buyer), FixedScalar.whole(5)), "useful food need not be sold to an underfunded buyer");
    }
    private static SellerPriceDiscovery.Market market(SellerPriceDiscovery.Demand... buyers) {
        return new SellerPriceDiscovery.Market(List.of(buyers));
    }
    private static SellerPriceDiscovery.Demand demand(int buyer, int quantity, long budget, long limit) {
        return new SellerPriceDiscovery.Demand(new SubjectId("settlement:" + buyer), quantity, FixedScalar.whole(budget),
                FixedScalar.whole(limit), FixedScalar.ZERO, List.of());
    }
    private static MarketPriceHistory.Sale sale(int n, long tick, int count, long price) {
        return new MarketPriceHistory.Sale(new SubjectId("receipt:" + n), new SubjectId("settlement:1"),
                new SubjectId("settlement:2"), tick, count, FixedScalar.whole(price));
    }
}
