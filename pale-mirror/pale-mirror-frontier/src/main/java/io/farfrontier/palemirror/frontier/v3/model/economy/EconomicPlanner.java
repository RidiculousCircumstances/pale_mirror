package io.farfrontier.palemirror.frontier.v3.model.economy;

import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import java.util.*;

/** Settlement-level coordination; the supply solver owns recipe feasibility and source selection. */
public final class EconomicPlanner {
    private record Input(EconomicSnapshot facts, EconomicPlanningRules policy) { }
    private final io.farfrontier.palemirror.frontier.v3.model.BoundedValueMemo<Input, Domestic> domesticViews =
            new io.farfrontier.palemirror.frontier.v3.model.BoundedValueMemo<>(32);
    /** An assessed plan cannot be paired with another state's facts or policy. */
    public static final class Domestic {
        private final EconomicSnapshot facts;
        private final EconomicPlanningRules policy;
        private final SupplyPlanner.Plan plan;
        private Domestic(EconomicSnapshot facts, EconomicPlanningRules policy, SupplyPlanner.Plan plan) {
            this.facts = facts; this.policy = policy; this.plan = plan;
        }
        public SupplyPlanner.Plan plan() { return plan; }
        public EconomicSnapshot facts() { return facts; }
    }
    public SupplyPlanner.Plan plan(EconomicSnapshot facts, EconomicPlanningRules policy) {
        return withExports(domestic(facts, policy), facts.exportInterest());
    }

    /** Independent of neighbours' plans: the funded domestic envelope is reusable
     * by quotation and export evaluation without recursive settlement planning. */
    public Domestic domestic(EconomicSnapshot facts, EconomicPlanningRules policy) {
        return domesticViews.get(new Input(facts, policy), () -> evaluateDomestic(facts, policy));
    }
    private Domestic evaluateDomestic(EconomicSnapshot facts, EconomicPlanningRules policy) {
        var selected = evaluate(facts, policy, facts.market());
        var economy = selected.plan.economy().orElseThrow();
        if (economy.unfundedRequirements() == 0 || selected.plan.preferredPurchaseQuantities().isEmpty()) return selected;
        // Unit profitability alone is not a cash-flow plan. Compare the selected
        // import portfolio with own production, using the SAME real funding facts.
        // Zero here disables optional sourcing only; it does not erase treasury
        // money from financing, add a subsidy or credit conditional exports.
        var local = evaluate(facts, policy, new SourcingMarket(0, facts.market().switchingSavingsPermille(),
                facts.market().processUnitCosts(), facts.market().offers()));
        return EconomicPlanChoice.prefer(local.plan, selected.plan, facts) ? local : selected;
    }
    private Domestic evaluate(EconomicSnapshot facts, EconomicPlanningRules policy, SourcingMarket selection) {
        long horizon = Math.max(Math.multiplyExact(facts.dayTicks(), policy.horizonDays()),
                facts.reserves().values().stream().mapToLong(SupplyReservePlanner.Target::horizonTicks).max().orElseThrow());
        var stocks = new TreeMap<String, SupplyPlanner.Stock>();
        var domestic = new TreeMap<String, Long>();
        for (var entry : facts.stocks().entrySet()) {
            String item = entry.getKey(); var stock = entry.getValue(); var need = facts.needs().get(item);
            // Only direct needs enter source selection. SupplyPlanner expands the
            // inputs of the selected production, never of its purchase alternative.
            long minimum = Math.addExact(need.immediate(), need.consumption().over(facts.dayTicks()));
            long target = Math.addExact(need.immediate(), need.consumption().over(horizon)); domestic.put(item, target);
            stocks.put(item, new SupplyPlanner.Stock(stock.available(), stock.incoming(), stock.promisedProduction(), target,
                    minimum, stock.consumptionUnits(), stock.consumptionPeriodTicks(),
                    stock.policy().withLeadTicks(facts.reserves().get(item).timing().leadTicks()),
                    stock.arrivals(), OptionalLong.of(target), stock.requiredInput()));
        }
        var assessment = new SupplyPlanner().assess(stocks, facts.processes(), facts.commitments(), selection, domestic);
        return new Domestic(facts, policy, EconomicPlanProjection.describe(facts, policy, assessment, horizon, domestic));
    }

    /** Only impossible material chains are excluded; the export solver still owns
     * feasibility, profitability and allocation of every reachable alternative. */
    public Set<String> potentialExports(Domestic evaluated) {
        var base = evaluated.plan.economy().orElseThrow();
        return ProductionReachability.items(evaluated.facts.processes(), base.saleableStock(),
                evaluated.plan.backedRecipes(), base.horizonTicks());
    }

    /** Adds conditional sales to an already evaluated domestic plan. Does not
     * re-run source selection, allocate the buyer's money or count future revenue as cash. */
    public record ExportReview(SupplyPlanner.Plan plan, Map<EconomicSnapshot.ExportInterest, Long> priceableQuantities) {
        public ExportReview { priceableQuantities = Map.copyOf(priceableQuantities); }
    }
    public SupplyPlanner.Plan withExports(Domestic evaluated, List<EconomicSnapshot.ExportInterest> interests) {
        return withConditionalQuotes(evaluated, interests, List.of()).plan();
    }
    public ExportReview withConditionalQuotes(Domestic evaluated, List<EconomicSnapshot.ExportInterest> interests,
            List<EconomicSnapshot.ExportInterest> conditional) {
        var facts = evaluated.facts.withExportInterest(interests);
        var domestic = evaluated.plan;
        var base = domestic.economy().orElseThrow();
        var exports = new EconomicExportPlanning().plan(facts, domestic, base.saleableStock(), evaluated.policy, base.horizonTicks(), conditional);
        var production = new TreeMap<>(base.additionalProduction());
        exports.additionalProduction().forEach((item, amount) -> production.merge(item, amount, Math::addExact));
        var constraints = EnumSet.noneOf(EconomicPlan.Constraint.class);
        constraints.addAll(base.constraints());
        if (!exports.exports().isEmpty()) {
            constraints.remove(EconomicPlan.Constraint.NO_EXPORT_MARKET);
            constraints.add(EconomicPlan.Constraint.CONDITIONAL_EXPORT_INCOME);
        }
        var economy = new EconomicPlan(base.horizonTicks(), base.domesticTargets(), production, base.purchaseBudgets(),
                base.retainedLiquidity(), base.unfundedRequirements(), base.contractReceivables(), base.checkpoints(),
                exports.exports(), constraints, base.purchasePrices(), base.fundedRestarts(), base.saleableStock(), base.operatingBudgets());
        return new ExportReview(new SupplyPlanner.Plan(domestic.demands(), domestic.reserves(), domestic.preferredPurchaseSpending(),
                domestic.preferredPurchaseQuantities(), domestic.inputRequirements(), Optional.of(economy), domestic.backedRecipes()),
                exports.priceableQuantities());
    }
}
