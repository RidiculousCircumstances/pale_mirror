package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.tooling.*;
import java.util.*;

/** The same real and already-promised equipment coverage for optimization and
 * current-demand admission. Custody cursors and wear are not whole-plan epochs. */
public record ProductionEquipmentCoverage(List<EquipmentStockProjection.Unit> physical, List<EquipmentStockProjection.Unit> projected) {
    public ProductionEquipmentCoverage { physical = List.copyOf(physical); projected = List.copyOf(projected); }
    public boolean stillNeeds(ToolCatalog catalog, List<EquipmentDemand> needs, List<EquipmentStockProjection.Deficit> selected) {
        var actual = EquipmentStockProjection.deficits(catalog, projected, needs);
        return selected.stream().allMatch(before -> actual.stream().anyMatch(now -> now.demand().equals(before.demand())
                && now.missingUnits() >= before.missingUnits() && now.missingWear() >= before.missingWear()));
    }
    public static ProductionEquipmentCoverage read(FrontierRuleset rules, SubjectId home, List<ExactEquipmentState> equipment,
            SettlementActivityState activity, List<ProductionStationOwnerState> stations, ResourceStockState stock, List<ResidentProfile> workers, long tick) {
        var units = new LinkedHashMap<SubjectId, EquipmentStockProjection.Unit>();
        for (var state : equipment) state.currentItem().filter(item -> item.economicOwnerId().equals(home)
                && (item.custody() instanceof InventoryCustody.ContainerSlot || item.custody() instanceof InventoryCustody.Actor)
                && rules.tools().find(item.itemKind()).isPresent()).ifPresent(item -> units.put(item.id(),
                        new EquipmentStockProjection.Unit(item.id(), item.itemKind(), item.condition())));
        var physical = List.copyOf(units.values());
        for (var station : stations) station.supply().ifPresent(order -> {
            var recipe = rules.production().require(order.recipe());
            if (recipe.outcome() instanceof ProductionRecipeOutcome.Individual) {
                if (!StationSupplyPlanning.backsIndividualOutput(rules, station, stock, workers, tick)) return;
                var tool = rules.tools().require(recipe.product().itemKind());
                units.putIfAbsent(order.output(), new EquipmentStockProjection.Unit(order.output(), tool.itemKind(), tool.pristine()));
            } else if (recipe.outcome() instanceof ProductionRecipeOutcome.Repair repair) {
                var target = order.maintenance().orElseThrow(); var current = units.get(target.id());
                units.put(target.id(), new EquipmentStockProjection.Unit(target.id(), target.itemKind(),
                        repair.repaired(current == null ? target.condition() : current.condition())));
            }
        });
        var operations = new LinkedHashMap<ProductionOperation.Id, ProductionOperation>();
        activity.people().values().stream().flatMap(person -> person.production().stream())
                .filter(job -> job.stage() != SettlementActivityState.Stage.CLEARING && job.stage() != SettlementActivityState.Stage.RELEASING)
                .flatMap(job -> job.processing().stream()).forEach(operation -> operations.put(operation.id(), operation));
        stations.stream().flatMap(station -> station.machine().operation().stream()).forEach(operation -> operations.put(operation.id(), operation));
        for (var operation : operations.values()) {
            var recipe = rules.production().require(operation.recipeId());
            if (recipe.outcome() instanceof ProductionRecipeOutcome.Individual) {
                var tool = rules.tools().require(recipe.product().itemKind());
                units.putIfAbsent(operation.outputId(), new EquipmentStockProjection.Unit(operation.outputId(), tool.itemKind(), tool.pristine()));
            } else if (recipe.outcome() instanceof ProductionRecipeOutcome.Repair repair) {
                var target = operation.inputCustody().maintenanceTarget().orElseThrow();
                var current = equipment.stream().filter(value -> value.owner().subject().equals(target.id())).findFirst().orElse(null);
                if (!operation.transformed() || current != null && current.maintenance().isPresent())
                    units.put(target.id(), new EquipmentStockProjection.Unit(target.id(), target.itemKind(), repair.repaired(target.condition())));
            }
        }
        return new ProductionEquipmentCoverage(physical, List.copyOf(units.values()));
    }
}
