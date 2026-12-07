package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.economy.EconomicExchangePlanning;
import io.farfrontier.palemirror.frontier.v3.model.economy.EconomicExportPlanning;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction;
import io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionLayout;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner;
import io.farfrontier.palemirror.frontier.v3.model.supply.SourcingMarket;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionPlanningContinuation;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionPlanningIncomplete;
import io.farfrontier.palemirror.frontier.v3.model.tooling.EquipmentDemand;
import io.farfrontier.palemirror.frontier.v3.model.tooling.ToolRequirement;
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
        /** Time is not an invalidation revision. Only the selected, still
         * hypothetical intents impose a quote deadline on this proposal. */
        long validUntil(OwnedProductionDemand.Result decision) {
            long until = Long.MAX_VALUE;
            var offers = prices.stream().flatMap(value -> value.get().stream()).toList();
            for (var selected : decision.sourcingSelections()) {
                var offer = offers.stream().filter(value -> value.reference().value().equals(selected.offer())
                        && value.item().equals(selected.item())).findFirst();
                if (offer.isEmpty()) return tick;
                until = Math.min(until, offer.orElseThrow().expires());
            }
            for (var use : decision.consumptions()) if (!activeConsumptions.contains(use)) {
                var offer = offers.stream().filter(value -> value.preparation().filter(preparation -> preparation.consumption().equals(use)).isPresent())
                        .findFirst();
                if (offer.isEmpty()) return tick;
                until = Math.min(until, offer.orElseThrow().expires());
            }
            for (var sale : decision.exportOrders()) until = Math.min(until, sale.order().lane().expires());
            return until;
        }
        OwnedProductionDemand.Execution projectExecution(Input input, OwnedProductionDemand.Result decision) {
            long provisions = decision.consumptions().stream().mapToLong(value -> uncovered(input.stock(), value)).sum();
            return input.projectExecution(decision, provisions).consumptions(decision.consumptions());
        }
        OwnedProductionDemand.Result calculate(Input input) { return calculate(input, OwnedProductionDemand.Purpose.PORTFOLIO); }
        OwnedProductionDemand.Result calculate(Input input, OwnedProductionDemand.Purpose purpose) {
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
            var exports = TradeMarketPricing.preferredProspective(prospective.stream().flatMap(value -> value.get().stream()).toList(), labour, tick)
                    .stream().filter(value -> value.lane().seller().equals(input.home())).toList();
            var sources = offered.isEmpty() ? List.<SourcingMarket.Offer>of()
                    : TradeMarketPricing.sourcingOffers(input.calculate(SourcingMarket.none(), List.of(), provisionTarget).supply(),
                            input.home(), offered, input.rules().production().fuels(), labour, tick, cash);
            var market = new SourcingMarket(cash, switchingSavings, Map.of(), sources);
            var decision = input.calculate(market, exports,
                    provisionTarget, OptionalLong.of(receivables), Optional.empty(), purpose);
            // Probe at most one alternative against the same domestic resources. The
            // optimistic quote selects what to evaluate, never an executable purchase.
            if (purpose == OwnedProductionDemand.Purpose.PORTFOLIO && exports.size() > 1 && !offered.isEmpty()) {
                var funded = EconomicExchangePlanning.next(input.home(), decision.supply(), decision.exportOrders(), offered, tick);
                var alternatives = new ArrayList<EconomicExportPlanning.SourceSale>();
                for (var opportunity : exports) {
                    var lane = opportunity.lane();
                    int available = Math.min(opportunity.affordable(labour), decision.sourceCapacity().getOrDefault(lane.item(), 0));
                    if (available > 0) alternatives.add(new EconomicExportPlanning.SourceSale(opportunity, available,
                            Math.addExact(tick, lane.deliveryTicks())));
                }
                var possible = EconomicExchangePlanning.next(input.home(), decision.supply(), alternatives, offered, tick);
                if (possible.isPresent() && (funded.isEmpty() || EconomicExchangePlanning.prefer(possible.get(), funded.get(), decision.supply()))) {
                    var candidateSales = exports.stream().filter(q -> q.lane().reference().equals(possible.get().sale())).toList();
                    try {
                        var candidate = input.calculate(market, candidateSales, provisionTarget, OptionalLong.of(receivables));
                        var actual = EconomicExchangePlanning.next(input.home(), candidate.supply(), candidate.exportOrders(), offered, tick);
                        // A currently funded sale may rank as a way to finance a later purchase.
                        // That purchase still needs a live offer and settled cash at dispatch.
                        if (actual.isPresent()
                                && (funded.isEmpty() || EconomicExchangePlanning.prefer(actual.get(), funded.get(), decision.supply()))) {
                            exports = candidateSales; decision = candidate;
                        }
                    } catch (io.farfrontier.palemirror.frontier.v3.model.supply.ProductionPlanningIncomplete incomplete) {
                        decision = decision.withPendingAssessment("ALTERNATIVE_EXCHANGE");
                    }
                }
            }
            if (activeConsumptions.isEmpty()) {
                var selected = new HashMap<>(peerSelections); selected.put(input.home(), decision.sourcingSelections());
                consumptions.clear();
                TradeMarketPricing.selectedPreparation(input.home(), all, selected, previous, labour, tick)
                        .ifPresent(offer -> consumptions.add(offer.preparation().orElseThrow().consumption()));
            }
            long selectedTarget = consumptions.stream().mapToLong(value -> uncovered(input.stock(), value)).sum();
            return (selectedTarget == provisionTarget ? decision : input.calculate(SourcingMarket.none(), exports, selectedTarget, OptionalLong.empty(), Optional.of(decision), purpose)).consumptions(consumptions);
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
            Map<Region, SurveyedTerrain> surveys, TradeOwnerState.ShipmentOutlook shipment, List<MiningSourceOpportunity> mineralOpportunities,
            SupplyPlanningWindow window) implements ProductionPlanningContinuation.Preparation<Input.Prepared> {
        Input(FrontierBootstrap bootstrap, SubjectId home, ResourceStockState stock, List<ContainerRecord> stores,
                List<ExactEquipmentState> equipment, SettlementActivityState activities, List<ProductionStationOwnerState> stations,
                List<ResidentProfile> living, ClinicalOwnerState clinical, SettlementEconomyState economy, GuardRecruitmentState security,
                Optional<CultivationOwnerState> field, Optional<ForestryOwnerState> forest, Optional<ExtractionOwnerState> mining, long tick,
                Map<String, Long> incoming, Map<Region, SurveyedTerrain> surveys, TradeOwnerState.ShipmentOutlook shipment,
                List<MiningSourceOpportunity> mineralOpportunities) {
            this(bootstrap, home, stock, stores, equipment, activities, stations, living, clinical, economy, security,
                    field, forest, mining, tick, incoming, surveys, shipment, mineralOpportunities, baseWindow(bootstrap.ruleset()));
        }
        Input(FrontierBootstrap bootstrap, SubjectId home, ResourceStockState stock, List<ContainerRecord> stores,
                List<ExactEquipmentState> equipment, SettlementActivityState activities, List<ProductionStationOwnerState> stations,
                List<ResidentProfile> living, ClinicalOwnerState clinical, SettlementEconomyState economy, GuardRecruitmentState security,
                Optional<CultivationOwnerState> field, Optional<ForestryOwnerState> forest, Optional<ExtractionOwnerState> mining, long tick,
                Map<String, Long> incoming, Map<Region, SurveyedTerrain> surveys, TradeOwnerState.ShipmentOutlook shipment) {
            this(bootstrap, home, stock, stores, equipment, activities, stations, living, clinical, economy, security,
                    field, forest, mining, tick, incoming, surveys, shipment, List.of());
        }
        Input(FrontierBootstrap bootstrap, SubjectId home, ResourceStockState stock, List<ContainerRecord> stores,
                List<ExactEquipmentState> equipment, SettlementActivityState activities, List<ProductionStationOwnerState> stations,
                List<ResidentProfile> living, ClinicalOwnerState clinical, SettlementEconomyState economy, GuardRecruitmentState security,
                Optional<CultivationOwnerState> field, Optional<ForestryOwnerState> forest, Optional<ExtractionOwnerState> mining,
                long tick, Map<String, Long> incoming) {
            this(bootstrap, home, stock, stores, equipment, activities, stations, living, clinical, economy, security, field, forest, mining, tick, incoming, Map.of(), TradeOwnerState.ShipmentOutlook.EMPTY);
        }
        Input {
            Objects.requireNonNull(window);
            surveys = Map.copyOf(surveys); mineralOpportunities = List.copyOf(mineralOpportunities);
            incoming = Map.copyOf(incoming); stores = List.copyOf(stores); equipment = List.copyOf(equipment); stations = List.copyOf(stations); living = List.copyOf(living);
        }
        record EconomicBasis(Input facts, HouseholdFoodDemand.Demand food) { }
        EconomicBasis economicBasis() {
            var facts = new Input(bootstrap, home, stock, stores, equipment, activities, stations, living, clinical,
                    economy, security, field, forest, mining, 0, incoming, surveys, shipment, mineralOpportunities, window);
            return new EconomicBasis(facts, HouseholdFoodDemand.calculate(rules(), living, activities, stock, tick));
        }
        Map<String, Long> anticipatedPurchases() {
            if (shipment.quantities().isEmpty()) return incoming;
            var result = new HashMap<>(incoming);
            shipment.quantities().forEach((kind, quantity) -> result.merge(kind, quantity, Math::addExact));
            return Map.copyOf(result);
        }
        FrontierRuleset rules() { return bootstrap.ruleset(); }
        private static SupplyPlanningWindow baseWindow(FrontierRuleset rules) {
            return new SupplyPlanningWindow(Math.multiplyExact(rules.residentLife().dayTicks(),
                    rules.goodsTrade().supplyPlanning().economics().map(value -> value.horizonDays()).orElse(1)));
        }
        Input forMarket(SourcingMarket market) { return withWindow(market.planningWindow(baseWindow(rules()))); }
        private record WindowKey(Input captured, SupplyPlanningWindow window) implements ProductionPlanningContinuation.ValueKey<Input> {
            @Override public boolean equals(Object other) { return other instanceof WindowKey key && captured == key.captured && window.equals(key.window); }
            @Override public int hashCode() { return 31 * System.identityHashCode(captured) + window.hashCode(); }
        }
        private Input withWindow(SupplyPlanningWindow next) {
            return window.equals(next) ? this : ProductionPlanningContinuation.prepared(new WindowKey(this, next), () ->
                    new Input(bootstrap, home, stock, stores, equipment, activities, stations, living,
                            clinical, economy, security, field, forest, mining, tick, incoming, surveys, shipment, mineralOpportunities, next));
        }
        long resultHorizon(OwnedProductionDemand.Result result) {
            return result.definition().map(value -> value.window().ticks()).orElseGet(() -> result.supply().economy().map(value -> value.horizonTicks())
                    .orElseGet(() -> result.foodOutlook().map(value -> value.horizonTicks()).orElse(window.ticks())));
        }
        ProductionSourceCatalog.SourceUse sourceUse(OwnedProductionDemand.Result result) {
            var dated = withWindow(new SupplyPlanningWindow(resultHorizon(result)));
            return ProductionPlanningContinuation.prepared(dated).sourceUse(result);
        }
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
        private OwnedProductionDemand.Result reconcile(OwnedProductionDemand.Result decision, long provisionTarget, List<TradeMarketPricing.ProspectiveExport> exports) {
            return calculate(SourcingMarket.none(), exports, provisionTarget, OptionalLong.empty(), Optional.of(decision));
        }
        private OwnedProductionDemand.Result calculate(SourcingMarket market,
                List<TradeMarketPricing.ProspectiveExport> exports, long provisionTarget, OptionalLong portfolioReceivables,
                Optional<OwnedProductionDemand.Result> decision) {
            return calculate(market, exports, provisionTarget, portfolioReceivables, decision, OwnedProductionDemand.Purpose.PORTFOLIO);
        }
        record Prepared(HouseholdFoodDemand.Demand food, List<EquipmentDemand> initialNeeds,
                List<EquipmentDemand> weapons, List<SupplyPlanner.Process> sources, Map<String, Long> expenses,
                long fuel, long burn, boolean continuingTimber, Supplies supplies,
                Map<String, ProductionSourceCatalog.SourceUse> sourceUses) {
            Prepared {
                initialNeeds = List.copyOf(initialNeeds); weapons = List.copyOf(weapons);
                sources = List.copyOf(sources); expenses = Map.copyOf(expenses); sourceUses = Map.copyOf(sourceUses);
            }
            ProductionSourceCatalog.SourceUse sourceUse(OwnedProductionDemand.Result result) {
                var selected = result.chain().stream().map(value -> value.process()).collect(java.util.stream.Collectors.toSet());
                var use = ProductionSourceCatalog.SourceUse.NONE;
                for (var source : result.definition().orElseThrow().sources()) if (selected.contains(source.id())) {
                    var dependency = sourceUses.get(source.id());
                    use = use.plus(dependency == null ? ProductionSourceCatalog.SourceUse.all(selected) : dependency);
                }
                return use;
            }
        }
        /** Pure prefix over this exact captured input, including its real tick.
         * Market alternatives and route-read receipts remain outside it. */
        @Override public Prepared prepare() {
            var rules = rules();
            var food = HouseholdFoodDemand.calculate(rules, living, activities, stock, tick);
            var initialCrops = OwnedCropDemand.read(rules, food, Map.of());
            var fields = field.map(value -> OwnedFieldEquipmentDemand.read(rules, value, living, initialCrops, economy.permissions())).orElse(List.of());
            var wearCosts = EquipmentWearValuation.read(rules, stations.stream().map(ProductionStationOwnerState::station).distinct().toList());
            var expenses = new HashMap<String, Long>();
            var sources = new ArrayList<>(forest.map(value -> timberCapacity(value, wearCosts, expenses)).orElse(List.of()));
            var sourceUses = new HashMap<String, ProductionSourceCatalog.SourceUse>();
            // A virtual timber worker's itinerary can cross product kinds;
            // preserve the contributing domain, not just the final log species.
            sources.forEach(source -> sourceUses.put(source.id(), new ProductionSourceCatalog.SourceUse(Set.of(), true, false, Set.of())));
            mining.ifPresent(value -> {
                var capacity = mineralCapacity(value, wearCosts);
                sources.addAll(capacity.processes());
                expenses.putAll(capacity.wearExpenses());
                var proposals = mineralOpportunities.stream().map(MiningSourceOpportunity::processId).collect(java.util.stream.Collectors.toSet());
                capacity.processes().forEach(source -> sourceUses.put(source.id(), new ProductionSourceCatalog.SourceUse(Set.of(), false, true,
                        proposals.contains(source.id()) ? Set.of(source.id()) : Set.of())));
            });
            var fieldWorkers = OwnedFieldEquipmentDemand.potentialWorkers(rules, living, economy.permissions());
            var tools = equipment.stream().filter(value -> !value.nativePending() && value.reservation().map(reservation -> reservation.operation().producer().kind() == CanonicalOwnerId.Kind.CULTIVATION).orElse(true))
                    .flatMap(value -> value.currentItem().stream()).filter(item -> item.custody() instanceof InventoryCustody.Actor
                            || item.custody() instanceof InventoryCustody.ContainerSlot slot && stores.stream().anyMatch(store -> store.id().equals(slot.containerId()))
                                && Optional.ofNullable(stock.sources().containers().get(slot.containerId())).filter(ResourceStockSource::available).isPresent())
                    .toList();
            var fieldStores = new EnumMap<ResourceSiteKind, List<BlockPosition>>(ResourceSiteKind.class);
            for (var crop : rules.fields().crops()) fieldStores.put(crop.kind(), stores.stream()
                    .filter(store -> ResourceStorageSelection.permits(store, home, crop.kind().resourceKind(), Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER)))
                    .map(store -> store.storage().orElseThrow().endpoint().station().support()).toList());
            var fieldSources = field.map(value -> FieldSupplyCapacity.read(bootstrap, home, value.fields(), fieldWorkers, tools,
                    fieldStores, Map.of(), window(), surveys, OptionalLong.of(tick))).orElse(List.of());
            sources.addAll(fieldSources);
            fieldSources.forEach(source -> sourceUses.put(source.id(), new ProductionSourceCatalog.SourceUse(
                    rules.fields().crops().stream().map(value -> value.kind()).filter(kind -> kind.resourceKind().equals(source.product()))
                            .collect(java.util.stream.Collectors.toSet()), false, false, Set.of())));
            long fuel = HouseholdFuelDemand.missingBurnTicks(rules, living, activities, stock, stations, stores, tick);
            long burn = rules.forestry().harvests().stream().mapToLong(profile -> rules.production().requireFuel(profile.outputItem()).burnTicks()).min().orElseThrow();
            boolean continuingTimber = food.breadTarget() > 0 && rules.production().require(BakeryRecipes.BREAD).requiresCombustion()
                    && stations.stream().anyMatch(station -> station.station().capability() == ProductionStationSpec.Capability.BAKING);
            var weapons = OwnedGuardEquipmentDemand.read(economy, security);
            var needs = new ArrayList<>(fields); needs.addAll(weapons);
            needs.addAll(forest.map(value -> OwnedForestryEquipmentDemand.read(rules, value, living, Math.ceilDiv(fuel, burn), continuingTimber)).orElse(List.of()).stream()
                    .map(need -> continuingTimber ? need.supporting(Set.of(FoodCatalog.BREAD), ActorActivityKind.FORESTRY) : need).toList());
            return new Prepared(food, needs, weapons, sources, expenses, fuel, burn, continuingTimber, supplies(), sourceUses);
        }
        private OwnedProductionDemand.Result calculate(SourcingMarket market,
                List<TradeMarketPricing.ProspectiveExport> exports, long provisionTarget, OptionalLong portfolioReceivables,
                Optional<OwnedProductionDemand.Result> decision, OwnedProductionDemand.Purpose purpose) {
            var dated = decision.map(value -> withWindow(new SupplyPlanningWindow(resultHorizon(value)))).orElseGet(() -> forMarket(market));
            if (dated != this) return dated.calculate(market, exports, provisionTarget, portfolioReceivables, decision, purpose);
            var rules = rules();
            var prepared = ProductionPlanningContinuation.prepared(this);
            var food = prepared.food(); var needs = prepared.initialNeeds();
            var weapons = prepared.weapons(); var sources = prepared.sources(); var expenses = prepared.expenses();
            long fuel = prepared.fuel(), burn = prepared.burn(); boolean continuingTimber = prepared.continuingTimber();
            // Supply and labour compete over the same window. The shorter
            // replenishment reserve alone is not this window's consumption.
            // Provisioning is a separate one-time root, added exactly once.
            long breadTarget = breadTarget(food, provisionTarget);
            var result = plan(prepared, breadTarget, needs, sources, expenses, market, exports, portfolioReceivables, decision, purpose);
            var cropNeeds = OwnedCropDemand.read(rules, food, result.rawShortfalls(), result.supply());
            var fields = field.map(value -> OwnedFieldEquipmentDemand.read(rules, value, living, cropNeeds, economy.permissions())).orElse(List.of());
            long logs = Math.max(Math.ceilDiv(fuel, burn), timberMissing(result));
            var withTimber = new ArrayList<>(fields); withTimber.addAll(weapons);
            withTimber.addAll(forest.map(value -> OwnedForestryEquipmentDemand.read(rules, value, living, logs, continuingTimber)).orElse(List.of()).stream()
                    .map(need -> continuingTimber ? need.supporting(Set.of(FoodCatalog.BREAD), ActorActivityKind.FORESTRY) : need).toList());
            withTimber.addAll(mining.map(value -> OwnedMiningEquipmentDemand.read(rules, value, living, result.rawShortfalls())).orElse(List.of()));
            if (withTimber.equals(needs)) return result;
            try { return plan(prepared, breadTarget, withTimber, sources, expenses, market, exports, portfolioReceivables, decision, purpose); }
            catch (ProductionPlanningIncomplete incomplete) {
                // Additional tool demand refines the already feasible plan; a
                // terminal search timeout cannot revoke that plan. Source wear
                // and actual equipment still bound its original capacities.
                return result.withPendingAssessment("EQUIPMENT_REFINEMENT");
            }
        }
        long timberMissing(OwnedProductionDemand.Result result) {
            var rules = rules();
            return rules.forestry().harvests().stream().mapToLong(profile -> result.rawShortfalls().getOrDefault(profile.outputItem(), 0L)).sum();
        }
        private OwnedProductionDemand.Result plan(Prepared prepared, long breadTarget, List<EquipmentDemand> needs, List<SupplyPlanner.Process> sources, Map<String, Long> expenses, SourcingMarket market,
                List<TradeMarketPricing.ProspectiveExport> exports, OptionalLong portfolioReceivables, Optional<OwnedProductionDemand.Result> decision, OwnedProductionDemand.Purpose purpose) {
            var rules = rules();
            var input = new OwnedProductionDemand.Input(rules, home, stock, stores, needs, equipment, activities, stations,
                    living, consumableTargets(breadTarget), sources, tick, window(), expenses);
            var supplies = prepared.supplies(); var undated = supplies.incoming(); var timber = supplies.timed();
            if (purpose == OwnedProductionDemand.Purpose.DOMESTIC)
                return decision.isPresent() ? OwnedProductionDemand.reconcileDomestic(input, decision.orElseThrow(), undated, timber, exports)
                        : OwnedProductionDemand.calculateDomestic(input, market, undated, timber, exports);
            if (decision.isPresent()) return OwnedProductionDemand.reconcile(input, decision.orElseThrow(), undated, timber, exports);
            if (portfolioReceivables.isPresent())
                return OwnedProductionDemand.calculatePortfolio(input, market, undated, timber, exports, portfolioReceivables.getAsLong());
            return OwnedProductionDemand.calculate(input, market, undated, timber, exports);
        }
        private record Supplies(Map<String, Long> incoming, OwnedProductionDemand.TimedSupply timed) { }
        private Supplies supplies() {
            var timber = forest.map(this::timberArrivals).orElse(OwnedProductionDemand.TimedSupply.EMPTY);
            var undated = incoming;
            if (!shipment.quantities().isEmpty()) {
                var accounts = new HashSet<>(timber.accounts());
                accounts.addAll(shipment.cargoAccounts());
                var arrivals = new HashMap<>(timber.arrivals());
                if (shipment.expectedAt().isPresent()) {
                    long delay = shipment.expectedAt().getAsLong() - tick;
                    shipment.quantities().forEach((item, count) -> {
                        var entries = new ArrayList<>(arrivals.getOrDefault(item, List.of()));
                        entries.add(new SupplyPlanner.Arrival(count, delay));
                        arrivals.put(item, entries);
                    });
                } else undated = anticipatedPurchases();
                timber = new OwnedProductionDemand.TimedSupply(accounts, arrivals);
            }
            return new Supplies(undated, timber);
        }
        private long breadTarget(HouseholdFoodDemand.Demand food, long provisions) {
            long continuing = Math.addExact(food.breadImmediate(), HouseholdFoodDemand.breadConsumption(rules(), living, tick).over(window().ticks()));
            return Math.addExact(Math.max(food.breadTarget(), continuing), provisions);
        }
        private Map<String, Long> consumableTargets(long bread) {
            return Map.of(FoodCatalog.BREAD, bread,
                    rules().clinical().bandage(), OwnedClinicalDemand.bandages(rules().clinical(), clinical, living, stock),
                    GuardAmmunition.ARROW, OwnedGuardAmmunitionDemand.read(rules(), economy, security).target());
        }
        private OwnedProductionDemand.Execution projectExecution(OwnedProductionDemand.Result decision, long provisions) {
            var dated = withWindow(new SupplyPlanningWindow(resultHorizon(decision)));
            if (dated != this) return dated.projectExecution(decision, provisions);
            var definition = decision.definition().orElseThrow(() -> new IllegalArgumentException("execution proposal has no compiled definition"));
            var food = HouseholdFoodDemand.calculate(rules(), living, activities, stock, tick);
            var current = new OwnedProductionDemand.Input(rules(), home, stock, stores, decision.equipmentNeeds(), equipment, activities,
                    stations, living, consumableTargets(breadTarget(food, provisions)), definition.sources(), tick, window(), definition.sourceExpenses());
            var supplies = supplies();
            return OwnedProductionDemand.projectExecution(current, decision, supplies.incoming(), supplies.timed());
        }
        private OwnedMiningWork.Capacity mineralCapacity(ExtractionOwnerState input, Map<String, Long> wearCosts) {
            var labour = new TreeMap<String, Long>();
            // Mining demand itself can create the staffing mandate. Current
            // authorizations apply only to worker admission.
            Long workBudget = null;
            for (var worker : living) if (worker.capability(HumanCapability.EXTRACTION) > 0) {
                if (workBudget == null) workBudget = workTicks();
                labour.put(worker.id().value(), workBudget);
            }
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
            for (var opportunity : mineralOpportunities) receivers.putIfAbsent(opportunity.product(), storageContacts(opportunity.product()));
            java.util.function.ToLongFunction<ExtractionLayout.Cell> travel = cell -> {
                var face = cell.workstation().support();
                long inward = origin.manhattanDistance(face);
                long outward = cell.definition().coldOutput().stream()
                        .flatMap(output -> receivers.getOrDefault(output.itemKind(), List.of()).stream())
                        .mapToLong(face::manhattanDistance).min().orElse(inward);
                return Math.multiplyExact(Math.addExact(inward, outward), rules().resourceHarvestColdTravelTicksPerEdge());
            };
            java.util.function.ToLongFunction<ToolRequirement> wear = requirement ->
                    rules().tools().definitions().values().stream().filter(tool -> tool.supports(requirement))
                    .filter(tool -> wearCosts.containsKey(tool.itemKind()))
                    .mapToLong(tool -> wearCosts.get(tool.itemKind())).min().orElse(0);
            var known = OwnedMiningWork.capacity(rules(), input, labour, travel, wear, tools);
            var processes = new ArrayList<>(known.processes()); var expenses = new HashMap<>(known.wearExpenses());
            for (var opportunity : mineralOpportunities) {
                var candidate = OwnedMiningWork.opportunityCapacity(rules(), input, opportunity, labour, travel, wear, tools);
                processes.addAll(candidate.processes()); expenses.putAll(candidate.wearExpenses());
            }
            return new OwnedMiningWork.Capacity(processes, expenses);
        }

        private List<BlockPosition> storageContacts(String item) {
            return stores.stream().filter(store -> ResourceStorageSelection.permits(store, home, item,
                            Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER)))
                    .filter(store -> Optional.ofNullable(stock.sources().containers().get(store.id())).filter(ResourceStockSource::available).isPresent())
                    .map(store -> store.storage().orElseThrow().endpoint().station().support()).toList();
        }

        private List<SupplyPlanner.Process> timberCapacity(ForestryOwnerState forest, Map<String, Long> wearCosts, Map<String, Long> expenses) {
            var rules = rules();
            var tools = equipment.stream().filter(value -> !value.nativePending())
                    .filter(value -> value.reservation().map(reservation -> reservation.operation().producer().equals(forest.owner())).orElse(true))
                    .flatMap(value -> value.currentItem().stream())
                    .filter(item -> item.custody() instanceof InventoryCustody.Actor
                            || item.custody() instanceof InventoryCustody.ContainerSlot slot && Optional.ofNullable(stock.sources().containers().get(slot.containerId()))
                                    .filter(ResourceStockSource::available).isPresent())
                    .filter(item -> rules.tools().serviceable(item, rules.forestry().tool())).toList();
            var receivers = new HashMap<String, List<BlockPosition>>();
            for (var harvest : rules.forestry().harvests()) receivers.put(harvest.outputItem(), storageContacts(harvest.outputItem()));
            var capacity = OwnedForestrySupplyCapacity.read(rules, forest, FrontierWorldStateSupport.settlement(bootstrap, home).anchor(),
                    living, tools, receivers, window(), tick, wearCosts);
            expenses.putAll(capacity.wearExpenses());
            return capacity.processes();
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
        var trade = bindings.trades().get(home).state();
        var shipment = trade.flatMap(TradeOwnerState::group).flatMap(order -> bindings.transports()
                .get(order.proposal().controller().subject()).state()).flatMap(TransportOwnerState::job);
        return new Input(bootstrap, home, stock, stores, bindings.homeEquipment(home).stream().flatMap(value -> value.state().stream()).toList(), activities, stations, living, bindings.clinicals().get(home).state().orElseThrow(),
                bindings.economies().get(home).state().orElseThrow(), bindings.homes().get(home).view().orElseThrow().state(),
                Optional.ofNullable(bindings.cultivations().get(home)).flatMap(FrontierV3SecurityOwners.CultivationHandle::state),
                Optional.ofNullable(bindings.forestries().get(home)).flatMap(FrontierV3SecurityOwners.ForestryHandle::state),
                Optional.ofNullable(bindings.extractions().get(home)).flatMap(FrontierV3SecurityOwners.ExtractionHandle::state), tick,
                            trade.map(TradeOwnerState::incoming).orElse(Map.of()), bindings.landSurveys(),
                trade.map(state -> state.shipment(shipment, stock, tick)).orElse(TradeOwnerState.ShipmentOutlook.EMPTY),
                mineralOpportunities(bindings, home, tick));
    }
    private static List<MiningSourceOpportunity> mineralOpportunities(FrontierV3SecurityOwners.Bindings bindings, SubjectId home, long tick) {
        var mine = bindings.extractions().get(home);
        if (mine == null || mine.state().isEmpty()) return List.of();
        return bindings.land().flatMap(land -> land.state()).map(land ->
                mine.opportunities.read(mine.state().orElseThrow(), land.rights(), bindings.managedFields(), land.surveys(), tick)).orElse(List.of());
    }
    private FrontierV3OwnedManufacturing() { }
}
