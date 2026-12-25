package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.FixedScalar;
import io.farfrontier.palemirror.frontier.v3.model.market.*;
import java.util.*;

/** Economic advice for recurring public production. Saleable quantity remains
 * reserve-owned; recipes supply value, matching alone grants a funded sale. */
public final class GoodsEconomicPricing {
    static ResourceEconomicValue assess(FrontierWorldState state, GoodsParticipantView view, String item,
            Map<String, FixedScalar> references, GoodsProductionPricing.Assessment production,
            Optional<AcquisitionQuote> acquisition, long now) {
        var rules = state.bootstrap().ruleset().goodsTrade();
        var replacement = production.opportunities().getOrDefault(item, FixedScalar.ZERO).raw() > 0
                ? GoodsAcquisitionPricing.estimate(state, view.participant(), item, Math.max(1, view.stocks().get(item).unclaimedInStorage()), now)
                        .map(AcquisitionQuote::total) : Optional.<FixedScalar>empty();
        long quantity = view.supplyPlan().orElseThrow().require(item).purchase();
        long cash = GoodsParticipantFunding.purchase(view, rules, item).raw();
        var conditional = acquisition.isEmpty() ? ConditionalSupplyPricing.best(state, view.participant(), item, quantity, cash, now)
                : Optional.<ConditionalSupplyPricing.Estimate>empty();
        return assess(rules, view, item, references, production, acquisition, replacement,
                conditional.isPresent() ? OptionalLong.of(conditional.orElseThrow().resourceUnitExpense()) : OptionalLong.empty());
    }
    /** Price advice over explicit facts. Missing delivery/history is absent,
     * never a free supplier. Labour is opportunity cost, not personal wages. */
    public static ResourceEconomicValue assess(GoodsTradeRules rules, GoodsParticipantView view, String item,
            Map<String, FixedScalar> references, GoodsProductionPricing.Assessment production,
            Optional<AcquisitionQuote> acquisition, Optional<FixedScalar> replacement, OptionalLong conditionalExpense) {
        var prices = new TreeMap<String, Long>(); references.forEach((key, value) -> prices.put(key, value.raw()));
        var retained = production.opportunities().getOrDefault(item, FixedScalar.ZERO);
        if (retained.raw() > 0 && replacement.isPresent()) retained = new FixedScalar(Math.min(retained.raw(), replacement.orElseThrow().raw()));
        // Respect the owner's current input/minimum/prefix protection; this
        // does not prove that every future household need is covered. For the
        // finite quantity it releases, replacement production is a separate
        // decision, not a mandatory monetary floor on an existing-stock quote.
        var commodity = rules.policies().get(view.participant().policy()).stream()
                .filter(value -> value.itemKind().equals(item)).findFirst().orElseThrow();
        if (view.releasableStock(commodity) > 0) retained = FixedScalar.ZERO;
        long inputValue = ProductionInputValue.costs(item, production.processes(), prices,
                rules.supplyPlanning().sourcing().orElseThrow().labourValuePerTick());
        long value = Math.max(references.get(item).raw(), inputValue);
        if (conditionalExpense.isPresent()) value = conditionalExpense.getAsLong();
        if (acquisition.isPresent()) value = acquisition.orElseThrow().total().raw();
        var local = production.alternatives().get(item);
        if (local != null) value = Math.min(value, local.raw());
        long quantity = view.supplyPlan().orElseThrow().require(item).purchase();
        long cash = GoodsParticipantFunding.purchase(view, rules, item).raw();
        if (quantity > 0 && acquisition.isEmpty() && conditionalExpense.isEmpty()) value = Math.min(value, Math.max(1, cash));
        return new ResourceEconomicValue(retained, new FixedScalar(Math.max(1, value)));
    }
    private GoodsEconomicPricing() { }
}
