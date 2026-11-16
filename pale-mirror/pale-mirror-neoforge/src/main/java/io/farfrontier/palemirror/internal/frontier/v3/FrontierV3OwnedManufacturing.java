package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner;
import io.farfrontier.palemirror.frontier.v3.model.tooling.EquipmentDemand;
import java.util.*;

/** Composition of domain work needs, over immutable independent-owner publications.
 * Called by existing preparation slices, never by a native mutation callback. */
final class FrontierV3OwnedManufacturing {
    record Input(FrontierRuleset rules, SubjectId home, ResourceStockState stock, List<ContainerRecord> stores,
            List<ExactEquipmentState> equipment, SettlementActivityState activities, List<ProductionStationOwnerState> stations,
            List<ResidentProfile> living, Optional<CultivationOwnerState> field, Optional<ForestryOwnerState> forest, long tick) {
        Input {
            stores = List.copyOf(stores); equipment = List.copyOf(equipment); stations = List.copyOf(stations); living = List.copyOf(living);
        }
        OwnedProductionDemand.Result calculate() {
            var food = HouseholdFoodDemand.calculate(rules, living, activities, stock, stations.size(), tick);
            var fields = field.map(value -> OwnedFieldEquipmentDemand.read(rules, value, living, food.wheatMissing() > 0)).orElse(List.of());
            var sources = forest.map(this::timberCapacity).orElse(List.of());
            long fuel = HouseholdFuelDemand.missingBurnTicks(rules, living, activities, stock, stations, stores, tick);
            long burn = rules.forestry().harvests().stream().mapToLong(profile -> rules.production().requireFuel(profile.outputItem()).burnTicks()).min().orElseThrow();
            var needs = new ArrayList<>(fields); needs.addAll(forest.map(value -> OwnedForestryEquipmentDemand.read(rules, value, living, Math.ceilDiv(fuel, burn))).orElse(List.of()));
            var result = plan(food, needs, sources);
            long logs = Math.max(Math.ceilDiv(fuel, burn), timberMissing(result));
            var withTimber = new ArrayList<>(fields); withTimber.addAll(forest.map(value -> OwnedForestryEquipmentDemand.read(rules, value, living, logs)).orElse(List.of()));
            return withTimber.equals(needs) ? result : plan(food, withTimber, sources);
        }
        long timberMissing(OwnedProductionDemand.Result result) {
            return rules.forestry().harvests().stream().mapToLong(profile -> result.rawShortfalls().getOrDefault(profile.outputItem(), 0L)).sum();
        }
        private OwnedProductionDemand.Result plan(HouseholdFoodDemand.Demand food, List<EquipmentDemand> needs, List<SupplyPlanner.Process> sources) {
            return OwnedProductionDemand.calculate(new OwnedProductionDemand.Input(rules, home, stock, stores, needs, equipment, activities, stations,
                    living, Map.of(FoodCatalog.BREAD, food.breadTarget()), sources, tick));
        }
        private List<SupplyPlanner.Process> timberCapacity(ForestryOwnerState forest) {
            var result = new ArrayList<SupplyPlanner.Process>(); var labour = new TreeMap<String, Long>();
            living.stream().filter(worker -> worker.capability(HumanCapability.EXTRACTION) > 0).forEach(worker -> labour.put(worker.id().value(), (long) rules.residentLife().workTicks()));
            if (labour.isEmpty()) return List.of();
            for (var profile : rules.forestry().harvests()) {
                long remaining = forest.sources().values().stream().filter(value -> value.tree().declaration().species().equals(profile.species())).mapToLong(value -> value.tree().remaining()).sum();
                if (remaining == 0) continue;
                long duration = rules.workCatalog().require(profile.logKind(), WorkOperation.EXTRACT).workUnits();
                result.add(new SupplyPlanner.Process("forestry-capacity:" + home.value() + "/" + profile.id(), profile.outputItem(), 1, Map.of(), 0, Map.of(), 0,
                        duration, duration, Math.toIntExact(Math.min(remaining, rules.goodsTrade().supplyPlanning().maximumOrderItems())), duration, labour));
            }
            return List.copyOf(result);
        }
    }
    static Input capture(FrontierRuleset rules, FrontierV3SecurityOwners.Bindings bindings, SubjectId home, ResourceStockState stock,
            List<ContainerRecord> stores, SettlementActivityState activities, List<ProductionStationOwnerState> stations, List<ResidentProfile> living, long tick) {
        return new Input(rules, home, stock, stores, bindings.homeEquipment(home).stream().flatMap(value -> value.state().stream()).toList(), activities, stations, living,
                Optional.ofNullable(bindings.cultivations().get(home)).flatMap(FrontierV3SecurityOwners.CultivationHandle::state),
                Optional.ofNullable(bindings.forestries().get(home)).flatMap(FrontierV3SecurityOwners.ForestryHandle::state), tick);
    }
    private FrontierV3OwnedManufacturing() { }
}
