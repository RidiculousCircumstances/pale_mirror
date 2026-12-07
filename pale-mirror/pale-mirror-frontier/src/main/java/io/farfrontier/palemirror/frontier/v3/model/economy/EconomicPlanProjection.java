package io.farfrontier.palemirror.frontier.v3.model.economy;

import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import java.util.*;

/** Finance and saleable-stock advice over an already selected supply assessment. */
public final class EconomicPlanProjection {
    private EconomicPlanProjection() { }

    /** Values the scoped decision already made by the settlement's supply
     * planner. This preserves station-local stock, allocations and restart inputs. */
    public static SupplyPlanner.Plan describe(EconomicSnapshot facts, EconomicPlanningRules policy, SupplyPlanner.Assessment assessment) {
        return describe(facts, policy, assessment, new io.farfrontier.palemirror.frontier.v3.model.SupplyPlanningWindow(
                Math.multiplyExact(facts.dayTicks(), policy.horizonDays())));
    }
    public static SupplyPlanner.Plan describe(EconomicSnapshot facts, EconomicPlanningRules policy, SupplyPlanner.Assessment assessment,
            io.farfrontier.palemirror.frontier.v3.model.SupplyPlanningWindow window) {
        var targets = new TreeMap<String, Long>();
        facts.stocks().forEach((item, stock) -> targets.put(item, Math.max(stock.target(), facts.reserves().get(item).quantity())));
        long horizon = Math.max(window.ticks(),
                facts.reserves().values().stream().mapToLong(SupplyReservePlanner.Target::horizonTicks).max().orElseThrow());
        return describe(facts, policy, assessment, horizon, targets);
    }

    static SupplyPlanner.Plan describe(EconomicSnapshot facts, EconomicPlanningRules policy, SupplyPlanner.Assessment assessment,
            long horizon, Map<String, Long> directTargets) {
        var requirements = new EconomicRequirements();
        var reserves = new TreeMap<String, SupplyReservePlanner.Target>();
        var domestic = new TreeMap<>(directTargets);
        var supply = assessment.plan();
        supply.inputRequirements().forEach((item, amount) -> domestic.merge(item, amount, Math::addExact));
        var missing = new TreeMap<String, Long>();
        var saleable = new TreeMap<String, Long>();
        domestic.forEach((item, target) -> {
            var stock = facts.stocks().get(item); var reserve = facts.reserves().get(item);
            var need = facts.needs().get(item);
            long replenishment = Math.max(facts.dayTicks(), reserve.timing().leadTicks());
            long prefix = DatedStockCoverage.assess(0, need, 0, stock.arrivals(), replenishment).maximumShortfall();
            // A derived ingredient buffer only applies to the quantity selected by the
            // domestic plan. Firm consumption and assigned inputs remain protected.
            long buffer = Math.min(target, reserve.protectedQuantity());
            long keep = Math.max(stock.protectedMinimum(), Math.max(buffer, Math.max(prefix, supply.require(item).protectedInput())));
            saleable.put(item, Math.max(0, stock.available() - keep));
            long minimum = Math.min(target, keep);
            reserves.put(item, new SupplyReservePlanner.Target(target, minimum, target, Math.max(horizon, reserve.timing().leadTicks()),
                    reserve.consumption(), reserve.timing()));
            long arriving = stock.arrivals().stream().filter(a -> a.afterTicks() <= horizon).mapToLong(SupplyPlanner.Arrival::quantity).sum();
            missing.put(item, Math.max(0, target - Math.addExact(stock.available(), arriving)));
        });
        var projected = new EconomicRequirements.Projection(domestic, missing);
        var funding = new EconomicFunding().allocate(facts, assessment, projected, horizon);
        var production = new TreeMap<String, Long>();
        facts.stocks().forEach((item, stock) -> {
            var demand = supply.require(item);
            // Only the chosen own-production alternative may start work. A desired
            // reserve is not an order to produce goods already selected for import.
            long own = Math.addExact(demand.production(), demand.recoveryProduction());
            boolean selectedSource = demand.process().isPresent()
                    || supply.preferredPurchaseSpending().getOrDefault(item, 0L) > 0;
            // An uncovered need still reaches source-development owners: opening
            // the next mining face is what creates capacity, not its prerequisite.
            // Admission receives an incremental quantity, not an absolute target
            // measured against this snapshot's usable-stock accounting scope.
            long uncovered = Math.max(0, domestic.get(item) - stock.covered());
            production.put(item, selectedSource ? Math.min(uncovered, own) : uncovered);
        });
        var constraints = EnumSet.noneOf(EconomicPlan.Constraint.class);
        if (supply.demands().values().stream().anyMatch(d -> d.recoveryProduction() > 0 || d.purchase() > 0))
            constraints.add(EconomicPlan.Constraint.MATERIAL_SHORTFALL);
        if (funding.unfunded() > 0) constraints.add(EconomicPlan.Constraint.CASH_SHORTFALL);
        if (funding.unfunded() > 0) constraints.add(EconomicPlan.Constraint.NO_EXPORT_MARKET);
        var checkpoints = new ArrayList<EconomicPlan.Checkpoint>();
        var manufactured = facts.flows().stream().map(SupplyReservePlanner.Flow::product).collect(java.util.stream.Collectors.toSet());
        for (int i = 1; i <= policy.checkpoints(); i++) {
            long after = Math.ceilDiv(Math.multiplyExact(horizon, i), policy.checkpoints());
            var projection = requirements.project(facts, after, supply.preferredPurchaseQuantities()); long cost = 0;
            for (var entry : projection.missing().entrySet()) {
                String item = entry.getKey(); long selected = supply.preferredPurchaseQuantities().getOrDefault(item, 0L);
                long buying = Math.min(entry.getValue(), selected);
                if (buying > 0) cost = Math.addExact(cost, Math.ceilDiv(Math.multiplyExact(buying,
                        supply.preferredPurchaseSpending().get(item)), selected));
                if (!manufactured.contains(item)) cost = Math.addExact(cost, Math.multiplyExact(Math.max(0,
                        entry.getValue() - buying - EconomicForecast.directOutputBy(facts, supply, item, after)), facts.replacementPrices().get(item)));
            }
            checkpoints.add(new EconomicPlan.Checkpoint(after, projection.missing(), cost, Math.subtractExact(facts.market().availableMoney(), cost)));
        }
        var economy = new EconomicPlan(horizon, domestic, production, funding.budgets(), funding.liquidity(),
                funding.unfunded(), facts.contractReceivables(), checkpoints, List.of(), constraints,
                funding.prices(), funding.fundedRestarts(), saleable, funding.operatingBudgets());
        return new SupplyPlanner.Plan(supply.demands(), reserves, supply.preferredPurchaseSpending(),
                supply.preferredPurchaseQuantities(), supply.inputRequirements(), Optional.of(economy), supply.backedRecipes());
    }
}
