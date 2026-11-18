package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.market.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import java.util.*;

/** Adapt independent facts to the existing participant policy and price policy.
 * There is no matching, reservation, route or mutation authority in a quote. */
public final class TradeQuotePlanning {
    public record Quote(GoodsParticipant participant, List<GoodsParticipantPolicy.Intent> intents, long expires) {
        public Quote { intents = List.copyOf(intents); }
    }
    private TradeQuotePlanning() { }
    public static Quote calculate(FrontierRuleset rules, TradeOwnerState state, ResourceStockState stock, Collection<ContainerRecord> stores,
            FinanceOwnerState money, OwnedProductionDemand.Result needs, long tick) {
        var available = OwnedStockAvailability.stored(stock, stores); var facts = new HashMap<String, GoodsParticipantView.Stock>();
        var catalog = rules.goodsTrade().policies().get(state.participant().policy());
        for (var commodity : catalog) {
            int held = available.getOrDefault(commodity.itemKind(), 0);
            int promised = Math.toIntExact(state.incoming().getOrDefault(commodity.itemKind(), 0L));
            // Consent that has not reached the stock owner is also an obligation.
            // Once admitted, the real claim/export already reduces stored stock.
            int awaiting = state.sales().values().stream().filter(sale -> sale.action() == TradeSaleChange.Action.RESERVE && sale.agreement().item().equals(commodity.itemKind()))
                    .filter(sale -> Optional.ofNullable(stock.cargo().entry(sale.agreement().buyer(), sale.agreement().id()))
                        .filter(entry -> entry.permit().delivery().equals(sale.agreement().id()) && entry.phase() != ResourceCargoState.Phase.CANCELLED).isEmpty())
                    .mapToInt(sale -> sale.agreement().quantity()).sum();
            facts.put(commodity.itemKind(), new GoodsParticipantView.Stock(held, Math.max(0, held - awaiting), promised));
        }
        var cash = money.ledger().availableToReserve(state.owner().subject()); var participant = state.participant();
        var view = new GoodsParticipantView(participant, state.residents().size(), cash, facts, Map.of(), Optional.of(needs.supply()));
        var prices = new HashMap<String, MarketPricePolicy.Quote>(); var policy = new MarketPricePolicy();
        for (var commodity : catalog) {
            int target = view.target(commodity); var held = facts.get(commodity.itemKind());
            long shortage = Math.max(0, target - held.unclaimedInStorage() - held.expectedIncoming());
            int pressure = (int) Math.min(1000L, Math.multiplyExact(shortage, 1000L) / Math.max(1, target));
            var context = new MarketPricePolicy.Context(FixedScalar.ZERO, Optional.empty(), pressure, SellerPriceDiscovery.Market.empty(), Optional.empty());
            prices.put(commodity.itemKind(), policy.review(commodity.minimumSellPrice(), commodity.maximumBuyPrice(), commodity.minimumSellPrice(), view.saleable(commodity),
                    Optional.empty(), Optional.ofNullable(participant.prices().get(commodity.itemKind())), tick, rules.goodsTrade().pricing(), context));
        }
        var reviewed = new GoodsParticipant(participant.party(), participant.policy(), participant.settlementId(), participant.known(), participant.reviewRevision() + 1,
                "OWNED_ECONOMIC_QUOTE", tick, prices);
        var current = new GoodsParticipantView(reviewed, state.residents().size(), cash, facts, Map.of(), Optional.of(needs.supply()));
        var intents = new ArrayList<>(GoodsParticipantPolicies.require(reviewed).decide(current, rules.goodsTrade()));
        // Domestic production is also a prospective purchase alternative. This
        // interest grants no order: actual routes, money and local costs must
        // still win the shared make-or-buy calculation before consent.
        for (var commodity : catalog) if (intents.stream().noneMatch(value -> value.itemKind().equals(commodity.itemKind()))) {
            var demand = needs.supply().require(commodity.itemKind());
            long amount = Math.addExact(demand.purchase(), demand.production());
            if (amount > 0 && cash.raw() > 0) intents.add(new GoodsParticipantPolicy.Intent(commodity.itemKind(), GoodsTradeOrder.Side.BUY,
                    Math.toIntExact(Math.min(rules.goodsTrade().supplyPlanning().maximumOrderItems(), amount)), GoodsParticipantPricing.bid(reviewed, commodity)));
        }
        return new Quote(reviewed, intents, Math.addExact(tick, rules.goodsTrade().orderLifetime()));
    }
}
