package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** An admitted finite delivery has its own lifetime, not its short batch's
 * lifetime. Its manifest remains in the logistics owner; no second job store. */
final class ProductionDeliveryContinuations {
    private ProductionDeliveryContinuations() { }

    static List<SettlementProductionPlan.Step> retain(FrontierRuleset rules, ResourceStockState stock,
            List<SettlementProductionPlan.Step> current, Collection<LogisticsJob> couriers, OwnedProductionDemand.Result demand) {
        var result = new LinkedHashMap<SubjectId, SettlementProductionPlan.Step>();
        current.forEach(step -> result.put(step.id(), step));
        var previous = new HashMap<SubjectId, SettlementProductionPlan.Step>();
        stock.allocations().plan().ifPresent(plan -> plan.steps().forEach(step -> previous.put(step.id(), step)));
        var deliveries = new TreeMap<SubjectId, Map<EconomicResourceUse, Integer>>();
        for (var job : couriers) {
            var use = job.economicUse().orElse(null);
            if (use == null || !job.pendingDestination(use.producer(), use.destination(), use.item())) continue;
            var trip = ((LogisticsJob.Materials) job.cargo()).trip();
            deliveries.computeIfAbsent(use.step(), ignored -> new LinkedHashMap<>())
                    .merge(use, CargoTrip.material(trip.place()).quantity(), Math::addExact);
        }
        for (var delivery : deliveries.entrySet()) {
            var active = result.get(delivery.getKey());
            if (active != null && active.phase() != SettlementProductionPlan.Phase.DISPATCH) continue;
            var prior = previous.get(delivery.getKey());
            if (prior == null) continue; // a job cannot manufacture a spending mandate
            var product = rules.production().require(prior.recipe()).product().itemKind();
            boolean needed = current.stream().anyMatch(step -> step.producer().equals(prior.producer())
                    && step.phase() != SettlementProductionPlan.Phase.DISPATCH && step.recipe().equals(prior.recipe()))
                    || demand.chain().stream().anyMatch(process -> process.process().equals(prior.recipe().value()))
                    || demand.targets().getOrDefault(product, 0L) > stock.resources().totalQuantity(stock.owner().subject(), product);
            if (!needed) continue;
            var materials = new TreeMap<String, Integer>();
            var fuels = new TreeMap<String, Long>();
            for (var entry : delivery.getValue().entrySet()) {
                var use = entry.getKey();
                if (!use.producer().equals(prior.producer())) continue;
                if (use.destination().equals(prior.input())) materials.merge(use.item(), entry.getValue(), Math::addExact);
                else if (prior.fuelPort().filter(use.destination()::equals).isPresent() && prior.fuels().containsKey(use.item()))
                    fuels.put(use.item(), prior.fuels().get(use.item()));
            }
            if (materials.isEmpty() && fuels.isEmpty()) continue;
            result.put(prior.id(), new SettlementProductionPlan.Step(prior.id(), prior.producer(), prior.recipe(),
                    SettlementProductionPlan.Phase.RESTOCK, prior.input(), prior.fuelPort(), materials, Optional.empty(),
                    fuels, fuels.keySet().stream().findFirst(), 0, 0, Map.of()));
        }
        return List.copyOf(result.values());
    }
}
