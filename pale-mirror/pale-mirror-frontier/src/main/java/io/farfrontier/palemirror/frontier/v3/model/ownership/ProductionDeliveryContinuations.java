package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** An admitted finite delivery has its own lifetime, not its short batch's
 * lifetime. Its manifest remains in the logistics owner; no second job store. */
final class ProductionDeliveryContinuations {
    private ProductionDeliveryContinuations() { }

    static List<SettlementProductionPlan.Step> retain(FrontierRuleset rules, ResourceStockState stock,
            List<SettlementProductionPlan.Step> current, Collection<LogisticsJob> couriers, OwnedProductionDemand.Result demand,
            Collection<ExactEquipmentState> equipment) {
        var result = new LinkedHashMap<SubjectId, SettlementProductionPlan.Step>();
        current.forEach(step -> result.put(step.id(), step));
        var previous = new HashMap<SubjectId, SettlementProductionPlan.Step>();
        stock.allocations().plan().ifPresent(plan -> plan.steps().forEach(step -> previous.put(step.id(), step)));
        var deliveries = deliveries(couriers);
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
            if (!needed && !usefulRepairDelivery(rules, stock, prior, current, couriers, demand, equipment)) continue;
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

    /** A part in a courier's hands is unavailable to the new forecast. A
     * still-needed repair can finish just that delivery, without promising a
     * repair, borrowing the tool or spending anything from the new plan. */
    private static boolean usefulRepairDelivery(FrontierRuleset rules, ResourceStockState stock,
            SettlementProductionPlan.Step prior, List<SettlementProductionPlan.Step> current,
            Collection<LogisticsJob> couriers, OwnedProductionDemand.Result demand, Collection<ExactEquipmentState> equipment) {
        var recipe = rules.production().require(prior.recipe());
        if (!(recipe.outcome() instanceof ProductionRecipeOutcome.Repair)
                || current.stream().anyMatch(step -> step.producer().equals(prior.producer()) || step.id().equals(prior.id()))) return false;
        var tool = rules.tools().find(recipe.product().itemKind());
        if (tool.isEmpty() || demand.toolDeficits().stream().noneMatch(deficit -> deficit.demand().supports(tool.orElseThrow()))) return false;
        var target = equipment.stream().filter(state -> state.owner().subject().equals(prior.id()))
                .flatMap(state -> state.currentItem().stream()).findFirst();
        if (target.isEmpty() || !target.orElseThrow().economicOwnerId().equals(stock.owner().subject())
                || !target.orElseThrow().itemKind().equals(recipe.product().itemKind()) || target.orElseThrow().condition().damage() == 0
                || prior.preparation().filter(order -> !order.matchesMaintenance(target.orElseThrow())).isPresent()) return false;
        boolean loaded = false;
        for (var job : couriers) {
            var use = job.economicUse().orElse(null);
            if (use == null || !use.step().equals(prior.id()) || !use.producer().equals(prior.producer())) continue;
            // Pickup commitments are not loaded deliveries. Do not renew
            // warehouse reservations or divert an input the new chain needs.
            if (job.pendingPickup() || !use.destination().equals(prior.input()) || !job.pendingDestination(prior.producer(), prior.input(), use.item())
                    || !prior.materials().containsKey(use.item()) || demand.rawShortfalls().getOrDefault(use.item(), 0L) > 0) return false;
            var place = ((LogisticsJob.Materials) job.cargo()).trip().place();
            var held = new ProductionMaterialTransit(job.admission().successor(), place);
            if (held.heldQuantity(stock.resources(), stock.owner().subject()) != CargoTrip.material(place).quantity()) return false;
            loaded = true;
        }
        return loaded;
    }

    static List<SettlementProductionPlan.Step> retainBufferedInputs(ResourceStockState stock,
            List<SettlementProductionPlan.Step> current, Collection<LogisticsJob> couriers, OwnedProductionDemand.Result demand) {
        var result = new LinkedHashMap<SubjectId, SettlementProductionPlan.Step>();
        current.forEach(step -> result.put(step.id(), step));
        var previous = new HashMap<SubjectId, SettlementProductionPlan.Step>();
        stock.allocations().plan().ifPresent(plan -> plan.steps().forEach(step -> previous.put(step.id(), step)));
        retainBufferedInputs(stock, result, previous, deliveries(couriers), demand);
        return List.copyOf(result.values());
    }

    private static Map<SubjectId, Map<EconomicResourceUse, Integer>> deliveries(Collection<LogisticsJob> couriers) {
        var deliveries = new TreeMap<SubjectId, Map<EconomicResourceUse, Integer>>();
        for (var job : couriers) {
            var use = job.economicUse().orElse(null);
            if (use == null || !job.pendingDestination(use.producer(), use.destination(), use.item())) continue;
            var trip = ((LogisticsJob.Materials) job.cargo()).trip();
            deliveries.computeIfAbsent(use.step(), ignored -> new LinkedHashMap<>())
                    .merge(use, CargoTrip.material(trip.place()).quantity(), Math::addExact);
        }
        return deliveries;
    }

    /** Finishing a delivery does not make its useful physical input obsolete.
     * Keep only the selected chain's finite residue; this creates no new order,
     * arrival promise or permission to withdraw another warehouse load. */
    private static void retainBufferedInputs(ResourceStockState stock, Map<SubjectId, SettlementProductionPlan.Step> result,
            Map<SubjectId, SettlementProductionPlan.Step> previous,
            Map<SubjectId, Map<EconomicResourceUse, Integer>> deliveries, OwnedProductionDemand.Result demand) {
        var remaining = new TreeMap<String, Map<String, Long>>();
        demand.chain().forEach(process -> remaining.put(process.process(), new TreeMap<>(process.inputs())));
        // Executable steps and accepted manifests have priority over an idle buffer.
        for (var step : result.values()) {
            var budget = remaining.get(step.recipe().value());
            if (budget != null) step.materials().forEach((kind, quantity) ->
                    budget.computeIfPresent(kind, (key, count) -> Math.max(0, count - quantity)));
        }
        var occupied = new HashSet<CanonicalOwnerId>();
        result.values().stream().filter(step -> step.phase() != SettlementProductionPlan.Phase.DISPATCH
                && step.phase() != SettlementProductionPlan.Phase.RESTOCK).forEach(step -> occupied.add(step.producer()));
        var visited = new HashSet<CanonicalOwnerId>();
        for (var prior : previous.values().stream().sorted(Comparator.comparing(SettlementProductionPlan.Step::id)).toList()) {
            var budget = remaining.get(prior.recipe().value());
            if (budget == null || occupied.contains(prior.producer()) || visited.contains(prior.producer())) continue;
            var held = result.values().stream().filter(step -> step.producer().equals(prior.producer())
                    && step.phase() == SettlementProductionPlan.Phase.RESTOCK).findFirst().orElse(null);
            if (held != null && !held.recipe().equals(prior.recipe())) continue;
            var materials = new TreeMap<String, Integer>(held == null ? Map.of() : held.materials());
            for (var entry : budget.entrySet()) {
                String kind = entry.getKey();
                long atPort = SettlementProductionPlanning.present(stock, prior.input(), kind);
                if (held == null && atPort == 0) continue;
                long arriving = deliveries.values().stream().flatMap(load -> load.entrySet().stream())
                        .filter(load -> load.getKey().producer().equals(prior.producer()) && load.getKey().destination().equals(prior.input())
                                && load.getKey().item().equals(kind)).mapToLong(Map.Entry::getValue).sum();
                long extra = Math.min(entry.getValue(), Math.max(0, atPort + arriving - materials.getOrDefault(kind, 0)));
                if (extra > 0) {
                    materials.merge(kind, Math.toIntExact(extra), Math::addExact);
                    entry.setValue(entry.getValue() - extra);
                }
            }
            if (materials.isEmpty()) continue;
            visited.add(prior.producer());
            var base = held == null ? prior : held;
            var id = held == null ? new SubjectId("input-buffer:" + base.producer().subject().value().replace(':', '/')
                    + "/recipe/" + base.recipe().value().replace(':', '/')) : base.id();
            result.put(id, new SettlementProductionPlan.Step(id, base.producer(), base.recipe(),
                    SettlementProductionPlan.Phase.RESTOCK, base.input(), base.fuelPort(), materials, Optional.empty(),
                    held == null ? Map.of() : held.fuels(), held == null ? Optional.empty() : held.preferredFuel(), 0, 0, Map.of()));
        }
    }
}
