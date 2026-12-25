package io.farfrontier.palemirror.frontier.v3.model.economy;

import io.farfrontier.palemirror.frontier.v3.api.FixedScalar;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.market.ProductionValuation;
import io.farfrontier.palemirror.frontier.v3.model.ownership.DomesticProductionCoverage;
import io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner;
import java.util.*;

/** Explicit initial policy for finite household service value. The anchor is
 * catalogue material/heat value plus declared recipe labour, never the treasury,
 * a supplier's ask or a speculative local mining project's opening cost. Unmet
 * demand adds at most one anchor of scarcity premium. Values are frozen before
 * both alternatives; actual quantities cap utility, urgent floors stay hard.
 * This is a policy for choice, not a claim of calibrated equilibrium prices. */
public record HouseholdServiceValuation(Map<String, Long> unitValues) {
    public HouseholdServiceValuation {
        unitValues = Map.copyOf(unitValues);
        if (unitValues.isEmpty() || unitValues.values().stream().anyMatch(value -> value < 1))
            throw new IllegalArgumentException("invalid finite household service policy");
    }
    public static HouseholdServiceValuation read(FrontierRuleset rules, List<SupplyPlanner.Process> processes, DomesticProductionCoverage withoutTrip) {
        var reference = new TreeMap<String, FixedScalar>();
        rules.goodsTrade().policies().get(GoodsPolicyKind.PUBLIC_SETTLEMENT).forEach(commodity ->
                reference.put(commodity.itemKind(), commodity.minimumSellPrice()));
        var recipeIds = rules.production().recipes().stream().map(recipe -> recipe.id().value()).collect(java.util.stream.Collectors.toSet());
        long labour = rules.goodsTrade().supplyPlanning().sourcing().orElseThrow().labourValuePerTick();
        var technology = new TreeMap<String, Long>();
        for (var process : processes) if (recipeIds.contains(process.id())) {
            var fuels = process.fuels().entrySet().stream().filter(fuel -> reference.containsKey(fuel.getKey()))
                    .map(fuel -> new ProductionValuation.Fuel(reference.get(fuel.getKey()), fuel.getValue())).toList();
            ProductionValuation.unitCost(process.inputs(), process.outputPerBatch(), process.burnTicksPerBatch(), reference, fuels).ifPresent(material -> {
                long work = Math.ceilDiv(Math.multiplyExact(process.labourTicksPerOperation(), labour), Math.multiplyExact(process.recipesPerOperation(), process.outputPerBatch()));
                technology.merge(process.product(), Math.addExact(material.raw(), work), Math::min);
            });
        }
        var values = new TreeMap<String, Long>();
        reference.forEach((item, price) -> {
            long anchor = Math.max(price.raw(), technology.getOrDefault(item, price.raw()));
            long wanted = withoutTrip.targets().getOrDefault(item, 0L);
            long missing = Math.max(0, wanted - withoutTrip.quantities().getOrDefault(item, 0L));
            long premium = wanted == 0 ? 0 : Math.ceilDiv(Math.multiplyExact(anchor, missing), wanted);
            values.put(item, Math.addExact(anchor, premium));
        });
        return new HouseholdServiceValuation(values);
    }
}
