package io.farfrontier.palemirror.frontier.v3.model;

import java.util.*;

/** Closed composition: only the producer-declared policy key selects a strategy. */
public final class GoodsParticipantPolicies {
    private static final Map<GoodsPolicyKind, GoodsParticipantPolicy> POLICIES = register(List.of(
            new StockTargetPolicy(GoodsPolicyKind.PUBLIC_SETTLEMENT), new StockTargetPolicy(GoodsPolicyKind.OWN_ACCOUNT_COMPANY)));
    private GoodsParticipantPolicies() { }
    public static Map<GoodsPolicyKind, GoodsParticipantPolicy> register(List<GoodsParticipantPolicy> values) {
        var map = new EnumMap<GoodsPolicyKind, GoodsParticipantPolicy>(GoodsPolicyKind.class);
        for (var value : values) if (map.put(value.kind(), value) != null) throw new IllegalArgumentException("duplicate participant strategy");
        if (map.size() != GoodsPolicyKind.values().length) throw new IllegalArgumentException("missing participant strategy");
        return Map.copyOf(map);
    }
    public static GoodsParticipantPolicy require(GoodsParticipant participant) {
        participant.policy().validate(participant.party());
        return Objects.requireNonNull(POLICIES.get(participant.policy()), "unregistered participant strategy");
    }
    /** Both initial policies use target stock; their independently configured catalogs determine their decisions. */
    private record StockTargetPolicy(GoodsPolicyKind kind) implements GoodsParticipantPolicy {
        @Override public String explain(GoodsParticipantView view, GoodsTradeRules rules) {
            if (kind == GoodsPolicyKind.PUBLIC_SETTLEMENT && rules.supplyPlanning().enabled() && view.supplyPlan().isEmpty()) return "AWAITING_ECONOMIC_PLAN";
            var result = new StringBuilder("moneyRaw=" + view.availableMoney().raw());
            view.supplyPlan().flatMap(plan -> plan.economy()).ifPresent(plan -> result.append("; economyHorizon=")
                    .append(plan.horizonTicks()).append("; liquidityRaw=").append(plan.retainedLiquidity())
                    .append("; unfundedRaw=").append(plan.unfundedRequirements()).append("; constraints=")
                    .append(plan.constraints().stream().sorted().toList()));
            for (var commodity : rules.policies().get(kind)) {
                var stock = view.stocks().get(commodity.itemKind());
                int target = view.target(commodity);
                result.append("; ").append(commodity.itemKind()).append(" unclaimed=").append(stock.unclaimedInStorage())
                        .append(" target=").append(target).append(" incoming=").append(stock.expectedIncoming())
                        .append(" askRaw=").append(GoodsParticipantPricing.ask(view.participant(), commodity).raw())
                        .append(" bidRaw=").append(GoodsParticipantPricing.bid(view.participant(), commodity).raw());
                view.supplyPlan().ifPresent(plan -> {
                    var demand = plan.require(commodity.itemKind());
                    result.append(" buy=").append(demand.purchase()).append(" produce=").append(demand.production())
                            .append(" recover=").append(demand.recoveryProduction())
                            .append(" deadline=").append(demand.deadlineTicks()).append(" causes=")
                            .append(demand.reasons().stream().sorted().toList());
                });
                if (stock.unclaimedInStorage() + stock.expectedIncoming() < target
                        && view.availableMoney().raw() == 0) result.append(" NO_FUNDS");
            }
            return result.toString();
        }
        @Override public List<Intent> decide(GoodsParticipantView view, GoodsTradeRules rules) {
            if (view.participant().policy() != kind) throw new IllegalArgumentException("wrong participant policy view");
            if (kind == GoodsPolicyKind.PUBLIC_SETTLEMENT && rules.supplyPlanning().enabled() && view.supplyPlan().isEmpty()) return List.of();
            var result = new ArrayList<Intent>();
            for (var commodity : rules.policies().get(kind)) {
                var stock = Objects.requireNonNull(view.stocks().get(commodity.itemKind()));
                var buyPrice = GoodsParticipantPricing.bid(view.participant(), commodity);
                var sellPrice = GoodsParticipantPricing.ask(view.participant(), commodity);
                int target = view.target(commodity);
                int missing = view.supplyPlan().map(plan -> Math.toIntExact(plan.require(commodity.itemKind()).purchase()))
                        .orElseGet(() -> target - Math.addExact(stock.unclaimedInStorage(), stock.expectedIncoming()));
                int surplus = view.saleable(commodity);
                var supply = view.supplyPlan();
                var item = commodity.itemKind();
                boolean committedDemand = missing > 0 && supply.filter(plan ->
                        plan.preferredPurchaseQuantities().getOrDefault(item, 0L) > 0
                                || plan.require(item).urgent(rules.supplyPlanning().require(item).leadTicks())).isPresent();
                int batchLimit = supply.isPresent() ? rules.supplyPlanning().maximumOrderItems() : rules.maximumBatch();
                int quantity = Math.min(batchLimit, Math.min(missing, view.purchaseLimits().getOrDefault(item, Integer.MAX_VALUE)));
                // A funded deadline or selected purchase has precedence over releasing optional stock.
                // The quote grants no claim on the goods or the treasury; admission still funds the exact lot.
                if (quantity > 0 && (surplus == 0 || committedDemand) && GoodsParticipantFunding.purchase(view, rules, item).raw() > 0) {
                    result.add(new Intent(item, GoodsTradeOrder.Side.BUY, quantity, buyPrice));
                } else if (surplus > 0) {
                    result.add(new Intent(item, GoodsTradeOrder.Side.SELL, Math.min(batchLimit, surplus), sellPrice));
                }
            }
            return List.copyOf(result);
        }
    }
}
