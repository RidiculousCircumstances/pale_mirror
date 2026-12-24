package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult;
import io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner;
import io.farfrontier.palemirror.frontier.v3.model.supply.SupplyReservePlanner;
import io.farfrontier.palemirror.frontier.v3.persistence.*;
import io.farfrontier.palemirror.frontier.v3.model.market.MarketPricePolicy;
import io.farfrontier.palemirror.frontier.v3.model.market.StockSalePlan;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Cross-owner conservation and progress under interrupted delivery. COLD body
 * positions are explicit pure inputs; this is not native navigation evidence. */
class TradeJourneyTest {
    static final FrontierBootstrap BOOT = FrontierBootstrapper.create(new WorldId("test:owned-trade"), 140);
    static final SubjectId BUYER = BOOT.settlements().getFirst().id(), SELLER = BOOT.settlements().get(1).id();
    static final ResidentProfile PERSON = HumanPopulation.initialProfile(BOOT, BOOT.settlements().getFirst().residents().getFirst(), 0);
    static final SubjectId ACTOR = PERSON.id(), SOURCE = new SubjectId("container:seller-coal"), RECEIVER = new SubjectId("container:buyer-coal"), LOT = new SubjectId("lot:finite-coal");
    static final SurfaceAnchor FROM = SurfaceAnchor.at(0, 70, 0), TO = SurfaceAnchor.at(5, 72, 0);
    static CanonicalOwnerId owner(CanonicalOwnerId.Kind kind, SubjectId id) { return new CanonicalOwnerId(BOOT.worldId(), kind, id); }
    static final CanonicalOwnerId TRADE = owner(CanonicalOwnerId.Kind.TRADE, BUYER), SELLING = owner(CanonicalOwnerId.Kind.TRADE, SELLER), FROM_OWNER = owner(CanonicalOwnerId.Kind.RESOURCE_CUSTODY, SELLER), TO_OWNER =
            owner(CanonicalOwnerId.Kind.RESOURCE_CUSTODY, BUYER), FINANCE = owner(CanonicalOwnerId.Kind.FINANCE, new SubjectId("world:finance")), HOUSE = owner(CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, BUYER), BODY =
            owner(CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, ACTOR);
    @Test void immediateFoodFundingDoesNotTreatInheritedIngredientDeadlineAsConsumption() {
        var f = new Journey(); var rules = FrontierRulesets.installed("frontier-v3-natural-twelve-r42").goodsTrade();
        var zeros = new TreeMap<String, Long>(); var prices = new TreeMap<String, Long>();
        var demands = new TreeMap<String, io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Demand>();
        var stocks = new TreeMap<String, GoodsParticipantView.Stock>();
        for (var item : rules.supplyPlanning().commodities().keySet()) {
            zeros.put(item, 0L); prices.put(item, 1L); stocks.put(item, new GoodsParticipantView.Stock(0, 0, 0));
            demands.put(item, new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Demand(20, 0, 0, 0,
                    Set.of(io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Reason.CONSUMPTION_DEADLINE), Optional.empty()));
        }
        var budgets = new TreeMap<>(zeros); budgets.put("minecraft:coal", 100L);
        var economy = new io.farfrontier.palemirror.frontier.v3.model.economy.EconomicPlan(96000, zeros, zeros, budgets,
                0, 0, 0, List.of(), List.of(), Set.of(), prices, Set.of(), zeros);
        var plan = new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Plan(demands, Map.of(), Map.of(), Optional.of(economy));
        var view = new GoodsParticipantView(f.buyer.participant(), 1, new FixedScalar(100), stocks, Map.of(), Optional.of(plan));
        assertEquals(20, GoodsParticipantFunding.purchase(view, rules, "minecraft:bread").raw());
        assertEquals(0, GoodsParticipantFunding.purchase(view, rules, "minecraft:wheat").raw());
    }

    @Test void fuelCommittedAtTheStockOwnerCannotBeOfferedForExport() {
        var f = new Journey();
        var rules = FrontierRulesets.installed("frontier-v3-natural-twelve-r42");
        String coal = "minecraft:coal";
        var demands = new HashMap<String, SupplyPlanner.Demand>();
        var reserves = new HashMap<String, SupplyReservePlanner.Target>();
        rules.goodsTrade().supplyPlanning().commodities().keySet().forEach(kind -> {
            demands.put(kind, new SupplyPlanner.Demand(0, 0, 0, Long.MAX_VALUE, Set.of(), Optional.empty()));
            reserves.put(kind, new SupplyReservePlanner.Target(0, 0, 0, 1, SupplyReservePlanner.Rate.ZERO,
                    new SupplyReservePlanner.Timing(1, SupplyReservePlanner.TimingBasis.INITIAL_ESTIMATE)));
        });
        var supply = new SupplyPlanner.Plan(demands, reserves);
        var needs = new OwnedProductionDemand.Result(List.of(), Map.of(), Map.of(), List.of(), supply,
                new GoodsProductionPricing.Assessment(Map.of(coal, FixedScalar.whole(100)), Map.of(), List.of(
                        new io.farfrontier.palemirror.frontier.v3.model.supply.ProductionCost("coal", coal, 1,
                                Map.of(), 0, Map.of(), 10000, 1))), List.of(), Map.of());
        var store = ContainerRecord.storage(SOURCE, SELLER, 27, StorageBlockKind.BARREL, new ResourceStoragePolicy(
                f.offer.cargo().pickup(), ResourceStorageFilter.all(), 0, ResourceStorageRole.WAREHOUSE));
        var economy = owner(CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, SELLER);
        var oven = owner(CanonicalOwnerId.Kind.PRODUCTION_STATION, new SubjectId("station:seller-oven"));
        var ovenInventory = new SubjectId("container:seller-oven");
        var stepId = new SubjectId("lot:seller-oven-bread");
        var step = new SettlementProductionPlan.Step(stepId, oven, BakeryRecipes.BREAD, SettlementProductionPlan.Phase.SUPPLY,
                new ResourceCustody.Container(ovenInventory, new ContainerSectionId("input")),
                Optional.of(new ResourceCustody.Container(ovenInventory, new ContainerSectionId("fuel"))),
                Map.of(), Optional.empty(), Map.of(coal, 1600L), Optional.of(coal), 6400L, 6400L, Map.of());
        var reserve = new SettlementProductionPlan(economy, 1, Set.of(SOURCE), Set.of(coal), List.of(step), Map.of(),
                List.of(), supply, Map.of(), List.of(new SettlementProductionPlan.Allocation(stepId, true, Map.of(), Map.of(coal, 4L))));
        var reservedStock = f.source.apply(new ResourceAllocationChanged(FROM_OWNER,
                new OwnerOperationId(economy, OwnerOperationId.Kind.RESOURCE_ALLOCATE, 1), reserve));
        var reservedQuote = TradeQuotePlanning.calculate(rules, f.seller, reservedStock, List.of(store), f.finance, needs, 2);
        assertEquals(2, reservedQuote.intents().stream().filter(intent ->
                intent.side() == GoodsTradeOrder.Side.SELL && intent.itemKind().equals(coal)).findFirst().orElseThrow().quantity());
        assertTrue(reservedQuote.participant().prices().get(coal).ask().compareTo(FixedScalar.whole(100)) < 0,
                "future extraction cost must not block sale of the two released units or release the four protected units");

        var releasedPlan = new SettlementProductionPlan(economy, 2, Set.of(SOURCE), Set.of(coal), List.of(), Map.of(),
                List.of(), supply, Map.of(), List.of());
        var releasedStock = reservedStock.apply(new ResourceAllocationChanged(FROM_OWNER,
                new OwnerOperationId(economy, OwnerOperationId.Kind.RESOURCE_ALLOCATE, 2), releasedPlan));
        var releasedQuote = TradeQuotePlanning.calculate(rules, f.seller, releasedStock, List.of(store), f.finance, needs, 3);
        assertEquals(6, releasedQuote.intents().stream().filter(intent ->
                intent.side() == GoodsTradeOrder.Side.SELL && intent.itemKind().equals(coal)).findFirst().orElseThrow().quantity());
    }

    @Test void scopedTradeKeepsProtectedInputsAndRestocksBeforeSellingTheOptionalBalance() {
        var f = new Journey();
        var rules = FrontierRulesets.installed("frontier-v3-natural-twelve-r42");
        String logs = "minecraft:oak_log";
        var demands = new HashMap<String, SupplyPlanner.Demand>();
        rules.goodsTrade().supplyPlanning().commodities().keySet().forEach(kind ->
                demands.put(kind, new SupplyPlanner.Demand(0, 0, 0, Long.MAX_VALUE, Set.of(), Optional.empty())));
        var store = ContainerRecord.storage(SOURCE, SELLER, 27, StorageBlockKind.BARREL, new ResourceStoragePolicy(
                f.offer.cargo().pickup(), ResourceStorageFilter.all(), 0, ResourceStorageRole.WAREHOUSE));
        var custody = new ResourceCustody.Container(SOURCE);
        var account = ContainerResourceAccounts.id(custody);
        var ledger = new FungibleResourceLedger(Map.of(LOT, new ResourceLot(LOT, SELLER, logs, 21, "finite-input", List.of())),
                Map.of(), Map.of(account, new CustodyAccount(account, custody, Map.of(LOT, 21), Map.of())), Map.of());
        var stock = ResourceStockState.fresh(FROM_OWNER, ledger, f.source.controllers(), f.source.sources());
        var quotes = new ArrayList<TradeQuotePlanning.Quote>();
        // The lot is optional at a longer horizon. A competing earlier claim
        // exhausts the current purchase envelope but cannot withdraw discovery.
        demands.put(FoodCatalog.BREAD, new SupplyPlanner.Demand(1000, 0, 0, 1, Set.of(), Optional.empty()));
        for (var need : List.of(new SupplyPlanner.Demand(51, 0, 43, 4, 104,
                        Set.of(SupplyPlanner.Reason.UNSECURED_PRODUCTION), Optional.empty()),
                new SupplyPlanner.Demand(0, 0, 0, 4, Long.MAX_VALUE, Set.of(), Optional.empty()),
                new SupplyPlanner.Demand(51, 0, 43, 4, 1, Set.of(SupplyPlanner.Reason.CRITICAL_PRODUCTION_DEADLINE), Optional.empty()))) {
            demands.put(logs, need);
            var needs = new OwnedProductionDemand.Result(List.of(), Map.of(), Map.of(), List.of(), new SupplyPlanner.Plan(demands),
                    new GoodsProductionPricing.Assessment(Map.of(), Map.of(), List.of()), List.of(), Map.of());
            quotes.add(TradeQuotePlanning.calculate(rules, f.seller, stock, List.of(store), f.finance, needs, 2));
        }
        assertEquals(FixedScalar.ZERO, GoodsParticipantFunding.purchase(quotes.getFirst().view(), rules.goodsTrade(), logs));
        assertEquals(Map.of(GoodsTradeOrder.Side.SELL, 17, GoodsTradeOrder.Side.BUY, 51), quotes.getFirst().intents().stream()
                .filter(value -> value.itemKind().equals(logs)).collect(java.util.stream.Collectors.toMap(
                        GoodsParticipantPolicy.Intent::side, GoodsParticipantPolicy.Intent::quantity)));
        assertEquals(List.of(GoodsTradeOrder.Side.SELL), quotes.get(1).intents().stream()
                .filter(value -> value.itemKind().equals(logs)).map(GoodsParticipantPolicy.Intent::side).toList());
        assertEquals(List.of(GoodsTradeOrder.Side.BUY), quotes.getLast().intents().stream()
                .filter(value -> value.itemKind().equals(logs)).map(GoodsParticipantPolicy.Intent::side).toList());
    }

    @org.junit.jupiter.api.Test void unbackedProductionInputsMustAffectTheBuyQuoteEvenWithoutAReserveTarget() {
        var f = new Journey(); var rules = FrontierRulesets.installed("frontier-v3-natural-twelve-r42");
        var demands = new java.util.HashMap<String, io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Demand>();
        rules.goodsTrade().supplyPlanning().commodities().keySet().forEach(kind -> demands.put(kind,
                new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Demand(0, 0, 0, Long.MAX_VALUE, Set.of(), Optional.empty())));
        String ore = "minecraft:raw_iron";
        demands.put(ore, new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Demand(34, 0, 0, Long.MAX_VALUE, Set.of(), Optional.empty()));
        var supply = new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Plan(demands);
        var needs = new OwnedProductionDemand.Result(List.of(), Map.of(ore, 34L), Map.of(), List.of(), supply, new GoodsProductionPricing.Assessment(Map.of(), Map.of(), List.of()), List.of(), Map.of());
        var quote = TradeQuotePlanning.calculate(rules, f.buyer, f.destination, List.of(), f.finance, needs, 1);
        var purchase = quote.intents().stream().filter(value -> value.itemKind().equals(ore)).findFirst().orElseThrow();
        var commodity = rules.goodsTrade().policies().get(GoodsPolicyKind.PUBLIC_SETTLEMENT).stream().filter(value -> value.itemKind().equals(ore)).findFirst().orElseThrow();
        assertEquals(0, commodity.targetPerResident());
        assertEquals(GoodsTradeOrder.Side.BUY, purchase.side()); assertEquals(34, purchase.quantity());
        assertTrue(purchase.limit().compareTo(commodity.minimumSellPrice()) > 0,
                "a real unbacked input shortage must reach the existing price policy; a zero raw-material reserve must not hide it");
        demands.put(ore, new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Demand(0, 0, 0, Long.MAX_VALUE, Set.of(), Optional.empty()));
        var covered = new OwnedProductionDemand.Result(List.of(), Map.of(), Map.of(), List.of(), new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Plan(demands), new GoodsProductionPricing.Assessment(Map.of(),
            Map.of(), List.of()), List.of(), Map.of());
        assertTrue(TradeQuotePlanning.calculate(rules, f.buyer, f.destination, List.of(), f.finance, covered, 1).intents().stream()
                .noneMatch(value -> value.itemKind().equals(ore)), "a cleared shortage cannot create another purchase");
    }
    @Test void aFuelShortfallCanDiscoverAndAdoptAQualifiedSubstituteOfferWithoutASecondReservation() {
        var f = new Journey();
        var rules = FrontierRulesets.installed("frontier-v3-natural-twelve-r43");
        String coal = "minecraft:coal", planks = "minecraft:oak_planks";
        var demands = new HashMap<String, SupplyPlanner.Demand>();
        rules.goodsTrade().supplyPlanning().commodities().keySet().forEach(kind ->
                demands.put(kind, new SupplyPlanner.Demand(0, 0, 0, Long.MAX_VALUE, Set.of(), Optional.empty())));
        demands.put(coal, new SupplyPlanner.Demand(2, 0, 0, 0, 0, Set.of(SupplyPlanner.Reason.PRODUCTION_FUEL,
                SupplyPlanner.Reason.CRITICAL_PRODUCTION_DEADLINE), Optional.empty(), 1));
        var supply = new SupplyPlanner.Plan(demands);
        var empty = new HashMap<>(demands);
        empty.put(coal, new SupplyPlanner.Demand(0, 0, 0, Long.MAX_VALUE, Set.of(), Optional.empty()));
        var needs = new OwnedProductionDemand.Result(List.of(), Map.of(), Map.of(), List.of(), new SupplyPlanner.Plan(empty),
                new GoodsProductionPricing.Assessment(Map.of(), Map.of(), List.of()), List.of(), Map.of()).withQuoteNeeds(supply);
        assertEquals(0, needs.supply().require(coal).purchase(), "a discovery need must not become an execution priority");
        var quote = TradeQuotePlanning.calculate(rules, f.buyer, f.destination, List.of(), f.finance, needs,
                List.of(), Map.of(), Map.of(planks, FixedScalar.whole(1).raw()), 1);
        var interest = quote.intents().stream().filter(intent -> intent.itemKind().equals(planks)
                && intent.side() == GoodsTradeOrder.Side.BUY).findFirst().orElseThrow();
        assertEquals(Math.ceilDiv(2 * rules.production().requireFuel(coal).burnTicks(),
                rules.production().requireFuel(planks).burnTicks()), interest.quantity());
        assertTrue(supply.preferredPurchaseQuantities().isEmpty());

        var route = new TradeMarketPricing.Offer(new SubjectId("price:nearby-planks"), BUYER, SELLER, BUYER, planks, interest.quantity(),
                FixedScalar.whole(1), new io.farfrontier.palemirror.frontier.v3.model.market.DeliveryCost(FixedScalar.ZERO, 0),
                true, 50, 1, 1000);
        var accepted = new SettlementProductionPlan(new CanonicalOwnerId(f.buyer.owner().world(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, BUYER),
                1, Set.of(), Set.of(), List.of(), Map.of(), List.of(), supply, Map.of(), List.of());
        var rank = TradeMarketPricing.supplyPriorities(rules, Optional.of(accepted), quote.intents()).get(planks);
        assertEquals(0, rank.deadlineTicks());
        assertEquals(io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPriority.Tier.CRITICAL, rank.tier());
        var qualified = TradeMarketPricing.sourcingOffers(supply, BUYER, List.of(route), rules.production().fuels(), 1, 1);
        assertEquals(List.of(planks), qualified.stream().map(value -> value.item()).toList());
        assertTrue(supply.preferredPurchaseQuantities().isEmpty());
    }
    @Test void qualifiedCollectionKeepsResourceFreightSeparateFromCashAndVariantsShareOneBuyerBudget() {
        var f = new Journey(); var rules = FrontierRulesets.installed("frontier-v3-natural-twelve-r42").goodsTrade();
        var stocks = new TreeMap<String, GoodsParticipantView.Stock>();
        var needs = new TreeMap<String, io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Demand>();
        rules.supplyPlanning().commodities().keySet().forEach(kind -> {
            stocks.put(kind, new GoodsParticipantView.Stock(0, 0, 0));
            needs.put(kind, new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Demand(0, 0, 0, 1000, Set.of(), Optional.empty()));
        });
        var empty = new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Plan(needs);
        needs.put("minecraft:coal", new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Demand(10, 0, 0, 1000, Set.of(), Optional.empty()));
        var buyer = new GoodsParticipantView(f.buyer.participant(), 1, FixedScalar.whole(60), stocks, Map.of(),
                Optional.of(new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Plan(needs)));
        var seller = new GoodsParticipantView(f.seller.participant(), 1, FixedScalar.whole(60), stocks, Map.of(), Optional.of(empty));
        var expense = new io.farfrontier.palemirror.frontier.v3.model.market.DeliveryCost(FixedScalar.whole(50), 20);
        var collection = new TradeMarketPricing.Offer(new SubjectId("price:collection"), BUYER, SELLER, BUYER, "minecraft:coal", 10,
                FixedScalar.whole(5), expense, true, 100, 0, 1000);
        var delivery = new TradeMarketPricing.Offer(new SubjectId("price:delivery"), BUYER, SELLER, SELLER, "minecraft:coal", 10,
                FixedScalar.whole(5), expense, false, 100, 0, 1000);
        assertEquals(FixedScalar.whole(10), TradeMarketPricing.assess(rules, buyer, Map.of(SELLER, seller), List.of(collection), 1)
                .acquisitions().get("minecraft:coal").total(), "owned provisions are real expense even when no freight cash is invoiced");
        assertEquals(FixedScalar.whole(30), TradeMarketPricing.assess(rules, buyer, Map.of(SELLER, seller), List.of(delivery), 1)
                .acquisitions().get("minecraft:coal").total(), "cash60 funds only two goods5 plus the fixed freight50");
        var alternative = new TradeMarketPricing.Offer(new SubjectId("price:other-crew"), BUYER, SELLER, BUYER, "minecraft:coal", 5,
                FixedScalar.whole(5), expense, true, 100, 0, 1000);
        var market = TradeMarketPricing.assess(rules, seller, Map.of(BUYER, buyer), List.of(collection, alternative), 1).markets().get("minecraft:coal");
        assertEquals(1, market.buyers().size(), "two possible crews cannot duplicate the buyer's money");
        var sourcing = TradeMarketPricing.sourcingOffers(buyer.supplyPlan().orElseThrow(), BUYER, List.of(collection, alternative), 1, 1);
        assertEquals(1, sourcing.size(), "alternative crews do not become separate seller stock lots");
        assertEquals(10, sourcing.getFirst().quantity());
        var large = new TradeMarketPricing.Offer(new SubjectId("price:large"), BUYER, SELLER, BUYER, "minecraft:coal", 100,
                FixedScalar.whole(5), expense, true, 100, 0, 1000);
        var cheapSmall = new TradeMarketPricing.Offer(new SubjectId("price:small"), BUYER, SELLER, BUYER, "minecraft:coal", 5,
                FixedScalar.whole(5), new io.farfrontier.palemirror.frontier.v3.model.market.DeliveryCost(FixedScalar.whole(10), 20),
                true, 100, 0, 1000);
        var affordable = TradeMarketPricing.sourcingOffers(buyer.supplyPlan().orElseThrow(), BUYER,
                List.of(large, cheapSmall, delivery), List.of(), 1, 1, FixedScalar.whole(20).raw());
        assertEquals(List.of(cheapSmall.reference().value()), affordable.stream().map(value -> value.id()).toList(),
                "four funded units must cover the whole trip even if the pack could carry a hundred");
        assertEquals(4, affordable.getFirst().quantity());
        assertEquals(0, collection.sourcing(1).tripCashCost());
        assertEquals(FixedScalar.whole(50).raw(), delivery.sourcing(1).tripCashCost(), "supplier trip cash stays fixed when the planner selects a smaller parcel");
        assertTrue(TradeMarketPricing.assess(rules, buyer, Map.of(SELLER, seller), List.of(collection), 1000).acquisitions().isEmpty());
        assertTrue(TradeMarketPricing.assess(rules, buyer, Map.of(SELLER, seller), List.of(), 1).acquisitions().isEmpty(), "unknown delivery is absent, not free");

        needs.put("minecraft:bread", new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Demand(1000, 0, 0, 0, Set.of(), Optional.empty()));
        var buyerWithUnquotedShortage = new GoodsParticipantView(f.buyer.participant(), 1, FixedScalar.whole(60), stocks, Map.of(),
                Optional.of(new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Plan(needs)));
        assertEquals(FixedScalar.ZERO, GoodsParticipantFunding.purchase(buyerWithUnquotedShortage, rules, "minecraft:coal"),
                "the speculative earlier need would exhaust the pre-quote policy envelope");
        assertEquals(FixedScalar.whole(10), TradeMarketPricing.assess(rules, buyerWithUnquotedShortage, Map.of(SELLER, seller), List.of(collection), 1)
                .acquisitions().get("minecraft:coal").total(), "a stock-backed offer can be valued before the shared budget chooses a purchase");
        assertEquals(1, TradeMarketPricing.assess(rules, seller, Map.of(BUYER, buyerWithUnquotedShortage), List.of(collection), 1)
                .markets().get("minecraft:coal").buyers().size(), "the same reachable demand reaches the seller's pricing policy");
    }
    @Test void unaffordableAskDoesNotHideFundedCounterDemandOrBecomeAnAcquisition() {
        var f = new Journey(); var rules = FrontierRulesets.installed("frontier-v3-natural-twelve-r42").goodsTrade();
        var stocks = new TreeMap<String, GoodsParticipantView.Stock>();
        var needs = new TreeMap<String, io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Demand>();
        rules.supplyPlanning().commodities().keySet().forEach(kind -> {
            stocks.put(kind, new GoodsParticipantView.Stock(0, 0, 0));
            needs.put(kind, new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Demand(0, 0, 0, 1000, Set.of(), Optional.empty()));
        });
        var empty = new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Plan(needs);
        needs.put("minecraft:coal", new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Demand(1, 0, 0, 1000, Set.of(), Optional.empty()));
        var commodity = rules.policies().get(f.buyer.participant().policy()).stream().filter(value -> value.itemKind().equals("minecraft:coal")).findFirst().orElseThrow();
        var budget = GoodsParticipantPricing.bid(f.buyer.participant(), commodity);
        var buyer = new GoodsParticipantView(f.buyer.participant(), 1, budget, stocks, Map.of(),
                Optional.of(new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Plan(needs)));
        var seller = new GoodsParticipantView(f.seller.participant(), 1, FixedScalar.ZERO, stocks, Map.of(), Optional.of(empty));
        var ask = budget.multiply(2);
        var offer = new TradeMarketPricing.Offer(new SubjectId("price:above-budget"), BUYER, SELLER, BUYER, "minecraft:coal", 1,
                ask, new io.farfrontier.palemirror.frontier.v3.model.market.DeliveryCost(FixedScalar.ZERO, 0), true, 100, 0, 1000);
        assertTrue(TradeMarketPricing.assess(rules, buyer, Map.of(SELLER, seller), List.of(offer), 1).acquisitions().isEmpty());
        var market = TradeMarketPricing.assess(rules, seller, Map.of(BUYER, buyer), List.of(offer), 1).markets().get("minecraft:coal");
        assertNotNull(market, "current-price refusal must not erase a possible profitable counteroffer");
        assertEquals(budget, io.farfrontier.palemirror.frontier.v3.model.market.SellerPriceDiscovery.ask(ask, 1, market, new FixedScalar(budget.raw() / 2)));

        var deferred = new TradeMarketPricing.Offer(offer.reference(), BUYER, SELLER, BUYER, offer.item(), offer.quantity(),
                budget, offer.delivery(), true, 100, 0, 1000,
                io.farfrontier.palemirror.frontier.v3.model.market.ProcurementSelection.Departure.DEFERRED);
        var buyerAdvice = TradeMarketPricing.assess(rules, buyer, Map.of(SELLER, seller), List.of(deferred), 1);
        assertTrue(buyerAdvice.acquisitions().isEmpty());
        assertEquals(budget.raw(), buyerAdvice.conditionalUnitExpenses().get(deferred.item()));
        assertTrue(TradeMarketPricing.assess(rules, buyer, Map.of(SELLER, seller), List.of(deferred), 1000).conditionalUnitExpenses().isEmpty());
        assertTrue(TradeMarketPricing.sourcingOffers(buyer.supplyPlan().orElseThrow(), BUYER, List.of(deferred), 1, 1).isEmpty());
        var conditional = TradeMarketPricing.assess(rules, seller, Map.of(BUYER, buyer), List.of(deferred), 1).markets().get("minecraft:coal");
        assertEquals(budget, io.farfrontier.palemirror.frontier.v3.model.market.SellerPriceDiscovery.ask(ask, 1, conditional, new FixedScalar(budget.raw() / 2)));
    }
    @Test void sellingMarkupDoesNotBecomeTheCostOfProvisioningACaravan() {
        var party = new Journey().buyer.participant();
        var ration = FrontierRulesets.marketQuarryGraybox().goodsTrade().policies().get(party.policy()).stream()
                .filter(item -> item.itemKind().equals(FoodCatalog.BREAD)).findFirst().orElseThrow();
        var reference = FixedScalar.whole(4);
        var quote = new MarketPricePolicy.Quote(FixedScalar.whole(40), reference, reference, 0, 0,
                Optional.empty(), StockSalePlan.retained());
        var organizer = party.withPrices(Map.of(ration.itemKind(), quote));
        var local = FixedScalar.whole(7);
        var cost = new GoodsProductionPricing.Assessment(Map.of(ration.itemKind(), local), Map.of(), List.of());
        assertEquals(local, GoodsTransportValuation.replacement(organizer, ration, Optional.of(cost)));
        assertEquals(reference, GoodsTransportValuation.replacement(organizer, ration, Optional.empty()));
    }
    @Test void currentSellerCanInformABidBeforeRouteProofAndWithoutAllocatingAPurchase() {
        var f = new Journey();
        var rules = FrontierRulesets.marketQuarryGraybox();
        var market = FrontierBootstrapper.create(BOOT.worldId(), BOOT.seed(), rules);
        String bread = FoodCatalog.BREAD;
        var demands = new HashMap<String, SupplyPlanner.Demand>();
        rules.goodsTrade().supplyPlanning().commodities().keySet().forEach(kind -> demands.put(kind,
                new SupplyPlanner.Demand(kind.equals(bread) ? 12 : 0, 0, 0, 24000, Set.of(), Optional.empty())));
        var plan = new SupplyPlanner.Plan(demands);
        var needs = new OwnedProductionDemand.Result(List.of(), Map.of(), Map.of(), List.of(), plan,
                new GoodsProductionPricing.Assessment(Map.of(), Map.of(), List.of()), List.of(), Map.of());
        var ask = FixedScalar.whole(8);
        var seller = f.seller.quoted(f.seller.participant().reviewed("SURPLUS_BREAD", 2),
                List.of(new GoodsParticipantPolicy.Intent(bread, GoodsTradeOrder.Side.SELL, 2, ask)), 100);
        var advice = TradeQuotePlanning.indicativeExpenses(market, f.buyer, f.finance, needs, List.of(new TradeQuotePlanning.SellerOutlook(seller, Map.of())), 2);
        assertNotNull(advice.get(bread), "current seller terms may inform the price before a route is proven");
        assertTrue(advice.get(bread) >= ask.raw());
        var quote = TradeQuotePlanning.calculate(rules, f.buyer, f.destination, List.of(), f.finance, needs,
                List.of(), Map.of(), advice, 2);
        assertTrue(quote.intents().stream().anyMatch(intent -> intent.itemKind().equals(bread) && intent.side() == GoodsTradeOrder.Side.BUY));
        assertTrue(quote.view().supplyPlan().orElseThrow().preferredPurchaseQuantities().isEmpty());
        var futureSeller = f.seller.quoted(seller.participant(), List.of(), 100);
        assertTrue(TradeQuotePlanning.indicativeExpenses(market, f.buyer, f.finance, needs,
                List.of(new TradeQuotePlanning.SellerOutlook(futureSeller, Map.of(bread, 2))), 2).containsKey(bread));
        assertTrue(futureSeller.intents().isEmpty());
        assertTrue(f.buyer.incoming().isEmpty());
        assertTrue(f.finance.ledger().reservations().isEmpty());
        assertTrue(TradeQuotePlanning.indicativeExpenses(market, f.buyer, f.finance, needs, List.of(new TradeQuotePlanning.SellerOutlook(seller, Map.of())), 100).isEmpty());
    }
    @Test void openSaleAndPendingPurchaseExcludeOnlyTheirReciprocalCommodity() {
        var f = new Journey();
        var outgoingPurchase = f.offer.agreement();
        var reverse = new TradeAgreement(new SubjectId("trade:reverse-coal"), SELLING, f.seller.participant().party(),
                TRADE, f.buyer.participant().party(), outgoingPurchase.item(), 1, outgoingPurchase.unitPrice(),
                FixedScalar.ZERO, 1, 1, 1000);
        var sale = new TradeSaleChange(reverse, TradeSaleChange.Action.RESERVE, 2);
        var willing = f.buyer.quoted(f.buyer.participant(), List.of(new GoodsParticipantPolicy.Intent(
                reverse.item(), GoodsTradeOrder.Side.SELL, 1, reverse.unitPrice())), 1000);
        var reserved = willing.sale(sale);
        assertFalse(reserved.permitsPurchaseFrom(f.seller, reverse.item()));
        assertTrue(reserved.permitsPurchaseFrom(f.seller, "minecraft:wheat"));
        var cancelled = reserved.sale(new TradeSaleChange(reverse, TradeSaleChange.Action.CANCEL, 3));
        assertTrue(cancelled.permitsPurchaseFrom(f.seller, reverse.item()));

        var racing = willing.working(Optional.of(f.offer), Optional.empty(), Optional.empty(), Optional.empty());
        assertFalse(f.seller.permitsPurchaseFrom(racing, reverse.item()));
        assertThrows(IllegalArgumentException.class, () -> racing.sale(sale));
    }

    static final class Journey {
        final TradeJob offer;
        TradeOwnerState buyer, seller;
        ResourceStockState source, destination;
        FinanceOwnerState finance = new FinanceOwnerState(FINANCE, 0, EconomicLedger.bootstrap(BOOT), Map.of());
        ResidentAuthorityState authority = ResidentAuthorityState.vacant(owner(CanonicalOwnerId.Kind.ACTOR_EXECUTION, ACTOR), Map.of(TRADE, Set.of(ActorActivityKind.TRADE_TRANSPORT), HOUSE, Set.of(ActorActivityKind.MEAL))).withInitialProfile(PERSON);
        Optional<FinanceChange> refusedMoney = Optional.empty();
        Optional<ResourceStockChange> refusedResource = Optional.empty();
        Optional<ActorContainerItemOrder> alternative = Optional.empty(); Optional<ShipmentEndpoint> alternativeEndpoint = Optional.empty();
        Optional<SurfaceAnchor> forcedPosition = Optional.empty();
        Optional<ActivityRouteRefusal> routeRefusal = Optional.empty();
        boolean fullReceiver;
        long tick = 1;
        Journey() { this(FROM, TO); }
        Journey(SurfaceAnchor pickup, SurfaceAnchor drop) {
            var declaration = GoodsParticipantDeclarations.initial(BOOT);
            buyer = TradeOwnerState.fresh(TRADE, Set.of(ACTOR), declaration.participants().get(BUYER));
            seller = TradeOwnerState.fresh(SELLING, Set.of(BOOT.settlements().get(1).residents().getFirst().id()), declaration.participants().get(SELLER));
            seller = seller.quoted(seller.participant().reviewed("ACTUAL_SURPLUS", 1), List.of(new GoodsParticipantPolicy.Intent("minecraft:coal", GoodsTradeOrder.Side.SELL, 2, FixedScalar.whole(1))), 10000);
            assertEquals(seller, TradeOwnerCodec.snapshot(TradeOwnerCodec.snapshot(seller)));
            var interested = buyer.quoted(buyer.participant().reviewed("REAL_NEED", 1), List.of(new GoodsParticipantPolicy.Intent("minecraft:coal", GoodsTradeOrder.Side.BUY, 2, FixedScalar.whole(2))), 10000);
            assertEquals(interested, TradeOwnerCodec.snapshot(TradeOwnerCodec.snapshot(interested)));
            buyer = interested;
            var admission = new ResidentAuthorityChange.Acquire(authority.owner(), new OwnerOperationId(TRADE, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                    new ResidentAuthorityChange.Activity(ActorActivityKind.TRADE_TRANSPORT, new SubjectId("trade:collection"), ActorActivityCapability.Interruption.RETAIN_CONTINUATION), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
            var id = admission.activity().owner(); var claim = new ClaimAllocation(new SubjectId("claim:collection"), id, SELLER, "minecraft:coal", 2, Map.of(LOT, 2), ClaimPurpose.GOODS_TRADE);
            var permit = new ResourceCargoPermit(id, FROM_OWNER, TO_OWNER, new ResidentAuthorityState.Grant(admission, admission.successor()), ContainerResourceAccounts.id(new ResourceCustody.Container(SOURCE)),
                    new SubjectId("custody:collection"), claim, new ShipmentEndpoint.Storage(SELLER, SOURCE, pickup, Optional.empty(), pickup), new ShipmentEndpoint.Storage(BUYER, RECEIVER, drop, Optional.empty(), drop), Map.of(LOT, new
                            SubjectId("lot:buyer-coal")));
            var take = new ActorContainerItemOrder(id, ACTOR, ActorContainerItemOrder.Direction.TAKE, new ActorContainerItemOrder.Portion.Fungible(permit.sourceAccount(), permit.pickup().custody(), permit.cargoAccount(),
                    new ResourceCustody.Actor(ACTOR), Optional.of(claim.id()), "minecraft:coal", Map.of(LOT, 2)), permit.pickup().pickupPort(), pickup, new ActorItemSlot.Pocket(0), 1, 1);
            var deal = new TradeAgreement(id, TRADE, buyer.participant().party(), SELLING, seller.participant().party(), "minecraft:coal", 2, FixedScalar.whole(1), FixedScalar.whole(1), 1, 1, 10000);
            offer = new TradeJob(deal, admission, permit, take, Optional.empty(), pickup, TradeJob.Phase.ADMITTING, Optional.empty(), false, 1, 1);
            var account = new CustodyAccount(permit.sourceAccount(), permit.pickup().custody(), Map.of(LOT, 6), Map.of());
            source = ResourceStockState.fresh(FROM_OWNER, new FungibleResourceLedger(Map.of(LOT, new ResourceLot(LOT, SELLER, "minecraft:coal", 6, "finite-input", List.of())), Map.of(), Map.of(account.id(), account), Map.of()),
                    Map.of(owner(CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, SELLER), Set.of(ActorActivityKind.MEAL)), ResourceStockSources.fresh(List.of(ResourceStockSource.fresh(FROM_OWNER, SOURCE))));
            destination = ResourceStockState.fresh(TO_OWNER, FungibleResourceLedger.empty(), Map.of(HOUSE, Set.of(ActorActivityKind.MEAL)), ResourceStockSources.fresh(List.of(ResourceStockSource.fresh(TO_OWNER, RECEIVER),
                    ResourceStockSource.fresh(TO_OWNER, new SubjectId("container:overflow")))));
        }
        /** A historical job is already accepted by its trade owner before continuation. */
        static Journey admitted() {
            var journey = new Journey();
            var accepted = journey.buyer.working(Optional.of(journey.offer), Optional.empty(), Optional.empty(), Optional.empty());
            journey.buyer = TradeOwnerCodec.snapshot(TradeOwnerCodec.snapshot(accepted));
            assertEquals(accepted, journey.buyer);
            assertEquals(1, journey.tick, "recovery does not consume a simulation tick");
            return journey;
        }
        TradeReview.Input input() { return input(Optional.empty()); }
        TradeReview.Input input(Optional<ActorBodyOwnerState> observation) {
            var job = buyer.job().orElse(offer);
            var body = observation.orElseGet(() -> {
                var at = forcedPosition.orElse(job.target());
                return new ActorBodyOwnerState(new ActorBodyState(BODY, ActorLocation.standingOn(at, ActorKind.RESIDENT,
                        UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty()), Optional.empty());
            });
            var actor = body.travel().isEmpty() ? Optional.of(new ResourceStockColdChange.Actor(body,
                    new ActorBodyTravel.Vacancy(BODY, ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0)))
                    : Optional.<ResourceStockColdChange.Actor>empty();
            var cold = Optional.<ResourceStockColdChange.Transfer>empty();
            if (buyer.resource().orElse(null) instanceof ResourceStockChange.Borrow access && (job.phase() == TradeJob.Phase.TAKE || job.phase() == TradeJob.Phase.PLACE)) {
                var stock = job.phase() == TradeJob.Phase.TAKE ? source : destination;
                if (stock.accepted(access)) {
                    var order = job.phase() == TradeJob.Phase.TAKE ? job.take() : job.place().orElseThrow(); var container = stock.sources().containers().get(order.containerEndpoint().containerId());
                    var capacity = order.direction() == ActorContainerItemOrder.Direction.PLACE ? Optional.of(new ColdContainerCapacity(owner(CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, BUYER), container,
                            ContainerCompartmentLayout.stock(1), fullReceiver ? Set.of(0) : Set.of())) : Optional.<ColdContainerCapacity>empty();
                    cold = Optional.of(new ResourceStockColdChange.Transfer(stock.owner(), new OwnerOperationId(TRADE, OwnerOperationId.Kind.RESOURCE_TRANSFER,
                            stock.operationSequences().getOrDefault(new ResourceStockState.Requester(TRADE, OwnerOperationId.Kind.RESOURCE_TRANSFER), 0L) + 1), access, actor.orElseThrow(), order, container, capacity));
                }
            }
            return new TradeReview.Input(authority, body, source, destination, finance, seller,
                    SettlementEconomyState.fresh(owner(CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, BUYER), new ResidentWorkPermissions(Map.of(ResidentWorkKind.LOGISTICS, Set.of(ACTOR)))),
                    Optional.empty(), Optional.empty(), actor, cold, Optional.empty(), alternative, alternativeEndpoint,
                    refusedResource, refusedMoney, Optional.empty(), false, false, tick++, routeRefusal);
        }
        void step(boolean refuseMoney) { step(refuseMoney, Optional.empty()); }
        void step(boolean refuseMoney, Optional<ActorBodyOwnerState> observation) {
            var changed = TradeReview.review(buyer, input(observation));
            changed.ifPresent(value -> buyer = TradeOwnerCodec.event(TradeOwnerCodec.event(value)).apply(buyer));
            assertEquals(buyer, TradeOwnerCodec.snapshot(TradeOwnerCodec.snapshot(buyer)));
            if (buyer.job().filter(job -> job.phase() == TradeJob.Phase.CONSENT || job.phase() == TradeJob.Phase.RESERVING).isPresent()) assertTrue(buyer.incoming().isEmpty());
            buyer.resource().ifPresent(request -> {
                try { if (request.target().equals(source.owner())) source = source.apply(ResourceStockCodec.event(ResourceStockCodec.event(request))); else destination =
                        destination.apply(ResourceStockCodec.event(ResourceStockCodec.event(request))); }
                catch (IllegalArgumentException rejection) { if (!(request instanceof ResourceStockColdChange.Transfer transfer) || transfer.order().direction() != ActorContainerItemOrder.Direction.PLACE || !fullReceiver) throw rejection;
                        refusedResource = Optional.of(request); }
            });
            buyer.money().ifPresent(request -> { if (refuseMoney && request instanceof FinanceChange.Hold) refusedMoney = Optional.of(request); else { finance = finance.apply(request); refusedMoney = Optional.empty(); } });
            buyer.counterparty().ifPresent(request -> seller = seller.sale(request));
            buyer.job().ifPresent(job -> {
                if (job.phase() == TradeJob.Phase.ADMITTING && authority.generation() == 0) authority = authority.opened(job.admission()).completed();
                if (job.release().isPresent() && authority.alive() && !authority.lastCompleted().equals(job.release())) {
                    var release = job.release().orElseThrow();
                    authority = release instanceof ResidentAuthorityChange.Retire retired ? authority.retired(retired)
                            : authority.opened(release).checkpointed(new ResidentAuthorityChange.Checkpoint(release, ResidentAuthorityChange.Party.ACTIVITY, TRADE))
                                .checkpointed(new ResidentAuthorityChange.Checkpoint(release, ResidentAuthorityChange.Party.PHYSICAL, BODY)).completed();
                }
            });
        }
        void finish(boolean refuseMoney) { for (int i = 0; i < 160 && (buyer.job().isPresent() || buyer.sequence() == 0); i++) step(refuseMoney); assertTrue(buyer.job().isEmpty(), () -> buyer.toString()); }
    }
    @Test void refusedPickupCancelsTheExactUnloadedTradeAndRefundsWithoutEffects() {
        var run = Journey.admitted();
        var opening = run.finance.ledger().require(BUYER).balance();
        while (run.buyer.job().orElseThrow().phase() != TradeJob.Phase.TO_SOURCE) {
            assertTrue(run.tick < 80);
            run.step(false);
        }
        var job = run.buyer.job().orElseThrow();
        var origin = SurfaceAnchor.at(2, 70, 0);
        run.forcedPosition = Optional.of(origin);
        var grant = run.authority.current().orElseThrow();
        run.routeRefusal = Optional.of(new ActivityRouteRefusal(grant, job.movementOrder(), TO,
                PedestrianRouteResult.Status.NO_PATH));
        run.step(false);
        assertEquals(TradeJob.Phase.TO_SOURCE, run.buyer.job().orElseThrow().phase(), "stale origin cannot cancel a new movement");
        run.routeRefusal = Optional.of(new ActivityRouteRefusal(grant, job.movementOrder(), origin,
                PedestrianRouteResult.Status.NO_PATH));
        run.step(false);
        assertTrue(run.buyer.job().orElseThrow().cancelled());
        assertEquals(TradeJob.Phase.CANCELLING, run.buyer.job().orElseThrow().phase());
        run.routeRefusal = Optional.empty();
        run.forcedPosition = Optional.empty();
        run.finish(false);
        assertTrue(run.authority.current().isEmpty());
        assertEquals(6, run.source.resources().totalQuantity(SELLER, "minecraft:coal"));
        assertEquals(0, run.destination.resources().totalQuantity(BUYER, "minecraft:coal"));
        assertEquals(opening, run.finance.ledger().require(BUYER).balance());
        assertTrue(run.finance.ledger().reservations().isEmpty());
        assertTrue(run.source.resources().claims().isEmpty());
    }

    @Test void fullColdCollectionSurvivesSuspensionDuringExportWithoutDuplicatingGoodsOrMoney() {
        var run = Journey.admitted(); var opening = run.finance.ledger().require(BUYER).balance();
        while (run.source.cargo().latest(TRADE).orElse(null) == null || run.source.cargo().latest(TRADE).orElse(null).phase() != ResourceCargoState.Phase.EXPORTED) { assertTrue(run.tick < 80); run.step(false); }
        var tradeGrant = run.authority.current().orElseThrow();
        var meal = new ResidentAuthorityChange.Acquire(run.authority.owner(), new OwnerOperationId(HOUSE, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), run.authority.generation(), Optional.of(tradeGrant.execution()),
                new ResidentAuthorityChange.Activity(ActorActivityKind.MEAL, new SubjectId("meal:interrupt"), ActorActivityCapability.Interruption.RETAIN_CONTINUATION), ResidentAuthorityChange.Admission.SUSPEND, Optional.empty());
        run.authority = run.authority.opened(meal);
        while (run.source.cargo().latest(TRADE).orElse(null).phase() != ResourceCargoState.Phase.FINISHED) { assertTrue(run.tick < 100); run.step(false); }
        assertEquals(2, run.destination.resources().totalQuantity(BUYER, "minecraft:coal"));
        assertEquals(opening, run.finance.ledger().require(BUYER).balance());
        run.authority = run.authority.checkpointed(new ResidentAuthorityChange.Checkpoint(meal, ResidentAuthorityChange.Party.ACTIVITY, TRADE))
                .checkpointed(new ResidentAuthorityChange.Checkpoint(meal, ResidentAuthorityChange.Party.PHYSICAL, BODY)).completed();
        var release = new ResidentAuthorityChange.Release(run.authority.owner(), new OwnerOperationId(HOUSE, OwnerOperationId.Kind.ACTIVITY_RELEASE, 2), run.authority.generation(), run.authority.current().orElseThrow().execution());
        run.authority = run.authority.opened(release).checkpointed(new ResidentAuthorityChange.Checkpoint(release, ResidentAuthorityChange.Party.ACTIVITY, HOUSE))
                .checkpointed(new ResidentAuthorityChange.Checkpoint(release, ResidentAuthorityChange.Party.PHYSICAL, BODY)).completed();
        var resume = new ResidentAuthorityChange.Acquire(run.authority.owner(), new OwnerOperationId(TRADE, OwnerOperationId.Kind.ACTIVITY_RESUME, 2), run.authority.generation(), Optional.empty(), tradeGrant.request().activity(),
                ResidentAuthorityChange.Admission.RESUME, Optional.of(tradeGrant.execution()));
        run.authority = run.authority.opened(resume).checkpointed(new ResidentAuthorityChange.Checkpoint(resume, ResidentAuthorityChange.Party.RESUMING_ACTIVITY, TRADE)).completed();
        run.finish(false);
        assertEquals(4, run.source.resources().totalQuantity(SELLER, "minecraft:coal"));
        assertEquals(2, run.destination.resources().unclaimedQuantity(ContainerResourceAccounts.id(new ResourceCustody.Container(RECEIVER)), BUYER, "minecraft:coal"));
        assertEquals(opening.minus(FixedScalar.whole(2)), run.finance.ledger().require(BUYER).balance());
        assertTrue(run.finance.ledger().reservations().isEmpty()); assertTrue(run.destination.resources().claims().isEmpty());
    }
    @Test void unfundedRequestReleasesTheWorkerWithoutTakingStockOrLeavingSellerConsent() {
        var run = Journey.admitted(); var before = run.finance; run.finish(true);
        assertEquals(before, run.finance); assertTrue(run.seller.sales().isEmpty()); assertEquals(6, run.source.resources().totalQuantity(SELLER, "minecraft:coal"));
        assertTrue(run.authority.current().isEmpty()); assertTrue(run.destination.resources().lots().isEmpty());
    }
    @Test void fullDestinationRefusesWithoutLosingCargoThenExplicitReceiverReplacementCompletes() {
        var run = Journey.admitted(); run.fullReceiver = true;
        while (run.refusedResource.isEmpty()) { assertTrue(run.tick < 100); run.step(false); }
        assertTrue(run.finance.receipts().get(TRADE) instanceof FinanceChange.Hold);
        while (run.buyer.job().orElseThrow().phase() != TradeJob.Phase.TO_DESTINATION || run.buyer.resource().isPresent()) { assertTrue(run.tick < 120); run.step(false); }
        var job = run.buyer.job().orElseThrow(); var old = job.place().orElseThrow(); var portion = (ActorContainerItemOrder.Portion.Fungible) old.portion();
        var endpoint = new ShipmentEndpoint.Storage(BUYER, new SubjectId("container:overflow"), SurfaceAnchor.at(8, 71, 0), Optional.empty(), TO);
        run.alternative = Optional.of(new ActorContainerItemOrder(job.id(), ACTOR, ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(portion.sourceAccountId(), portion.sourceCustody(), ContainerResourceAccounts.id((ResourceCustody.Container) endpoint.custody()), endpoint.custody(), portion.claimId(),
                        portion.itemKind(), portion.lotQuantities()),
                endpoint.receivingPort(), endpoint.station(), old.actorSlot(), old.goalOrdinal(), old.goalRevision())); run.alternativeEndpoint = Optional.of(endpoint);
        run.step(false); run.alternative = Optional.empty(); run.alternativeEndpoint = Optional.empty(); run.fullReceiver = false; run.refusedResource = Optional.empty();
        run.finish(false);
        assertEquals(2, run.destination.resources().unclaimedQuantity(ContainerResourceAccounts.id((ResourceCustody.Container) endpoint.custody()), BUYER, "minecraft:coal"));
        assertTrue(run.destination.resources().claims().isEmpty()); assertTrue(run.finance.ledger().reservations().isEmpty());
    }
    @Test void deathAfterTitleHandoffReleasesTheCargoForOrdinaryDropAndPaysSellerOnce() {
        var run = Journey.admitted();
        while (run.destination.cargo().latest(TRADE).orElse(null) == null || run.destination.cargo().latest(TRADE).orElse(null).phase() != ResourceCargoState.Phase.IMPORTED) { assertTrue(run.tick < 100); run.step(false); }
        run.authority = run.authority.died(new ResidentDeathNotice(run.authority.owner(), BODY, 1, new ActorBodyId(ACTOR, 1)));
        run.finish(false);
        assertTrue(run.finance.ledger().reservations().isEmpty()); assertTrue(run.destination.resources().claims().isEmpty());
        assertEquals(2, run.destination.resources().unclaimedQuantity(run.offer.cargo().cargoAccount(), BUYER, "minecraft:coal"));
        assertEquals(ResourceCargoState.Phase.LOST, run.destination.cargo().latest(TRADE).orElse(null).phase());
        assertEquals(TradeSaleChange.Action.COMPLETE, run.seller.sales().get(TRADE).action());
    }
}
