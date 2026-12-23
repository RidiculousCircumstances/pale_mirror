package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.tooling.*;
import java.util.*;

/** Actual equipment and selected future coverage stay distinct. Completion
 * references are advice; current item facts remain with the exact owner. */
public record ProductionEquipmentCoverage(List<EquipmentStockProjection.Unit> physical, List<EquipmentStockProjection.Unit> projected) {
    public ProductionEquipmentCoverage { physical = List.copyOf(physical); projected = List.copyOf(projected); }
    public boolean stillNeeds(ToolCatalog catalog, List<EquipmentDemand> needs, List<EquipmentStockProjection.Deficit> selected) {
        var actual = EquipmentStockProjection.deficits(catalog, projected, needs);
        return selected.stream().allMatch(before -> actual.stream().anyMatch(now -> now.demand().equals(before.demand())
                && now.missingUnits() >= before.missingUnits() && now.missingWear() >= before.missingWear()));
    }
    /** Unfinished manufacture is coverage only after the same programme has
     * selected its exact continuation. Terminal owner handoffs are real output,
     * not a second manufacturing promise. */
    public static ProductionEquipmentCoverage read(FrontierRuleset rules, SubjectId home, List<ExactEquipmentState> equipment,
            List<ProductionStationOwnerState> stations, ResourceStockState stock, Collection<ProductionCompletion> selected) {
        return read(rules, home, equipment, stations, stock, selected, ignored -> true);
    }
    public static ProductionEquipmentCoverage read(FrontierRuleset rules, SubjectId home, List<ExactEquipmentState> equipment,
            List<ProductionStationOwnerState> stations, ResourceStockState stock, Collection<ProductionCompletion> selected, Set<SubjectId> living) {
        return read(rules, home, equipment, stations, stock, selected, living::contains);
    }
    private static ProductionEquipmentCoverage read(FrontierRuleset rules, SubjectId home, List<ExactEquipmentState> equipment,
            List<ProductionStationOwnerState> stations, ResourceStockState stock, Collection<ProductionCompletion> selected,
            java.util.function.Predicate<SubjectId> living) {
        var units = new LinkedHashMap<SubjectId, EquipmentStockProjection.Unit>();
        var bound = stations.stream().flatMap(station -> station.machine().operation().stream())
                .filter(operation -> !operation.transformed()).flatMap(operation -> operation.inputCustody().maintenanceTarget().stream())
                .toList();
        for (var state : equipment) if (state.maintenance().isEmpty() && !state.nativePending()) state.currentItem().filter(item -> item.economicOwnerId().equals(home)
                && EquipmentSourceAccess.workPortAvailable(item, stations)
                && bound.stream().noneMatch(item::equals)
                && (item.custody() instanceof InventoryCustody.ContainerSlot slot && Optional.ofNullable(stock.sources().containers().get(slot.containerId()))
                        .map(ResourceStockSource::available).orElseGet(() -> stations.stream().anyMatch(station -> station.station().containerId().equals(slot.containerId())
                            && station.station().outputSlot() == slot.slot())) || item.custody() instanceof InventoryCustody.Actor carrier && living.test(carrier.actorId()))
                && state.reservation().map(value -> living.test(value.activity().target().subject())).orElse(true)
                && rules.tools().find(item.itemKind()).isPresent()).ifPresent(item -> {
                    var worker = state.reservation().map(value -> value.activity().target().subject())
                            .or(() -> item.custody() instanceof InventoryCustody.Actor holder ? Optional.of(holder.actorId()) : Optional.empty());
                    units.put(item.id(), new EquipmentStockProjection.Unit(item.id(), item.itemKind(), item.condition(), worker));
                });
        var physical = List.copyOf(units.values());
        for (var station : stations) {
            station.machine().outputAdmission().filter(admission -> admission.request().operation().transformed())
                    .map(admission -> admission.request().item()).filter(item -> item.economicOwnerId().equals(home)
                        && rules.tools().find(item.itemKind()).isPresent())
                    .ifPresent(item -> { if (equipment.stream().noneMatch(state -> state.owner().subject().equals(item.id()))) put(units, item); });
            station.machine().operation().filter(ProductionOperation::transformed).ifPresent(operation -> equipment.stream()
                    .flatMap(state -> state.maintenance().stream())
                    .filter(marker -> marker.completed().samePlan(operation) && marker.completed().id().equals(operation.id()))
                    .map(EquipmentMaintenance.Prepared::after).forEach(item -> put(units, item)));
            selected.stream().flatMap(value -> value.current(station, stock).stream()).findFirst().ifPresent(value -> {
                var recipe = rules.production().require(value.recipe());
                if (recipe.outcome() instanceof ProductionRecipeOutcome.Individual) {
                    var tool = rules.tools().require(recipe.product().itemKind());
                    units.putIfAbsent(value.output(), new EquipmentStockProjection.Unit(value.output(), tool.itemKind(), tool.pristine()));
                } else if (recipe.outcome() instanceof ProductionRecipeOutcome.Repair repair) {
                    var target = value.preparation().flatMap(StationSupplyOrder::maintenance).orElseGet(() ->
                            station.machine().operation().orElseThrow().inputCustody().maintenanceTarget().orElseThrow());
                    // The real owner's newer after-image wins over a retained preimage.
                    var state = equipment.stream().filter(item -> item.owner().subject().equals(target.id())).findFirst();
                    if (state.flatMap(ExactEquipmentState::currentItem).filter(item -> item.condition().equals(target.condition())).isPresent())
                        units.put(target.id(), new EquipmentStockProjection.Unit(target.id(), target.itemKind(), repair.repaired(target.condition())));
                }
            });
        }
        return new ProductionEquipmentCoverage(physical, List.copyOf(units.values()));
    }
    private static void put(Map<SubjectId, EquipmentStockProjection.Unit> units, ExactItemStack item) {
        units.put(item.id(), new EquipmentStockProjection.Unit(item));
    }
}
