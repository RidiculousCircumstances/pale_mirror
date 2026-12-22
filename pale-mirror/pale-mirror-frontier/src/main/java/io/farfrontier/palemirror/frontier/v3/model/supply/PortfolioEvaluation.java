package io.farfrontier.palemirror.frontier.v3.model.supply;

import static io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation.*;
import java.util.*;

/** Shared policy, independent of the generation strategy. */
final class PortfolioEvaluation {
    private PortfolioEvaluation() {}
    static JointSelection assign(
            ProductionPortfolioChoice.Alternative a, JointSelection selected) {
        var free = new TreeMap<>(selected.quantities());
        selected.nearTerm().forEach((item, n) -> free.merge(item, -n, Long::sum));
        var assigned = new TreeMap<String, Map<String, Long>>();
        for (var demand : a.serviceDemands()) {
            var use = new TreeMap<String, Long>();
            for (var option : new TreeMap<>(demand.optionLimits()).entrySet()) {
                long n = Math.min(option.getValue(), free.getOrDefault(option.getKey(), 0L));
                if (demand.localOnlyOptions().contains(option.getKey())) {
                    long imported =
                            selected.purchases().stream()
                                    .filter(c -> c.lot().offer().item().equals(option.getKey()))
                                    .mapToLong(ProductionPurchaseOptions.Choice::quantity)
                                    .sum();
                    n = Math.min(n, Math.max(0, free.getOrDefault(option.getKey(), 0L) - imported));
                }
                use.put(option.getKey(), n);
                if (n > 0) free.merge(option.getKey(), -n, Long::sum);
            }
            assigned.put(demand.key(), use);
        }
        return selected.withServiceAssignments(assigned);
    }

    static ProductionPortfolioChoice.Evaluation value(
            ProductionPortfolioChoice.Alternative a, JointSelection selected, Map<String, Long> values) {
        long service = a.service(selected, values),
                cost = selected.next().expenditure().orElseThrow().total(),
                expense = a.useExpense(selected);
        long
                cash =
                        selected.purchases().stream()
                                .mapToLong(ProductionPurchaseOptions.Choice::cash)
                                .sum(),
                economic =
                        selected.purchases().stream()
                                .mapToLong(ProductionPurchaseOptions.Choice::economic)
                                .sum();
        long score =
                Math.subtractExact(
                        Math.subtractExact(
                                Math.subtractExact(Math.addExact(service, a.cash()), cost),
                                expense),
                        economic);
        return new ProductionPortfolioChoice.Evaluation(
                selected,
                service,
                a.cash() - cash,
                cost,
                expense,
                economic - cash,
                score,
                a.capabilityService(selected),
                a.continuityService(selected),
                materials(selected),
                a.essentialServices(),
                a.essentialCoverage(selected.quantities()),
                a.earlyCoverage(selected));
    }

    private static Map<String, ProductionPortfolioChoice.MaterialBalance> materials(
            JointSelection selected) {
        var witness = selected.next().materialWitness();
        if (witness.isEmpty()) return Map.of();
        var owned = new TreeMap<String, Long>();
        var purchased = new TreeMap<String, Long>();
        var produced = new TreeMap<String, Long>();
        var used = new TreeMap<String, Long>();
        var consumer = new TreeMap<String, Long>();
        for (var s : witness.orElseThrow().supplies())
            (s.origin() == ProductionMaterialWitness.Origin.PRODUCTION
                            ? produced
                            : s.origin() == ProductionMaterialWitness.Origin.PURCHASE
                                    ? purchased
                                    : owned)
                    .merge(s.item(), s.capturedQuantity(), Math::addExact);
        for (var n : witness.orElseThrow().requirements())
            (n.use() == ProductionMaterialWitness.Use.CONSUMER ? consumer : used)
                    .merge(n.item(), n.quantity(), Math::addExact);
        var items = new TreeSet<String>();
        items.addAll(owned.keySet());
        items.addAll(purchased.keySet());
        items.addAll(produced.keySet());
        var result = new TreeMap<String, ProductionPortfolioChoice.MaterialBalance>();
        for (var item : items) {
            long o = owned.getOrDefault(item, 0L),
                    b = purchased.getOrDefault(item, 0L),
                    p = produced.getOrDefault(item, 0L),
                    u = used.getOrDefault(item, 0L),
                    c = consumer.getOrDefault(item, 0L);
            result.put(
                    item,
                    new ProductionPortfolioChoice.MaterialBalance(
                            o, b, p, u, c, o + b + p - u - c));
        }
        return result;
    }
}
