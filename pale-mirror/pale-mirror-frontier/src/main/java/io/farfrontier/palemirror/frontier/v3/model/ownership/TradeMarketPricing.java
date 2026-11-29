package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.market.*;
import java.util.*;

/** Qualified transport advice, not an order, route authority or resource hold.
 * Unknown delivery has no Offer; a known route awaiting food can inform
 * pricing before its cargo enters the buyer's executable supply calculation. */
public final class TradeMarketPricing {
    public record Offer(SubjectId reference, SubjectId buyer, SubjectId seller, SubjectId organizer, String item, int quantity,
            FixedScalar goods, DeliveryCost delivery, boolean collection, long deliveryTicks, long atTick, long expires,
            ProcurementSelection.Departure departure) {
        public Offer(SubjectId reference, SubjectId buyer, SubjectId seller, SubjectId organizer, String item, int quantity,
                FixedScalar goods, DeliveryCost delivery, boolean collection, long deliveryTicks, long atTick, long expires) {
            this(reference, buyer, seller, organizer, item, quantity, goods, delivery, collection, deliveryTicks, atTick, expires,
                    ProcurementSelection.Departure.READY);
        }
        public Offer {
            Objects.requireNonNull(departure);
            Objects.requireNonNull(reference); Objects.requireNonNull(buyer); Objects.requireNonNull(seller); Objects.requireNonNull(organizer);
            Objects.requireNonNull(item); Objects.requireNonNull(goods); Objects.requireNonNull(delivery);
            if (buyer.equals(seller) || !organizer.equals(collection ? buyer : seller) || item.isBlank() || quantity < 1
                    || quantity > 4096 || goods.raw() < 1 || deliveryTicks < 1 || atTick < 0 || expires <= atTick)
                throw new IllegalArgumentException("invalid qualified trade price advice");
        }
        public io.farfrontier.palemirror.frontier.v3.model.supply.SourcingMarket.Offer sourcing(long labourPerTick) {
            if (departure != ProcurementSelection.Departure.READY)
                throw new IllegalStateException("conditional price advice cannot supply a purchase");
            long expense = Math.addExact(delivery.resourceExpense().raw(), Math.multiplyExact(delivery.workerTicks(), labourPerTick));
            return new io.farfrontier.palemirror.frontier.v3.model.supply.SourcingMarket.Offer(reference.value(), item, quantity,
                    goods.raw(), goods.raw(), deliveryTicks, expense, cashFreight());
        }
        long cashFreight() { return collection ? 0 : delivery.resourceExpense().raw(); }
        Offer quantity(int count) { return new Offer(reference, buyer, seller, organizer, item, count, goods, delivery, collection, deliveryTicks, atTick, expires, departure); }
        ProcurementSelection.Offer procurement() { return new ProcurementSelection.Offer(reference,
                Map.of(item, new ProcurementSelection.Line(quantity, goods)), delivery.resourceExpense(), deliveryTicks, delivery.workerTicks(), departure); }
        SellerPriceDiscovery.Offer competing() { return new SellerPriceDiscovery.Offer(seller, quantity, goods, delivery.resourceExpense(), new FixedScalar(cashFreight()), deliveryTicks,
                delivery.workerTicks(), 1, departure); }
    }
    /** A provisioned lane and a current bid for future crop output. It
     * cannot be used as a stock-backed purchase or counted as incoming. */
    public record ProspectiveExport(Offer lane, FixedScalar deliveredCeiling, long buyerCash) {
        public ProspectiveExport {
            Objects.requireNonNull(lane); Objects.requireNonNull(deliveredCeiling);
            if (deliveredCeiling.raw() < 1 || buyerCash < 0 || lane.departure() != ProcurementSelection.Departure.READY)
                throw new IllegalArgumentException("invalid prospective purchase consent");
        }
        public int affordable(long labour) { return affordable(labour, buyerCash); }
        public int affordable(long labour, long remainingBudget) {
            int count = FundedCargoLot.quantity(lane.quantity(), lane.goods().raw(), lane.cashFreight(), Math.min(buyerCash, remainingBudget));
            return supports(count, labour) ? count : 0;
        }
        public boolean supports(int quantity, long labour) {
            if (quantity < 1 || quantity > lane.quantity() || budgetCost(quantity) > buyerCash) return false;
            long cost = Math.addExact(lane.delivery().resourceExpense().raw(), Math.multiplyExact(lane.delivery().workerTicks(), labour));
            return Math.addExact(lane.goods().raw(), Math.ceilDiv(cost, quantity)) <= deliveredCeiling.raw();
        }
        public long budgetCost(int quantity) {
            return Math.addExact(Math.multiplyExact(lane.goods().raw(), quantity), lane.cashFreight());
        }
    }
    /** A buyer's current request is a single economic opportunity across sellers. */
    public static List<ProspectiveExport> preferredProspective(List<ProspectiveExport> candidates, long labour) {
        record BuyerItem(SubjectId buyer, String item) { }
        var chosen = new LinkedHashMap<BuyerItem, ProspectiveExport>();
        candidates.stream().filter(quote -> quote.affordable(labour) > 0)
                .sorted(Comparator.<ProspectiveExport>comparingLong(quote -> {
                    var lane = quote.lane();
                    long freight = Math.addExact(lane.delivery().resourceExpense().raw(), Math.multiplyExact(lane.delivery().workerTicks(), labour));
                    return Math.addExact(lane.goods().raw(), Math.ceilDiv(freight, quote.affordable(labour)));
                }).thenComparingLong(quote -> quote.lane().deliveryTicks()).thenComparing(quote -> quote.lane().seller()))
                .forEach(quote -> chosen.putIfAbsent(new BuyerItem(quote.lane().buyer(), quote.lane().item()), quote));
        return List.copyOf(chosen.values());
    }
    public record Context(Map<String, AcquisitionQuote> acquisitions, Map<String, SellerPriceDiscovery.Market> markets,
            Map<String, Long> conditionalUnitExpenses) {
        public Context {
            acquisitions = Map.copyOf(acquisitions);
            markets = Map.copyOf(markets);
            conditionalUnitExpenses = Map.copyOf(conditionalUnitExpenses);
        }
        public static Context empty() { return new Context(Map.of(), Map.of(), Map.of()); }
    }
    private TradeMarketPricing() { }
    public static Context assess(GoodsTradeRules rules, GoodsParticipantView own, Map<SubjectId, GoodsParticipantView> peers,
            List<Offer> offered, long tick) {
        if (offered.isEmpty()) return Context.empty();
        var views = new HashMap<>(peers); views.put(own.participant().party().id(), own);
        var eligible = new ArrayList<Offer>(); var affordable = new ArrayList<Offer>();
        var conditional = new ArrayList<Offer>();
        for (var offer : offered) {
            if (offer.atTick() > tick || offer.expires() <= tick) continue;
            var buyer = views.get(offer.buyer());
            if (buyer == null || buyer.awaitingReview().contains(offer.item())
                    || !buyer.participant().known().stream().anyMatch(peer -> peer.party().id().equals(offer.seller()))) continue;
            var need = buyer.supplyPlan().orElseThrow().require(offer.item());
            long missing = Math.addExact(need.production(), Math.max(need.purchase(), need.recoveryProduction()));
            // Price the actual transport alternative before allocating the
            // shared budget. A shortage with no offer cannot reserve the cash
            // needed to assess a different one. The finance view already
            // excludes actual holds; the sourcing plan allocates it only once.
            long cash = buyer.availableMoney().raw();
            if (missing > 0 && cash > offer.cashFreight()) eligible.add(offer.quantity(Math.toIntExact(Math.min(offer.quantity(), missing))));
            int quantity = FundedCargoLot.quantity(Math.toIntExact(Math.min(offer.quantity(), missing)), offer.goods().raw(), offer.cashFreight(), cash);
            // Invoice rounding belongs to the whole lot, not a fictitious free
            // trip for a smaller parcel. This loop is bounded by offered cargo.
            while (quantity > 0 && Math.multiplyExact(quantity,
                    Math.addExact(offer.goods().raw(), Math.ceilDiv(offer.cashFreight(), quantity))) > cash) quantity--;
            if (quantity > 0) {
                var funded = offer.quantity(quantity);
                if (offer.departure() == ProcurementSelection.Departure.READY) affordable.add(funded);
                else if (offer.buyer().equals(own.participant().party().id())) conditional.add(funded);
            }
        }
        if (eligible.isEmpty()) return Context.empty();
        long labour = rules.supplyPlanning().sourcing().orElseThrow().labourValuePerTick();
        var acquisitions = new TreeMap<String, AcquisitionQuote>(); var markets = new TreeMap<String, SellerPriceDiscovery.Market>();
        var conditionalUnitExpenses = new TreeMap<String, Long>();
        for (var item : rules.supplyPlanning().commodities().keySet()) {
            var ownOffers = affordable.stream().filter(offer -> offer.buyer().equals(own.participant().party().id()) && offer.item().equals(item)).toList();
            var selected = preferred(own, item, ownOffers, labour);
            selected.ifPresent(offer -> acquisitions.put(item, new AcquisitionQuote(offer.goods(),
                    new FixedScalar(Math.ceilDiv(offer.delivery().resourceExpense().raw(), offer.quantity())))));
            if (selected.isEmpty()) {
                var ownConditional = conditional.stream().filter(offer -> offer.item().equals(item)).toList();
                preferred(own, item, ownConditional, labour).ifPresent(offer -> conditionalUnitExpenses.put(item,
                        Math.addExact(offer.goods().raw(), Math.ceilDiv(offer.delivery().resourceExpense().raw(), offer.quantity()))));
            }
            var buyers = new ArrayList<SellerPriceDiscovery.Demand>();
            for (var buyer : views.values()) {
                if (buyer.participant().party().id().equals(own.participant().party().id())) continue;
                var choices = eligible.stream().filter(offer -> offer.buyer().equals(buyer.participant().party().id()) && offer.item().equals(item)).toList();
                var local = preferred(buyer, item, choices.stream().filter(offer -> offer.seller().equals(own.participant().party().id())).toList(), labour);
                if (local.isEmpty()) continue;
                var offer = local.orElseThrow(); var rivals = new ArrayList<SellerPriceDiscovery.Offer>();
                var alternatives = affordable.stream().filter(value -> value.buyer().equals(buyer.participant().party().id()) && value.item().equals(item)).toList();
                for (var seller : alternatives.stream().map(Offer::seller).filter(id -> !id.equals(offer.seller())).distinct().toList())
                    preferred(buyer, item, alternatives.stream().filter(value -> value.seller().equals(seller)).toList(), labour).ifPresent(value -> rivals.add(value.competing()));
                var commodity = rules.policies().get(buyer.participant().policy()).stream().filter(value -> value.itemKind().equals(item)).findFirst().orElseThrow();
                buyers.add(new SellerPriceDiscovery.Demand(buyer.participant().party().id(), offer.quantity(), buyer.availableMoney(),
                        GoodsParticipantPricing.bid(buyer.participant(), commodity), FixedScalar.ZERO, rivals, offer.delivery().resourceExpense(), 1,
                        new FixedScalar(offer.cashFreight()), buyer.supplyPlan().orElseThrow().require(item).deadlineTicks(), offer.deliveryTicks(),
                        offer.delivery().workerTicks(), labour, offer.departure()));
            }
            markets.put(item, new SellerPriceDiscovery.Market(buyers));
        }
        return new Context(acquisitions, markets, conditionalUnitExpenses);
    }
    /** Alternative crews/accounts of one seller quote do not multiply that
     * seller's consent. Keep one preferred transport option per seller/item. */
    public static List<io.farfrontier.palemirror.frontier.v3.model.supply.SourcingMarket.Offer> sourcingOffers(
            io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Plan needs, SubjectId buyer, List<Offer> offers, long labour, long tick) {
        var groups = offers.stream().filter(offer -> offer.departure() == ProcurementSelection.Departure.READY
                        && offer.buyer().equals(buyer) && offer.atTick() <= tick && offer.expires() > tick)
                .collect(java.util.stream.Collectors.groupingBy(offer -> offer.seller().value() + "/" + offer.item(), TreeMap::new, java.util.stream.Collectors.toList()));
        var result = new ArrayList<io.farfrontier.palemirror.frontier.v3.model.supply.SourcingMarket.Offer>();
        for (var choices : groups.values()) {
            var item = choices.getFirst().item(); var need = needs.require(item);
            long quantity = Math.addExact(need.production(), Math.max(need.purchase(), need.recoveryProduction()));
            if (quantity == 0) continue;
            var requirement = new ProcurementSelection.Requirement(item, Math.toIntExact(Math.min(Integer.MAX_VALUE, quantity)), need.deadlineTicks());
            new ProcurementSelection().preferred(requirement, choices.stream().map(Offer::procurement).toList(), labour)
                    .flatMap(value -> choices.stream().filter(offer -> offer.reference().equals(value.id())).findFirst())
                    .ifPresent(value -> result.add(value.sourcing(labour)));
        }
        return List.copyOf(result);
    }
    private static Optional<Offer> preferred(GoodsParticipantView buyer, String item, List<Offer> options, long labour) {
        if (options.isEmpty()) return Optional.empty();
        var need = buyer.supplyPlan().orElseThrow().require(item);
        int quantity = options.stream().mapToInt(Offer::quantity).max().orElseThrow();
        var picked = new ProcurementSelection().preferred(new ProcurementSelection.Requirement(item, quantity, need.deadlineTicks()),
                options.stream().map(Offer::procurement).toList(), labour);
        return picked.flatMap(value -> options.stream().filter(offer -> offer.reference().equals(value.id())).findFirst());
    }
}
