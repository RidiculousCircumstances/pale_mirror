package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner;
import io.farfrontier.palemirror.frontier.v3.model.supply.SourcingMarket;
import io.farfrontier.palemirror.frontier.v3.model.tooling.EquipmentDemand;
import java.util.*;

/** Composition of domain work needs, over immutable independent-owner publications.
 * Called by existing preparation slices, never by a native mutation callback. */
final class FrontierV3OwnedManufacturing {
    record Minerals(FrontierBootstrap bootstrap, SiteUseState rights, ExtractionOwnerState sources) {
        List<NativeMineralProspects.Prospect> prospects() { return NativeMineralProspects.read(bootstrap, rights, sources.owner().subject()); }
    }
    record Input(FrontierRuleset rules, SubjectId home, ResourceStockState stock, List<ContainerRecord> stores,
            List<ExactEquipmentState> equipment, SettlementActivityState activities, List<ProductionStationOwnerState> stations,
            List<ResidentProfile> living, ClinicalOwnerState clinical, SettlementEconomyState economy, GuardRecruitmentState security,
            Optional<CultivationOwnerState> field, Optional<ForestryOwnerState> forest, Optional<Minerals> mining, long tick, Map<String, Long> incoming) {
        Input {
            incoming = Map.copyOf(incoming); stores = List.copyOf(stores); equipment = List.copyOf(equipment); stations = List.copyOf(stations); living = List.copyOf(living);
        }
        OwnedProductionDemand.Result calculate() { return calculate(SourcingMarket.none()); }
        OwnedProductionDemand.Result calculate(SourcingMarket market) {
            var food = HouseholdFoodDemand.calculate(rules, living, activities, stock, stations.size(), tick);
            var initialCrops = OwnedCropDemand.read(rules, food, Map.of());
            var fields = field.map(value -> OwnedFieldEquipmentDemand.read(rules, value, living, initialCrops)).orElse(List.of());
            var sources = new ArrayList<>(forest.map(this::timberCapacity).orElse(List.of()));
            sources.addAll(mining.map(this::mineralCapacity).orElse(List.of()));
            long fuel = HouseholdFuelDemand.missingBurnTicks(rules, living, activities, stock, stations, stores, tick);
            long burn = rules.forestry().harvests().stream().mapToLong(profile -> rules.production().requireFuel(profile.outputItem()).burnTicks()).min().orElseThrow();
            boolean continuingTimber = food.breadTarget() > 0 && rules.production().require(BakeryRecipes.BREAD).requiresCombustion()
                    && stations.stream().anyMatch(station -> station.station().capability() == ProductionStationSpec.Capability.BAKING);
            var weapons = OwnedGuardEquipmentDemand.read(economy, security);
            var needs = new ArrayList<>(fields); needs.addAll(weapons);
            needs.addAll(forest.map(value -> OwnedForestryEquipmentDemand.read(rules, value, living, Math.ceilDiv(fuel, burn), continuingTimber)).orElse(List.of()));
            var result = plan(food, needs, sources, market);
            var cropNeeds = OwnedCropDemand.read(rules, food, result.rawShortfalls());
            fields = field.map(value -> OwnedFieldEquipmentDemand.read(rules, value, living, cropNeeds)).orElse(List.of());
            long logs = Math.max(Math.ceilDiv(fuel, burn), timberMissing(result));
            var withTimber = new ArrayList<>(fields); withTimber.addAll(weapons);
            withTimber.addAll(forest.map(value -> OwnedForestryEquipmentDemand.read(rules, value, living, logs, continuingTimber)).orElse(List.of()));
            withTimber.addAll(mining.map(value -> OwnedMiningEquipmentDemand.read(rules, value.sources(), living, result.rawShortfalls())).orElse(List.of()));
            return withTimber.equals(needs) ? result : plan(food, withTimber, sources, market);
        }
        long timberMissing(OwnedProductionDemand.Result result) {
            return rules.forestry().harvests().stream().mapToLong(profile -> result.rawShortfalls().getOrDefault(profile.outputItem(), 0L)).sum();
        }
        private OwnedProductionDemand.Result plan(HouseholdFoodDemand.Demand food, List<EquipmentDemand> needs, List<SupplyPlanner.Process> sources, SourcingMarket market) {
            return OwnedProductionDemand.calculate(new OwnedProductionDemand.Input(rules, home, stock, stores, needs, equipment, activities, stations,
                    living, Map.of(FoodCatalog.BREAD, food.breadTarget(), rules.clinical().bandage(), OwnedClinicalDemand.bandages(rules.clinical(), clinical, living, stock),
                            GuardAmmunition.ARROW, OwnedGuardAmmunitionDemand.read(rules, economy, security).target()), sources, tick), market, incoming);
        }
        private List<SupplyPlanner.Process> mineralCapacity(Minerals input) {
            var labour = new TreeMap<String, Long>();
            living.stream().filter(worker -> worker.capability(HumanCapability.EXTRACTION) > 0).forEach(worker -> labour.put(worker.id().value(), (long) rules.residentLife().workTicks()));
            if (labour.isEmpty()) return List.of();
            var known = new HashMap<BlockPosition, ExtractionDeposit.CellState>();
            input.sources().sources().values().forEach(source -> source.deposit().site().layout().cells().forEach(cell -> known.put(cell.source(), source.deposit().cells().get(cell.id()))));
            var remaining = new HashMap<BlockExtraction.Definition, Integer>();
            for (var prospect : input.prospects()) {
                var cell = known.get(prospect.source());
                if (input.rights().available(prospect.area(), SiteUseState.Kind.EXTRACTION, home)
                        && (cell == null || cell.disposition() == ExtractionDeposit.Disposition.PRESENT)) remaining.merge(prospect.material(), 1, Math::addExact);
            }
            var result = new ArrayList<SupplyPlanner.Process>();
            for (var entry : remaining.entrySet().stream().sorted(Comparator.comparing(value -> value.getKey().id())).toList()) {
                var material = entry.getKey(); var output = material.coldOutput().getFirst();
                long duration = rules.workCatalog().require(material.before().kind(), WorkOperation.EXTRACT).workUnits();
                result.add(new SupplyPlanner.Process("mining-capacity:" + home.value() + "/" + material.id(), output.itemKind(), output.quantity(), Map.of(), 0, Map.of(), 0,
                        duration, duration, Math.min(entry.getValue(), rules.goodsTrade().supplyPlanning().maximumOrderItems()), duration, labour));
            }
            return List.copyOf(result);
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
    static Input capture(FrontierBootstrap bootstrap, FrontierV3SecurityOwners.Bindings bindings, SubjectId home, ResourceStockState stock,
            List<ContainerRecord> stores, SettlementActivityState activities, List<ProductionStationOwnerState> stations, List<ResidentProfile> living, long tick) {
        return new Input(bootstrap.ruleset(), home, stock, stores, bindings.homeEquipment(home).stream().flatMap(value -> value.state().stream()).toList(), activities, stations, living, bindings.clinicals().get(home).state().orElseThrow(),
                bindings.economies().get(home).state().orElseThrow(), bindings.homes().get(home).view().orElseThrow().state(),
                Optional.ofNullable(bindings.cultivations().get(home)).flatMap(FrontierV3SecurityOwners.CultivationHandle::state),
                Optional.ofNullable(bindings.forestries().get(home)).flatMap(FrontierV3SecurityOwners.ForestryHandle::state),
                Optional.ofNullable(bindings.extractions().get(home)).flatMap(FrontierV3SecurityOwners.ExtractionHandle::state)
                    .flatMap(sources -> bindings.land().flatMap(FrontierV3SecurityOwners.LandHandle::state).map(land -> new Minerals(bootstrap, land.rights(), sources))), tick,
                            bindings.trades().get(home).state().map(TradeOwnerState::incoming).orElse(Map.of()));
    }
    private FrontierV3OwnedManufacturing() { }
}
