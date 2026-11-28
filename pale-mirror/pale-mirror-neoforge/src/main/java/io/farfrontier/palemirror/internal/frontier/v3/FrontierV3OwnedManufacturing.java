package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner;
import io.farfrontier.palemirror.frontier.v3.model.supply.SourcingMarket;
import io.farfrontier.palemirror.frontier.v3.model.tooling.EquipmentDemand;
import java.util.*;
import io.farfrontier.palemirror.frontier.v3.model.forestry.TreeFelling;

/** Composition of domain work needs, over immutable independent-owner publications.
 * Called by existing preparation slices, never by a native mutation callback. */
final class FrontierV3OwnedManufacturing {
    /** Immutable market publications captured on the native thread. Offer
     * qualification remains in the existing off-thread preparation. */
    record Market(long cash, List<Long> revisions, List<java.util.function.Supplier<List<TradeMarketPricing.Offer>>> prices,
            List<java.util.function.Supplier<List<TradeMarketPricing.ProspectiveExport>>> prospective,
            long tick, int switchingSavings, long labour) {
        Market { revisions = List.copyOf(revisions); prices = List.copyOf(prices); prospective = List.copyOf(prospective); }
        Object basis() { return List.of(cash, revisions); }
        OwnedProductionDemand.Result calculate(Input input) {
            var domestic = input.calculate(SourcingMarket.none());
            var offered = prices.stream().flatMap(value -> value.get().stream()).toList();
            var sources = TradeMarketPricing.sourcingOffers(domestic.supply(), input.home(), offered, labour, tick);
            var exports = TradeMarketPricing.preferredProspective(prospective.stream().flatMap(value -> value.get().stream()).toList(), labour)
                    .stream().filter(value -> value.lane().seller().equals(input.home())).toList();
            if (sources.isEmpty() && exports.isEmpty()) return domestic;
            return input.calculate(new SourcingMarket(cash, switchingSavings, Map.of(), sources), Optional.empty(), exports);
        }
    }
    record Input(FrontierBootstrap bootstrap, SubjectId home, ResourceStockState stock, List<ContainerRecord> stores,
            List<ExactEquipmentState> equipment, SettlementActivityState activities, List<ProductionStationOwnerState> stations,
            List<ResidentProfile> living, ClinicalOwnerState clinical, SettlementEconomyState economy, GuardRecruitmentState security,
            Optional<CultivationOwnerState> field, Optional<ForestryOwnerState> forest, Optional<ExtractionOwnerState> mining, long tick, Map<String, Long> incoming) {
        Input {
            incoming = Map.copyOf(incoming); stores = List.copyOf(stores); equipment = List.copyOf(equipment); stations = List.copyOf(stations); living = List.copyOf(living);
        }
        FrontierRuleset rules() { return bootstrap.ruleset(); }
        SupplyPlanningWindow window() { return new SupplyPlanningWindow(Math.multiplyExact(rules().residentLife().dayTicks(),
                rules().goodsTrade().supplyPlanning().economics().map(value -> value.horizonDays()).orElse(1))); }
        long workTicks() { return window().workTicks(SettlementDailySchedule.from(rules().residentLife())); }
        SupplyPlanner.Plan sourceChoice(OwnedProductionDemand.Result projection) { return economy.production().map(SettlementProductionPlan::supply).orElse(projection.supply()); }
        OwnedProductionDemand.Result calculate() {
            return calculate(SourcingMarket.none(), economy.production());
        }
        OwnedProductionDemand.Result calculate(SourcingMarket market) { return calculate(market, Optional.empty()); }
        private OwnedProductionDemand.Result calculate(SourcingMarket market, Optional<SettlementProductionPlan> accepted) {
            return calculate(market, accepted, List.of());
        }
        private OwnedProductionDemand.Result calculate(SourcingMarket market, Optional<SettlementProductionPlan> accepted,
                List<TradeMarketPricing.ProspectiveExport> exports) {
            var rules = rules();
            var food = HouseholdFoodDemand.calculate(rules, living, activities, stock, tick);
            var initialCrops = accepted.map(value -> OwnedCropDemand.read(rules, food, Map.of(), value.supply()))
                    .orElseGet(() -> OwnedCropDemand.read(rules, food, Map.of()));
            var fields = field.map(value -> OwnedFieldEquipmentDemand.read(rules, value, living, initialCrops, economy.permissions())).orElse(List.of());
            var sources = new ArrayList<>(forest.map(this::timberCapacity).orElse(List.of()));
            sources.addAll(mining.map(this::mineralCapacity).orElse(List.of()));
            var fieldWorkers = living.stream().filter(worker -> economy.permissions().permits(ResidentWorkKind.AGRICULTURE, worker.id())).toList();
            var tools = equipment.stream().filter(value -> !value.nativePending() && value.reservation().map(reservation -> reservation.operation().producer().kind() == CanonicalOwnerId.Kind.CULTIVATION).orElse(true))
                    .flatMap(value -> value.currentItem().stream()).filter(item -> item.custody() instanceof InventoryCustody.Actor
                            || item.custody() instanceof InventoryCustody.ContainerSlot slot && stores.stream().anyMatch(store -> store.id().equals(slot.containerId()))
                                && Optional.ofNullable(stock.sources().containers().get(slot.containerId())).filter(ResourceStockSource::available).isPresent())
                    .toList();
            var fieldStores = new EnumMap<ResourceSiteKind, List<BlockPosition>>(ResourceSiteKind.class);
            for (var crop : rules.fields().crops()) fieldStores.put(crop.kind(), stores.stream()
                    .filter(store -> ResourceStorageSelection.permits(store, home, crop.kind().resourceKind(), Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER)))
                    .map(store -> store.storage().orElseThrow().endpoint().station().support()).toList());
            sources.addAll(field.map(value -> FieldSupplyCapacity.read(bootstrap, home, value.fields(), fieldWorkers, tools,
                    fieldStores, Map.of(), window())).orElse(List.of()));
            long fuel = HouseholdFuelDemand.missingBurnTicks(rules, living, activities, stock, stations, stores, tick);
            long burn = rules.forestry().harvests().stream().mapToLong(profile -> rules.production().requireFuel(profile.outputItem()).burnTicks()).min().orElseThrow();
            boolean continuingTimber = food.breadTarget() > 0 && rules.production().require(BakeryRecipes.BREAD).requiresCombustion()
                    && stations.stream().anyMatch(station -> station.station().capability() == ProductionStationSpec.Capability.BAKING);
            var weapons = OwnedGuardEquipmentDemand.read(economy, security);
            var needs = new ArrayList<>(fields); needs.addAll(weapons);
            needs.addAll(forest.map(value -> OwnedForestryEquipmentDemand.read(rules, value, living, Math.ceilDiv(fuel, burn), continuingTimber)).orElse(List.of()).stream()
                    .map(need -> continuingTimber ? need.supporting(Set.of(FoodCatalog.BREAD), ActorActivityKind.FORESTRY) : need).toList());
            var result = plan(food, needs, sources, market, accepted, exports);
            var cropNeeds = OwnedCropDemand.read(rules, food, result.rawShortfalls(), accepted.map(SettlementProductionPlan::supply).orElse(result.supply()));
            fields = field.map(value -> OwnedFieldEquipmentDemand.read(rules, value, living, cropNeeds, economy.permissions())).orElse(List.of());
            long logs = Math.max(Math.ceilDiv(fuel, burn), timberMissing(result));
            var withTimber = new ArrayList<>(fields); withTimber.addAll(weapons);
            withTimber.addAll(forest.map(value -> OwnedForestryEquipmentDemand.read(rules, value, living, logs, continuingTimber)).orElse(List.of()).stream()
                    .map(need -> continuingTimber ? need.supporting(Set.of(FoodCatalog.BREAD), ActorActivityKind.FORESTRY) : need).toList());
            withTimber.addAll(mining.map(value -> OwnedMiningEquipmentDemand.read(rules, value, living, result.rawShortfalls())).orElse(List.of()));
            return withTimber.equals(needs) ? result : plan(food, withTimber, sources, market, accepted, exports);
        }
        long timberMissing(OwnedProductionDemand.Result result) {
            var rules = rules();
            return rules.forestry().harvests().stream().mapToLong(profile -> result.rawShortfalls().getOrDefault(profile.outputItem(), 0L)).sum();
        }
        private OwnedProductionDemand.Result plan(HouseholdFoodDemand.Demand food, List<EquipmentDemand> needs, List<SupplyPlanner.Process> sources, SourcingMarket market,
                Optional<SettlementProductionPlan> accepted, List<TradeMarketPricing.ProspectiveExport> exports) {
            var rules = rules();
            var input = new OwnedProductionDemand.Input(rules, home, stock, stores, needs, equipment, activities, stations,
                    living, Map.of(FoodCatalog.BREAD, food.breadTarget(), rules.clinical().bandage(), OwnedClinicalDemand.bandages(rules.clinical(), clinical, living, stock),
                            GuardAmmunition.ARROW, OwnedGuardAmmunitionDemand.read(rules, economy, security).target()), sources, tick, window());
            var timber = forest.map(this::timberArrivals).orElse(OwnedProductionDemand.TimedSupply.EMPTY);
            return accepted.map(value -> OwnedProductionDemand.calculate(input, value, incoming, timber))
                    .orElseGet(() -> OwnedProductionDemand.calculate(input, market, incoming, timber, exports));
        }
        private List<SupplyPlanner.Process> mineralCapacity(ExtractionOwnerState input) {
            var rules = rules();
            var labour = new TreeMap<String, Long>();
            living.stream().filter(worker -> worker.capability(HumanCapability.EXTRACTION) > 0).forEach(worker -> labour.put(worker.id().value(), workTicks()));
            if (labour.isEmpty()) return List.of();
            // A surveyed prospect has neither an admitted opening nor completed access
            // prerequisites. It remains discovery input, never dated production backing.
            var remaining = new HashMap<BlockExtraction.Definition, Integer>();
            input.sources().values().forEach(source -> source.deposit().available(Set.of())
                    .forEach(cell -> remaining.merge(cell.definition(), 1, Math::addExact)));
            var result = new ArrayList<SupplyPlanner.Process>();
            for (var entry : remaining.entrySet().stream().sorted(Comparator.comparing(value -> value.getKey().id())).toList()) {
                var material = entry.getKey(); if (material.outputPolicy() == BlockExtraction.OutputPolicy.CLEARING) continue;
                var output = material.coldOutput().getFirst();
                // Excavation also exposes access spoil, which is not necessarily
                // an economic commodity and cannot become a supply-planner node.
                if (!rules.goodsTrade().supplyPlanning().commodities().containsKey(output.itemKind())) continue;
                long duration = rules.workCatalog().require(material.before().kind(), WorkOperation.EXTRACT).workUnits();
                result.add(new SupplyPlanner.Process("mining-capacity:" + home.value() + "/" + material.id(), output.itemKind(), output.quantity(), Map.of(), 0, Map.of(), 0,
                        duration, duration, Math.min(entry.getValue(), rules.goodsTrade().supplyPlanning().maximumOrderItems()), duration, labour));
            }
            return List.copyOf(result);
        }
        private List<SupplyPlanner.Process> timberCapacity(ForestryOwnerState forest) {
            var rules = rules();
            var origin = FrontierWorldStateSupport.settlement(bootstrap, home).anchor();
            var tools = equipment.stream().filter(value -> !value.nativePending())
                    .filter(value -> value.reservation().map(reservation -> reservation.operation().producer().equals(forest.owner())).orElse(true))
                    .flatMap(value -> value.currentItem().stream())
                    .filter(item -> item.custody() instanceof InventoryCustody.Actor
                            || item.custody() instanceof InventoryCustody.ContainerSlot slot && Optional.ofNullable(stock.sources().containers().get(slot.containerId()))
                                    .filter(ResourceStockSource::available).isPresent())
                    .filter(item -> rules.tools().serviceable(item, rules.forestry().tool())).toList();
            int crew = Math.min(tools.size(), rules.forestry().workersPerSettlement());
            long remainingWear = tools.stream().mapToLong(item -> item.condition().remaining()
                    - rules.tools().require(item.itemKind()).maintenanceReserve()).sum();
            long supportedLogs = remainingWear / rules.forestry().tool().wear();
            if (crew == 0 || supportedLogs == 0) return List.of();
            var labour = new TreeMap<String, Long>();
            living.stream().filter(worker -> worker.capability(HumanCapability.EXTRACTION) > 0)
                    .sorted(Comparator.comparing((ResidentProfile worker) -> !forest.jobs().containsKey(worker.id())).thenComparing(ResidentProfile::id))
                    .limit(crew).forEach(worker -> labour.put(worker.id().value(), workTicks()));
            if (labour.isEmpty()) return List.of();
            var result = new ArrayList<SupplyPlanner.Process>();
            for (var profile : rules.forestry().harvests()) {
                var locations = stores.stream().filter(store -> ResourceStorageSelection.permits(store, home, profile.outputItem(),
                                Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER)))
                        .filter(store -> Optional.ofNullable(stock.sources().containers().get(store.id())).filter(ResourceStockSource::available).isPresent())
                        .map(store -> store.storage().orElseThrow().endpoint().station().support()).toList();
                if (locations.isEmpty()) continue;
                long available = 0;
                long effort = 0;
                int trees = 0;
                for (var source : forest.sources().values()) {
                    var tree = source.tree();
                    if (!profile.species().equals(tree.declaration().species()) || tree.remaining() == 0 || tree.remaining() > rules.forestry().cargoItems()
                            || source.surface().filter(surface -> !surface.loading().isEmpty()).isPresent()) continue;
                    int logs = tools.stream().mapToInt(item -> TreeFelling.affordableLogs(tree, item, rules)).max().orElse(0);
                    if (logs == 0) continue;
                    var point = tree.declaration().origin();
                    var store = locations.stream().min(Comparator.comparingLong(point::manhattanDistance)).orElseThrow();
                    long walk = origin.manhattanDistance(point) + point.manhattanDistance(store) + store.manhattanDistance(origin);
                    effort = Math.addExact(effort, Math.addExact(Math.multiplyExact(walk, rules.resourceHarvestColdTravelTicksPerEdge()),
                            Math.multiplyExact(logs, rules.workCatalog().require(profile.logKind(), WorkOperation.EXTRACT).workUnits())));
                    available += logs;
                    trees++;
                }
                if (trees == 0) continue;
                long cycle = Math.max(1, Math.ceilDiv(effort, trees));
                int perTrip = Math.max(1, Math.toIntExact(available / trees));
                var schedule = SettlementDailySchedule.from(rules.residentLife());
                long now = tick;
                long first = 0;
                if (schedule.windowAt(now) != SettlementDailySchedule.Window.WORK) {
                    first = schedule.nextWindowBoundaryAfter(now) - now;
                    now += first;
                }
                long thisShift = schedule.nextWindowBoundaryAfter(now) - now;
                first += cycle + Math.ceilDiv(Math.max(0, cycle - thisShift), rules.residentLife().workTicks())
                        * (rules.residentLife().dayTicks() - rules.residentLife().workTicks());
                long period = cycle + Math.ceilDiv(cycle, rules.residentLife().workTicks())
                        * (rules.residentLife().dayTicks() - rules.residentLife().workTicks());
                result.add(new SupplyPlanner.Process("forestry-capacity:" + home.value() + "/" + profile.id(), profile.outputItem(), 1, Map.of(), 0, Map.of(), 0,
                        first, period, Math.toIntExact(Math.min(Math.min(available, supportedLogs), rules.goodsTrade().supplyPlanning().maximumOrderItems())),
                        cycle, labour, perTrip));
            }
            return List.copyOf(result);
        }
        private OwnedProductionDemand.TimedSupply timberArrivals(ForestryOwnerState forest) {
            var accounts = new HashSet<SubjectId>();
            var forecast = new HashMap<String, List<SupplyPlanner.Arrival>>();
            for (var job : forest.jobs().values()) {
                accounts.add(job.cargoAccount());
                if (job.phase() != ForestryJob.Phase.TO_STORE && job.phase() != ForestryJob.Phase.DEPOSIT) continue;
                var order = job.delivery().orElseThrow();
                var source = stock.sources().containers().get(order.containerEndpoint().containerId());
                if (source == null || !source.available()) continue;
                var account = stock.resources().accounts().get(job.cargoAccount());
                if (account == null || !(account.custody() instanceof ResourceCustody.Actor carrier) || !carrier.actorId().equals(job.actor())) continue;
                var kind = order.portion().itemKind();
                if (!rules().goodsTrade().supplyPlanning().commodities().containsKey(kind)) continue;
                int quantity = stock.resources().unclaimedQuantity(account.id(), home, kind);
                if (quantity == 0) continue;
                // The remaining approach is known to the movement owner; use the
                // ordinary sourcing lead until a dated physical estimate is available.
                long eta = rules().goodsTrade().supplyPlanning().require(kind).leadTicks();
                forecast.computeIfAbsent(kind, ignored -> new ArrayList<>()).add(new SupplyPlanner.Arrival(quantity, eta));
            }
            return new OwnedProductionDemand.TimedSupply(accounts, forecast);
        }

    }
    static Input capture(FrontierBootstrap bootstrap, FrontierV3SecurityOwners.Bindings bindings, SubjectId home, ResourceStockState stock,
            List<ContainerRecord> stores, SettlementActivityState activities, List<ProductionStationOwnerState> stations, List<ResidentProfile> living, long tick) {
        return new Input(bootstrap, home, stock, stores, bindings.homeEquipment(home).stream().flatMap(value -> value.state().stream()).toList(), activities, stations, living, bindings.clinicals().get(home).state().orElseThrow(),
                bindings.economies().get(home).state().orElseThrow(), bindings.homes().get(home).view().orElseThrow().state(),
                Optional.ofNullable(bindings.cultivations().get(home)).flatMap(FrontierV3SecurityOwners.CultivationHandle::state),
                Optional.ofNullable(bindings.forestries().get(home)).flatMap(FrontierV3SecurityOwners.ForestryHandle::state),
                Optional.ofNullable(bindings.extractions().get(home)).flatMap(FrontierV3SecurityOwners.ExtractionHandle::state), tick,
                            bindings.trades().get(home).state().map(TradeOwnerState::incoming).orElse(Map.of()));
    }
    private FrontierV3OwnedManufacturing() { }
}
