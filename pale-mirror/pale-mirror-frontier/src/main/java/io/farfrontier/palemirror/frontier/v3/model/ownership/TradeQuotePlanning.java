package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.market.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import java.util.*;

/** Adapt independent facts to the existing participant policy and price policy.
 * There is no matching, reservation, route or mutation authority in a quote. */
public final class TradeQuotePlanning {
    public record Quote(GoodsParticipant participant, List<GoodsParticipantPolicy.Intent> intents, long expires, GoodsParticipantView view, Optional<TradeExchangeIntent> exchange) {
        public Quote(GoodsParticipant participant, List<GoodsParticipantPolicy.Intent> intents, long expires, GoodsParticipantView view) {
            this(participant, intents, expires, view, Optional.empty());
        }
        public Quote { intents = List.copyOf(intents); Objects.requireNonNull(exchange); }
    }
    private TradeQuotePlanning() { }
    public static Quote calculate(FrontierRuleset rules, TradeOwnerState state, ResourceStockState stock, Collection<ContainerRecord> stores,
            FinanceOwnerState money, OwnedProductionDemand.Result needs, long tick) {
        return calculate(rules, state, stock, stores, money, needs, List.of(), Map.of(), tick);
    }
    public static Quote calculate(FrontierRuleset rules, TradeOwnerState state, ResourceStockState stock, Collection<ContainerRecord> stores,
            FinanceOwnerState money, OwnedProductionDemand.Result needs, List<TradeMarketPricing.Offer> offers, Map<SubjectId, GoodsParticipantView> peers, long tick) {
        return calculate(rules, state, stock, stores, money, needs, offers, peers, Map.of(), tick);
    }
    public static Quote calculate(FrontierRuleset rules, TradeOwnerState state, ResourceStockState stock, Collection<ContainerRecord> stores,
            FinanceOwnerState money, OwnedProductionDemand.Result needs, List<TradeMarketPricing.Offer> offers,
            Map<SubjectId, GoodsParticipantView> peers, Map<String, Long> indicativeExpenses, long tick) {
        return calculate(rules, state, stock, stores, money, needs, offers, peers, indicativeExpenses, state.incoming(), tick);
    }
    public static Quote calculate(FrontierRuleset rules, TradeOwnerState state, ResourceStockState stock, Collection<ContainerRecord> stores,
            FinanceOwnerState money, OwnedProductionDemand.Result needs, List<TradeMarketPricing.Offer> offers,
            Map<SubjectId, GoodsParticipantView> peers, Map<String, Long> indicativeExpenses, Map<String, Long> incoming, long tick) {
        var quotingSupply = needs.quotingSupply();
        var available = OwnedStockAvailability.stored(stock, stores); var facts = new HashMap<String, GoodsParticipantView.Stock>();
        var catalog = rules.goodsTrade().policies().get(state.participant().policy());
        for (var commodity : catalog) {
            int held = available.getOrDefault(commodity.itemKind(), 0);
            int promised = Math.toIntExact(incoming.getOrDefault(commodity.itemKind(), 0L));
            // Consent that has not reached the stock owner is also an obligation.
            // Once admitted, the real claim/export already reduces stored stock.
            int awaiting = state.sales().values().stream().filter(sale -> sale.action() == TradeSaleChange.Action.RESERVE && sale.agreement().item().equals(commodity.itemKind()))
                    .mapToInt(sale -> awaiting(stock, sale.agreement())).sum();
            int freeForSale = Math.toIntExact(Math.min(held, stock.allocations().available(commodity.itemKind(), Optional.empty())));
            // A fungible lot can be unclaimed in the ledger but already
            // assigned by its stock owner to a production step.
            facts.put(commodity.itemKind(), new GoodsParticipantView.Stock(held, Math.max(0, held - awaiting), promised,
                    held - freeForSale));
        }
        var cash = money.ledger().availableToReserve(state.owner().subject()); var participant = state.participant();
        var exposure = state.fundedReceivables(money);
        var view = new GoodsParticipantView(participant, state.residents().size(), cash, facts, Map.of(), Optional.of(quotingSupply), Set.of(), exposure);
        var prices = new HashMap<String, MarketPricePolicy.Quote>(); var policy = new MarketPricePolicy();
        var contexts = new HashMap<String, MarketPricePolicy.Context>();
        var references = new TreeMap<String, FixedScalar>(); catalog.forEach(commodity -> references.put(commodity.itemKind(), commodity.minimumSellPrice()));
        var fuels = rules.production().fuels();
        var fuelNeeds = TradeMarketPricing.interchangeableFuelNeeds(fuels, quotingSupply);
        var market = TradeMarketPricing.assess(rules.goodsTrade(), view, peers, offers, fuels, tick);
        var floors = GoodsProductionPricing.floors(rules.production(), rules.workCatalog(), references);
        for (var commodity : catalog) {
            int target = view.target(commodity);
            // Purchase already accounts for stock, incoming and backed local
            // production, including upstream inputs with no reserve target.
            var item = commodity.itemKind();
            long shortage = quotingSupply.require(item).purchase();
            var production = needs.valuation();
            var acquisition = Optional.ofNullable(market.acquisitions().get(item));
            var deferredExpense = market.conditionalUnitExpenses().getOrDefault(item, indicativeExpenses.get(item));
            var alternative = fuelNeeds.get(item);
            if (alternative != null && (acquisition.isPresent() || deferredExpense != null))
                shortage = Math.max(shortage, alternative.quantity());
            int pressure = (int) Math.min(1000L, Math.multiplyExact(shortage, 1000L) / Math.max(1, target));
            var economics = production.processes().isEmpty() && acquisition.isEmpty() && deferredExpense == null ? Optional.<ResourceEconomicValue>empty()
                    : Optional.of(GoodsEconomicPricing.assess(rules.goodsTrade(), view, commodity.itemKind(), references, production,
                            acquisition, Optional.empty(), deferredExpense == null ? OptionalLong.empty() : OptionalLong.of(deferredExpense)));
            var context = new MarketPricePolicy.Context(floors.getOrDefault(commodity.itemKind(), FixedScalar.ZERO),
                    Optional.ofNullable(production.alternatives().get(commodity.itemKind())), pressure, market.markets().getOrDefault(commodity.itemKind(), SellerPriceDiscovery.Market.empty()),
                    acquisition, economics, view.operatingRecoveryCash());
            contexts.put(item, context);
            prices.put(commodity.itemKind(), policy.review(commodity.minimumSellPrice(), commodity.maximumBuyPrice(), commodity.minimumSellPrice(), view.releasableStock(commodity),
                    Optional.empty(), Optional.ofNullable(participant.prices().get(commodity.itemKind())), tick, rules.goodsTrade().pricing(), context));
        }
        var reviewed = new GoodsParticipant(participant.party(), participant.policy(), participant.settlementId(), participant.known(), participant.reviewRevision() + 1,
                "OWNED_ECONOMIC_QUOTE", tick, GoodsParticipantPricing.chooseRecoverySale(prices, contexts, catalog, rules.goodsTrade().pricing()));
        var current = new GoodsParticipantView(reviewed, state.residents().size(), cash, facts, Map.of(), Optional.of(quotingSupply), Set.of(), exposure);
        var intents = new ArrayList<>(GoodsParticipantPolicies.require(reviewed).decide(current, rules.goodsTrade()));
        // Unpriced acquisitions need a published interest to discover real
        // transport offers. A releasable lot may coexist with uncovered later
        // demand; selling it must not withdraw that demand from discovery.
        // Only the accepted make-or-buy portfolio authorizes execution.
        long inquiryCash = Math.addExact(cash.raw(), saleInquiryCeiling(rules, reviewed, needs, available));
        for (var commodity : catalog) {
            var item = commodity.itemKind();
            var existing = intents.stream().filter(value -> value.itemKind().equals(item)).findFirst();
            if (existing.filter(value -> value.side() == GoodsTradeOrder.Side.BUY).isPresent()) continue;
            var demand = quotingSupply.require(item);
            long amount = existing.isPresent() ? demand.purchase() : Math.addExact(demand.purchase(), demand.production());
            var alternative = fuelNeeds.get(item);
            // Advertise one uncovered heat need in terms of actual seller fuel.
            // This is discovery only, never a purchase or another allocation.
            if (alternative != null && (indicativeExpenses.containsKey(item) || market.acquisitions().containsKey(item)
                    || market.conditionalUnitExpenses().containsKey(item))) amount = Math.max(amount, alternative.quantity());
            if (amount > 0 && inquiryCash > 0) intents.add(new GoodsParticipantPolicy.Intent(item, GoodsTradeOrder.Side.BUY,
                    Math.toIntExact(Math.min(rules.goodsTrade().supplyPlanning().maximumOrderItems(), amount)), GoodsParticipantPricing.bid(reviewed, commodity)));
        }
        var exchange = needs.definition().flatMap(OwnedProductionDemand.Definition::exchange)
                .filter(cycle -> cycle.sale().order().lane().expires() > tick && cycle.sale().receiptTick().orElseThrow() >= tick)
                .map(cycle -> TradeExchangeIntent.planned(cycle, needs.coverage().orElseThrow().capturedTick(), needs.definition().orElseThrow().window().ticks()));
        // The current owner-approved exchange may expose its first finite lot,
        // even when the ordinary reserve policy protects that commodity. Actual
        // claims, buyer funding and dispatch are still checked independently.
        exchange.ifPresent(goal -> {
            int held = Math.min(Math.max(0, facts.get(goal.saleItem()).unclaimedInStorage() - facts.get(goal.saleItem()).protectedMinimum()), goal.saleQuantity());
            if (held > 0) {
                intents.removeIf(intent -> intent.side() == GoodsTradeOrder.Side.SELL && intent.itemKind().equals(goal.saleItem()));
                var commodity = catalog.stream().filter(value -> value.itemKind().equals(goal.saleItem())).findFirst().orElseThrow();
                intents.add(new GoodsParticipantPolicy.Intent(goal.saleItem(), GoodsTradeOrder.Side.SELL, held, GoodsParticipantPricing.ask(reviewed, commodity)));
            }
        });
        return new Quote(reviewed, intents, Math.addExact(tick, rules.goodsTrade().orderLifetime()), current, exchange);
    }
    public record SellerOutlook(TradeOwnerState trade, Map<String, Integer> additionalOutput) {
        public SellerOutlook { additionalOutput = Map.copyOf(additionalOutput); }
    }
    /** Quote discovery can ask the price of an exchange before choosing it.
     * Mutually exclusive source bounds are never summed, reserved or exposed
     * as current purchasing money. Complete trials must find a funded buyer. */
    public static long saleInquiryCeiling(FrontierRuleset rules, GoodsParticipant participant, OwnedProductionDemand.Result needs,
            Map<String, Integer> stored) {
        long ceiling = needs.supply().economy().map(plan -> plan.inquiryCash(0)).orElse(0L);
        for (var commodity : rules.goodsTrade().policies().get(participant.policy())) {
            String item = commodity.itemKind();
            long lot = Math.min(rules.goodsTrade().supplyPlanning().maximumOrderItems(),
                    Math.addExact((long) stored.getOrDefault(item, 0), needs.sourceCapacity().getOrDefault(item, 0)));
            ceiling = Math.max(ceiling, Math.multiplyExact(lot, GoodsParticipantPricing.ask(participant, commodity).raw()));
        }
        return ceiling;
    }

    /** An accepted seller quote can inform a prospective bid before the road
     * is known. Only qualified transport offers enter executable sourcing. */
    public static Map<String, Long> indicativeExpenses(FrontierBootstrap bootstrap, TradeOwnerState buyer,
            FinanceOwnerState money, OwnedProductionDemand.Result production, Collection<SellerOutlook> sellers, long tick) {
        var needs = production.quotingSupply();
        long cash = money.ledger().availableToReserve(buyer.owner().subject()).raw();
        if (cash == 0 || sellers.isEmpty()) return Map.of();
        var rules = bootstrap.ruleset();
        var life = rules.residentLife();
        var food = life.foods().foods().values().stream().min(Comparator.comparing(FoodCatalog.Food::itemKind)).orElseThrow();
        var ration = rules.goodsTrade().policies().get(buyer.participant().policy()).stream()
                .filter(value -> value.itemKind().equals(food.itemKind())).findFirst().orElse(null);
        if (ration == null) return Map.of();
        var foodPrice = GoodsTransportValuation.replacement(buyer.participant(), ration, Optional.of(production.valuation()));
        var origin = FrontierWorldStateSupport.settlement(bootstrap, buyer.owner().subject()).anchor();
        var estimates = new HashMap<String, Long>();
        var fuelNeeds = TradeMarketPricing.interchangeableFuelNeeds(rules.production().fuels(), needs);
        for (var outlook : sellers) {
            var seller = outlook.trade();
            if (seller.quoteExpires() <= tick || seller.participant().reviewedAtTick() > tick
                    || seller.owner().equals(buyer.owner()) || !seller.owner().world().equals(buyer.owner().world())
                    || !buyer.participant().knows(seller.participant().party(), seller.owner().subject())) continue;
            var supply = new ArrayList<GoodsParticipantPolicy.Intent>();
            seller.intents().stream().filter(intent -> intent.side() == GoodsTradeOrder.Side.SELL
                    && intent.limit().raw() <= cash && needs.demands().containsKey(intent.itemKind())).forEach(supply::add);
            for (var commodity : rules.goodsTrade().policies().get(seller.participant().policy())) {
                var item = commodity.itemKind();
                int quantity = outlook.additionalOutput().getOrDefault(item, 0);
                if (quantity <= 0 || !needs.demands().containsKey(item) || !buyer.permitsPurchaseFrom(seller, item)) continue;
                var ask = GoodsParticipantPricing.ask(seller.participant(), commodity);
                if (ask.raw() <= cash) supply.add(new GoodsParticipantPolicy.Intent(item, GoodsTradeOrder.Side.SELL, quantity, ask));
            }
            if (supply.isEmpty()) continue;
            var source = FrontierWorldStateSupport.settlement(bootstrap, seller.owner().subject()).anchor();
            var trip = ProcurementTravelForecast.provisional(rules, source, origin, TransportOrganization.Itinerary.DESTINATION_COLLECTION);
            long provisions = GoodsTransportValuation.estimate(life, food, foodPrice, tick, trip.journeyTicks(), 1).resourceExpense().raw();
            for (var offer : supply) {
                var demand = needs.require(offer.itemKind());
                long uncovered = Math.addExact(demand.production(), Math.max(demand.purchase(), demand.recoveryProduction()));
                var alternative = fuelNeeds.get(offer.itemKind());
                if (alternative != null) uncovered = Math.max(uncovered, alternative.quantity());
                int quantity = FundedCargoLot.quantity(Math.toIntExact(Math.min(uncovered, offer.quantity())), offer.limit().raw(), 0L, cash);
                if (quantity > 0) estimates.merge(offer.itemKind(), Math.addExact(offer.limit().raw(), Math.ceilDiv(provisions, quantity)), Math::min);
            }
        }
        return Map.copyOf(estimates);
    }
    private static int awaiting(ResourceStockState stock, TradeAgreement agreement) {
        var entries = switch (agreement.delivery()) {
            case TradeAgreement.Courier ignored -> List.of(Optional.ofNullable(stock.cargo().entry(agreement.buyer(), agreement.id())));
            case TradeAgreement.Provisions provisions -> List.of(Optional.ofNullable(stock.cargo().entry(agreement.buyer(), provisions.parcel())));
            case TradeAgreement.Group group -> group.parcels().stream().map(id -> Optional.ofNullable(stock.cargo().entry(group.owner(), id))).toList();
        };
        int reserved = entries.stream().flatMap(Optional::stream).filter(entry -> entry.phase() != ResourceCargoState.Phase.CANCELLED)
                .mapToInt(entry -> entry.permit().claim().quantity()).sum();
        return Math.max(0, agreement.quantity() - reserved);
    }
}
