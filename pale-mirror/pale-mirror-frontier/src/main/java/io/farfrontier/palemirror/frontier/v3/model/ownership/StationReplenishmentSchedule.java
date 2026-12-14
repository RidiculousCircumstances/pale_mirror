package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Production translates its own work/heat into neutral delivery advice.
 * An unassigned trip is never included in physical backing or a work clock. */
final class StationReplenishmentSchedule {
    private StationReplenishmentSchedule() { }

    static List<CargoDeliveryNeed> date(FrontierRuleset rules, ProductionStationOwnerState station, ResourceStockState stock,
            int speed, long tick, List<CargoDeliveryNeed> needs, Collection<CargoDeliveryNeed> previous) {
        if (needs.isEmpty()) return needs;
        var operation = station.machine().operation().filter(value -> !value.transformed()).orElse(null);
        // Stock may publish consumption before the station acknowledges it.
        // Do not infer a consumption schedule from those different phases;
        // keep ordinary delivery requests until the station publishes its next state.
        if (operation != null && !operation.materialsPresent(stock.resources())) return needs;
        var order = station.supply().orElse(null);
        var recipe = operation != null ? rules.production().require(operation.recipeId())
                : order == null ? null : rules.production().require(order.recipe());
        if (recipe == null || speed <= 0) return needs;
        long perBatch = Math.ceilDiv(Math.multiplyExact(rules.workCatalog().require(recipe.product().itemKind(), WorkOperation.PRODUCE).workUnits(), 1000L),
                recipe.processingMode() == ProductionRecipe.ProcessingMode.AUTOMATIC ? 1000 : speed);
        long remaining = operation == null ? 0 : operation.progress().map(progress ->
                Math.ceilDiv(progress.requiredMilliWork() - progress.completedAt(Math.max(tick, progress.evaluatedAtTick())),
                        recipe.processingMode() == ProductionRecipe.ProcessingMode.AUTOMATIC ? 1000 : speed))
                .orElse(Math.multiplyExact(perBatch, operation.inputQuantity() / recipe.inputUnitsPerBatch()));
        long heat = recipe.requiresCombustion() ? StationSupplyPlanning.heatAtPort(rules.production(), station, stock, tick) : Long.MAX_VALUE;
        var materials = new TreeMap<String, Integer>();
        if (order != null) materials.putAll(order.materials());
        else operation.inputCustody().materials().ifPresent(bound -> bound.lots().forEach((lot, count) ->
                materials.merge(stock.resources().lots().get(lot).itemKind(), count, Math::addExact)));
        var firstInputs = recipe.allocate(materials, 1);
        var result = new ArrayList<CargoDeliveryNeed>();
        for (var need : needs) {
            if (!(need.route() instanceof CargoDeliveryNeed.Supply supply) || !(supply.receiving() instanceof ShipmentEndpoint.ProductionPort port)
                    || !port.spec().equals(station.station()) || !(need.payload() instanceof CargoDeliveryNeed.Material material)) {
                result.add(need); continue;
            }
            boolean fuel = port.port() == ActorContainerItemOrder.StationPort.FUEL;
            if (!fuel && port.port() != ActorContainerItemOrder.StationPort.INPUT) { result.add(need); continue; }
            int perInput = fuel ? 1 : firstInputs.map(value -> value.quantities().getOrDefault(material.kind(), 0)).orElse(0);
            if (perInput == 0) { result.add(need); continue; }
            int present = SettlementProductionPlanning.present(stock, port.custody(), material.kind());
            int bound = operation == null || fuel ? 0 : materials.getOrDefault(material.kind(), 0);
            int spare = Math.max(0, present - bound);
            int firstQuantity = fuel ? Math.toIntExact(Math.ceilDiv(perBatch, rules.production().requireFuel(material.kind()).burnTicks()))
                    : perInput - spare % perInput;
            int useful = need.unblocksWork() ? material.usefulQuantity() : Math.min(material.quantity(), firstQuantity);
            long untilNeeded = fuel ? heat : Math.addExact(remaining, Math.multiplyExact(spare / perInput, perBatch));
            // Renew after actual port coverage or the consuming step changes,
            // never simply because another periodic review ran.
            var output = operation != null ? operation.outputId() : order.output();
            var basis = "replenishment/" + output.value()
                    + (operation == null ? "/first/" : "/next/") + port.port().name() + "/" + material.kind() + "/" + present;
            long first = Math.addExact(tick, untilNeeded);
            long period = fuel ? rules.production().requireFuel(material.kind()).burnTicks() : perBatch;
            long next = Math.addExact(first, fuel ? Math.multiplyExact(useful, period) : period);
            var milestones = new ArrayList<CargoDeliveryNeed.Milestone>();
            milestones.add(new CargoDeliveryNeed.Milestone(useful, first));
            for (int quantity = useful; quantity < material.quantity();) {
                quantity = Math.min(material.quantity(), quantity + perInput);
                milestones.add(new CargoDeliveryNeed.Milestone(quantity, next));
                next = Math.addExact(next, period);
            }
            var prior = previous.stream().filter(value -> value.requester().equals(need.requester()) && value.id().equals(need.id()))
                    .flatMap(value -> value.timing().stream()).filter(value -> value.basis().equals(basis)).findFirst();
            if (prior.isPresent()) {
                var old = prior.orElseThrow();
                int covered = old.milestones().getLast().quantity();
                milestones.replaceAll(point -> point.quantity() <= covered
                        ? new CargoDeliveryNeed.Milestone(point.quantity(), Math.min(point.byTick(), old.byTick(point.quantity()))) : point);
            }
            result.add(new CargoDeliveryNeed(need.requester(), need.id(), need.route(), new CargoDeliveryNeed.Material(material.kind(), material.quantity(), useful),
                    need.priority(), Optional.of(new CargoDeliveryNeed.Timing(basis, milestones)), need.obligation()));
        }
        return List.copyOf(result);
    }
}
