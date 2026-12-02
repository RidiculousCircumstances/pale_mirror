package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner;
import io.farfrontier.palemirror.frontier.v3.model.supply.SourcingMarket;
import io.farfrontier.palemirror.frontier.v3.model.tooling.EquipmentDemand;
import io.farfrontier.palemirror.frontier.v3.model.tooling.EquipmentWearValuation;
import java.util.*;
import io.farfrontier.palemirror.frontier.v3.model.forestry.TreeFelling;

/** Composition of domain work needs, over immutable independent-owner publications.
 * Called by existing preparation slices, never by a native mutation callback. */
final class FrontierV3OwnedManufacturing {
    static List<ResourceConsumptionCommitment> activeConsumptions(FrontierV3SecurityOwners.Bindings bindings, SubjectId home) {
        var transport = bindings.transports().get(home).state().flatMap(TransportOwnerState::job);
        if (transport.isPresent()) return switch (transport.orElseThrow().phase()) {
            case CANCELLING, RELEASING, COMPLETE, LOST -> List.of();
            default -> transport.orElseThrow().consumption().stream().toList();
        };
        // Preserve the same intent between the buyer's accepted contract and
        // publication by transport. Neither publication grants stock or crew.
        return bindings.trades().values().stream().flatMap(value -> value.state().stream()).flatMap(value -> value.group().stream())
                .filter(value -> value.proposal().controller().subject().equals(home)
                    && (value.phase() == GroupTradeJob.Phase.RESERVING_TRANSPORT || value.phase() == GroupTradeJob.Phase.FUNDING
                        || value.phase() == GroupTradeJob.Phase.CONSENT || value.phase() == GroupTradeJob.Phase.DISPATCHING))
                .flatMap(value -> value.proposal().consumption().stream()).distinct().toList();
    }
    static Map<SubjectId, List<SourcingMarket.Selection>> peerSelections(FrontierV3SecurityOwners.Bindings bindings, SubjectId organizer) {
        var result = new TreeMap<SubjectId, List<SourcingMarket.Selection>>();
        bindings.economies().forEach((buyer, owner) -> {
            if (buyer.equals(organizer)) return;
            var selected = owner.currentProductionAssessment()
                    .stream().flatMap(value -> value.sourcingSelections().stream())
                    .filter(value -> value.preparationGroup().filter(organizer::equals).isPresent()).toList();
            if (!selected.isEmpty()) result.put(buyer, selected);
        });
        return Map.copyOf(result);
    }
    /** Immutable market publications captured on the native thread. Offer
     * qualification remains in the existing off-thread preparation. */
    record Market(long cash, long receivables, List<Long> revisions, List<java.util.function.Supplier<List<TradeMarketPricing.Offer>>> prices,
            List<java.util.function.Supplier<List<TradeMarketPricing.ProspectiveExport>>> prospective,
            long tick, int switchingSavings, long labour, List<ResourceConsumptionCommitment> activeConsumptions,
            Map<SubjectId, List<SourcingMarket.Selection>> peerSelections) {
        Market { peerSelections = Map.copyOf(peerSelections); revisions = List.copyOf(revisions); prices = List.copyOf(prices); prospective = List.copyOf(prospective); activeConsumptions = List.copyOf(activeConsumptions); }
        Object basis() { return List.of(cash, receivables, revisions, activeConsumptions, peerSelections); }
        OwnedProductionDemand.Result calculate(Input input) {
            // sourcingOffers consumes purchases for this home only. Filter
            // before its empty check: a foreign offer must not trigger this
            // home's additional no-market portfolio solve.
            var all = prices.stream().flatMap(value -> value.get().stream()).toList();
            var offered = all.stream().filter(offer -> offer.buyer().equals(input.home())).toList();
            var previous = input.economy().production().stream().flatMap(plan -> plan.consumptions().stream())
                    .map(ResourceConsumptionCommitment::use).toList();
            var consumptions = new ArrayList<>(activeConsumptions);
            if (consumptions.isEmpty()) TradeMarketPricing.selectedPreparation(input.home(), all, peerSelections, previous, labour, tick)
                    .ifPresent(offer -> consumptions.add(offer.preparation().orElseThrow().consumption()));
            long provisionTarget = consumptions.stream().mapToLong(value -> uncovered(input.stock(), value)).sum();
            var exports = TradeMarketPricing.preferredProspective(prospective.stream().flatMap(value -> value.get().stream()).toList(), labour)
                    .stream().filter(value -> value.lane().seller().equals(input.home())).toList();
            var sources = offered.isEmpty() ? List.<SourcingMarket.Offer>of()
                    : TradeMarketPricing.sourcingOffers(input.calculate(SourcingMarket.none(), List.of(), provisionTarget).supply(),
                            input.home(), offered, input.rules().production().fuels(), labour, tick);
            var decision = input.calculate(new SourcingMarket(cash, switchingSavings, Map.of(), sources),
                    exports, provisionTarget, OptionalLong.of(receivables));
            if (activeConsumptions.isEmpty()) {
                var selected = new HashMap<>(peerSelections); selected.put(input.home(), decision.sourcingSelections());
                consumptions.clear();
                TradeMarketPricing.selectedPreparation(input.home(), all, selected, previous, labour, tick)
                        .ifPresent(offer -> consumptions.add(offer.preparation().orElseThrow().consumption()));
            }
            long selectedTarget = consumptions.stream().mapToLong(value -> uncovered(input.stock(), value)).sum();
            return (selectedTarget == provisionTarget ? decision : input.reconcile(decision, selectedTarget)).consumptions(consumptions);
        }
        private static int uncovered(ResourceStockState stock, ResourceConsumptionCommitment value) {
            var receipt = stock.allocations().consumptions().get(value.consumer());
            if (receipt == null || !receipt.use().equals(value.use())) return value.quantity();
            int held = receipt.reservations().keySet().stream().map(stock.resources().claims()::get).filter(Objects::nonNull).mapToInt(ClaimAllocation::quantity).sum();
            return Math.max(0, value.quantity() - receipt.covered() - held);
        }
    }
    record Input(FrontierBootstrap bootstrap, SubjectId home, ResourceStockState stock, List<ContainerRecord> stores,
            List<ExactEquipmentState> equipment, SettlementActivityState activities, List<ProductionStationOwnerState> stations,
            List<ResidentProfile> living, ClinicalOwnerState clinical, SettlementEconomyState economy, GuardRecruitmentState security,
            Optional<CultivationOwnerState> field, Optional<ForestryOwnerState> forest, Optional<ExtractionOwnerState> mining, long tick, Map<String, Long> incoming,
            Map<Region, SurveyedTerrain> surveys) {
        Input(FrontierBootstrap bootstrap, SubjectId home, ResourceStockState stock, List<ContainerRecord> stores,
                List<ExactEquipmentState> equipment, SettlementActivityState activities, List<ProductionStationOwnerState> stations,
                List<ResidentProfile> living, ClinicalOwnerState clinical, SettlementEconomyState economy, GuardRecruitmentState security,
                Optional<CultivationOwnerState> field, Optional<ForestryOwnerState> forest, Optional<ExtractionOwnerState> mining,
                long tick, Map<String, Long> incoming) {
            this(bootstrap, home, stock, stores, equipment, activities, stations, living, clinical, economy, security, field, forest, mining, tick, incoming, Map.of());
        }
        Input {
            surveys = Map.copyOf(surveys);
            incoming = Map.copyOf(incoming); stores = List.copyOf(stores); equipment = List.copyOf(equipment); stations = List.copyOf(stations); living = List.copyOf(living);
        }
        FrontierRuleset rules() { return bootstrap.ruleset(); }
        SupplyPlanningWindow window() { return new SupplyPlanningWindow(Math.multiplyExact(rules().residentLife().dayTicks(),
                rules().goodsTrade().supplyPlanning().economics().map(value -> value.horizonDays()).orElse(1))); }
        long workTicks() { return window().workTicks(SettlementDailySchedule.from(rules().residentLife())); }
        SupplyPlanner.Plan sourceChoice(OwnedProductionDemand.Result projection) { return economy.production().map(SettlementProductionPlan::supply).orElse(projection.supply()); }
        OwnedProductionDemand.Result calculate(SourcingMarket market) { return calculate(market, List.of(), 0); }
        private OwnedProductionDemand.Result calculate(SourcingMarket market,
                List<TradeMarketPricing.ProspectiveExport> exports, long provisionTarget) {
            return calculate(market, exports, provisionTarget, OptionalLong.empty());
        }
        private OwnedProductionDemand.Result calculate(SourcingMarket market,
                List<TradeMarketPricing.ProspectiveExport> exports, long provisionTarget, OptionalLong portfolioReceivables) {
            return calculate(market, exports, provisionTarget, portfolioReceivables, Optional.empty());
        }
        private OwnedProductionDemand.Result reconcile(OwnedProductionDemand.Result decision, long provisionTarget) {
            return calculate(SourcingMarket.none(), List.of(), provisionTarget, OptionalLong.empty(), Optional.of(decision));
        }
        private OwnedProductionDemand.Result calculate(SourcingMarket market,
                List<TradeMarketPricing.ProspectiveExport> exports, long provisionTarget, OptionalLong portfolioReceivables,
                Optional<OwnedProductionDemand.Result> decision) {
            var rules = rules();
            var food = HouseholdFoodDemand.calculate(rules, living, activities, stock, tick);
            var initialCrops = OwnedCropDemand.read(rules, food, Map.of());
            var fields = field.map(value -> OwnedFieldEquipmentDemand.read(rules, value, living, initialCrops, economy.permissions())).orElse(List.of());
            var wearCosts = EquipmentWearValuation.read(rules, stations.stream().map(ProductionStationOwnerState::station).distinct().toList());
            var expenses = new HashMap<String, Long>();
            var sources = new ArrayList<>(forest.map(value -> timberCapacity(value, wearCosts, expenses)).orElse(List.of()));
            mining.ifPresent(value -> {
                var capacity = mineralCapacity(value, wearCosts);
                sources.addAll(capacity.processes());
                expenses.putAll(capacity.wearExpenses());
            });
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
                    fieldStores, Map.of(), window(), surveys)).orElse(List.of()));
            long fuel = HouseholdFuelDemand.missingBurnTicks(rules, living, activities, stock, stations, stores, tick);
            long burn = rules.forestry().harvests().stream().mapToLong(profile -> rules.production().requireFuel(profile.outputItem()).burnTicks()).min().orElseThrow();
            boolean continuingTimber = food.breadTarget() > 0 && rules.production().require(BakeryRecipes.BREAD).requiresCombustion()
                    && stations.stream().anyMatch(station -> station.station().capability() == ProductionStationSpec.Capability.BAKING);
            var weapons = OwnedGuardEquipmentDemand.read(economy, security);
            var needs = new ArrayList<>(fields); needs.addAll(weapons);
            needs.addAll(forest.map(value -> OwnedForestryEquipmentDemand.read(rules, value, living, Math.ceilDiv(fuel, burn), continuingTimber)).orElse(List.of()).stream()
                    .map(need -> continuingTimber ? need.supporting(Set.of(FoodCatalog.BREAD), ActorActivityKind.FORESTRY) : need).toList());
            // Supply and labour compete over the same window. The shorter
            // replenishment reserve alone is not this window's consumption.
            // Provisioning is a separate one-time root, added exactly once.
            long continuingFood = Math.addExact(food.breadImmediate(),
                    HouseholdFoodDemand.breadConsumption(rules, living, tick).over(window().ticks()));
            long breadTarget = Math.addExact(Math.max(food.breadTarget(), continuingFood), provisionTarget);
            var result = plan(breadTarget, needs, sources, expenses, market, exports, portfolioReceivables, decision);
            var cropNeeds = OwnedCropDemand.read(rules, food, result.rawShortfalls(), result.supply());
            fields = field.map(value -> OwnedFieldEquipmentDemand.read(rules, value, living, cropNeeds, economy.permissions())).orElse(List.of());
            long logs = Math.max(Math.ceilDiv(fuel, burn), timberMissing(result));
            var withTimber = new ArrayList<>(fields); withTimber.addAll(weapons);
            withTimber.addAll(forest.map(value -> OwnedForestryEquipmentDemand.read(rules, value, living, logs, continuingTimber)).orElse(List.of()).stream()
                    .map(need -> continuingTimber ? need.supporting(Set.of(FoodCatalog.BREAD), ActorActivityKind.FORESTRY) : need).toList());
            withTimber.addAll(mining.map(value -> OwnedMiningEquipmentDemand.read(rules, value, living, result.rawShortfalls())).orElse(List.of()));
            return withTimber.equals(needs) ? result : plan(breadTarget, withTimber, sources, expenses, market, exports, portfolioReceivables, decision);
        }
        long timberMissing(OwnedProductionDemand.Result result) {
            var rules = rules();
            return rules.forestry().harvests().stream().mapToLong(profile -> result.rawShortfalls().getOrDefault(profile.outputItem(), 0L)).sum();
        }
        private OwnedProductionDemand.Result plan(long breadTarget, List<EquipmentDemand> needs, List<SupplyPlanner.Process> sources, Map<String, Long> expenses, SourcingMarket market,
                List<TradeMarketPricing.ProspectiveExport> exports, OptionalLong portfolioReceivables, Optional<OwnedProductionDemand.Result> decision) {
            var rules = rules();
            var input = new OwnedProductionDemand.Input(rules, home, stock, stores, needs, equipment, activities, stations,
                    living, Map.of(FoodCatalog.BREAD, breadTarget, rules.clinical().bandage(), OwnedClinicalDemand.bandages(rules.clinical(), clinical, living, stock),
                            GuardAmmunition.ARROW, OwnedGuardAmmunitionDemand.read(rules, economy, security).target()), sources, tick, window(), expenses);
            var timber = forest.map(this::timberArrivals).orElse(OwnedProductionDemand.TimedSupply.EMPTY);
            if (decision.isPresent()) return OwnedProductionDemand.reconcile(input, decision.orElseThrow(), incoming, timber);
            if (portfolioReceivables.isPresent())
                return OwnedProductionDemand.calculatePortfolio(input, market, incoming, timber, exports, portfolioReceivables.getAsLong());
            return OwnedProductionDemand.calculate(input, market, incoming, timber, exports);
        }
        private OwnedMiningWork.Capacity mineralCapacity(ExtractionOwnerState input, Map<String, Long> wearCosts) {
            var labour = new TreeMap<String, Long>();
            // Mining demand itself can create the staffing mandate. Current
            // authorizations apply only to worker admission.
            living.stream().filter(worker -> worker.capability(HumanCapability.EXTRACTION) > 0)
                    .forEach(worker -> labour.put(worker.id().value(), workTicks()));
            var workers = living.stream().filter(worker -> labour.containsKey(worker.id().value())).map(ResidentProfile::id)
                    .collect(java.util.stream.Collectors.toSet());
            var tools = equipment.stream().filter(value -> !value.nativePending())
                    .filter(value -> value.reservation().map(reservation -> reservation.operation().producer().equals(input.owner())).orElse(true))
                    .flatMap(value -> value.currentItem().stream()).filter(item -> item.economicOwnerId().equals(home))
                    .filter(item -> item.custody() instanceof InventoryCustody.Actor actor && workers.contains(actor.actorId())
                            || item.custody() instanceof InventoryCustody.ContainerSlot slot && Optional.ofNullable(stock.sources().containers().get(slot.containerId()))
                                    .filter(ResourceStockSource::available).isPresent()).toList();
            var origin = FrontierWorldStateSupport.settlement(bootstrap, home).anchor();
            var resources = input.sources().values().stream().flatMap(source -> source.deposit().site().layout().cells().stream())
                    .flatMap(cell -> cell.definition().coldOutput().stream()).map(BlockExtraction.Output::itemKind).distinct().toList();
            var receivers = new HashMap<String, List<BlockPosition>>();
            for (String item : resources) receivers.put(item, storageContacts(item));
            return OwnedMiningWork.capacity(rules(), input, labour, cell -> {
                var face = cell.workstation().support();
                long inward = origin.manhattanDistance(face);
                long outward = cell.definition().coldOutput().stream()
                        .flatMap(output -> receivers.getOrDefault(output.itemKind(), List.of()).stream())
                        .mapToLong(face::manhattanDistance).min().orElse(inward);
                return Math.multiplyExact(Math.addExact(inward, outward), rules().resourceHarvestColdTravelTicksPerEdge());
            }, requirement -> rules().tools().definitions().values().stream().filter(tool -> tool.supports(requirement))
                    .filter(tool -> wearCosts.containsKey(tool.itemKind()))
                    .mapToLong(tool -> wearCosts.get(tool.itemKind())).min().orElse(0),
                    requirement -> tools.stream().anyMatch(tool -> rules().tools().serviceable(tool, requirement)));
        }

        private List<BlockPosition> storageContacts(String item) {
            return stores.stream().filter(store -> ResourceStorageSelection.permits(store, home, item,
                            Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER)))
                    .filter(store -> Optional.ofNullable(stock.sources().containers().get(store.id())).filter(ResourceStockSource::available).isPresent())
                    .map(store -> store.storage().orElseThrow().endpoint().station().support()).toList();
        }

        private List<SupplyPlanner.Process> timberCapacity(ForestryOwnerState forest, Map<String, Long> wearCosts, Map<String, Long> expenses) {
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
                var locations = storageContacts(profile.outputItem());
                if (locations.isEmpty()) continue;
                long available = 0;
                long effort = 0;
                long wearExpense = 0;
                int trees = 0;
                for (var source : forest.sources().values()) {
                    var tree = source.tree();
                    if (!profile.species().equals(tree.declaration().species()) || tree.remaining() == 0 || tree.remaining() > rules.forestry().cargoItems()
                            || source.surface().filter(surface -> !surface.loading().isEmpty()).isPresent()) continue;
                    var tool = tools.stream().max(Comparator.<ExactItemStack>comparingInt(item -> TreeFelling.affordableLogs(tree, item, rules))
                            .thenComparingLong(item -> -wearCosts.getOrDefault(item.itemKind(), 0L))).orElseThrow();
                    int logs = TreeFelling.affordableLogs(tree, tool, rules);
                    if (logs == 0) continue;
                    long wear = Math.multiplyExact((long) logs, rules.forestry().tool().wear());
                    wearExpense = Math.addExact(wearExpense, Math.multiplyExact(wear, wearCosts.getOrDefault(tool.itemKind(), 0L)));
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
                int maximum = Math.toIntExact(Math.min(Math.min(available, supportedLogs), rules.goodsTrade().supplyPlanning().maximumOrderItems()));
                int logsPerRound = Math.multiplyExact(perTrip, labour.size());
                var releases = new ArrayList<SupplyPlanner.OutputRelease>();
                // Per-tree effort and yield are estimates. Charge overnight
                // time only when cumulative work crosses a calendar boundary.
                for (int released = 0, round = 1; released < maximum; round++) {
                    released = Math.min(maximum, Math.addExact(released, logsPerRound));
                    long due = schedule.workCompletionTick(tick, Math.multiplyExact(cycle, round));
                    releases.add(new SupplyPlanner.OutputRelease(due - tick, released));
                }
                String id = "forestry-capacity:" + home.value() + "/" + profile.id();
                expenses.put(id, Math.ceilDiv(wearExpense, trees));
                result.add(new SupplyPlanner.Process(id, profile.outputItem(), 1, Map.of(), 0, Map.of(), 0,
                        releases.getFirst().afterTicks(), cycle, maximum, cycle, labour, perTrip, releases));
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
                            bindings.trades().get(home).state().map(TradeOwnerState::incoming).orElse(Map.of()),
                            bindings.landSurveys());
    }
    private FrontierV3OwnedManufacturing() { }
}
