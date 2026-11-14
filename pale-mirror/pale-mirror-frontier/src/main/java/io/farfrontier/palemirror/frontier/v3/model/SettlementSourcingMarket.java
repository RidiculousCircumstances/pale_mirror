package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import java.util.*;

/** Canonical economic facts -> pure sourcing advice; no recursive participant views or ledger writes. */
final class SettlementSourcingMarket {
    private record Facts(Map<String, Long> references, List<SourcingMarket.Offer> offers) {
        private Facts { references = Map.copyOf(references); offers = List.copyOf(offers); }
    }
    private record Query(GoodsParticipant buyer, long tick) { }
    private static final ImmutableSnapshotView<Query, Facts> FACTS = new ImmutableSnapshotView<>(4, 256);
    static SourcingMarket read(FrontierWorldState state, GoodsParticipant buyer, List<SupplyPlanner.Process> capacities, long now) {
        return costs(state, buyer, capacities.stream().map(ProductionCost::from).toList(), now);
    }
    static SourcingMarket costs(FrontierWorldState state, GoodsParticipant buyer, List<ProductionCost> capacities, long now) {
        if (now < 0) throw new IllegalArgumentException("negative sourcing instant");
        var tradeRules = state.bootstrap().ruleset().goodsTrade();
        var selection = tradeRules.supplyPlanning().sourcing();
        if (selection.isEmpty()) return SourcingMarket.none();
        var policy = selection.orElseThrow();
        // Equipment and production compare different capacities against the same
        // current market. Share only observed offers, never their allocation or
        // the resulting make-or-buy decision. A draft reservation changes state.
        var facts = FACTS.get(state, new Query(buyer, now), () -> observe(state, buyer, now));
        return new SourcingMarket(state.inventory().economics().availableToReserve(buyer.party().id()).raw(),
                policy.switchingSavingsPermille(), SourcingValuation.costs(capacities, facts.references(), facts.offers(),
                        policy.labourValuePerTick()), facts.offers());
    }
    private static Map<String, Long> references(FrontierWorldState state, GoodsParticipant buyer) {
        var tradeRules = state.bootstrap().ruleset().goodsTrade(); var trade = state.companies().goodsTrade();
        var references = new TreeMap<String, Long>();
        tradeRules.policies().get(buyer.policy()).forEach(commodity -> references.put(commodity.itemKind(),
                trade.priceHistory().reference(commodity.itemKind(), tradeRules.pricing().recencyTicks()).orElse(commodity.minimumSellPrice()).raw()));
        return Map.copyOf(references);
    }
    private record Candidate(GoodsTradeOrder order, Optional<GoodsParticipant> seller, boolean eligible, int quantity) { }
    private static Optional<Candidate> candidate(FrontierWorldState state, GoodsTradeOrder order, Set<String> referenced, long now) {
        if (order.expiresAtTick() <= now || order.availableQuantity() == 0 || !referenced.contains(order.itemKind())) return Optional.empty();
        var seller = Optional.ofNullable(state.companies().goodsTrade().participants().participants().get(order.party().id()));
        boolean eligible = seller.filter(value -> GoodsParticipantStorage.eligible(state, value, order.containerId(), order.itemKind())).isPresent();
        int quantity = eligible ? Math.min(GoodsTransportOptions.maximumQuantity(state, order.itemKind()), Math.min(order.availableQuantity(),
                GoodsParticipantStorage.unclaimed(state, seller.orElseThrow(), order.containerId(), order.itemKind()))) : 0;
        return Optional.of(new Candidate(order, seller, eligible, quantity));
    }
    private static String pool(GoodsTradeOrder order) { return order.party().id().value() + "|" + order.containerId().value() + "|" + order.itemKind(); }
    /** The complete addressed quote/stock/funding/provisioning basis. Validation
     * observes facts and clocks, never solves a cargo size, crew or sourcing choice. */
    static final class Read {
        private final FrontierBootstrap bootstrap;
        private final GoodsParticipant buyer;
        private final boolean enabled;
        private final long budget, at;
        private final List<GoodsTradeOrder> orders;
        private final List<Candidate> candidates;
        private final List<GoodsProcurementTransport.Read> quotes;
        private final Facts facts;
        private Read(FrontierWorldState state, GoodsParticipant buyer, long at, long budget, List<GoodsTradeOrder> orders,
                     List<Candidate> candidates, List<GoodsProcurementTransport.Read> quotes, Facts facts) {
            bootstrap = state.bootstrap(); this.buyer = buyer; this.at = at; this.budget = budget;
            enabled = bootstrap.ruleset().goodsTrade().supplyPlanning().sourcing().isPresent();
            this.orders = List.copyOf(orders); this.candidates = List.copyOf(candidates); this.quotes = List.copyOf(quotes); this.facts = facts;
        }
        SourcingMarket market(List<ProductionCost> capacities) {
            if (!enabled) return SourcingMarket.none();
            var policy = bootstrap.ruleset().goodsTrade().supplyPlanning().sourcing().orElseThrow();
            return new SourcingMarket(budget, policy.switchingSavingsPermille(),
                    SourcingValuation.costs(capacities, facts.references(), facts.offers(), policy.labourValuePerTick()), facts.offers());
        }
        boolean current(FrontierWorldState state, long now) {
            if (state.bootstrap() != bootstrap || now < at || !buyer.equals(state.companies().goodsTrade().participants().participants().get(buyer.party().id()))) return false;
            if (!enabled) return true;
            if (budget != state.inventory().economics().availableToReserve(buyer.party().id()).raw()
                    || !facts.references().equals(references(state, buyer)) || !orders.equals(GoodsSaleQuotes.forBuyer(state.companies().goodsTrade(), buyer.party()))) return false;
            var fresh = new ArrayList<Candidate>();
            for (var order : orders) candidate(state, order, facts.references().keySet(), now).ifPresent(fresh::add);
            return candidates.equals(fresh) && quotes.stream().allMatch(read -> read.current(state, now));
        }
    }
    static Preparation prepare(FrontierWorldState state, GoodsParticipant buyer, long now) {
        if (now < 0) throw new IllegalArgumentException("negative sourcing instant");
        return new Preparation(state, buyer, now);
    }
    static final class Preparation {
        private final FrontierWorldState snapshot;
        private final GoodsParticipant buyer;
        private final long at;
        private long budget;
        private List<GoodsTradeOrder> orders;
        private Map<String, Long> references;
        private final List<Candidate> candidates = new ArrayList<>();
        private final List<GoodsProcurementTransport.Read> quotes = new ArrayList<>();
        private final Map<String, SourcingMarket.Offer> offers = new TreeMap<>();
        private int cursor;
        private Candidate pending;
        private GoodsProcurementTransport.Preparation quotation;
        private Read result;
        private Preparation(FrontierWorldState snapshot, GoodsParticipant buyer, long at) { this.snapshot = snapshot; this.buyer = buyer; this.at = at; }
        boolean advance(PreparationSliceBudget grant) {
            if (result != null) return true;
            if (orders == null) {
                if (!grant.tryAcquire()) return false;
                boolean enabled = snapshot.bootstrap().ruleset().goodsTrade().supplyPlanning().sourcing().isPresent();
                references = enabled ? references(snapshot, buyer) : Map.of();
                orders = enabled ? GoodsSaleQuotes.forBuyer(snapshot.companies().goodsTrade(), buyer.party()) : List.of();
                budget = enabled ? snapshot.inventory().economics().availableToReserve(buyer.party().id()).raw() : 0;
            }
            while (quotation != null || cursor < orders.size()) {
                if (quotation != null) {
                    if (!quotation.advance(grant)) return false;
                    var read = quotation.result(); quotes.add(read);
                    if (read.quote().isPresent()) {
                        var delivery = read.quote().orElseThrow(); var order = pending.order();
                        offers.put(pool(order), new SourcingMarket.Offer(pool(order), order.itemKind(), delivery.quantity(), order.unitPriceLimit().raw(),
                                order.unitPriceLimit().raw(), delivery.deliveryTicks(), delivery.transport()));
                    }
                    quotation = null; pending = null; continue;
                }
                if (!grant.tryAcquire()) return false;
                var selected = candidate(snapshot, orders.get(cursor++), references.keySet(), at);
                if (selected.isEmpty()) continue;
                var value = selected.orElseThrow(); candidates.add(value);
                if (!value.eligible() || value.quantity() == 0 || offers.containsKey(pool(value.order()))) continue;
                pending = value; var order = value.order();
                quotation = GoodsProcurementTransport.prepare(snapshot, value.seller().orElseThrow(), order.containerId(), buyer,
                        order.itemKind(), value.quantity(), order.unitPriceLimit().raw(), budget, at);
            }
            result = new Read(snapshot, buyer, at, budget, orders, candidates, quotes, new Facts(references, List.copyOf(offers.values()))); return true;
        }
        Read result() {
            if (result == null) throw new IllegalStateException("sourcing market observation is not complete");
            return result;
        }
    }
    private static Facts observe(FrontierWorldState state, GoodsParticipant buyer, long now) {
        var references = references(state, buyer); var trade = state.companies().goodsTrade();
        var offers = new TreeMap<String, SourcingMarket.Offer>();
        for (var order : GoodsSaleQuotes.forBuyer(trade, buyer.party())) {
            var selected = candidate(state, order, references.keySet(), now);
            if (selected.isEmpty()) continue;
            var value = selected.orElseThrow();
            if (!value.eligible() || value.quantity() == 0 || offers.containsKey(pool(order))) continue;
            var seller = value.seller().orElseThrow(); int quantity = value.quantity(); String pool = pool(order);
            var quote = GoodsProcurementTransport.best(state, seller, order.containerId(), buyer, order.itemKind(), quantity,
                    order.unitPriceLimit().raw(), state.inventory().economics().availableToReserve(buyer.party().id()).raw(), now);
            if (quote.isEmpty()) continue;
            var delivery = quote.orElseThrow();
            offers.put(pool, new SourcingMarket.Offer(pool, order.itemKind(), delivery.quantity(), order.unitPriceLimit().raw(),
                    order.unitPriceLimit().raw(), delivery.deliveryTicks(), delivery.transport()));
        }
        return new Facts(references, List.copyOf(offers.values()));
    }
    private SettlementSourcingMarket() { }
}
