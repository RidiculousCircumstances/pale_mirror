package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import io.farfrontier.palemirror.frontier.v3.model.economy.EconomicExportPlanning;
import io.farfrontier.palemirror.frontier.v3.model.economy.EconomicExchangePlanning;
import io.farfrontier.palemirror.frontier.v3.model.economy.EconomicPlanningRules;
import io.farfrontier.palemirror.frontier.v3.model.economy.EconomicPlanProjection;
import io.farfrontier.palemirror.frontier.v3.model.economy.EconomicSnapshot;
import io.farfrontier.palemirror.frontier.v3.model.tooling.*;
import java.util.*;

/** Independent publications adapted to existing supply/chain allocation. No jobs,
 * reservations, resource creation or second dependency solver live here. */
public final class OwnedProductionDemand {
    public record Input(FrontierRuleset rules, SubjectId home, ResourceStockState stock, List<ContainerRecord> stores,
            List<EquipmentDemand> equipmentNeeds, List<ExactEquipmentState> equipment, SettlementActivityState activities,
            List<ProductionStationOwnerState> stations, List<ResidentProfile> workers, Map<String, Long> consumableTargets,
            List<SupplyPlanner.Process> sources, long tick, SupplyPlanningWindow window, Map<String, Long> sourceExpenses,
            ProductionCommitments commitments, Map<String, ProductionSourceWitness> sourceWitnesses, List<SourceProductionPursuit> sourcePursuits, List<ProductionMaterialTransit> materialTransits,
            List<EquipmentTimeline.Expansion> expansions, Map<String, ProductionRequirement> nearTermNeeds) {
        public Input(FrontierRuleset rules, SubjectId home, ResourceStockState stock, List<ContainerRecord> stores,
                List<EquipmentDemand> equipmentNeeds, List<ExactEquipmentState> equipment, SettlementActivityState activities,
                List<ProductionStationOwnerState> stations, List<ResidentProfile> workers, Map<String, Long> consumableTargets,
                List<SupplyPlanner.Process> sources, long tick, SupplyPlanningWindow window, Map<String, Long> sourceExpenses,
                ProductionCommitments commitments, Map<String, ProductionSourceWitness> sourceWitnesses,
                List<SourceProductionPursuit> sourcePursuits, List<ProductionMaterialTransit> materialTransits, List<EquipmentTimeline.Expansion> expansions) {
            this(rules, home, stock, stores, equipmentNeeds, equipment, activities, stations, workers, consumableTargets,
                    sources, tick, window, sourceExpenses, commitments, sourceWitnesses, sourcePursuits, materialTransits, expansions, Map.of());
        }
        public Input withNearTermNeeds(Map<String, ProductionRequirement> needs) {
            return new Input(rules, home, stock, stores, equipmentNeeds, equipment, activities, stations, workers, consumableTargets,
                    sources, tick, window, sourceExpenses, commitments, sourceWitnesses, sourcePursuits, materialTransits, expansions, needs);
        }
        public Input(FrontierRuleset rules, SubjectId home, ResourceStockState stock, List<ContainerRecord> stores,
            List<EquipmentDemand> equipmentNeeds, List<ExactEquipmentState> equipment, SettlementActivityState activities,
            List<ProductionStationOwnerState> stations, List<ResidentProfile> workers, Map<String, Long> consumableTargets,
            List<SupplyPlanner.Process> sources, long tick, SupplyPlanningWindow window, Map<String, Long> sourceExpenses,
            ProductionCommitments commitments, Map<String, ProductionSourceWitness> sourceWitnesses, List<SourceProductionPursuit> sourcePursuits, List<ProductionMaterialTransit> materialTransits) {
            this(rules, home, stock, stores, equipmentNeeds, equipment, activities, stations, workers, consumableTargets,
                    sources, tick, window, sourceExpenses, commitments, sourceWitnesses, sourcePursuits, materialTransits, List.of());
        }
        public Input withExpansions(List<EquipmentTimeline.Expansion> options) {
            return new Input(rules, home, stock, stores, equipmentNeeds, equipment, activities, stations, workers, consumableTargets,
                    sources, tick, window, sourceExpenses, commitments, sourceWitnesses, sourcePursuits, materialTransits, options, nearTermNeeds);
        }

        public Input(FrontierRuleset rules, SubjectId home, ResourceStockState stock, List<ContainerRecord> stores,
                List<EquipmentDemand> equipmentNeeds, List<ExactEquipmentState> equipment, SettlementActivityState activities,
                List<ProductionStationOwnerState> stations, List<ResidentProfile> workers, Map<String, Long> consumableTargets,
                List<SupplyPlanner.Process> sources, long tick, SupplyPlanningWindow window, Map<String, Long> sourceExpenses,
                ProductionCommitments commitments, Map<String, ProductionSourceWitness> sourceWitnesses, List<SourceProductionPursuit> sourcePursuits) {
            this(rules, home, stock, stores, equipmentNeeds, equipment, activities, stations, workers, consumableTargets,
                    sources, tick, window, sourceExpenses, commitments, sourceWitnesses, sourcePursuits, List.of());
        }
        public Input withMaterialTransits(List<ProductionMaterialTransit> transits) {
            return new Input(rules, home, stock, stores, equipmentNeeds, equipment, activities, stations, workers, consumableTargets,
                    sources, tick, window, sourceExpenses, commitments, sourceWitnesses, sourcePursuits, transits, expansions, nearTermNeeds);
        }
        public Input(FrontierRuleset rules, SubjectId home, ResourceStockState stock, List<ContainerRecord> stores,
                List<EquipmentDemand> equipmentNeeds, List<ExactEquipmentState> equipment, SettlementActivityState activities,
                List<ProductionStationOwnerState> stations, List<ResidentProfile> workers, Map<String, Long> consumableTargets,
                List<SupplyPlanner.Process> sources, long tick, SupplyPlanningWindow window, Map<String, Long> sourceExpenses,
                ProductionCommitments commitments, Map<String, ProductionSourceWitness> sourceWitnesses) {
            this(rules, home, stock, stores, equipmentNeeds, equipment, activities, stations, workers, consumableTargets,
                    sources, tick, window, sourceExpenses, commitments, sourceWitnesses, List.of());
        }
        public Input withSourcePursuits(List<SourceProductionPursuit> pursuits) {
            return new Input(rules, home, stock, stores, equipmentNeeds, equipment, activities, stations, workers, consumableTargets,
                    sources, tick, window, sourceExpenses, commitments, sourceWitnesses, pursuits, materialTransits, expansions, nearTermNeeds);
        }
        public Input(FrontierRuleset rules, SubjectId home, ResourceStockState stock, List<ContainerRecord> stores,
                List<EquipmentDemand> equipmentNeeds, List<ExactEquipmentState> equipment, SettlementActivityState activities,
                List<ProductionStationOwnerState> stations, List<ResidentProfile> workers, Map<String, Long> consumableTargets,
                List<SupplyPlanner.Process> sources, long tick, SupplyPlanningWindow window, Map<String, Long> sourceExpenses,
                ProductionCommitments commitments) {
            this(rules, home, stock, stores, equipmentNeeds, equipment, activities, stations, workers, consumableTargets,
                    sources, tick, window, sourceExpenses, commitments, Map.of());
        }
        public Input withSourceWitnesses(Map<String, ProductionSourceWitness> witnesses) {
            return new Input(rules, home, stock, stores, equipmentNeeds, equipment, activities, stations, workers, consumableTargets,
                    sources, tick, window, sourceExpenses, commitments, witnesses, sourcePursuits, materialTransits, expansions, nearTermNeeds);
        }
        public Input(FrontierRuleset rules, SubjectId home, ResourceStockState stock, List<ContainerRecord> stores,
                List<EquipmentDemand> equipmentNeeds, List<ExactEquipmentState> equipment, SettlementActivityState activities,
                List<ProductionStationOwnerState> stations, List<ResidentProfile> workers, Map<String, Long> consumableTargets,
                List<SupplyPlanner.Process> sources, long tick, SupplyPlanningWindow window, Map<String, Long> sourceExpenses) {
            this(rules, home, stock, stores, equipmentNeeds, equipment, activities, stations, workers, consumableTargets, sources, tick, window, sourceExpenses, ProductionCommitments.NONE);
        }
        public Input(FrontierRuleset rules, SubjectId home, ResourceStockState stock, List<ContainerRecord> stores,
                List<EquipmentDemand> equipmentNeeds, List<ExactEquipmentState> equipment, SettlementActivityState activities,
                List<ProductionStationOwnerState> stations, List<ResidentProfile> workers, Map<String, Long> consumableTargets,
                List<SupplyPlanner.Process> sources, long tick, SupplyPlanningWindow window) {
            this(rules, home, stock, stores, equipmentNeeds, equipment, activities, stations, workers, consumableTargets, sources, tick, window, Map.of());
        }
        public Input {
            Objects.requireNonNull(window); Objects.requireNonNull(commitments); sourceExpenses = Map.copyOf(sourceExpenses); sourceWitnesses = Map.copyOf(sourceWitnesses); sourcePursuits = List.copyOf(sourcePursuits);
                materialTransits = List.copyOf(materialTransits); expansions = List.copyOf(expansions); nearTermNeeds = Map.copyOf(nearTermNeeds);
            stores = List.copyOf(stores); equipmentNeeds = List.copyOf(equipmentNeeds); equipment = List.copyOf(equipment);
            stations = List.copyOf(stations); workers = List.copyOf(workers); consumableTargets = Map.copyOf(consumableTargets); sources = List.copyOf(sources);
            if (tick < 0 || sourceExpenses.values().stream().anyMatch(value -> value < 0) || !stock.owner().subject().equals(home) || !activities.owner().equals(new CanonicalOwnerId(stock.owner().world(),
                CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, home))
                    || stations.stream().anyMatch(value -> !value.home().equals(home) || !value.owner().world().equals(stock.owner().world()))
                    || workers.stream().anyMatch(value -> !value.settlementId().equals(home)) || consumableTargets.values().stream().anyMatch(value -> value < 0))
                throw new IllegalArgumentException("production demand has foreign or negative facts");
        }
    }
    /** Selected work; readiness includes current materials and heat in an
     * eligible station's own ports or transferable warehouse stock. */
    public record Request(ProductionRecipe recipe, long batches, boolean inputsReady, Optional<ExactItemStack> maintenance) {
        public Request(ProductionRecipe recipe, long batches, boolean inputsReady) { this(recipe, batches, inputsReady, Optional.empty()); }
        public Request {
            Objects.requireNonNull(maintenance);
            if ((recipe.outcome() instanceof ProductionRecipeOutcome.Repair) != maintenance.isPresent() || batches < 1 || maintenance.isPresent() && batches != 1)
                throw new IllegalArgumentException("repair demand requires one retained exact target");
        }
    }
    /** Current completion obligations and additional work are distinct. A retained
     * admitted order is not counted again in demand.chain(). */
    public record Execution(Result demand, Set<SubjectId> continuing, Map<SubjectId, Map<String, Long>> completionFuels,
            ProductionMaterialContinuation.Assessment materialContinuation) {
        public Execution(Result demand, Set<SubjectId> continuing, Map<SubjectId, Map<String, Long>> completionFuels) {
            this(demand, continuing, completionFuels, ProductionMaterialContinuation.Assessment.UNKNOWN);
        }
        public Execution(Result demand, Set<SubjectId> continuing) { this(demand, continuing, Map.of()); }
        public Execution {
            Objects.requireNonNull(demand); Objects.requireNonNull(materialContinuation); continuing = Set.copyOf(continuing);
            completionFuels = completionFuels.entrySet().stream().collect(java.util.stream.Collectors.toUnmodifiableMap(
                    Map.Entry::getKey, entry -> Map.copyOf(entry.getValue())));
        }
        public Execution consumptions(List<ResourceConsumptionCommitment> values) {
            return new Execution(demand.consumptions(values), continuing, completionFuels, materialContinuation);
        }
        /** The same finite reconciliation that prepares work also reports its
         * unsupported remainder. Recipe allowance is not material backing.
         * Quantities refer only to this selected, re-netted chain, not an
         * additional household target or a promise of station output. */
        public Map<String, Long> unbackedProcesses() {
            var result = new TreeMap<>(unreadyProcesses());
            result.entrySet().removeIf(entry -> materialContinuation.covers(entry.getKey(), entry.getValue()));
            return Map.copyOf(result);
        }
        /** Current readiness is retained separately from conditional support so
         * expiration of physical heat cannot leave a cached empty deficit. */
        public Map<String, Long> unreadyProcesses() {
            var result = new TreeMap<String, Long>();
            for (var process : demand.chain()) {
                long missing = process.batches() - demand.supply().backedRecipes().getOrDefault(process.process(), 0L);
                if (missing > 0) result.put(process.process(), missing);
            }
            return Map.copyOf(result);
        }
    }
    /** Adapter from one real equipment deficit to the shared service model. */
    private static final class EquipmentServiceOptions {
        final EquipmentStockProjection.Deficit deficit;
        final FrontierRuleset rules;
        final List<EquipmentStockProjection.Unit> working;
        final long windowTicks;
        final Map<String, Long> limits = new TreeMap<>();
        final Map<String, String> serviceItems = new TreeMap<>();
        final Map<String, ProductionServiceDemand.Contribution> units = new TreeMap<>(), wear = new TreeMap<>(), work = new TreeMap<>();
        EquipmentServiceOptions(EquipmentStockProjection.Deficit deficit, FrontierRuleset rules, List<EquipmentStockProjection.Unit> working, long windowTicks) {
            this.deficit = deficit; this.rules = rules; this.working = working; this.windowTicks = windowTicks;
        }
        void add(String output, String item, long quantity, long useful, int concurrent, long workPerWear) {
            serviceItems.put(output, item);
            limits.merge(output, quantity, Math::max);
            if (concurrent > 0) units.put(output, new ProductionServiceDemand.Contribution(concurrent, 0));
            wear.put(output, new ProductionServiceDemand.Contribution(useful, 0));
            work.put(output, new ProductionServiceDemand.Contribution(useful, workPerWear));
        }
        Optional<ProductionServiceDemand> demand(long capturedAt, EquipmentWearValuation.Curve losses) {
            if (limits.isEmpty()) return Optional.empty();
            var anchor = EquipmentWearValuation.serviceAnchor(deficit.demand(), rules, working);
            var metrics = new ArrayList<ProductionServiceDemand.Metric>();
            if (deficit.missingUnits() > 0 && !units.isEmpty()) metrics.add(new ProductionServiceDemand.Metric("units", deficit.missingUnits(),
                    new ProductionPortfolioChoice.ServiceValue(anchor.unitValue(), Map.of()), units, false, ProductionServiceDemand.Minimum.AVAILABILITY));
            if (deficit.missingWear() > 0 && !wear.isEmpty()) metrics.add(new ProductionServiceDemand.Metric("wear", deficit.missingWear(),
                    new ProductionPortfolioChoice.ServiceValue(anchor.wearValue(), Map.of()), wear));
            if (deficit.missingWear() > 0 && !work.isEmpty()) metrics.add(new ProductionServiceDemand.Metric("productive-work", deficit.missingWear(),
                    new ProductionPortfolioChoice.ServiceValue(anchor.workValue(), Map.of()), work, true, ProductionServiceDemand.Minimum.NONE));
            long continuity = Math.max(0, EquipmentWearValuation.continuityWear(deficit.demand(), rules, windowTicks)
                    - (deficit.demand().plannedWear() - deficit.missingWear()));
            if (continuity > 0 && !wear.isEmpty()) metrics.add(new ProductionServiceDemand.Metric("continuity", continuity,
                    new ProductionPortfolioChoice.ServiceValue(0, Map.of()), wear, false, ProductionServiceDemand.Minimum.CONTINUITY));
            var gap = losses.first().map(wave -> new ProductionServiceDemand.Recovery.Gap(losses.positions(), losses.wear()));
            var targets = new TreeMap<String, Long>();
            losses.first().ifPresent(wave -> {
                for (var entry : serviceItems.entrySet()) {
                    var policy = rules.goodsTrade().supplyPlanning().commodities().get(entry.getValue());
                    if (policy != null) targets.put(entry.getKey(), Math.max(0L, wave.tick() - policy.leadTicks()));
                }
            });
            var timing = new ProductionServiceDemand.Recovery(capturedAt, windowTicks, gap, targets);
            return metrics.isEmpty() ? Optional.empty() : Optional.of(new ProductionServiceDemand("equipment:" + deficit.demand().pool(), limits, metrics,
                    deficit.demand().acquisition() == EquipmentDemand.Acquisition.PRODUCE_LOCAL ? limits.keySet() : Set.of(), Optional.of(timing)));
        }
    }
    /** Feasible estimates capped by current demand, not proven maxima. Counts cover this economic window. Capacity scenarios share workers,
     * tools and ovens within each trial. An offer grants no right to stock. */
    public record FoodOutlook(long asOfTick, long horizonTicks, long householdNeed,
            long availableBread, long plannedBake, long plannedHarvest, Map<String, Long> plannedFuel,
            long sourceOnlyBread, long localBreadWithStock, long datedBreadWithSelectedPurchases, FuelProspect fuelProspect, IndependentFoodSupply.CapacityKind capacityKind) {
        public FoodOutlook { plannedFuel = Map.copyOf(plannedFuel); }
    }
    /** A reason to survey alternative native sources. No material is committed
     * until the economic owner can select a real source and a feasible recipe. */
    public record FuelProspect(long additionalHeat, Map<String, Long> plannedSourceUnits, Map<String, Long> heatPerUnit) {
        public static final FuelProspect NONE = new FuelProspect(0, Map.of(), Map.of());
        public FuelProspect {
            plannedSourceUnits = Map.copyOf(plannedSourceUnits);
            heatPerUnit = Map.copyOf(heatPerUnit);
            if (additionalHeat < 0 || plannedSourceUnits.values().stream().anyMatch(value -> value < 0) || heatPerUnit.values().stream().anyMatch(value -> value < 1))
                throw new IllegalArgumentException("invalid fuel prospect");
        }

        public boolean needsSources(Set<String> products, Map<String, Long> knownUnits) {
            if (additionalHeat == 0) return false;
            long spareHeat = 0;
            for (var product : products) {
                long additional = knownUnits.getOrDefault(product, 0L) - plannedSourceUnits.getOrDefault(product, 0L);
                spareHeat = Math.addExact(spareHeat, Math.multiplyExact(additional, heatPerUnit.getOrDefault(product, 0L)));
            }
            return spareHeat < additionalHeat;
        }
    }
    /** Immutable proposal definition, without the captured ledger, actors or world geometry. */
    public enum ProgrammeStage { FORECAST, EXECUTION }
    public record Definition(List<SupplyPlanner.Process> sources, Map<String, Long> sourceExpenses,
            List<SupplyPlanner.Process> processes, Map<String, Long> costs, SupplyPlanningWindow window,
            ProductionCommitments commitments, Optional<TradeMarketPricing.Offer> transport, Optional<EconomicExchangePlanning.Cycle> exchange,
            List<SourceProductionRequest> sourceRequests, List<ProductionCompletion> completions, Set<SubjectId> observedProduction, ProgrammeStage stage, Optional<LabourCalendar> labourCalendar,
            Optional<ProductionMaterialProgramme> materialProgramme) {
        public Definition(List<SupplyPlanner.Process> sources, Map<String, Long> sourceExpenses, List<SupplyPlanner.Process> processes,
                Map<String, Long> costs, SupplyPlanningWindow window, ProductionCommitments commitments, Optional<TradeMarketPricing.Offer> transport,
                Optional<EconomicExchangePlanning.Cycle> exchange, List<SourceProductionRequest> sourceRequests,
                List<ProductionCompletion> completions, Set<SubjectId> observedProduction, ProgrammeStage stage, Optional<LabourCalendar> labourCalendar) {
            this(sources, sourceExpenses, processes, costs, window, commitments, transport, exchange, sourceRequests, completions, observedProduction, stage, labourCalendar, Optional.empty());
        }
        public Definition(List<SupplyPlanner.Process> sources, Map<String, Long> sourceExpenses, List<SupplyPlanner.Process> processes,
                Map<String, Long> costs, SupplyPlanningWindow window, ProductionCommitments commitments, Optional<TradeMarketPricing.Offer> transport,
                Optional<EconomicExchangePlanning.Cycle> exchange, List<SourceProductionRequest> sourceRequests,
                List<ProductionCompletion> completions, Set<SubjectId> observedProduction, ProgrammeStage stage) {
            this(sources, sourceExpenses, processes, costs, window, commitments, transport, exchange, sourceRequests, completions, observedProduction, stage, Optional.empty());
        }
        public Definition(List<SupplyPlanner.Process> sources, Map<String, Long> sourceExpenses, List<SupplyPlanner.Process> processes,
                Map<String, Long> costs, SupplyPlanningWindow window, ProductionCommitments commitments,
                Optional<TradeMarketPricing.Offer> transport, Optional<EconomicExchangePlanning.Cycle> exchange, List<SourceProductionRequest> sourceRequests) {
            this(sources, sourceExpenses, processes, costs, window, commitments, transport, exchange, sourceRequests, List.of(), Set.of(), ProgrammeStage.FORECAST);
        }
        public Definition(List<SupplyPlanner.Process> sources, Map<String, Long> sourceExpenses, List<SupplyPlanner.Process> processes,
                Map<String, Long> costs, SupplyPlanningWindow window, ProductionCommitments commitments,
                Optional<TradeMarketPricing.Offer> transport, Optional<EconomicExchangePlanning.Cycle> exchange) {
            this(sources, sourceExpenses, processes, costs, window, commitments, transport, exchange, List.of());
        }
        public Definition(List<SupplyPlanner.Process> sources, Map<String, Long> sourceExpenses, List<SupplyPlanner.Process> processes,
                Map<String, Long> costs, SupplyPlanningWindow window, ProductionCommitments commitments, Optional<TradeMarketPricing.Offer> transport) {
            this(sources, sourceExpenses, processes, costs, window, commitments, transport, Optional.empty());
        }
        public Definition(List<SupplyPlanner.Process> sources, Map<String, Long> sourceExpenses,
                List<SupplyPlanner.Process> processes, Map<String, Long> costs, SupplyPlanningWindow window) {
            this(sources, sourceExpenses, processes, costs, window, ProductionCommitments.NONE, Optional.empty());
        }
        public Definition withTransport(TradeMarketPricing.Offer operation) {
            return new Definition(sources, sourceExpenses, processes, costs, window, commitments, Optional.of(operation), exchange, sourceRequests, completions, observedProduction, stage, labourCalendar, materialProgramme);
        }
        public Definition { Objects.requireNonNull(commitments); Objects.requireNonNull(transport); Objects.requireNonNull(exchange);
            Objects.requireNonNull(window); Objects.requireNonNull(stage); Objects.requireNonNull(labourCalendar); Objects.requireNonNull(materialProgramme);
            sources = List.copyOf(sources); sourceExpenses = Map.copyOf(sourceExpenses);
            processes = List.copyOf(processes); costs = Map.copyOf(costs); sourceRequests = List.copyOf(sourceRequests); completions = List.copyOf(completions); observedProduction = Set.copyOf(observedProduction);
        }
    }
    private record ExportRetention(List<EconomicExportPlanning.SourceSale> orders,
            List<io.farfrontier.palemirror.frontier.v3.model.economy.EconomicPlan.Export> sales) {
        ExportRetention { orders = List.copyOf(orders); sales = List.copyOf(sales); }
    }
    private interface AllocationProjection {
        Result project(ProductionChainAllocation.JointSelection domestic, Optional<ExportRetention> retained, boolean witnessed);
    }
    /** Pure captured allocation plus its ordinary business projection. Never an execution authority. */
    public static final class PortfolioAdvice {
        private final ProductionChainAllocation.PortfolioProblem problem;
        private final AllocationProjection projection;
        private final ExportRetention retained;
        private final Map<String, Long> credits, limits, essentialServices, earlyCredits;
        private final Map<String, ProductionRequirement> earlyServices;
        private final List<ProductionServiceDemand> serviceDemands;
        private final long capabilityCredit, continuityCredit;
        private final ReserveSteps reserves;
        private PortfolioAdvice(ProductionChainAllocation.PortfolioProblem problem,
                AllocationProjection projection, ExportRetention retained, Map<String, Long> credits, Map<String, Long> limits,
                Map<String, Long> essentialServices,
                List<ProductionServiceDemand> serviceDemands, long capabilityCredit, long continuityCredit, Map<String, ProductionRequirement> earlyServices, Map<String, Long> earlyCredits,
                ReserveSteps reserves) {
            this.reserves = Objects.requireNonNull(reserves);
            this.problem = problem; this.projection = projection; this.retained = retained;
            this.credits = Map.copyOf(credits); this.limits = Map.copyOf(limits);
            this.essentialServices = Map.copyOf(essentialServices);
            this.serviceDemands = List.copyOf(serviceDemands);
            this.capabilityCredit = capabilityCredit; this.continuityCredit = continuityCredit;
            this.earlyServices = Map.copyOf(earlyServices); this.earlyCredits = Map.copyOf(earlyCredits);
        }
        public ProductionChainAllocation.PortfolioProblem problem() { return problem; }
        public Map<String, Long> credits() { return credits; }
        public Map<String, Long> limits() { return limits; }
        public Map<String, Long> essentialServices() { return essentialServices; }
        public List<ProductionServiceDemand> serviceDemands() { return serviceDemands; }
        public ProductionPortfolioChoice.Alternative alternative(long cash) {
            return new ProductionPortfolioChoice.Alternative(problem, credits, limits, cash, essentialServices, serviceDemands, capabilityCredit, continuityCredit, earlyServices, earlyCredits, reserves);
        }
        public Result project(ProductionChainAllocation.JointSelection selected) {
            var captured = problem.withIncumbent(selected);
            return projection.project(selected, Optional.of(retained), true)
                    .withPortfolio(new PortfolioAdvice(captured, projection, retained, credits, limits, essentialServices, serviceDemands, capabilityCredit, continuityCredit, earlyServices, earlyCredits, reserves));
        }
        @Override public boolean equals(Object other) { return other instanceof PortfolioAdvice advice && reserves.equals(advice.reserves) && problem.equals(advice.problem) && credits.equals(advice.credits) && limits.equals(advice.limits) &&
            essentialServices.equals(advice.essentialServices) && serviceDemands.equals(advice.serviceDemands) && capabilityCredit == advice.capabilityCredit && continuityCredit == advice.continuityCredit &&
            earlyServices.equals(advice.earlyServices) && earlyCredits.equals(advice.earlyCredits); }
        @Override public int hashCode() { return Objects.hash(problem, credits, limits, essentialServices, serviceDemands, capabilityCredit, continuityCredit, earlyServices, earlyCredits); }
    }
    public record Result(List<Request> requests, Map<String, Long> rawShortfalls, Map<String, String> blocked,
            List<EquipmentStockProjection.Deficit> toolDeficits, SupplyPlanner.Plan supply, GoodsProductionPricing.Assessment valuation,
            List<ProductionChainAllocation.PlannedProcess> chain, Map<String, Long> targets,
            Map<String, Set<String>> capacityRestoration, List<ResourceConsumptionCommitment> consumptions, List<SourcingMarket.Selection> sourcingSelections, IndependentFoodSupply independentFoodSupply, Map<String, Integer>
                sourceCapacity, List<EconomicExportPlanning.SourceSale> exportOrders, Optional<FoodOutlook> foodOutlook, List<ProductionWorkplace> workplaces, Set<String> pendingAssessments, List<EquipmentDemand> equipmentNeeds,
                Optional<Definition> definition,
            Optional<DomesticProductionCoverage> coverage, Optional<PortfolioAdvice> portfolio, Map<String, SupplyPlanner.Demand> quoteNeeds) {
        /** Nonbinding make-or-buy inquiries. Discovery never supplies execution
         * priorities, stock protection, invoices or manufacturing grants. */
        public SupplyPlanner.Plan quotingSupply() {
            if (quoteNeeds.isEmpty()) return supply;
            var demands = new TreeMap<>(supply.demands());
            quoteNeeds.forEach((item, hint) -> {
                var current = supply.require(item);
                long maximum = Math.addExact(hint.production(), Math.max(hint.purchase(), hint.recoveryProduction()));
                long purchase = Math.max(current.purchase(), Math.max(0, maximum - current.production()));
                var reasons = EnumSet.noneOf(SupplyPlanner.Reason.class); reasons.addAll(current.reasons()); reasons.addAll(hint.reasons());
                demands.put(item, new SupplyPlanner.Demand(purchase, current.production(), current.recoveryProduction(), current.protectedInput(),
                        Math.min(current.deadlineTicks(), hint.deadlineTicks()), reasons, current.process(),
                        Math.min(purchase, Math.max(current.urgentPurchase(), hint.urgentPurchase()))));
            });
            return new SupplyPlanner.Plan(demands, supply.reserves(), supply.preferredPurchaseSpending(), supply.preferredPurchaseQuantities(),
                    supply.inputRequirements(), supply.economy(), supply.backedRecipes());
        }
        public Result withQuoteNeeds(SupplyPlanner.Plan hints) {
            var needs = new TreeMap<String, SupplyPlanner.Demand>();
            hints.demands().forEach((item, hint) -> {
                long quantity = Math.addExact(hint.production(), Math.max(hint.purchase(), hint.recoveryProduction()));
                if (quantity > 0) needs.put(item, new SupplyPlanner.Demand(quantity, 0, 0, 0, hint.deadlineTicks(), hint.reasons(),
                        Optional.empty(), Math.min(quantity, hint.urgentPurchase())));
            });
            return new Result(requests, rawShortfalls, blocked, toolDeficits, supply, valuation, chain, targets,
                    capacityRestoration, consumptions, sourcingSelections, independentFoodSupply, sourceCapacity, exportOrders,
                    foodOutlook, workplaces, pendingAssessments, equipmentNeeds, definition, coverage, portfolio, needs);
        }
        public Result(List<Request> requests, Map<String, Long> rawShortfalls, Map<String, String> blocked,
                List<EquipmentStockProjection.Deficit> toolDeficits, SupplyPlanner.Plan supply, GoodsProductionPricing.Assessment valuation,
                List<ProductionChainAllocation.PlannedProcess> chain, Map<String, Long> targets,
                Map<String, Set<String>> capacityRestoration, List<ResourceConsumptionCommitment> consumptions, List<SourcingMarket.Selection> sourcingSelections,
                IndependentFoodSupply independentFoodSupply, Map<String, Integer> sourceCapacity, List<EconomicExportPlanning.SourceSale> exportOrders,
                Optional<FoodOutlook> foodOutlook, List<ProductionWorkplace> workplaces, Set<String> pendingAssessments, List<EquipmentDemand> equipmentNeeds,
                Optional<Definition> definition, Optional<DomesticProductionCoverage> coverage, Optional<PortfolioAdvice> portfolio) {
            this(requests, rawShortfalls, blocked, toolDeficits, supply, valuation, chain, targets, capacityRestoration,
                    consumptions, sourcingSelections, independentFoodSupply, sourceCapacity, exportOrders, foodOutlook,
                    workplaces, pendingAssessments, equipmentNeeds, definition, coverage, portfolio, Map.of());
        }
        public Result(List<Request> requests, Map<String, Long> rawShortfalls, Map<String, String> blocked,
                List<EquipmentStockProjection.Deficit> toolDeficits, SupplyPlanner.Plan supply, GoodsProductionPricing.Assessment valuation,
                List<ProductionChainAllocation.PlannedProcess> chain, Map<String, Long> targets,
                Map<String, Set<String>> capacityRestoration, List<ResourceConsumptionCommitment> consumptions, List<SourcingMarket.Selection> sourcingSelections,
                IndependentFoodSupply independentFoodSupply, Map<String, Integer> sourceCapacity, List<EconomicExportPlanning.SourceSale> exportOrders,
                Optional<FoodOutlook> foodOutlook, List<ProductionWorkplace> workplaces, Set<String> pendingAssessments, List<EquipmentDemand> equipmentNeeds,
                Optional<Definition> definition, Optional<DomesticProductionCoverage> coverage) {
            this(requests, rawShortfalls, blocked, toolDeficits, supply, valuation, chain, targets, capacityRestoration,
                    consumptions, sourcingSelections, independentFoodSupply, sourceCapacity, exportOrders, foodOutlook,
                    workplaces, pendingAssessments, equipmentNeeds, definition, coverage, Optional.empty());
        }
        public Result(List<Request> requests, Map<String, Long> rawShortfalls, Map<String, String> blocked,
                List<EquipmentStockProjection.Deficit> toolDeficits, SupplyPlanner.Plan supply, GoodsProductionPricing.Assessment valuation,
                List<ProductionChainAllocation.PlannedProcess> chain, Map<String, Long> targets,
                Map<String, Set<String>> capacityRestoration, List<ResourceConsumptionCommitment> consumptions, List<SourcingMarket.Selection> sourcingSelections,
                IndependentFoodSupply independentFoodSupply, Map<String, Integer> sourceCapacity, List<EconomicExportPlanning.SourceSale> exportOrders,
                Optional<FoodOutlook> foodOutlook, List<ProductionWorkplace> workplaces, Set<String> pendingAssessments, List<EquipmentDemand> equipmentNeeds, Optional<Definition> definition) {
            this(requests, rawShortfalls, blocked, toolDeficits, supply, valuation, chain, targets, capacityRestoration, consumptions,
                    sourcingSelections, independentFoodSupply, sourceCapacity, exportOrders, foodOutlook, workplaces, pendingAssessments, equipmentNeeds, definition, Optional.empty());
        }
        public Result(List<Request> requests, Map<String, Long> rawShortfalls, Map<String, String> blocked,
            List<EquipmentStockProjection.Deficit> toolDeficits, SupplyPlanner.Plan supply, GoodsProductionPricing.Assessment valuation,
            List<ProductionChainAllocation.PlannedProcess> chain, Map<String, Long> targets,
            Map<String, Set<String>> capacityRestoration, List<ResourceConsumptionCommitment> consumptions, List<SourcingMarket.Selection> sourcingSelections, IndependentFoodSupply independentFoodSupply, Map<String, Integer>
                sourceCapacity, List<EconomicExportPlanning.SourceSale> exportOrders, Optional<FoodOutlook> foodOutlook, List<ProductionWorkplace> workplaces, Set<String> pendingAssessments, List<EquipmentDemand> equipmentNeeds) {
            this(requests, rawShortfalls, blocked, toolDeficits, supply, valuation, chain, targets, capacityRestoration,
                    consumptions, sourcingSelections, independentFoodSupply, sourceCapacity, exportOrders, foodOutlook,
                    workplaces, pendingAssessments, equipmentNeeds, Optional.empty());
        }
        public Result(List<Request> requests, Map<String, Long> rawShortfalls, Map<String, String> blocked,
            List<EquipmentStockProjection.Deficit> toolDeficits, SupplyPlanner.Plan supply, GoodsProductionPricing.Assessment valuation,
            List<ProductionChainAllocation.PlannedProcess> chain, Map<String, Long> targets,
            Map<String, Set<String>> capacityRestoration, List<ResourceConsumptionCommitment> consumptions, List<SourcingMarket.Selection> sourcingSelections, IndependentFoodSupply independentFoodSupply, Map<String, Integer>
                sourceCapacity, List<EconomicExportPlanning.SourceSale> exportOrders, Optional<FoodOutlook> foodOutlook, List<ProductionWorkplace> workplaces, Set<String> pendingAssessments) {
            this(requests, rawShortfalls, blocked, toolDeficits, supply, valuation, chain, targets, capacityRestoration,
                    consumptions, sourcingSelections, independentFoodSupply, sourceCapacity, exportOrders, foodOutlook,
                    workplaces, pendingAssessments, toolDeficits.stream().map(EquipmentStockProjection.Deficit::demand).toList());
        }
        public Result(List<Request> requests, Map<String, Long> rawShortfalls, Map<String, String> blocked,
                List<EquipmentStockProjection.Deficit> toolDeficits, SupplyPlanner.Plan supply, GoodsProductionPricing.Assessment valuation,
                List<ProductionChainAllocation.PlannedProcess> chain, Map<String, Long> targets,
                Map<String, Set<String>> capacityRestoration, List<ResourceConsumptionCommitment> consumptions, List<SourcingMarket.Selection> sourcingSelections,
                IndependentFoodSupply independentFoodSupply, Map<String, Integer> sourceCapacity, List<EconomicExportPlanning.SourceSale> exportOrders, Optional<FoodOutlook> foodOutlook) {
            this(requests, rawShortfalls, blocked, toolDeficits, supply, valuation, chain, targets, capacityRestoration, consumptions,
                    sourcingSelections, independentFoodSupply, sourceCapacity, exportOrders, foodOutlook, List.of(), Set.of());
        }
        public Result(List<Request> requests, Map<String, Long> rawShortfalls, Map<String, String> blocked,
                List<EquipmentStockProjection.Deficit> toolDeficits, SupplyPlanner.Plan supply, GoodsProductionPricing.Assessment valuation,
                List<ProductionChainAllocation.PlannedProcess> chain, Map<String, Long> targets,
                Map<String, Set<String>> capacityRestoration, List<ResourceConsumptionCommitment> consumptions) {
            this(requests, rawShortfalls, blocked, toolDeficits, supply, valuation, chain, targets, capacityRestoration, consumptions, List.of(), IndependentFoodSupply.EMPTY, Map.of(), List.of(), Optional.empty());
        }
        public Result(List<Request> requests, Map<String, Long> rawShortfalls, Map<String, String> blocked,
                List<EquipmentStockProjection.Deficit> toolDeficits, SupplyPlanner.Plan supply, GoodsProductionPricing.Assessment valuation,
                List<ProductionChainAllocation.PlannedProcess> chain, Map<String, Long> targets) {
            this(requests, rawShortfalls, blocked, toolDeficits, supply, valuation, chain, targets, Map.of());
        }
        public Result(List<Request> requests, Map<String, Long> rawShortfalls, Map<String, String> blocked,
                List<EquipmentStockProjection.Deficit> toolDeficits, SupplyPlanner.Plan supply, GoodsProductionPricing.Assessment valuation,
                List<ProductionChainAllocation.PlannedProcess> chain, Map<String, Long> targets, Map<String, Set<String>> capacityRestoration) {
            this(requests, rawShortfalls, blocked, toolDeficits, supply, valuation, chain, targets, capacityRestoration, List.of());
        }
        public Result withTransport(TradeMarketPricing.Offer operation) {
            return new Result(requests, rawShortfalls, blocked, toolDeficits, supply, valuation, chain, targets, capacityRestoration,
                    consumptions, sourcingSelections, independentFoodSupply, sourceCapacity, exportOrders, foodOutlook,
                    workplaces, pendingAssessments, equipmentNeeds, Optional.of(definition.orElseThrow().withTransport(operation)), coverage, portfolio, quoteNeeds);
        }
        public Result withExchange(EconomicExchangePlanning.Cycle cycle) {
            var old = definition.orElseThrow();
            var conditional = supply.economy().map(economy -> supply.withEconomy(economy.withExportOutlook(List.of(new io.farfrontier.palemirror.frontier.v3.model.economy.EconomicPlan.Export(
                    cycle.sale().order().lane().item(), 0, cycle.sale().quantity(), cycle.expectedProceeds()))))).orElse(supply);
            return new Result(requests, rawShortfalls, blocked, toolDeficits, conditional, valuation, chain, targets, capacityRestoration,
                    consumptions, sourcingSelections, independentFoodSupply, sourceCapacity, List.of(cycle.sale()), foodOutlook,
                    workplaces, pendingAssessments, equipmentNeeds, Optional.of(new Definition(old.sources(), old.sourceExpenses(), old.processes(), old.costs(), old.window(),
                            old.commitments(), old.transport(), Optional.of(cycle), old.sourceRequests(), old.completions(), old.observedProduction(),
                                 old.stage(), old.labourCalendar(), old.materialProgramme())), coverage, portfolio, quoteNeeds);
        }
        public Result consumptions(List<ResourceConsumptionCommitment> values) {
            return new Result(requests, rawShortfalls, blocked, toolDeficits, supply, valuation, chain, targets, capacityRestoration, values, sourcingSelections, independentFoodSupply, sourceCapacity, exportOrders, foodOutlook,
                workplaces, pendingAssessments, equipmentNeeds, definition, coverage, portfolio, quoteNeeds);
        }
        public Result withSources(List<SourcingMarket.Selection> values) {
            return new Result(requests, rawShortfalls, blocked, toolDeficits, supply, valuation, chain, targets, capacityRestoration, consumptions, values, independentFoodSupply, sourceCapacity, exportOrders, foodOutlook,
                workplaces, pendingAssessments, equipmentNeeds, definition, coverage, portfolio, quoteNeeds);
        }
        public Result withPendingAssessment(String purpose) {
            var pending = new TreeSet<>(pendingAssessments); pending.add(purpose);
            return new Result(requests, rawShortfalls, blocked, toolDeficits, supply, valuation, chain, targets,
                    capacityRestoration, consumptions, sourcingSelections, independentFoodSupply, sourceCapacity, exportOrders,
                    foodOutlook, workplaces, pending, equipmentNeeds, definition, coverage, portfolio, quoteNeeds);
        }
        public Result withoutPlanningWitness(ProductionPortfolioChoice.Feasibility status) {
            if (status == ProductionPortfolioChoice.Feasibility.FEASIBLE || !requests.isEmpty() || !chain.isEmpty())
                throw new IllegalArgumentException("only a non-executable planning capture may lack a witness");
            var constraints = status == ProductionPortfolioChoice.Feasibility.INFEASIBLE
                    ? DomesticProductionCoverage.ConstraintStatus.INFEASIBLE : DomesticProductionCoverage.ConstraintStatus.UNKNOWN;
            var revised = coverage.map(old -> new DomesticProductionCoverage(old.capturedTick(), old.horizon(), old.urgent(), old.quantities(), old.targets(), old.priorities(),
                    false, false, constraints, old.obligations().stream().map(need -> new DomesticProductionCoverage.Obligation(need.kind(), need.item(), need.required(), need.credited(),
                            0, need.deadlineTick(), constraints, need.query())).toList(), old.footprint(), old.expenditure()));
            return new Result(requests, rawShortfalls, blocked, toolDeficits, supply, valuation, chain, targets,
                    capacityRestoration, consumptions, sourcingSelections, independentFoodSupply, sourceCapacity, exportOrders,
                    foodOutlook, workplaces, pendingAssessments, equipmentNeeds, definition, revised, portfolio, quoteNeeds);
        }
        public Map<String, Long> independentFoodCapacity() { return independentFoodSupply.capacity(); }
        public Result withIndependentFoodSupply(IndependentFoodSupply advice) { return withForecast(advice, foodOutlook); }
        private Result withForecast(IndependentFoodSupply advice, Optional<FoodOutlook> outlook) {
            return new Result(requests, rawShortfalls, blocked, toolDeficits, supply, valuation, chain, targets,
                    capacityRestoration, consumptions, sourcingSelections, advice, sourceCapacity, exportOrders, outlook, workplaces, pendingAssessments, equipmentNeeds, definition, coverage, portfolio, quoteNeeds);
        }
        public Result withPortfolio(PortfolioAdvice advice) {
            return new Result(requests, rawShortfalls, blocked, toolDeficits, supply, valuation, chain, targets,
                    capacityRestoration, consumptions, sourcingSelections, independentFoodSupply, sourceCapacity, exportOrders,
                    foodOutlook, workplaces, pendingAssessments, equipmentNeeds, definition, coverage, Optional.of(advice), quoteNeeds);
        }
        public Result withoutPortfolio() {
            if (portfolio.isEmpty()) return this;
            return new Result(requests, rawShortfalls, blocked, toolDeficits, supply, valuation, chain, targets,
                    capacityRestoration, consumptions, sourcingSelections, independentFoodSupply, sourceCapacity, exportOrders,
                    foodOutlook, workplaces, pendingAssessments, equipmentNeeds, definition, coverage, Optional.empty(), quoteNeeds);
        }
        /** Withdraw nonbinding commerce before reconciling local execution.
         * The caller must retain real accepted activities through their owners;
         * this value neither cancels a mission nor releases physical custody. */
        public Result withoutTradeAdvice() {
            var local = definition.map(old -> new Definition(old.sources(), old.sourceExpenses(), old.processes(), old.costs(), old.window(),
                    ProductionCommitments.NONE.protectUrgent(old.commitments().minimumUrgent()), Optional.empty(), Optional.empty(), old.sourceRequests(), old.completions(), old.observedProduction(), old.stage(), old.labourCalendar()));
            var pending = new TreeSet<>(pendingAssessments); pending.add("TRADE_REVIEW_REQUIRED");
            // Reconciliation retains the selected purchase quantities as well
            // as the named selections. Neither may survive a withdrawn quote.
            var localSupply = new SupplyPlanner.Plan(supply.demands(), supply.reserves(), Map.of(), Map.of(), supply.inputRequirements(), Optional.empty());
            return new Result(requests, rawShortfalls, blocked, toolDeficits, localSupply, valuation, chain, targets,
                    capacityRestoration, List.of(), List.of(), IndependentFoodSupply.EMPTY, Map.of(), List.of(),
                    Optional.empty(), workplaces, pending, equipmentNeeds, local, Optional.empty(), Optional.empty(), quoteNeeds);
        }
        public Result {
            Objects.requireNonNull(definition); Objects.requireNonNull(coverage); Objects.requireNonNull(portfolio);
            quoteNeeds = Map.copyOf(quoteNeeds);
            equipmentNeeds = List.copyOf(equipmentNeeds);
            workplaces = List.copyOf(workplaces); pendingAssessments = Set.copyOf(pendingAssessments);
            Objects.requireNonNull(foodOutlook); exportOrders = List.copyOf(exportOrders); sourceCapacity = Map.copyOf(sourceCapacity); Objects.requireNonNull(independentFoodSupply); sourcingSelections =
                List.copyOf(sourcingSelections); consumptions = List.copyOf(consumptions);
            capacityRestoration = Map.copyOf(capacityRestoration); targets = Map.copyOf(targets); Objects.requireNonNull(valuation);
            requests = List.copyOf(requests); rawShortfalls = Map.copyOf(rawShortfalls); blocked = Map.copyOf(blocked);
            toolDeficits = List.copyOf(toolDeficits); chain = List.copyOf(chain);
        }
    }
    /** Explicit arrivals for activity-owned cargo. Only the accepting store makes it available. */
    public record TimedSupply(Set<SubjectId> accounts, Map<String, List<SupplyPlanner.Arrival>> arrivals,
            Map<String, List<SupplyPlanner.Arrival>> purchases, Optional<LocalHaul> haul) {
        public TimedSupply(Set<SubjectId> accounts, Map<String, List<SupplyPlanner.Arrival>> arrivals,
                Map<String, List<SupplyPlanner.Arrival>> purchases) { this(accounts, arrivals, purchases, Optional.empty()); }
        public TimedSupply(Set<SubjectId> accounts, Map<String, List<SupplyPlanner.Arrival>> arrivals) { this(accounts, arrivals, Map.of()); }
        public static final TimedSupply EMPTY = new TimedSupply(Set.of(), Map.of());
        public TimedSupply {
            accounts = Set.copyOf(accounts); arrivals = copy(arrivals); purchases = copy(purchases);
        }
        private static Map<String, List<SupplyPlanner.Arrival>> copy(Map<String, List<SupplyPlanner.Arrival>> input) {
            var result = new TreeMap<String, List<SupplyPlanner.Arrival>>(); input.forEach((item, lots) -> result.put(item, List.copyOf(lots)));
            return Map.copyOf(result);
        }
        public Map<String, List<SupplyPlanner.Arrival>> allArrivals() {
            if (purchases.isEmpty()) return arrivals;
            var result = new TreeMap<>(arrivals);
            purchases.forEach((item, lots) -> { var combined = new ArrayList<>(result.getOrDefault(item, List.of())); combined.addAll(lots); result.put(item, List.copyOf(combined)); });
            return Map.copyOf(result);
        }
    }

    private final Input input;
    private final Map<String, Integer> available;
    private final Map<String, Long> incoming = new HashMap<>(), promised = new HashMap<>(), unsecured = new HashMap<>(), references = new TreeMap<>();
    private final Map<SubjectId, EquipmentStockProjection.Unit> equipment = new LinkedHashMap<>();
    private List<EquipmentStockProjection.Unit> actualEquipment;
    private final List<ProductionRecipe> recipes, repairRecipes;
    private final List<SupplyPlanner.Process> processes;
    private final List<ProductionCost> valuations;
    private final Map<String, Long> costs;
    private final SourcingMarket sourcing;
    private final TimedSupply timed;
    private final boolean physicalProjection;
    private final Map<CanonicalOwnerId, ProductionCompletion> physicalCompletions;
    /** Execution excludes standalone capacity/outlook probes; PORTFOLIO is advisory. */
    public enum Purpose { DOMESTIC, PORTFOLIO }
    private final Purpose purpose;
    private final OptionalLong portfolioReceivables;
    private final List<TradeMarketPricing.ProspectiveExport> exports;
    private final Set<String> pendingAssessments = new TreeSet<>();
    private final Map<String, Integer> stored;
    private Set<String> admittedKindling;
    /** Poor fuel under the bread oven as a last resort: somebody is hungry, the town has no loaf for them and no better
     * fuel in store for even one batch. Only the plan decides this; stations and couriers follow the fuel it chose. */
    private List<ProductionCatalog.Fuel> fuelsFor(ProductionRecipe recipe) {
        var catalog = input.rules().production();
        if (catalog.kindling().isEmpty() || !recipe.id().equals(BakeryRecipes.BREAD)) return catalog.fuelsFor(recipe);
        if (admittedKindling == null) {
            long better = catalog.fuelsFor(recipe).stream().mapToLong(fuel -> Math.multiplyExact(stored.getOrDefault(fuel.itemKind(), 0), fuel.burnTicks())).sum();
            admittedKindling = better < recipe.nominalBurnTicksPerBatch(input.rules().workCatalog())
                    && HouseholdFoodDemand.someoneGoesHungry(input.rules(), input.workers(), input.activities(), input.stock(), input.tick()) ? catalog.kindling() : Set.of();
        }
        return catalog.fuelsFor(recipe, admittedKindling);
    }
    /** Optional knowledge cannot veto already backed execution. Missing entries
     * mean unconfirmed capability; never publish a timeout as a known zero. */
    private <T> Optional<T> optionalAssessment(String purpose, java.util.function.Supplier<T> calculation) {
        try { return Optional.of(calculation.get()); }
        catch (ProductionPlanningIncomplete incomplete) { pendingAssessments.add(purpose); return Optional.empty(); }
    }
    private record PreparationBasis(Input input,SourcingMarket market,Map<String,Long> incoming,
            boolean physicalProjection,Map<CanonicalOwnerId, ProductionCompletion> completions,TimedSupply timed) {
        PreparationBasis {incoming=Map.copyOf(incoming);}
        // Full record equality still checks every fact. A cheap bucket avoids
        // hashing thousands of finite-capacity points on each continuation visit.
        @Override public int hashCode() {return Objects.hash(input.home(),input.tick());}
    }
    private record CalculatedDefinition(List<SupplyPlanner.Process> processes,List<ProductionCost> valuations,Map<String,Long> costs) {
        CalculatedDefinition {processes=List.copyOf(processes);valuations=List.copyOf(valuations);costs=Map.copyOf(costs);}
    }
    private record DefinitionKey(PreparationBasis basis) implements ProductionPlanningContinuation.ValueKey<CalculatedDefinition> { }
    private record AllocationKey(PreparationBasis basis,List<SupplyPlanner.Process> candidates)
            implements ProductionPlanningContinuation.ValueKey<ScopedAllocation> {
        AllocationKey {candidates=List.copyOf(candidates);}
        @Override public int hashCode() {return basis.hashCode();}
    }
    private final PreparationBasis preparationBasis;
    private OwnedProductionDemand(Input input, SourcingMarket market, Map<String, Long> externalIncoming,
            TimedSupply timed, List<TradeMarketPricing.ProspectiveExport> exports,
            OptionalLong portfolioReceivables) {
        this(input, market, externalIncoming, timed, exports, portfolioReceivables, Purpose.PORTFOLIO);
    }
    private OwnedProductionDemand(Input input, SourcingMarket market, Map<String, Long> externalIncoming,
            TimedSupply timed, List<TradeMarketPricing.ProspectiveExport> exports,
            OptionalLong portfolioReceivables, Purpose purpose) {
        this(input, market, externalIncoming, timed, exports, portfolioReceivables, purpose, Optional.empty());
    }
    private OwnedProductionDemand(Input input, SourcingMarket market, Map<String, Long> externalIncoming,
            TimedSupply timed, List<TradeMarketPricing.ProspectiveExport> exports,
            OptionalLong portfolioReceivables, Purpose purpose, Optional<Definition> compiled) {
        this.purpose = Objects.requireNonNull(purpose);
        this.portfolioReceivables = portfolioReceivables;
        this.exports = List.copyOf(exports);
        this.input = input; this.timed = Objects.requireNonNull(timed); physicalProjection = compiled.isPresent(); available = OwnedStockAvailability.stored(input.stock(), input.stores()); stored = Map.copyOf(available);
        var bindings = new HashMap<CanonicalOwnerId, ProductionCompletion>();
        compiled.ifPresent(definition -> input.stations().forEach(station -> currentCompletion(definition, station).ifPresent(value -> bindings.put(station.owner(), value))));
        physicalCompletions = Map.copyOf(bindings);
        preparationBasis=new PreparationBasis(input,market,externalIncoming,physicalProjection,physicalCompletions,timed);
        input.rules().goodsTrade().policies().get(GoodsPolicyKind.PUBLIC_SETTLEMENT).forEach(value -> references.put(value.itemKind(), value.minimumSellPrice().raw()));
        collectCoverage();
        timed.allArrivals().forEach((kind, forecasts) -> forecasts.forEach(forecast -> incoming.merge(kind, forecast.quantity(), Math::addExact)));
        if (!input.rules().goodsTrade().supplyPlanning().commodities().keySet().containsAll(externalIncoming.keySet()) || externalIncoming.values().stream().anyMatch(value -> value < 0))
            throw new IllegalArgumentException("external supply has an undeclared commodity or negative quantity");
        externalIncoming.forEach((kind, quantity) -> incoming.merge(kind, quantity, Math::addExact));
        recipes = input.rules().production().recipes().stream().filter(value -> !(value.outcome() instanceof ProductionRecipeOutcome.Repair))
                .filter(value -> value.processingMode() == ProductionRecipe.ProcessingMode.AUTOMATIC || input.workers().stream().anyMatch(worker -> worker.capability(HumanCapability.INDUSTRY) > 0))
                .filter(value -> input.stations().stream().anyMatch(station -> input.rules().production().supports(station.station(), value)))
                .sorted(Comparator.comparing(value -> value.id().value())).toList();
        repairRecipes = input.rules().production().recipes().stream().filter(value -> value.outcome() instanceof ProductionRecipeOutcome.Repair)
                .filter(value -> input.workers().stream().anyMatch(worker -> worker.capability(HumanCapability.INDUSTRY) > 0))
                .filter(value -> input.stations().stream().anyMatch(station -> station.station().maintenanceSlot().isPresent()
                    && input.rules().production().supports(station.station(), value))).sorted(Comparator.comparing(value -> value.id().value())).toList();
        if (compiled.isPresent()) {
            // Admission updates stock and obligations, not the chosen recipe
            // definition or its source valuation. Do not rebuild reachability,
            // ingredient alternatives and all-product costs on the native lane.
            var definition = compiled.orElseThrow();
            processes = definition.processes();
            valuations = List.of(); costs = definition.costs();
            sourcing = new SourcingMarket(market.availableMoney(), market.switchingSavingsPermille(), costs, market.offers());
            return;
        }
        var definition=ProductionPlanningContinuation.prepared(new DefinitionKey(preparationBasis),()->buildDefinition(market));
        processes=definition.processes();valuations=definition.valuations();costs=definition.costs();
        sourcing = new SourcingMarket(market.availableMoney(), market.switchingSavingsPermille(), costs, market.offers());
    }
    private CalculatedDefinition buildDefinition(SourcingMarket market) {
        var baseline = recipes.stream().map(value -> process(value, ProductionRecipeInputs.select(value, kind -> references.get(kind)))).toList();
        var candidates = new ArrayList<>(input.sources()); candidates.addAll(baseline);
        var coveredMaterials = present();
        for (var station : input.stations()) {
            port(station, ActorContainerItemOrder.StationPort.INPUT).forEach((kind, count) -> coveredMaterials.merge(kind, count, Math::addExact));
            heatPort(station).forEach((kind, count) -> coveredMaterials.merge(kind, count, Math::addExact));
        }
        incoming.forEach((kind, quantity) -> coveredMaterials.merge(kind, quantity, Math::addExact));
        promised.forEach((kind, quantity) -> coveredMaterials.merge(kind, quantity, Math::addExact));
        var reachable = ProductionReachability.items(candidates, coveredMaterials, Map.of(), Long.MAX_VALUE);
        var fuelChoices = new HashSet<>(reachable);
        market.offers().forEach(offer -> fuelChoices.add(offer.item()));
        var selected = new ArrayList<SupplyPlanner.Process>();
        for (var recipe : recipes) {
            var materials = recipe.allocate(available, 1).map(ProductionMaterialAllocation::quantities).orElseGet(() -> ProductionRecipeInputs.select(recipe,
                    kind -> reachable.contains(kind) ? references.get(kind) : Math.addExact(references.values().stream().mapToLong(Long::longValue).max().orElseThrow(), references.get(kind))));
            selected.add(process(recipe, materials, fuelChoices));
        }
        var processes = new ArrayList<>(input.sources());
        // Prune only structurally unreachable alternatives. Shared stock,
        // labour and fuel feasibility belong to the joint solver, not one
        // independent optimization per candidate recipe.
        var byProduct = selected.stream().collect(java.util.stream.Collectors.groupingBy(SupplyPlanner.Process::product));
        for (var group : byProduct.values()) {
            var attainable = group.stream().filter(process -> reachable.containsAll(process.inputs().keySet())).toList();
            processes.addAll(attainable.isEmpty() ? group : attainable);
        }
        var valued = new ArrayList<>(processes);
        // Funding must describe the same material mix the exact repair can
        // consume. A cheaper absent alternative is not its ready supply.
        repairRecipes.forEach(recipe -> valued.add(process(recipe, recipe.allocate(available, 1)
                .map(ProductionMaterialAllocation::quantities).orElseGet(() -> ProductionRecipeInputs.select(recipe, references::get)))));
        var valuationProcesses = List.copyOf(valued);
        var valuations = valuationProcesses.stream().map(process -> ProductionCost.from(process, input.sourceExpenses().getOrDefault(process.id(), 0L))).toList();
        var costs = SourcingValuation.costs(valuations, references, market.offers(),
                input.rules().goodsTrade().supplyPlanning().sourcing().orElseThrow().labourValuePerTick());
        return new CalculatedDefinition(processes,valuations,costs);
    }
    /** Only the finite execution calculation expands recipes into workplaces.
     * Public recipe identities and valuation remain stable. Local stock never
     * enters the globally transferable commodity budget. */
    private record CompletionBinding(ProductionStationOwnerState station, Optional<StationSupplyOrder> preparation,
            Optional<ProductionOperation> operation, int batchCap) {
        CompletionBinding(ProductionStationOwnerState station, Optional<StationSupplyOrder> preparation, Optional<ProductionOperation> operation) {
            this(station, preparation, operation, 1);
        }
    }
    private record ScopedAllocation(ProductionChainAllocation planner, Map<String, String> recipes,
            List<SupplyPlanner.Process> processes, Map<String, ProductionChainAllocation.ProcessStock> local,
            Map<String, RepairService> services, Map<String, CompletionBinding> completions, boolean fillsStations, boolean sharesStations) {
        ScopedAllocation(ProductionChainAllocation planner, Map<String, String> recipes,
                List<SupplyPlanner.Process> processes, Map<String, ProductionChainAllocation.ProcessStock> local, boolean fillsStations, boolean sharesStations) {
            this(planner, recipes, processes, local, Map.of(), Map.of(), fillsStations, sharesStations);
        }
        ScopedAllocation withServices(List<RepairService> additions) {
            if (additions.isEmpty()) return this;
            var aliases = new TreeMap<>(recipes); var stocks = new TreeMap<>(local);
            var all = new ArrayList<>(processes); var keys = new HashMap<>(services); var bindings = new TreeMap<>(completions);
            for (var addition : additions) {
                var service = addition.service();
                keys.put(service.key(), addition); all.addAll(service.alternatives());
                service.workplaces().forEach((id, workplace) -> {
                    var predecessors = new TreeSet<>(workplace.predecessors());
                    stocks.values().stream().filter(existing -> existing.scope().equals(workplace.scope()))
                            .forEach(existing -> predecessors.addAll(existing.predecessors()));
                    stocks.replaceAll((alias, existing) -> existing.scope().equals(workplace.scope())
                            ? new ProductionChainAllocation.ProcessStock(existing.scope(), existing.inputs(), existing.fuels(), existing.heat(), existing.operatingTicks(), predecessors) : existing);
                    stocks.put(id, new ProductionChainAllocation.ProcessStock(workplace.scope(), workplace.inputs(), workplace.fuels(), workplace.heat(), workplace.operatingTicks(), predecessors));
                });
                service.alternatives().forEach(process -> { aliases.put(process.id(), service.key()); addition.completion().ifPresent(value -> bindings.put(process.id(), value)); });
            }
            return new ScopedAllocation(planner.withServices(additions.stream().map(RepairService::service).toList()),
                    Map.copyOf(aliases), List.copyOf(all), Map.copyOf(stocks), Map.copyOf(keys), Map.copyOf(bindings), fillsStations, sharesStations);
        }
        Optional<ProductionMaterialProgramme> materialProgramme(ProductionChainAllocation selected, List<SourceProductionRequest> requests,
                CanonicalOwnerId stockOwner, long capturedAt, Optional<String> query, Set<String> deferred) {
            return selected.materialWitness().map(witness -> {
                var producers = new TreeMap<String, ProductionMaterialProgramme.Producer>();
                var selectedCompletions = selectedCompletions(selected);
                var firstEvents = new HashMap<String, String>();
                witness.events().stream().sorted(Comparator.comparingLong(ProductionMaterialWitness.Event::releasedAt)
                        .thenComparingLong(ProductionMaterialWitness.Event::startsAt).thenComparing(ProductionMaterialWitness.Event::id))
                        .forEach(event -> firstEvents.putIfAbsent(event.process(), event.id()));
                for (var event : witness.events()) {
                    if (deferred.contains(event.id())) {
                        producers.put(event.id(), new ProductionMaterialProgramme.Unbound("AWAITING_SOURCE_CONFIRMATION"));
                        continue;
                    }
                    var original = recipes.getOrDefault(event.process(), event.process());
                    var binding = completions.get(event.process());
                    var workplace = workplaceKey(event.process());
                    ProductionMaterialProgramme.Producer producer;
                    if (binding != null && event.id().equals(firstEvents.get(event.process()))) {
                        var output = binding.preparation().map(StationSupplyOrder::output).orElseGet(() -> binding.operation().orElseThrow().outputId());
                        var completion = selectedCompletions.stream().filter(value -> value.producer().equals(binding.station().owner()) && value.output().equals(output)).findFirst();
                        var service = services.get(original);
                        producer = completion.<ProductionMaterialProgramme.Producer>map(value -> new ProductionMaterialProgramme.Station(value.producer().subject(), value.recipe().value(),
                                service == null ? Optional.empty() : service.request().maintenance().map(ExactItemStack::id), Optional.of(value)))
                                .orElseGet(() -> new ProductionMaterialProgramme.Unbound("EXISTING_COMPLETION_NOT_SELECTED"));
                    } else if (workplace.isPresent()) {
                        var key = workplace.orElseThrow();
                        producer = new ProductionMaterialProgramme.Station(key.station(), key.recipe(), key.maintenanceTarget(), Optional.empty());
                    } else {
                        producer = requests.stream().filter(request -> request.witness().process().equals(original) && request.witness().item().equals(event.product()))
                                .findFirst().<ProductionMaterialProgramme.Producer>map(request -> ProductionMaterialProgramme.Source.of(request))
                                .orElseGet(() -> new ProductionMaterialProgramme.Unbound("NO_SELECTED_PRODUCER_FOR_EVENT"));
                    }
                    producers.put(event.id(), producer);
                }
                return new ProductionMaterialProgramme(stockOwner, capturedAt, query, witness, producers);
            });
        }
        List<ProductionChainAllocation.ProductionMinimum> productionMinima(ProductionRemainder remainder,
                Map<String, ProductionSourceWitness> witnesses) {
            var result = new ArrayList<ProductionChainAllocation.ProductionMinimum>();
            var sourceUses = new HashMap<String, SourceProductionRequest.Use>();
            for (var source : remainder.sources().values()) {
                var candidates = new TreeMap<String, Long>();
                for (var process : processes) {
                    var witness = witnesses.get(recipes.getOrDefault(process.id(), process.id()));
                    if (witness != null && source.matches(witness)) {
                        var prior = sourceUses.putIfAbsent(process.id(), source.request().use());
                        if (prior != null && !prior.equals(source.request().use()))
                            throw new ProductionPlanningIncomplete("CANONICAL_SOURCE_ALIAS_OVERLAP/" + process.id());
                        candidates.put(process.id(), (long) process.outputPerBatch());
                    }
                }
                if (candidates.isEmpty()) throw new ProductionPlanningIncomplete("CANONICAL_SOURCE_UNAVAILABLE/" + source.request().use().id().value());
                result.add(new ProductionChainAllocation.ProductionMinimum("source:" + source.request().use().id().value(), candidates, source.quantity()));
            }
            for (var entry : remainder.stations().entrySet()) {
                var station = entry.getKey(); var candidates = new TreeMap<String, Long>();
                for (var process : processes) {
                    var service = services.get(recipes.getOrDefault(process.id(), process.id()));
                    boolean sameProduct = station.product().equals(process.product()) || service != null && station.maintenance().isPresent()
                            && (station.product().equals(repairServiceProduct(service.request(), false))
                                || station.product().equals(repairServiceProduct(service.request(), true)));
                    if (!sameProduct) continue;
                    var key = workplaceKey(process.id()); var binding = completions.get(process.id());
                    boolean same = key.filter(value -> value.station().equals(station.station()) && value.recipe().equals(station.recipe())
                            && value.maintenanceTarget().equals(station.maintenance())).isPresent();
                    if (!same && binding != null) {
                        var recipe = binding.preparation().map(StationSupplyOrder::recipe).orElseGet(() -> binding.operation().orElseThrow().recipeId());
                        var maintenance = binding.preparation().flatMap(StationSupplyOrder::maintenance)
                                .or(() -> binding.operation().flatMap(operation -> operation.inputCustody().maintenanceTarget())).map(ExactItemStack::id);
                        same = binding.station().station().id().equals(station.station()) && recipe.value().equals(station.recipe())
                                && maintenance.equals(station.maintenance());
                    }
                    if (same) candidates.put(process.id(), (long) process.outputPerBatch());
                }
                if (candidates.isEmpty()) {
                    // One order without a workplace today does not cancel the others.
                    if (remainder.ordersOnly()) continue;
                    throw new ProductionPlanningIncomplete("CANONICAL_STATION_UNAVAILABLE/" + station);
                }
                result.add(new ProductionChainAllocation.ProductionMinimum("station:" + station, candidates, entry.getValue()));
            }
            if (remainder.ordersOnly()) {
                // Goods finished only to feed another order follow from that order.
                // Required separately they would be made again beside it.
                var fed = new HashSet<String>();
                for (var order : result) for (var process : processes) if (order.processes().containsKey(process.id())) fed.addAll(process.inputs().keySet());
                result.removeIf(order -> processes.stream().filter(process -> order.processes().containsKey(process.id()))
                        .allMatch(process -> fed.contains(process.product())));
            }
            // The first of these takes its people and workplace first. An unordered map would let every
            // process start pick another plan from the same facts.
            result.sort(Comparator.comparing(ProductionChainAllocation.ProductionMinimum::identity));
            return List.copyOf(result);
        }
        SourcingMarket market(SourcingMarket source) {
            var costs = new TreeMap<String, Long>();
            recipes.forEach((alias, original) -> costs.put(alias, source.processUnitCosts().getOrDefault(original, Long.MAX_VALUE)));
            return new SourcingMarket(source.availableMoney(), source.switchingSavingsPermille(), costs, source.offers());
        }
        SupplyPlanner.Plan publicPlan(SupplyPlanner.Plan plan) {
            var demands = new TreeMap<String, SupplyPlanner.Demand>();
            plan.demands().forEach((item, value) -> demands.put(item, new SupplyPlanner.Demand(value.purchase(), value.production(), value.recoveryProduction(),
                    value.protectedInput(), value.deadlineTicks(), value.reasons(), value.process().map(recipes::get), value.urgentPurchase())));
            var backed = new TreeMap<String, Long>();
            plan.backedRecipes().forEach((alias, count) -> {
                if (!runningCompletion(alias)) backed.merge(recipes.get(alias), count, Math::addExact);
            });
            return new SupplyPlanner.Plan(demands, plan.reserves(), plan.preferredPurchaseSpending(), plan.preferredPurchaseQuantities(),
                    plan.inputRequirements(), plan.economy(), backed);
        }
        private Optional<ProductionWorkplace.Key> workplaceKey(String process) {
            if (runningCompletion(process)) return Optional.empty();
            var scope = local.get(process); if (scope == null) return Optional.empty();
            var original = recipes.get(process); var service = services.get(original);
            return Optional.of(new ProductionWorkplace.Key(new SubjectId(scope.scope()),
                    service == null ? original : service.request().recipe().id().value(),
                    service == null ? Optional.empty() : service.request().maintenance().map(ExactItemStack::id)));
        }
        List<ProductionWorkplace> workplaces(ProductionChainAllocation allocation, long capturedAt) {
            return workplaces(allocation.plannedProcesses()).stream().map(workplace -> {
                var releases = allocation.releases().stream().filter(release -> workplaceKey(release.process())
                        .filter(workplace.key()::equals).isPresent())
                        .map(release -> new ProductionWorkplace.Release(release.batches(), Math.addExact(capturedAt, release.startsAt()),
                                Math.addExact(capturedAt, release.releasedAt()), release.inputs(), release.fuels())).toList();
                long limit = nextLoad(allocation, workplace.key()).map(ProductionChainAllocation.Release::batches).orElse(workplace.batches());
                return new ProductionWorkplace(workplace.station(), workplace.recipe(), workplace.batches(), workplace.materials(),
                        workplace.fuels(), releases, limit, workplace.maintenanceTarget());
            }).toList();
        }
        /** What the station makes of this product next: the part due first or, by the later rules, a full load. */
        private Optional<ProductionChainAllocation.Release> nextLoad(ProductionChainAllocation allocation, ProductionWorkplace.Key key) {
            java.util.function.Predicate<ProductionChainAllocation.Release> same = release -> workplaceKey(release.process()).filter(key::equals).isPresent();
            if (!fillsStations || key.maintenanceTarget().isPresent()) return StationLoad.first(allocation.releases().stream().filter(same).toList());
            var process = processes.stream().filter(value -> workplaceKey(value.id()).filter(key::equals).isPresent()).findFirst().orElseThrow();
            long capacity = fullLoad(process);
            return StationLoad.full(allocation.releases().stream().filter(release -> Optional.ofNullable(local.get(release.process()))
                    .filter(place -> place.scope().equals(key.station().value())).isPresent()).toList(), same, capacity);
        }
        List<ProductionWorkplace> workplaces(List<ProductionChainAllocation.PlannedProcess> processes, List<ProductionWorkplace> witness) {
            return workplaces(processes).stream().map(current -> {
                var old = ProductionWorkplace.find(witness, current.station(), current.recipe(), current.maintenanceTarget());
                long limit = old.map(ProductionWorkplace::nextOperationBatches).orElseGet(() -> witness.stream()
                        .filter(value -> value.recipe().equals(current.recipe()) && value.maintenanceTarget().equals(current.maintenanceTarget()))
                        .mapToLong(ProductionWorkplace::nextOperationBatches).min().orElse(1));
                return current.withoutDates(limit);
            }).toList();
        }
        List<ProductionWorkplace> workplaces(List<ProductionChainAllocation.PlannedProcess> processes) {
            var result = new ArrayList<ProductionWorkplace>();
            for (var process : processes) workplaceKey(process.process()).ifPresent(key -> result.add(new ProductionWorkplace(
                    key.station(), key.recipe(), process.batches(), process.inputs(), process.fuels(), List.of(),
                    process.batches(), key.maintenanceTarget())));
            if (!sharesStations) return List.copyOf(result);
            var able = new TreeMap<String, Set<SubjectId>>();
            for (var process : this.processes) if (!completions.containsKey(process.id())) workplaceKey(process.id())
                    .filter(key -> key.maintenanceTarget().isEmpty()).ifPresent(key -> able.computeIfAbsent(key.recipe(), ignored -> new HashSet<>()).add(key.station()));
            // A station with an order or a fire of its own gets its next load when that is done.
            var occupied = new HashSet<SubjectId>();
            for (var process : processes) if (completions.containsKey(process.process())) Optional.ofNullable(local.get(process.process()))
                    .ifPresent(place -> occupied.add(new SubjectId(place.scope())));
            return StationSpread.spread(result, able, occupied, recipe -> this.processes.stream()
                    .filter(process -> recipe.equals(recipes.get(process.id()))).findFirst().map(ScopedAllocation::fullLoad).orElse(1L));
        }
        private static long fullLoad(SupplyPlanner.Process process) {
            long units = process.inputs().values().stream().mapToLong(Integer::longValue).sum();
            return Math.max(1, 64 / Math.max(1, Math.max(units, process.outputPerBatch())));
        }
        Set<String> ids(Set<String> original) {
            return recipes.entrySet().stream().filter(entry -> original.contains(entry.getValue())).map(Map.Entry::getKey)
                    .collect(java.util.stream.Collectors.toSet());
        }
        List<ProductionChainAllocation.PlannedProcess> recipes(ProductionChainAllocation allocation) {
            return recipes(allocation.plannedProcesses());
        }
        List<ProductionChainAllocation.PlannedProcess> recipes(List<ProductionChainAllocation.PlannedProcess> processes) {
            var result = new TreeMap<String, ProductionChainAllocation.PlannedProcess>();
            for (var value : processes) {
                if (runningCompletion(value.process())) continue;
                String id = recipes.get(value.process()); if (services.containsKey(id)) continue;
                var previous = result.get(id);
                var inputs = new TreeMap<>(value.inputs()); var fuels = new TreeMap<>(value.fuels());
                if (previous != null) {
                    previous.inputs().forEach((kind, count) -> inputs.merge(kind, count, Math::addExact));
                    previous.fuels().forEach((kind, count) -> fuels.merge(kind, count, Math::addExact));
                }
                result.put(id, new ProductionChainAllocation.PlannedProcess(id, value.product(),
                        Math.addExact(value.batches(), previous == null ? 0 : previous.batches()), inputs, fuels));
            }
            return List.copyOf(result.values());
        }
        private boolean runningCompletion(String process) {
            return completions.containsKey(process) && completions.get(process).operation().isPresent();
        }
        List<ProductionCompletion> selectedCompletions(ProductionChainAllocation selected) {
            var result = new ArrayList<ProductionCompletion>();
            for (var step : selected.plannedProcesses()) {
                var binding = completions.get(step.process()); if (binding == null) continue;
                var key = fillsStations ? workplaceKey(step.process()) : Optional.<ProductionWorkplace.Key>empty();
                var first = key.isPresent() ? nextLoad(selected, key.orElseThrow())
                        : StationLoad.first(selected.releases().stream().filter(release -> release.process().equals(step.process())).toList());
                var recipe = binding.preparation().map(StationSupplyOrder::recipe).orElseGet(() -> binding.operation().orElseThrow().recipeId());
                int next = binding.preparation().map(order -> Math.toIntExact(Math.min(order.batches(), first.map(ProductionChainAllocation.Release::batches).orElse(step.batches())))).orElse(1);
                next = Math.min(next, binding.batchCap());
                long prefix = next, released = first.map(ProductionChainAllocation.Release::batches).orElse(step.batches());
                if (binding.preparation().filter(order -> first.map(ProductionChainAllocation.Release::inputs).orElse(step.inputs()).entrySet().stream()
                        .anyMatch(entry -> Math.ceilDiv(Math.multiplyExact(entry.getValue(), prefix), released) > order.materials().getOrDefault(entry.getKey(), 0))).isPresent()) continue;
                int unit = processes.stream().filter(process -> process.id().equals(step.process())).findFirst().orElseThrow().outputPerBatch();
                int output = binding.operation().map(ProductionOperation::outputQuantity).orElse(Math.multiplyExact(next, unit));
                result.add(new ProductionCompletion(binding.station().owner(), recipe,
                        binding.preparation().map(StationSupplyOrder::output).orElseGet(() -> binding.operation().orElseThrow().outputId()),
                        binding.preparation(), binding.operation().map(ProductionOperation::id), output, next,
                        first.map(ProductionChainAllocation.Release::fuels).orElse(step.fuels())));
            }
            return List.copyOf(result);
        }
    }
    private ScopedAllocation allocation(List<SupplyPlanner.Process> candidates) {
        return ProductionPlanningContinuation.prepared(new AllocationKey(preparationBasis,candidates),()->buildAllocation(candidates));
    }
    /** Enrich only the private schedule. Persisted source witnesses retain
     * their own canonical wear curves and exact owner admission contract. */
    private void offerRecovery(Map<String, List<EquipmentTimeline.Recovery>> offers, EquipmentDemand demand,
            ToolDefinition tool, String product, long wear, boolean addsPosition) {
        var policy = input.rules().goodsTrade().supplyPlanning().commodities().get(tool.itemKind());
        if (policy == null) return;
        if (addsPosition) for (var position : input.expansions()) {
            if (position.speedPermille() != tool.speedPermille()
                    || !demand.capacityConsumers().contains(position.process().product())) continue;
            offers.computeIfAbsent(position.process().id(), ignored -> new ArrayList<>())
                    .add(new EquipmentTimeline.Recovery(product, wear, tool.speedPermille(), policy.leadTicks()));
        }
        for (var source : input.sources()) {
            var witness = input.sourceWitnesses().get(source.id());
            if (witness == null) continue;
            boolean supported = switch (witness) {
                case CultivationProductionWitness crop -> demand.capacityConsumers().contains(crop.item());
                case TimberProductionWitness timber -> tool.supports(input.rules().forestry().tool());
                case MiningProductionWitness mining -> mining.cuts().values().stream()
                        .allMatch(cut -> tool.supports(cut.material().toolRequirement()));
            };
            if (!supported) continue;
            var options = offers.computeIfAbsent(source.id(), ignored -> new ArrayList<>());
            options.add(new EquipmentTimeline.Recovery(product, wear, tool.speedPermille(), policy.leadTicks()));
        }
    }

    private boolean usesEquipment(EquipmentDemand demand, SupplyPlanner.Process source) {
        return switch (input.sourceWitnesses().get(source.id())) {
            case CultivationProductionWitness crop -> demand.capacityConsumers().contains(crop.item());
            case TimberProductionWitness timber -> requiresAbility(demand, input.rules().forestry().tool().ability());
            case MiningProductionWitness mining -> mining.cuts().values().stream()
                    .allMatch(cut -> requiresAbility(demand, cut.material().toolRequirement().ability()));
            case null -> false;
        };
    }

    private static boolean requiresAbility(EquipmentDemand demand, String ability) {
        return demand.requirements().stream().anyMatch(value -> value instanceof EquipmentRequirement.Operation operation
                && operation.requirement().ability().equals(ability));
    }

    private SupplyPlanner.Process timedSource(SupplyPlanner.Process process) {
        var witness = input.sourceWitnesses().get(process.id());
        if (witness == null || process.finite().isEmpty()) return process;
        Set<String> ids = switch (witness) {
            case CultivationProductionWitness crop -> crop.tools().available().keySet();
            case TimberProductionWitness timber -> Set.of(timber.tool().value());
            case MiningProductionWitness mining -> mining.cuts().values().stream().map(cut -> cut.tool().value())
                    .collect(java.util.stream.Collectors.toSet());
        };
        if (ids.isEmpty()) return process;
        var items = new ArrayList<EquipmentTimeline.Item>();
        for (var id : new TreeSet<>(ids)) {
            var owner = input.equipment().stream().filter(state -> state.owner().subject().value().equals(id)).findFirst();
            // A source can supply its own exact itinerary without a duplicate equipment
            // snapshot. An explicit pending publication always overrides that quote.
            if (owner.isEmpty() && witness instanceof TimberProductionWitness timber) {
                items.add(new EquipmentTimeline.Item(id, timber.worker().value(), timber.workSpeedPermille(), 0));
                continue;
            }
            var actual = owner.filter(state -> !state.nativePending() && state.maintenance().isEmpty())
                    .flatMap(ExactEquipmentState::currentItem);
            if (actual.isEmpty()) items.add(new EquipmentTimeline.Item(id, "pending", 1, Long.MAX_VALUE));
            else {
                var item = actual.get();
                items.add(new EquipmentTimeline.Item(id, item.custody().toString(),
                        input.rules().tools().require(item.itemKind()).speedPermille(), 0));
            }
        }
        var finite = process.finite().get().timed(new EquipmentTimeline.Use(items, false, OptionalLong.empty()));
        return new SupplyPlanner.Process(process.id(), process.product(), process.outputPerBatch(), process.inputs(),
                process.burnTicksPerBatch(), process.fuels(), process.availableFuelTicks(), process.firstOutputDelayTicks(),
                process.operationTicks(), process.maximumBatches(), process.labourTicksPerOperation(), process.labourCapacity(),
                process.recipesPerOperation(), process.releases(), Optional.of(finite), process.labourLimits(), process.labourScopes());
    }
    private ScopedAllocation buildAllocation(List<SupplyPlanner.Process> candidates) {
        var expanded = new ArrayList<SupplyPlanner.Process>(); var aliases = new TreeMap<String, String>();
        var locals = new TreeMap<String, ProductionChainAllocation.ProcessStock>();
        var completions = new TreeMap<String, CompletionBinding>();
        var stationStocks = new HashMap<SubjectId, ProductionChainAllocation.ProcessStock>();
        var catalog = input.rules().production();
        for (var process : candidates) {
            var recipe = catalog.recipes().stream().filter(value -> value.id().value().equals(process.id())).findFirst();
            if (recipe.isEmpty()) { expanded.add(timedSource(process)); aliases.put(process.id(), process.id()); continue; }
            for (var station : input.stations().stream().sorted(Comparator.comparing(value -> value.station().id())).toList()) {
                if (!catalog.supports(station.station(), recipe.orElseThrow())) continue;
                String id = process.id() + "@" + station.station().id().value();
                expanded.add(new SupplyPlanner.Process(id, process.product(), process.outputPerBatch(), process.inputs(),
                        process.burnTicksPerBatch(), process.fuels(), 0, process.firstOutputDelayTicks(), process.operationTicks(),
                        process.maximumBatches(), process.labourTicksPerOperation(), process.labourCapacity(), process.recipesPerOperation(),
                        process.releases(), process.finite(), process.labourLimits(), process.labourScopes()));
                aliases.put(id, process.id()); locals.put(id, stationStocks.computeIfAbsent(station.station().id(), ignored -> localStock(station)));
                if (!physicalProjection) effectiveOrder(station)
                        .filter(order -> order.recipe().equals(recipe.orElseThrow().id()) && order.maintenance().isEmpty())
                        .ifPresent(order -> completions.put(id, new CompletionBinding(station, Optional.of(order), Optional.empty(),
                                recipe.orElseThrow().outcome() instanceof ProductionRecipeOutcome.Fungible ? Integer.MAX_VALUE : 1)));
            }
        }
        if (!physicalProjection) for (var station : input.stations()) {
            var operation = station.machine().operation().filter(value -> !value.transformed())
                    .filter(value -> !(input.rules().production().require(value.recipeId()).outcome() instanceof ProductionRecipeOutcome.Repair));
            if (operation.isEmpty()) continue;
            var current = operation.orElseThrow(); var recipe = catalog.require(current.recipeId());
            if (!current.materialsPresent(input.stock().resources())) continue;
            var base = process(recipe, Map.of());
            long full = Math.multiplyExact(Math.multiplyExact(input.rules().workCatalog().require(recipe.product().itemKind(), WorkOperation.PRODUCE).workUnits(),
                    current.outputQuantity() / recipe.product().quantity()), 1000L);
            long remaining = current.progress().map(value -> value.requiredMilliWork() - value.completedAt(input.tick())).orElse(full);
            long duration = Math.max(1, processingTicks(recipe, remaining));
            int speed = StationSupplyPlanning.provisioningSpeed(input.rules(), recipe, input.workers());
            if (speed == 0) continue;
            long burn = recipe.requiresCombustion() ? ProductionFuelPolicy.remainingBurnTicks(input.rules().workCatalog(), recipe, station.machine(), speed, input.tick()) : 0;
            String id = "completion:" + current.id().value().value();
            boolean labour = remaining > 0 && recipe.processingMode() != ProductionRecipe.ProcessingMode.AUTOMATIC;
            expanded.add(new SupplyPlanner.Process(id, recipe.product().itemKind(), current.outputQuantity(), Map.of(), burn,
                    base.fuels(), 0, duration, duration, 1, labour ? duration : 0, labour ? base.labourCapacity() : Map.of()));
            aliases.put(id, recipe.id().value()); completions.put(id, new CompletionBinding(station, Optional.empty(), operation));
            var normal = stationStocks.computeIfAbsent(station.station().id(), ignored -> localStock(station));
            var occupied = new ProductionChainAllocation.ProcessStock(normal.scope(), normal.inputs(), normal.fuels(), normal.heat(), input.window().ticks(), Set.of(id));
            locals.replaceAll((alias, stock) -> stock.scope().equals(normal.scope()) ? occupied : stock); locals.put(id, occupied);
        }
        return new ScopedAllocation(new ProductionChainAllocation(expanded, present(), Map.of(), labour(candidates), Map.of(),
                referencesForPresent(), locals).withLabourCalendar(labourCalendar()).withHaul(physicalProjection ? timed.haul().map(LocalHaul::withoutInbound) : timed.haul()), Map.copyOf(aliases), List.copyOf(expanded), Map.copyOf(locals), Map.of(), Map.copyOf(completions),
                input.rules().goodsTrade().supplyPlanning().fillsStations(), input.rules().goodsTrade().supplyPlanning().plansAhead());
    }
    private Map<String, Long> port(ProductionStationOwnerState station, ActorContainerItemOrder.StationPort port) {
        var result = new TreeMap<String, Long>();
        if (port == ActorContainerItemOrder.StationPort.FUEL && station.station().fuelSlot().isEmpty()) return result;
        var id = ContainerResourceAccounts.id(station.station().custody(port));
        var account = input.stock().resources().accounts().get(id);
        if (account != null) account.lotQuantities().keySet().stream().map(lot -> input.stock().resources().lots().get(lot).itemKind()).distinct()
                .forEach(kind -> result.put(kind, (long) input.stock().resources().unclaimedQuantity(id, input.home(), kind)));
        return result;
    }
    /** Fuel at the station that a batch can really burn. */
    private Map<String, Long> heatPort(ProductionStationOwnerState station) {
        var result = port(station, ActorContainerItemOrder.StationPort.FUEL);
        result.keySet().removeIf(kind -> input.rules().production().fuels().stream().anyMatch(fuel -> fuel.itemKind().equals(kind))
                && StationFuelReceiving.stranded(input.rules(), station, input.stock(), kind, stored.getOrDefault(kind, 0),
                    StationSupplyPlanning.slowestHearth(input.rules(), station, input.workers()), input.tick()));
        return result;
    }
    private ProductionChainAllocation.ProcessStock localStock(ProductionStationOwnerState station) {
        var materials = port(station, ActorContainerItemOrder.StationPort.INPUT);
        // Where towns plan ahead, a finished tool waiting to be collected does not close its workshop.
        if (station.machine().operation().filter(ProductionOperation::transformed).isPresent()
                && !(input.rules().goodsTrade().supplyPlanning().fillsStations() && station.awaitsCollection())
                && (station.machine().outputAdmission().isPresent()
                    || station.machine().operation().orElseThrow().inputCustody() instanceof ProductionOperation.RepairInput))
            return new ProductionChainAllocation.ProcessStock(station.station().id().value(), materials,
                    heatPort(station), station.machine().burnRemaining(input.tick()), 0);
        var retainedOrder = effectiveOrder(station).filter(order -> physicalProjection);
        // Current promises already contribute output coverage. Their inputs
        // cannot also fund a new successor during the same finite calculation.
        retainedOrder.ifPresent(order -> order.materials().forEach((kind, count) ->
                materials.computeIfPresent(kind, (ignored, held) -> Math.max(0, held - count))));
        station.machine().operation().filter(operation -> !operation.transformed() && operation.materialsPresent(input.stock().resources())).flatMap(operation -> operation.inputCustody().materials())
                .ifPresent(bound -> bound.lots().forEach((lot, count) -> {
                    String kind = input.stock().resources().lots().get(lot).itemKind();
                    materials.computeIfPresent(kind, (ignored, held) -> Math.max(0, held - count));
                }));
        var fuel = heatPort(station);
        long heat = station.machine().burnRemaining(input.tick()), committedHeat = 0;
        var running = station.machine().operation().filter(operation -> !operation.transformed());
        // Forecast completion and successors share the actual unlit fuel and
        // decaying combustion once. The explicit completion books remaining
        // time/heat; pre-subtracting them here would charge them twice.
        if (!physicalProjection && running.isPresent()) {
            var current = running.orElseThrow();
            boolean available = current.materialsPresent(input.stock().resources()) && StationSupplyPlanning.provisioningSpeed(input.rules(),
                    input.rules().production().require(current.recipeId()), input.workers()) > 0;
            if (current.inputCustody() instanceof ProductionOperation.RepairInput repair)
                available &= input.equipment().stream().anyMatch(state -> state.currentItem().filter(repair.target()::equals).isPresent());
            if (!available) pendingAssessments.add("COMPLETION_INPUT_OR_WORKER_UNAVAILABLE:" + current.id().value().value());
            return new ProductionChainAllocation.ProcessStock(station.station().id().value(), materials, fuel, heat, available ? input.window().ticks() : 0);
        }
        if (running.isPresent()) {
            var recipe = input.rules().production().require(running.orElseThrow().recipeId());
            int speed = StationSupplyPlanning.provisioningSpeed(input.rules(), recipe, input.workers());
            if (speed > 0) committedHeat = ProductionFuelPolicy.remainingBurnTicks(input.rules().workCatalog(), recipe, station.machine(), speed, input.tick());
        }
        if (retainedOrder.isPresent()) {
            var order = retainedOrder.orElseThrow(); var recipe = input.rules().production().require(order.recipe());
            int speed = StationSupplyPlanning.provisioningSpeed(input.rules(), recipe, input.workers());
            if (recipe.requiresCombustion() && speed > 0) committedHeat = Math.addExact(committedHeat,
                    Math.multiplyExact(order.batches(), ProductionFuelPolicy.batchBurnTicks(input.rules().workCatalog(), recipe, speed)));
        }
        for (var definition : input.rules().production().fuels()) {
            if (heat >= committedHeat) break;
            long reserved = Math.min(fuel.getOrDefault(definition.itemKind(), 0L), Math.ceilDiv(committedHeat - heat, definition.burnTicks()));
            if (reserved > 0) { fuel.merge(definition.itemKind(), -reserved, Math::addExact); heat = Math.addExact(heat, Math.multiplyExact(reserved, definition.burnTicks())); }
        }
        long occupied = 0;
        var operation = station.machine().operation();
        if (running.isPresent()) {
            var current = running.orElseThrow(); var recipe = input.rules().production().require(current.recipeId());
            long required = Math.multiplyExact(Math.multiplyExact(input.rules().workCatalog().require(recipe.product().itemKind(), WorkOperation.PRODUCE).workUnits(),
                    Math.ceilDiv(current.outputQuantity(), recipe.product().quantity())), 1000L);
            long remaining = current.progress().map(progress -> progress.requiredMilliWork() - progress.completedAt(input.tick())).orElse(required);
            occupied = processingTicks(recipe, remaining);
        }
        if (retainedOrder.filter(order -> operation.filter(current -> current.outputId().equals(order.output())).isEmpty()).isPresent()) {
            var order = retainedOrder.orElseThrow(); var recipe = input.rules().production().require(order.recipe());
            long required = Math.multiplyExact(Math.multiplyExact(input.rules().workCatalog().require(recipe.product().itemKind(), WorkOperation.PRODUCE).workUnits(), order.batches()), 1000L);
            occupied = Math.addExact(occupied, processingTicks(recipe, required));
        }
        // Machine calendars are wall-clock bounds. The distinct labour pool
        // retains its scheduled work budget; finishing a batch may cross WORK.
        return new ProductionChainAllocation.ProcessStock(station.station().id().value(), materials, fuel,
                Math.max(0, heat - committedHeat), Math.max(0, input.window().ticks() - occupied));
    }
    private long processingTicks(ProductionRecipe recipe, long milliWork) {
        int speed = StationSupplyPlanning.provisioningSpeed(input.rules(), recipe, input.workers());
        return speed == 0 ? input.window().ticks() : Math.ceilDiv(milliWork, speed);
    }
    private Map<String, Long> present() {
        var result = new TreeMap<String, Long>(); input.rules().goodsTrade().supplyPlanning().commodities().keySet().forEach(kind -> result.put(kind, (long) available.getOrDefault(kind, 0)));
        return result;
    }
    private void collectCoverage() {
        var livingActors = input.workers().stream().map(ResidentProfile::id).collect(java.util.stream.Collectors.toSet());
        var coverage = ProductionEquipmentCoverage.read(input.rules(), input.home(), input.equipment(),
                input.stations(), input.stock(), physicalCompletions.values(), livingActors);
        coverage.projected().forEach(unit -> equipment.put(unit.id(), unit));
        actualEquipment = coverage.physical();
        var stored = OwnedStockAvailability.supplyCustodies(input.home(), input.stores());
        for (var account : input.stock().resources().accounts().values()) {
            if (timed.accounts().contains(account.id()) || input.commitments().earmarkedAccounts().contains(account.id())) continue;
            if (account.custody() instanceof ResourceCustody.Actor carrier && !livingActors.contains(carrier.actorId())) continue;
            if (!(account.custody() instanceof ResourceCustody.Actor) && !(account.custody() instanceof ResourceCustody.Container container
                    && container.section().equals(ContainerSectionId.OUTPUT) && !stored.contains(container))) continue;
            var kinds = account.lotQuantities().keySet().stream().map(id -> input.stock().resources().lots().get(id).itemKind()).collect(java.util.stream.Collectors.toSet());
            for (var kind : kinds) incoming.merge(kind, (long) input.stock().resources().unclaimedQuantity(account.id(), input.home(), kind), Math::addExact);
        }
        var operations = new LinkedHashMap<ProductionOperation.Id, ProductionOperation>();
        input.activities().people().values().stream().flatMap(person -> person.production().stream())
                .filter(job -> job.stage() != SettlementActivityState.Stage.CLEARING && job.stage() != SettlementActivityState.Stage.RELEASING)
                .flatMap(job -> job.processing().stream()).forEach(operation -> operations.put(operation.id(), operation));
        input.stations().stream().flatMap(station -> station.machine().operation().stream()).forEach(operation -> operations.put(operation.id(), operation));
        var promisedOutputs = new HashSet<SubjectId>();
        for (var station : input.stations()) effectiveOrder(station).ifPresent(order -> {
            var recipe = input.rules().production().require(order.recipe());
            if (recipe.outcome() instanceof ProductionRecipeOutcome.Individual || recipe.outcome() instanceof ProductionRecipeOutcome.Repair) return;
            if (physicalProjection && promisedOutputs.add(order.output()) && input.stock().allocations().retains(station.owner(), order.output())) {
                // Retain the order and its undelivered input needs separately.
                // Only physically supplied recipes cover the output forecast;
                // a second copy of the order from the worker adds no coverage.
                int speed = StationSupplyPlanning.provisioningSpeed(input.rules(), recipe, input.workers());
                int supplied = speed == 0 ? 0 : StationSupplyPlanning.suppliedBatch(input.rules().workCatalog(), input.rules().production(), station,
                        input.stock(), speed, input.tick(), List.of(), order).map(StationSupplyOrder.ReadyBatch::batches).orElse(0);
                var product = recipe.product();
                promised.merge(product.itemKind(), (long) Math.multiplyExact(product.quantity(), order.batches()), Math::addExact);
                if (supplied < order.batches()) unsecured.merge(product.itemKind(),
                        (long) Math.multiplyExact(product.quantity(), order.batches() - supplied), Math::addExact);
            }
        });
        for (var operation : operations.values()) {
            var recipe = input.rules().production().require(operation.recipeId());
            if (physicalProjection && recipe.outcome() instanceof ProductionRecipeOutcome.Fungible && !operation.transformed()
                    && physicalCompletions.values().stream().anyMatch(value -> value.operation().filter(operation.id()::equals).isPresent())
                    && promisedOutputs.add(operation.outputId())) promised.merge(recipe.product().itemKind(), (long) operation.outputQuantity(), Math::addExact);
        }
    }
    private SupplyPlanner.Process process(ProductionRecipe recipe, Map<String, Integer> materials) { return process(recipe, materials, Set.of()); }
    private SupplyPlanner.Process process(ProductionRecipe recipe, Map<String, Integer> materials, Set<String> reachable) {
        var work = input.rules().workCatalog().require(recipe.product().itemKind(), WorkOperation.PRODUCE);
        boolean automatic = recipe.processingMode() == ProductionRecipe.ProcessingMode.AUTOMATIC;
        long duration = processingTicks(recipe, Math.multiplyExact(work.workUnits(), 1000L)); var labour = new TreeMap<String, Long>();
        if (!automatic) {
            Long workBudget = null;
            for (var worker : input.workers()) if (worker.capability(HumanCapability.INDUSTRY) > 0) {
                if (workBudget == null) {
                    var schedule = SettlementDailySchedule.from(input.rules().residentLife());
                    workBudget = timed.haul().isPresent() ? LabourCalendar.flexibleBudget(schedule, input.window().ticks())
                            : input.window().workTicks(schedule);
                }
                labour.put(worker.id().value(), workBudget);
            }
        }
        var fuels = new TreeMap<String, Long>();
        if (recipe.requiresCombustion()) fuelsFor(recipe).forEach(fuel -> fuels.put(fuel.itemKind(), fuel.burnTicks()));
        if (fuels.keySet().stream().anyMatch(reachable::contains)) fuels.keySet().removeIf(kind -> !reachable.contains(kind));
        int maximum = Math.toIntExact(Math.max(1, Math.ceilDiv(input.rules().goodsTrade().supplyPlanning().maximumOrderItems(), recipe.product().quantity())));
        return new SupplyPlanner.Process(recipe.id().value(), recipe.product().itemKind(), recipe.product().quantity(), materials,
                ProductionFuelPolicy.batchBurnTicks(input.rules().workCatalog(), recipe,
                        StationSupplyPlanning.provisioningSpeed(input.rules(), recipe, input.workers())),
                fuels, heat(recipe), duration, duration, maximum,
                automatic ? 0 : duration, labour);
    }
    private record RepairService(Request request, FiniteProductionService service, Optional<CompletionBinding> completion) {
        RepairService(Request request, FiniteProductionService service) { this(request, service, Optional.empty()); }
    }
    private List<RepairService> repairContinuations() {
        if (physicalProjection) return List.of();
        var result = new ArrayList<RepairService>();
        for (var station : input.stations()) {
            var preparation = effectiveOrder(station)
                    .filter(order -> order.maintenance().isPresent());
            var operation = station.machine().operation().filter(value -> !value.transformed()
                    && value.inputCustody() instanceof ProductionOperation.RepairInput
                    && value.materialsPresent(input.stock().resources()));
            if (preparation.isEmpty() && operation.isEmpty()) continue;
            var recipe = input.rules().production().require(preparation.map(StationSupplyOrder::recipe)
                    .orElseGet(() -> operation.orElseThrow().recipeId()));
            if (StationSupplyPlanning.provisioningSpeed(input.rules(), recipe, input.workers()) == 0) {
                pendingAssessments.add("COMPLETION_WORKER_UNAVAILABLE:" + station.owner().subject().value());
                continue;
            }
            var target = preparation.flatMap(StationSupplyOrder::maintenance)
                    .orElseGet(() -> operation.orElseThrow().inputCustody().maintenanceTarget().orElseThrow());
            if (operation.isPresent() && input.equipment().stream().noneMatch(state -> state.currentItem().filter(target::equals).isPresent())) continue;
            if (input.equipment().stream().flatMap(state -> state.currentItem().stream()).noneMatch(item -> item.id().equals(target.id())
                    && item.itemKind().equals(target.itemKind()) && item.condition().equals(target.condition()))) continue;
            var request = new Request(recipe, 1, false, Optional.of(target));
            String key = repairServiceProduct(request, true);
            String id = key + "@" + station.station().id().value();
            var materials = preparation.map(order -> recipe.allocate(order.materials(), 1).orElseThrow().quantities()).orElse(Map.of());
            var base = process(recipe, materials);
            long remaining = operation.map(value -> value.progress().map(progress -> progress.requiredMilliWork() - progress.completedAt(input.tick()))
                    .orElse(Math.multiplyExact(input.rules().workCatalog().require(recipe.product().itemKind(), WorkOperation.PRODUCE).workUnits(), 1000L)))
                    .orElse(-1L);
            long duration = remaining < 0 ? base.operationTicks() : Math.max(1, processingTicks(recipe, remaining));
            long burn = operation.isEmpty() ? base.burnTicksPerBatch() : recipe.requiresCombustion()
                    ? ProductionFuelPolicy.remainingBurnTicks(input.rules().workCatalog(), recipe, station.machine(),
                        StationSupplyPlanning.provisioningSpeed(input.rules(), recipe, input.workers()), input.tick()) : 0;
            boolean labour = remaining != 0 && base.labourTicksPerOperation() > 0;
            var process = repairProcess(request, true, station.station().id(), base, burn, duration, duration, labour ? duration : 0);
            var binding = new CompletionBinding(station, preparation, operation);
            var local = localStock(station);
            if (operation.isPresent()) local = new ProductionChainAllocation.ProcessStock(local.scope(), local.inputs(), local.fuels(),
                    local.heat(), local.operatingTicks(), Set.of(id));
            result.add(new RepairService(request, new FiniteProductionService(key, List.of(process), Map.of(id, local), input.window().ticks()), Optional.of(binding)));
        }
        return List.copyOf(result);
    }
    private RepairService repairService(Request request, SupplyPlanner.Process template, long deadline,
            List<ProductionStationOwnerState> eligible, Map<SubjectId, ProductionChainAllocation.ProcessStock> stationStocks) {
        String key = repairServiceProduct(request, false);
        var alternatives = new ArrayList<SupplyPlanner.Process>();
        var workplaces = new TreeMap<String, ProductionChainAllocation.ProcessStock>();
        for (var station : eligible) {
            String id = key + "@" + station.station().id().value();
            alternatives.add(repairProcess(request, false, station.station().id(), template, template.burnTicksPerBatch(),
                    template.firstOutputDelayTicks(), template.operationTicks(), template.labourTicksPerOperation()));
            workplaces.put(id, stationStocks.computeIfAbsent(station.station().id(), ignored -> localStock(station)));
        }
        return new RepairService(request, new FiniteProductionService(key, alternatives, workplaces, deadline));
    }
    /** Both new work and retained completions consume the same one-item repair service. */
    private static SupplyPlanner.Process repairProcess(Request request, boolean completion, SubjectId station,
            SupplyPlanner.Process template, long burn, long firstOutput, long duration, long labour) {
        String key = repairServiceProduct(request, completion);
        return new SupplyPlanner.Process(key + "@" + station.value(), key, 1, template.inputs(), burn, template.fuels(), 0,
                firstOutput, duration, 1, labour, labour == 0 ? Map.of() : template.labourCapacity(), 1, List.of(),
                Optional.of(new FiniteProductionCapacity(Map.of("repair-target:" + request.maintenance().orElseThrow().id().value(), 1L),
                        List.of(new FiniteProductionCapacity.Limit(1, 1)))
                        .timed(EquipmentTimeline.Use.repair(request.maintenance().orElseThrow().id().value(), repairTerms(request)))));
    }
    private static EquipmentTimeline.ServiceTerms repairTerms(Request request) {
        var target = request.maintenance().orElseThrow();
        // Different slots at one warehouse have the same approach, while
        // separate containers and an issued tool have distinct transport facts.
        String location = target.custody() instanceof InventoryCustody.ContainerSlot slot
                ? slot.containerId().value() : target.custody().toString();
        return new EquipmentTimeline.ServiceTerms(request.recipe().id().value(), target.itemKind(),
                target.economicOwnerId().value(), location, target.condition().damage(), target.condition().maximumDamage());
    }
    private static String repairServiceProduct(Request request, boolean completion) {
        var target = request.maintenance().orElseThrow();
        return (completion ? "service:repair-completion:" : "service:repair:") + target.id().value() + "/" + target.condition() + "/" + request.recipe().id().value();
    }
    private long heat(ProductionRecipe recipe) {
        if (!recipe.requiresCombustion()) return 0;
        return input.stations().stream().filter(station -> input.rules().production().supports(station.station(), recipe)).mapToLong(station -> {
            long heat = station.machine().burnRemaining(input.tick());
            var fuel = ContainerResourceAccounts.id(station.station().custody(ActorContainerItemOrder.StationPort.FUEL));
            if (input.stock().resources().accounts().containsKey(fuel)) for (var kind : input.rules().production().fuels())
                heat = Math.addExact(heat, Math.multiplyExact(kind.burnTicks(), input.stock().resources().unclaimedQuantity(fuel, input.home(), kind.itemKind())));
            return heat;
        }).max().orElse(0);
    }
    public static Result calculate(Input input) { return calculate(input, SourcingMarket.none(), Map.of()); }
    public static Result calculate(Input input, SourcingMarket market, Map<String, Long> incoming) {
        return calculate(input, market, incoming, TimedSupply.EMPTY);
    }
    public static Result calculate(Input input, SourcingMarket market, Map<String, Long> incoming, TimedSupply timed) {
        return calculate(input, market, incoming, timed, List.of());
    }
    public static Result calculate(Input input, SourcingMarket market, Map<String, Long> incoming, TimedSupply timed,
            List<TradeMarketPricing.ProspectiveExport> exports) {
        return new OwnedProductionDemand(input, Objects.requireNonNull(market), Map.copyOf(incoming), timed, exports, OptionalLong.empty()).calculate();
    }
    public static Result calculatePortfolio(Input input, SourcingMarket market, Map<String, Long> incoming, TimedSupply timed,
            List<TradeMarketPricing.ProspectiveExport> exports, long fundedReceivables) {
        return new OwnedProductionDemand(input, market, Map.copyOf(incoming), timed, exports,
                OptionalLong.of(fundedReceivables)).calculate();
    }
    /** Mutually exclusive sale alternatives before household allocation. A
     * complete exchange trial must still prove both food prefixes and loading.
     * Existing stock and additional output enter this one finite lot once. */
    public static List<EconomicExportPlanning.SourceSale> exchangeSales(Input input, Map<String, Long> incoming, TimedSupply timed,
            List<TradeMarketPricing.ProspectiveExport> quotes, long labour) {
        var demand = new OwnedProductionDemand(input, SourcingMarket.none(), incoming, timed, List.of(), OptionalLong.empty());
        var scoped = demand.allocation(demand.processes);
        var base = scoped.planner().excludingLabour(input.commitments().absences()).withArrivals(timed.arrivals());
        var result = new ArrayList<EconomicExportPlanning.SourceSale>();
        for (var quote : quotes) {
            var lane = quote.lane(); long deadline = Math.min(input.window().ticks(), quote.productionWindow(input.tick()));
            deadline = Math.min(deadline, lane.expires() - input.tick() - 1);
            int wanted = quote.affordable(labour);
            if (deadline < 0 || wanted == 0) continue;
            var ids = scoped.ids(demand.processes.stream().filter(p -> p.product().equals(lane.item()))
                    .map(SupplyPlanner.Process::id).collect(java.util.stream.Collectors.toSet()));
            var lot = base.allocate(lane.item(), wanted, deadline, ids);
            int quantity = Math.toIntExact(lot.quantity());
            if (quantity == 0 || !quote.supports(quantity, labour)) continue;
            long release = base.sourceReleaseTick(lane.item(), lot, deadline);
            result.add(new EconomicExportPlanning.SourceSale(quote, quantity, Math.addExact(input.tick(), Math.addExact(release, lane.deliveryTicks()))));
        }
        return List.copyOf(result);
    }

    public static Result calculateDomestic(Input input, SourcingMarket market, Map<String, Long> incoming, TimedSupply timed) {
        return calculateDomestic(input, market, incoming, timed, List.of());
    }
    public static Result calculateDomestic(Input input, SourcingMarket market, Map<String, Long> incoming, TimedSupply timed,
            List<TradeMarketPricing.ProspectiveExport> exports) {
        return new OwnedProductionDemand(input, market, Map.copyOf(incoming), timed,
                exports, OptionalLong.empty(), Purpose.DOMESTIC).calculate();
    }
    /** Physical comparison advice, not an executable production decision.
     * Mandatory loads, attainable near-term meals and equipment remain backed;
     * free household roots are left to the shared portfolio objective. The
     * consumer must project the common solver's witness before adoption. */
    public static Result prepareComparison(Input input, SourcingMarket market, Map<String, Long> incoming, TimedSupply timed) {
        return new OwnedProductionDemand(input, market, Map.copyOf(incoming), timed,
                List.of(), OptionalLong.empty(), Purpose.DOMESTIC).calculate(true);
    }
    /** Re-net the selected branch against current stock and commitments. This
     * performs no optimization and makes no claim about future dated capacity.
     * Only the stock owner can admit the resulting nearest physical steps. */
    public static Execution projectExecution(Input input, Result proposal, Map<String, Long> incoming, TimedSupply timed) {
        return projectExecution(input, proposal, incoming, timed, ProductionExecutionProgramme.limits(proposal));
    }
    public static Execution projectExecution(Input input, Result proposal, Map<String, Long> incoming, TimedSupply timed,
            Map<String, Long> remainingBatches) {
        return new OwnedProductionDemand(input, SourcingMarket.none(), Map.copyOf(incoming),
                timed,
                List.of(), OptionalLong.empty(), Purpose.DOMESTIC, Optional.of(proposal.definition()
                        .orElseThrow(() -> new IllegalArgumentException("execution proposal lacks its compiled recipe definition")))).projectExecution(proposal, remainingBatches);
    }
    private Execution projectExecution(Result proposal, Map<String, Long> remainingBatches) {
        var roots = new TreeMap<>(proposal.targets());
        roots.putAll(input.consumableTargets());
        var coverage = new ProductionEquipmentCoverage(actualEquipment, List.copyOf(equipment.values()));
        var currentDeficits = EquipmentStockProjection.deficits(input.rules().tools(), coverage.projected(), proposal.equipmentNeeds());
        var repairs = new ArrayList<Request>();
        var repairWorkplaces = new ArrayList<ProductionWorkplace>();
        var repairAllowance = new HashMap<>(remainingBatches);
        for (var request : proposal.requests()) {
            var recipe = request.recipe();
            boolean needed = recipe.outcome() instanceof ProductionRecipeOutcome.Fungible || currentDeficits.stream()
                    .anyMatch(value -> value.demand().supports(input.rules().tools().require(recipe.product().itemKind())));
            if (recipe.outcome() instanceof ProductionRecipeOutcome.Individual) {
                long batches = currentDeficits.stream().filter(value -> value.demand().supports(input.rules().tools().require(recipe.product().itemKind()))
                        && useful(recipe, value.demand()) > 0).mapToLong(value -> Math.max(value.missingUnits(), Math.ceilDiv(value.missingWear(), useful(recipe, value.demand())))).sum();
                if (batches == 0) roots.remove(recipe.product().itemKind());
                else roots.computeIfPresent(recipe.product().itemKind(), (ignored, quantity) -> Math.min(quantity, batches));
            }
            if (request.maintenance().isPresent()) {
                var target = request.maintenance().orElseThrow();
                boolean current = input.equipment().stream().flatMap(value -> value.currentItem().stream())
                        .anyMatch(item -> item.id().equals(target.id()) && item.condition().equals(target.condition()));
                var selectedRepair = proposal.workplaces().stream().filter(value -> value.recipe().equals(recipe.id().value())
                        && value.maintenanceTarget().filter(target.id()::equals).isPresent()).findFirst();
                if (needed && current && selectedRepair.isPresent() && repairAllowance.getOrDefault(recipe.id().value(), 0L) > 0) {
                    repairs.add(request); repairAllowance.merge(recipe.id().value(), -1L, Math::addExact);
                    repairWorkplaces.add(selectedRepair.orElseThrow().withoutDates(1));
                } else selectedRepair.ifPresent(value -> value.materials().forEach((item, count) ->
                        roots.computeIfPresent(item, (ignored, quantity) -> Math.max(0, quantity - count))));
            }
        }
        // A still-valid selected sale is a requirement, not spendable income.
        proposal.exportOrders().stream().filter(sale -> sale.order().lane().expires() > input.tick())
                .forEach(sale -> roots.merge(sale.order().lane().item(), (long) sale.quantity(), Math::addExact));
        retainHouseholdMinima(roots);
        var targets = new TreeMap<>(roots);
        var selected = proposal.chain().stream().collect(java.util.stream.Collectors.toMap(ProductionChainAllocation.PlannedProcess::process, value -> value));
        var scoped = allocation(processes.stream().filter(process -> selected.containsKey(process.id())).toList());
        var continuing = new HashSet<SubjectId>();
        var completionFuels = new HashMap<SubjectId, Map<String, Long>>();
        var currentCompletions = new ArrayList<ProductionCompletion>();
        var obligations = completionDependencies(proposal, continuing, completionFuels, currentCompletions);
        var facts = finishingReplenishment(stockFacts(targets), proposal.chain());
        var limits = new TreeMap<String, SupplyPlanner.ProcessLimit>();
        scoped.recipes().forEach((alias, original) -> limits.put(alias, new SupplyPlanner.ProcessLimit(original,
                Math.min(selected.get(original).batches(), remainingBatches.getOrDefault(original, 0L)), selected.get(original).fuels().keySet())));
        var assessment = new SupplyPlanner(scoped.local()).reconcileScoped(facts, scoped.processes(), obligations,
                proposal.supply(), scoped.market(SourcingMarket.none()).processUnitCosts(), scoped.local(), targets, unsecured, limits, proposal.sourcingSelections());
        var plan = scoped.publicPlan(assessment.plan());
        // The current pass owns both quantities and resource choices. Scaling
        // the old mix could publish planks after reconciliation selected coal
        // and removed the plank producer. Ceilings were applied before commit,
        // including the shared total across station variants of one recipe.
        var chain = scoped.recipes(assessment.processes());
        var counts = new HashMap<String, Long>(); chain.forEach(process -> counts.put(process.process(), process.batches()));
        var requests = new ArrayList<>(repairs);
        for (var request : proposal.requests()) if (request.maintenance().isEmpty()) {
            long count = Math.min(request.batches(), counts.getOrDefault(request.recipe().id().value(), 0L));
            if (count > 0) requests.add(new Request(request.recipe(), count, input.stations().stream().anyMatch(station ->
                    ready(input.rules(), input.stock(), input.stores(), station, request.recipe(), 1000, input.tick()))));
        }
        var raw = new TreeMap<String, Long>();
        plan.demands().forEach((item, need) -> {
            if (recipes.stream().anyMatch(recipe -> recipe.product().itemKind().equals(item))) return;
            long missing = Math.max(Math.max(0, need.purchase() - plan.preferredPurchaseQuantities().getOrDefault(item, 0L)),
                    Math.addExact(need.production(), need.recoveryProduction()));
            if (missing > 0) raw.put(item, missing);
        });
        // A chain without any source is not chosen for execution, and its raw need left with it: no field was laid for
        // a crop nobody could yet grow. Whoever opens sources has to see that need.
        if (input.rules().goodsTrade().supplyPlanning().plansAhead()) proposal.rawShortfalls().forEach((item, missing) -> {
            if (processes.stream().noneMatch(process -> process.product().equals(item))) raw.merge(item, missing, Math::max);
        });
        var pending = new TreeSet<>(proposal.pendingAssessments()); pending.add("EXECUTION_REPROJECTED");
        var workplaces = new ArrayList<>(scoped.workplaces(assessment.processes(), proposal.workplaces()));
        workplaces.addAll(repairWorkplaces);
        return new Execution(new Result(requests, raw, proposal.blocked(), currentDeficits, plan, proposal.valuation(), chain, roots,
                proposal.capacityRestoration(), proposal.consumptions(), proposal.sourcingSelections(), IndependentFoodSupply.EMPTY,
                Map.of(), proposal.definition().flatMap(Definition::exchange).isPresent() ? proposal.exportOrders() : List.of(), Optional.empty(), workplaces, pending, proposal.equipmentNeeds(), proposal.definition().map(old -> new
                    Definition(input.sources(), input.sourceExpenses(),
                        processes, costs, input.window(), input.commitments(), old.transport(), old.exchange(), old.sourceRequests(), currentCompletions, old.observedProduction(), ProgrammeStage.EXECUTION, labourCalendar(),
                            old.materialProgramme()))), continuing, completionFuels, ProductionMaterialContinuation.assess(input, proposal, remainingBatches, physicalCompletions));
    }
    /** Missing inputs of admitted work use the existing supply dependency path.
     * Port contents stay local; neither an output promise nor its ingredients
     * are duplicated as another production request. */
    private Optional<ProductionCompletion> currentCompletion(Definition definition, ProductionStationOwnerState station) {
        var selectedCompletion = definition.completions().stream().flatMap(value -> value.current(station, input.stock()).stream()).findFirst();
        if (selectedCompletion.isPresent()) return selectedCompletion;
        // A previous handoff of this search may already have launched a
        // preparation. Keep the stock owner's selected fuel as the preferred
        // input. A generic tie between burnable items can otherwise spend an
        // unrelated station's boards. Provision still checks actual supply.
        var candidate = StationSupplyPlanning.promisedOrder(station, input.stock())
                .filter(value -> !definition.observedProduction().contains(value.output()))
                .filter(value -> input.stock().allocations().retains(station.owner(), value.output()));
        if (candidate.isPresent()) {
            var value = candidate.orElseThrow(); var recipe = input.rules().production().require(value.recipe());
            int limit = input.stock().allocations().plan().flatMap(plan -> plan.operationAdmission(value))
                    .map(SettlementProductionPlan.Allocation::operationBatches).orElse(value.batches());
            var fuel = input.stock().allocations().fuelQuantities(station.owner());
            selectedCompletion = Optional.of(new ProductionCompletion(station.owner(), value.recipe(), value.output(), Optional.of(value), Optional.empty(),
                    Math.multiplyExact(limit, recipe.product().quantity()), limit, fuel));
        }
        return selectedCompletion;
    }
    /** The same effective prefix feeds coverage, local reservations and physical
     * continuation. An old declined preparation is not incoming stock. */
    private Optional<StationSupplyOrder> effectiveOrder(ProductionStationOwnerState station) {
        if (!physicalProjection) return StationSupplyPlanning.promisedOrder(station, input.stock())
                // The stock receipt can precede station cleanup. Never capture
                // a known superseded preparation as a new forecast debit.
                .filter(order -> !input.stock().allocations().currentIntent(order.intent()).equals(Optional.of(false)));
        return Optional.ofNullable(physicalCompletions.get(station.owner())).filter(value -> value.preparation().isPresent())
                .map(value -> {
                    var order = value.preparation().orElseThrow();
                    var materials = input.rules().production().require(order.recipe()).allocate(order.materials(), value.nextBatches()).orElseThrow().quantities();
                    return new StationSupplyOrder(order.producer(), order.sequence(), order.recipe(), value.nextBatches(), materials, order.maintenance(), order.output());
                });
    }
    private List<SupplyPlanner.Dependency> completionDependencies(Result proposal, Set<SubjectId> continuing,
            Map<SubjectId, Map<String, Long>> completionFuels, List<ProductionCompletion> currentCompletions) {
        record Heating(SubjectId step, ProductionRecipe recipe, long heat) { String product() { return recipe.product().itemKind(); } }
        var result = new ArrayList<SupplyPlanner.Dependency>();
        var heldFuel = new HashMap<String, Long>();
        var completionByStation = physicalCompletions;
        available.forEach((item, quantity) -> heldFuel.put(item, (long) quantity));
        // An admitted ingredient is unavailable as another order's combustible.
        for (var station : input.stations()) {
            var materials = port(station, ActorContainerItemOrder.StationPort.INPUT);
            effectiveOrder(station)
                    .ifPresent(order -> order.materials().forEach((item, count) ->
                            heldFuel.computeIfPresent(item, (ignored, held) -> Math.max(0,
                                    held - Math.max(0, count - materials.getOrDefault(item, 0L))))));
        }
        var feedstock = selectedFuelFeedstock(proposal, heldFuel);
        for (var station : input.stations().stream().sorted(Comparator.comparing(value -> value.station().id())).toList()) {
            var heating = new ArrayList<Heating>();
            var operation = station.machine().operation().filter(value -> !value.transformed())
                    .filter(value -> Optional.ofNullable(completionByStation.get(station.owner())).flatMap(ProductionCompletion::operation).filter(value.id()::equals).isPresent());
            operation.ifPresent(value -> {
                var recipe = input.rules().production().require(value.recipeId());
                int speed = StationSupplyPlanning.provisioningSpeed(input.rules(), recipe, input.workers());
                if (recipe.requiresCombustion() && speed > 0) heating.add(new Heating(value.outputId(), recipe,
                        ProductionFuelPolicy.remainingBurnTicks(input.rules().workCatalog(), recipe, station.machine(), speed, input.tick())));
            });
            var selectedCompletion = Optional.ofNullable(completionByStation.get(station.owner()));
            selectedCompletion.ifPresent(currentCompletions::add);
            var selectedHere = selectedCompletion;
            var order = StationSupplyPlanning.promisedOrder(station, input.stock())
                    .filter(value -> input.stock().allocations().retains(station.owner(), value.output()))
                    .filter(value -> selectedHere.filter(selected -> selected.preparation().filter(value::equals).isPresent()).isPresent());
            order.ifPresent(value -> {
                var recipe = input.rules().production().require(value.recipe());
                var materials = port(station, ActorContainerItemOrder.StationPort.INPUT);
                var selected = selectedHere.orElseThrow();
                continuing.add(value.output());
                var required = recipe.allocate(value.materials(), selected.nextBatches()).orElseThrow().quantities();
                required.forEach((item, count) -> {
                    long missing = Math.max(0, count - materials.getOrDefault(item, 0L));
                    if (missing > 0) result.add(new SupplyPlanner.Dependency(recipe.product().itemKind(), item, missing, SupplyPlanner.Reason.PRODUCTION_INPUT));
                });
                int speed = StationSupplyPlanning.provisioningSpeed(input.rules(), recipe, input.workers());
                if (recipe.requiresCombustion() && speed > 0) heating.add(new Heating(value.output(), recipe,
                        Math.multiplyExact(selected.nextBatches(), ProductionFuelPolicy.batchBurnTicks(input.rules().workCatalog(), recipe, speed))));
            });
            var fuel = heatPort(station);
            long localHeat = StationSupplyPlanning.heatAtPort(input.rules().production(), station, input.stock(), input.tick());
            for (var need : heating) {
                long heat = Math.max(0, need.heat() - localHeat);
                localHeat = Math.max(0, localHeat - need.heat());
                if (heat == 0) continue;
                var fuels = new TreeMap<String, Long>();
                fuelsFor(need.recipe()).forEach(value -> fuels.put(value.itemKind(), value.burnTicks()));
                var selectedFuels = new TreeMap<String, Long>();
                var completion = selectedHere.filter(value -> value.output().equals(need.step()));
                completion.stream().flatMap(value -> value.fuels().keySet().stream()).filter(fuels::containsKey)
                        .forEach(item -> selectedFuels.put(item, fuels.get(item)));
                if (completion.isEmpty()) proposal.chain().stream().filter(value -> value.product().equals(need.product()))
                        .flatMap(value -> value.fuels().keySet().stream()).filter(fuels::containsKey)
                        .forEach(item -> selectedFuels.put(item, fuels.get(item)));
                var selected = FuelRequirement.select(heat, selectedFuels.isEmpty() ? fuels : selectedFuels,
                        item -> Math.addExact(heldFuel.getOrDefault(item, 0L), incoming.getOrDefault(item, 0L)));
                var provision = FuelRequirement.provision(heat, fuels, selected.item(), item ->
                        Math.max(0, heldFuel.getOrDefault(item, 0L) - (item.equals(selected.item()) ? 0 : feedstock.getOrDefault(item, 0L))));
                var quantities = new TreeMap<>(provision.quantities());
                quantities.forEach((item, count) -> {
                    result.add(new SupplyPlanner.Dependency(need.product(), item, count, SupplyPlanner.Reason.PRODUCTION_FUEL));
                    heldFuel.computeIfPresent(item, (ignored, held) -> Math.max(0, held - count));
                });
                // Physical allocation reads exactly this completion mix, rather
                // than the additional programme's potentially different fuel.
                fuel.forEach((item, count) -> quantities.merge(item, count, Math::addExact));
                completionFuels.put(need.step(), quantities);
            }
        }
        return List.copyOf(result);
    }

    /** Temporary substitution may spend held fuel, but must not destroy the
     * available input of the selected, still timely fuel producer for this
     * very completion. No protection is inferred for an unknown producer,
     * an unbacked future input, or an already admitted ingredient. */
    private Map<String, Long> selectedFuelFeedstock(Result proposal, Map<String, Long> held) {
        var programme = proposal.definition().flatMap(Definition::materialProgramme).orElse(null);
        if (programme == null || timed.haul().isEmpty() || programme.capturedAtTick() > input.tick()) return Map.of();
        var witness = programme.witness();
        var progress = input.stock().allocations().materialProgress();
        if (progress.programme().filter(programme::equals).isPresent() && !progress.complete()) return Map.of();
        var fulfilled = progress.programme().filter(programme::equals).isPresent() ? progress.fulfilled() : Map.<String, Long>of();
        var completionFuels = new HashMap<String, String>();
        for (var station : input.stations()) {
            var completion = physicalCompletions.get(station.owner());
            if (completion == null || completion.fuels().isEmpty()) continue;
            var recipe = input.rules().production().require(completion.recipe());
            var policy = input.rules().goodsTrade().supplyPlanning().commodities().get(recipe.product().itemKind());
            int speed = StationSupplyPlanning.provisioningSpeed(input.rules(), recipe, input.workers());
            if (!recipe.requiresCombustion() || policy == null || speed == 0) continue;
            long required = completion.operation().isPresent()
                    ? ProductionFuelPolicy.remainingBurnTicks(input.rules().workCatalog(), recipe, station.machine(), speed, input.tick())
                    : Math.multiplyExact(completion.nextBatches(), ProductionFuelPolicy.batchBurnTicks(input.rules().workCatalog(), recipe, speed));
            long missing = Math.max(0, required - StationSupplyPlanning.heatAtPort(input.rules().production(), station, input.stock(), input.tick()));
            if (missing == 0) continue;
            var fuels = new TreeMap<String, Long>();
            var selectedFuels = new TreeMap<String, Long>();
            for (var fuel : fuelsFor(recipe)) {
                fuels.put(fuel.itemKind(), fuel.burnTicks());
                if (completion.fuels().containsKey(fuel.itemKind())) selectedFuels.put(fuel.itemKind(), fuel.burnTicks());
            }
            if (selectedFuels.isEmpty()) continue;
            var selected = FuelRequirement.select(missing, selectedFuels,
                    item -> Math.addExact(held.getOrDefault(item, 0L), incoming.getOrDefault(item, 0L)));
            if (Math.multiplyExact(held.getOrDefault(selected.item(), 0L), fuels.get(selected.item())) >= missing
                    || fuels.keySet().stream().noneMatch(item -> !item.equals(selected.item()) && held.getOrDefault(item, 0L) > 0)) continue;
            long remainingTime = Math.min(input.window().ticks(), policy.leadTicks() - (input.tick() - programme.capturedAtTick()));
            for (var event : witness.events()) {
                if (event.releasedAt() <= remainingTime && fulfilled.getOrDefault(event.id(), 0L) < event.output()
                        && programme.producers().get(event.id()) instanceof ProductionMaterialProgramme.Station binding
                        && binding.continuing().filter(value -> value.output().equals(completion.output())).isPresent())
                    completionFuels.put(event.id(), selected.item());
            }
        }
        if (completionFuels.isEmpty()) return Map.of();
        var upstream = new HashSet<String>();
        for (var flow : witness.transfers()) {
            var need = witness.requirements().get(flow.consumer());
            var supply = witness.supplies().get(flow.source());
            if (need.use() == ProductionMaterialWitness.Use.FUEL
                    && need.event().map(completionFuels::get).filter(need.item()::equals).isPresent())
                supply.event().ifPresent(upstream::add);
        }
        if (upstream.isEmpty()) return Map.of();
        var notBacked = new HashSet<String>();
        for (var flow : witness.transfers()) {
            if (witness.supplies().get(flow.source()).origin() != ProductionMaterialWitness.Origin.STOCK)
                witness.requirements().get(flow.consumer()).event().filter(upstream::contains).ifPresent(notBacked::add);
        }
        // Only a directly stock-backed producer is projected here. A further
        // speculative predecessor needs the full joint replan.
        upstream.removeAll(notBacked);
        var requirements = new HashMap<String, List<ProductionMaterialWitness.Requirement>>();
        for (var need : witness.requirements()) need.event().filter(upstream::contains)
                .ifPresent(event -> requirements.computeIfAbsent(event, ignored -> new ArrayList<>()).add(need));
        var reserved = new TreeMap<String, Long>();
        for (var event : witness.events()) {
            if (!upstream.contains(event.id()) || fulfilled.getOrDefault(event.id(), 0L) >= event.output()
                    || !(programme.producers().get(event.id()) instanceof ProductionMaterialProgramme.Station binding)) continue;
            var station = input.stations().stream().filter(value -> value.owner().subject().equals(binding.station())).findFirst().orElse(null);
            if (station == null || !StationSupplyPlanning.accepts(input.rules(), station) || effectiveOrder(station).isPresent()) continue;
            var recipe = input.rules().production().require(new ProductionRecipe.Id(binding.recipe()));
            if (StationSupplyPlanning.provisioningSpeed(input.rules(), recipe, input.workers()) == 0
                    && recipe.processingMode() != ProductionRecipe.ProcessingMode.AUTOMATIC) continue;
            long batches = event.batches() - fulfilled.getOrDefault(event.id(), 0L) / (event.output() / event.batches());
            var stock = new TreeMap<String, Long>();
            for (var need : requirements.getOrDefault(event.id(), List.of()))
                stock.merge(need.item(), Math.ceilDiv(Math.multiplyExact(need.quantity(), batches), event.batches()), Math::addExact);
            if (stock.entrySet().stream().allMatch(entry -> entry.getValue()
                    <= held.getOrDefault(entry.getKey(), 0L) - reserved.getOrDefault(entry.getKey(), 0L)))
                stock.forEach((item, quantity) -> reserved.merge(item, quantity, Math::addExact));
        }
        return Map.copyOf(reserved);
    }
    private Result calculate() {
        return calculate(false);
    }
    private Result calculate(boolean comparisonFrame) {
        var retainedRepairs = repairContinuations();
        var units = equipment.values().stream().sorted(Comparator.comparingInt((EquipmentStockProjection.Unit value) -> value.condition().remaining()).reversed()
                .thenComparing(EquipmentStockProjection.Unit::id)).toList();
        var deficits = EquipmentStockProjection.deficits(input.rules().tools(), units, input.equipmentNeeds());
        long capabilityCredit = input.equipmentNeeds().stream().mapToLong(EquipmentDemand::concurrentUnits).sum()
                - deficits.stream().mapToLong(EquipmentStockProjection.Deficit::missingUnits).sum();
        long continuityCredit = input.equipmentNeeds().stream().mapToLong(need -> EquipmentWearValuation.continuityWear(need, input.rules(), input.window().ticks())).sum()
                - deficits.stream().mapToLong(deficit -> Math.max(0, EquipmentWearValuation.continuityWear(deficit.demand(), input.rules(), input.window().ticks())
                        - (deficit.demand().plannedWear() - deficit.missingWear()))).sum();
        var physicalNeeds = input.equipmentNeeds().stream().filter(need -> !need.capacityConsumers().isEmpty()).toList();
        var restores = new HashMap<String, Set<String>>();
        for (var deficit : EquipmentStockProjection.deficits(input.rules().tools(), actualEquipment, physicalNeeds)) {
            input.rules().tools().definitions().values().stream().filter(deficit.demand()::supports).forEach(tool ->
                    restores.computeIfAbsent(tool.itemKind(), ignored -> new TreeSet<>()).addAll(deficit.demand().capacityConsumers()));
        }
        restores.replaceAll((item, consumers) -> Set.copyOf(consumers));
        var targets = new TreeMap<>(input.consumableTargets()); var blocked = new TreeMap<String, String>();
        var equipmentBounds = new TreeMap<String, Long>();
        var recovery = new TreeMap<String, List<EquipmentTimeline.Recovery>>();
        var datedSources = input.sources().stream().filter(source -> input.sourceWitnesses().containsKey(source.id()))
                .map(this::timedSource).toList();
        var equipmentDates = new TreeMap<String, Long>();
        var firstOutputs = new HashMap<String, Long>();
        for (var process : processes) firstOutputs.merge(process.product(), process.completionTicks(1), Math::min);
        var repairByKey = new TreeMap<String, RepairService>();
        var repairStationStocks = new HashMap<SubjectId, ProductionChainAllocation.ProcessStock>();
        for (var continuation : retainedRepairs) repairByKey.put(continuation.service().key(), continuation);
        var equipmentServices = new ArrayList<ProductionServiceDemand>();
        var admittedRecipes = processes.stream().map(SupplyPlanner.Process::id).collect(java.util.stream.Collectors.toSet());
        long labourValue = input.rules().goodsTrade().supplyPlanning().sourcing().orElseThrow().labourValuePerTick();
        for (var deficit : deficits) {
            var serviceOptions = new EquipmentServiceOptions(deficit, input.rules(), actualEquipment, input.window().ticks());
            var losses = EquipmentWearValuation.forecast(deficit,
                    datedSources.stream().filter(source -> usesEquipment(deficit.demand(), source)).toList(), input.window().ticks());
            var shortage = losses.first();
            for (var tool : input.rules().tools().definitions().values().stream().sorted(Comparator.comparing(ToolDefinition::itemKind)).toList()) {
                if (!deficit.demand().supports(tool)) continue;
                long usable = deficit.demand().usableWear(tool, tool.pristine());
                if (usable == 0) continue;
                boolean local = recipes.stream().anyMatch(recipe -> admittedRecipes.contains(recipe.id().value())
                        && recipe.outcome() instanceof ProductionRecipeOutcome.Individual && recipe.product().itemKind().equals(tool.itemKind()));
                if (!local && deficit.demand().acquisition() == EquipmentDemand.Acquisition.PRODUCE_LOCAL) continue;
                long quantity = Math.min(input.rules().goodsTrade().supplyPlanning().maximumOrderItems(),
                        Math.max(deficit.missingUnits(), Math.ceilDiv(deficit.missingWear(), usable)));
                if (local && input.rules().goodsTrade().supplyPlanning().renewsWornTools()) quantity -= wornTools(deficit.demand(), tool, available);
                if (quantity <= 0) continue;
                equipmentDates.merge(tool.itemKind(), EquipmentWearValuation.serviceDeadline(shortage, input.rules(),
                        tool.itemKind(), input.window().ticks(), firstOutputs.getOrDefault(tool.itemKind(), 0L)), Math::min);
                if (local) offerRecovery(recovery, deficit.demand(), tool, tool.itemKind(), usable, true);
                serviceOptions.add(tool.itemKind(), tool.itemKind(), quantity, usable, 1, EquipmentWearValuation.workPerWear(deficit.demand(), tool, labourValue));
            }
            var worthMending = worthMending(deficit);
            for (var recipe : repairRecipes) {
                var tool = input.rules().tools().require(recipe.product().itemKind());
                if (!deficit.demand().supports(tool)) continue;
                var compatibleStations = input.stations().stream().filter(station -> input.rules().production().supports(station.station(), recipe))
                        .sorted(Comparator.comparing(station -> station.station().id())).toList();
                SupplyPlanner.Process template = null;
                long deadline = 0;
                boolean readyNow = false;
                long workPerWear = EquipmentWearValuation.workPerWear(deficit.demand(), tool, labourValue);
                for (var state : input.equipment()) {
                    if (state.retired() || state.nativePending()) continue;
                    var item = state.item();
                    if (!item.economicOwnerId().equals(input.home()) || !item.itemKind().equals(tool.itemKind()) || item.condition().damage() == 0
                            || worthMending.filter(ids -> !ids.contains(item.id())).isPresent()
                            || !maintenanceCandidate(state, item, recipe, deficit.demand())) continue;
                    var eligible = compatibleStations.stream()
                            .filter(station -> maintenanceStationAvailable(input.equipment(), station.station(), item)).toList();
                    if (eligible.isEmpty()) continue;
                    long before = deficit.demand().usableWear(tool, item.condition());
                    long after = deficit.demand().usableWear(tool, ((ProductionRecipeOutcome.Repair) recipe.outcome()).repaired(item.condition()));
                    if (after <= before) continue;
                    if (template == null) {
                        // These facts are identical for every exact target of
                        // this recipe in this captured demand. Target custody,
                        // condition, eligibility and identity remain separate.
                        readyNow = compatibleStations.stream().anyMatch(station ->
                                ready(input.rules(), input.stock(), input.stores(), station, recipe, 1000, input.tick()));
                        var materials = recipe.allocate(available, 1).map(ProductionMaterialAllocation::quantities)
                                .orElseGet(() -> ProductionRecipeInputs.select(recipe, references::get));
                        template = process(recipe, materials);
                        deadline = EquipmentWearValuation.serviceDeadline(shortage, input.rules(), tool.itemKind(),
                                input.window().ticks(), template.completionTicks(1));
                    }
                    // An order at a station already is this repair there. Offered twice, one
                    // item fills a joint probe that needs several different ones.
                    var inputs = template.inputs();
                    var open = eligible.stream().filter(station -> retainedRepairs.stream().noneMatch(order ->
                            order.completion().orElseThrow().station().owner().equals(station.owner())
                                    && order.request().recipe().id().equals(recipe.id())
                                    && order.request().maintenance().orElseThrow().id().equals(item.id())
                                    && order.service().alternatives().getFirst().inputs().equals(inputs))).toList();
                    if (open.isEmpty()) continue;
                    var candidate = repairService(new Request(recipe, 1, readyNow, Optional.of(item)), template, deadline, open, repairStationStocks);
                    var service = repairByKey.computeIfAbsent(candidate.service().key(), ignored -> candidate);
                    offerRecovery(recovery, deficit.demand(), tool, service.service().key(), after - before, before == 0);
                    serviceOptions.add(service.service().key(), tool.itemKind(), 1, after - before, before == 0 ? 1 : 0, workPerWear);
                }
            }
            for (var entry : repairByKey.entrySet()) if (entry.getValue().completion().isPresent()) {
                var continuation = entry.getValue();
                var request = continuation.request(); var target = request.maintenance().orElseThrow();
                var tool = input.rules().tools().require(target.itemKind());
                if (!deficit.demand().supports(tool)) continue;
                long before = actualEquipment.stream().filter(unit -> unit.id().equals(target.id())).findFirst()
                        .map(unit -> deficit.demand().usableWear(tool, unit.condition())).orElse(0L);
                long after = deficit.demand().usableWear(tool, ((ProductionRecipeOutcome.Repair) request.recipe().outcome()).repaired(target.condition()));
                if (after <= before) continue;
                // An ordered repair restores the same work by the same date as a new one.
                // Without these facts only its replacements are compared with the current plan.
                var service = continuation.service();
                long firstOutput = service.alternatives().stream().mapToLong(process -> process.completionTicks(1)).min().orElseThrow();
                long deadline = Math.min(service.deadline(), EquipmentWearValuation.serviceDeadline(shortage, input.rules(),
                        tool.itemKind(), input.window().ticks(), firstOutput));
                entry.setValue(new RepairService(request, new FiniteProductionService(service.key(), service.alternatives(),
                        service.workplaces(), deadline), continuation.completion()));
                offerRecovery(recovery, deficit.demand(), tool, service.key(), after - before, before == 0);
                serviceOptions.add(service.key(), tool.itemKind(), 1, after - before, before == 0 ? 1 : 0,
                        EquipmentWearValuation.workPerWear(deficit.demand(), tool, labourValue));
            }
            var service = serviceOptions.demand(input.tick(), losses);
            if (service.isEmpty()) blocked.put(deficit.demand().pool(), "NO_SUPPORTED_EQUIPMENT_OPTION");
            service.ifPresent(demand -> {
                equipmentServices.add(demand);
                demand.optionLimits().forEach((item, quantity) -> {
                    if (!item.startsWith("service:")) equipmentBounds.merge(item, quantity, Math::addExact);
                });
            });
        }
        var repairServices = List.copyOf(repairByKey.values());
        retainHouseholdMinima(targets);
        // Freeze consumer roots separately from transient station obligations.
        // Every independent current order contributes its own still-undelivered
        // inputs once; completed or already delivered obligations disappear.
        var roots = new TreeMap<>(targets);
        var facts = stockFacts(targets);
        var foodRate = input.consumableTargets().containsKey(FoodCatalog.BREAD)
                ? HouseholdFoodDemand.breadConsumption(input.rules(), input.workers(), input.tick()) : SupplyReservePlanner.Rate.ZERO;
        var scopedAssessment = allocation(processes);
        var byId = recipes.stream().collect(java.util.stream.Collectors.toMap(recipe -> recipe.id().value(), recipe -> recipe));
        // Only existing undated backing reduces a consumer root. New offers
        // remain optional dated sources inside the same physical allocation.
        var backedCoverage = new TreeMap<>(incoming);
        timed.allArrivals().forEach((item, cargo) -> cargo.forEach(lot -> backedCoverage.merge(item, -lot.quantity(), Math::addExact)));
        promised.forEach((item, quantity) -> backedCoverage.merge(item, Math.max(0, quantity - unsecured.getOrDefault(item, 0L)), Math::addExact));
        var undatedTargets = new TreeMap<>(backedCoverage);
        var scoped = scopedAssessment.withServices(repairServices);
        var repairKeys = repairServices.stream().map(service -> service.service().key()).collect(java.util.stream.Collectors.toSet());
        var quoteFacts = new TreeMap<>(facts);
        unsecured.forEach((item, quantity) -> {
            var stock = quoteFacts.get(item);
            quoteFacts.put(item, new SupplyPlanner.Stock(stock.available(), stock.incoming(), Math.max(0, stock.promisedProduction() - quantity),
                    stock.target(), stock.protectedMinimum(), stock.consumptionUnits(), stock.consumptionPeriodTicks(), stock.policy(), stock.arrivals(), stock.plannedReorderPoint(), stock.requiredInput()));
        });
        var discovery = new SupplyPlanner(scoped.local()).quoteAlternatives(quoteFacts, scoped.processes(), targets, equipmentServices, input.window().ticks());
        var sourceLimits = new TreeMap<String, Long>();
        for (var source : input.sources()) {
            var witness = input.sourceWitnesses().get(source.id());
            sourceLimits.put(source.id(), witness == null ? 0L : witness.capacity());
        }
        var prefix = scoped.planner().withRecovery(recovery)
                .withExpansion(physicalProjection ? List.of() : input.expansions(), recovery).costing(new ProductionChainAllocation.Costing(
                input.rules().goodsTrade().supplyPlanning().sourcing().orElseThrow().labourValuePerTick(), input.sourceExpenses()))
                .excludingLabour(input.commitments().absences()).withArrivals(timed.arrivals()).withPurchases(timed.purchases());
        var beforeDomestic = prefix;
        var requirements = new ArrayList<ProductionChainAllocation.Requirement>();
        var obligationCoverage = new ArrayList<DomesticProductionCoverage.Obligation>();
        var datedInputs = new TreeMap<Long, Map<String, Long>>();
        input.commitments().loading().forEach(lot -> datedInputs.computeIfAbsent(Math.min(input.window().ticks(), lot.afterTicks()), ignored -> new TreeMap<>())
                .merge(lot.item(), lot.quantity(), Math::addExact));
        var committedQuantities = new TreeMap<String, Long>();
        for (var date : datedInputs.entrySet()) for (var lot : date.getValue().entrySet()) {
            var required = new ProductionChainAllocation.Request(lot.getKey(), lot.getValue(), date.getKey(),
                    scoped.ids(processes.stream().filter(process -> process.product().equals(lot.getKey())).map(SupplyPlanner.Process::id)
                            .collect(java.util.stream.Collectors.toSet())), 0);
            requirements.add(new ProductionChainAllocation.Requirement("loading:" + date.getKey() + ":" + lot.getKey(), required, false));
            obligationCoverage.add(new DomesticProductionCoverage.Obligation(DomesticProductionCoverage.ObligationKind.LOADING,
                    lot.getKey(), lot.getValue(), 0, 0, Math.addExact(input.tick(), date.getKey()), DomesticProductionCoverage.ConstraintStatus.UNKNOWN, ""));
            committedQuantities.merge(lot.getKey(), lot.getValue(), Math::addExact);
        }
        var productionRoots = new ArrayList<ProductionChainAllocation.Request>();
        for (var root : targets.entrySet()) {
            long wanted = Math.max(0L, root.getValue() - undatedTargets.getOrDefault(root.getKey(), 0L)
                    - input.commitments().addedTargets().getOrDefault(root.getKey(), 0L) - input.commitments().coveredDemand().getOrDefault(root.getKey(), 0L));
            if (wanted == 0) continue;
            var alternatives = processes.stream().filter(process -> process.product().equals(root.getKey()))
                    .map(SupplyPlanner.Process::id).collect(java.util.stream.Collectors.toSet());
            // A declared fuel reserve feeds the ovens, so it goes before arrows and bandages kept in store.
            var reserve = input.rules().goodsTrade().supplyPlanning().fuelPerResident();
            int priority = root.getKey().equals(FoodCatalog.BREAD) ? 0 : restores.containsKey(root.getKey()) ? 1
                    : reserve.isEmpty() || reserve.containsKey(root.getKey()) ? 2 : 3;
            productionRoots.add(new ProductionChainAllocation.Request(root.getKey(), wanted, input.window().ticks(), scoped.ids(alternatives), priority));
        }
        equipmentBounds.forEach((item, quantity) -> productionRoots.add(new ProductionChainAllocation.Request(item, quantity,
                equipmentDates.getOrDefault(item, input.window().ticks()), scoped.ids(processes.stream().filter(process -> process.product().equals(item))
                        .map(SupplyPlanner.Process::id).collect(java.util.stream.Collectors.toSet())), 1)));
        // Equal economic repair service should leave the less worn spare available.
        // Between equally worn items an admitted order comes first: exchanging it
        // for an identical repair discards its trips and gains nothing.
        repairServices.stream().sorted(Comparator.comparingInt((RepairService service) -> service.request().maintenance().orElseThrow().condition().remaining())
                .thenComparing(service -> service.completion().isEmpty())
                .thenComparing(service -> service.request().maintenance().orElseThrow().id())).forEach(service -> productionRoots.add(new ProductionChainAllocation.Request(service.service().key(), 1,
                service.service().deadline(), service.service().processes(), 1)));
        // Cumulative household minima are additional only after their real
        // credits and prior cumulative minimum. No achieved partial quantity is
        // allowed to replace the complete requested obligation.
        // A physical quantity at an unknown date cannot meet a dated
        // replenishment requirement. The timed witness handles confirmed
        // arrivals; ordinary horizon coverage still includes undated stock.
        long carriedBread = input.nearTermNeeds().containsKey(FoodCatalog.BREAD) ? 0
                : Math.max(0, incoming.getOrDefault(FoodCatalog.BREAD, 0L)
                        - timed.allArrivals().getOrDefault(FoodCatalog.BREAD, List.of()).stream().mapToLong(SupplyPlanner.Arrival::quantity).sum());
        var urgentCredits = new TreeMap<>(input.commitments().urgentCoverage());
        if (carriedBread > 0) urgentCredits.merge(FoodCatalog.BREAD, carriedBread, Math::addExact);
        var floors = new TreeMap<Long, Map<String, Long>>();
        for (var minimum : input.commitments().minimumUrgent()) {
            long date = Math.min(input.window().ticks(), Math.max(0, minimum.deadlineTick() - input.tick()));
            floors.computeIfAbsent(date, ignored -> new TreeMap<>()).merge(minimum.item(), minimum.remaining(input.stock().allocations()), Math::max);
        }
        // Undated production promises may reduce an ordinary target, but they
        // cannot silently reduce a dated, accepted household obligation.
        for (var date : floors.values()) for (var floor : date.entrySet()) {
            long remaining = Math.max(0, floor.getValue() - urgentCredits.getOrDefault(floor.getKey(), 0L));
            if (remaining == 0) continue;
            int index = java.util.stream.IntStream.range(0, productionRoots.size())
                    .filter(value -> productionRoots.get(value).item().equals(floor.getKey())).findFirst().orElse(-1);
            var root = index >= 0 ? productionRoots.get(index) : new ProductionChainAllocation.Request(floor.getKey(), 0,
                    input.window().ticks(), scoped.ids(processes.stream().filter(process -> process.product().equals(floor.getKey()))
                            .map(SupplyPlanner.Process::id).collect(java.util.stream.Collectors.toSet())), 0);
            var full = new ProductionChainAllocation.Request(root.item(), Math.max(root.maximum(), remaining), root.deadline(), root.allowed(), root.priority());
            if (index >= 0) productionRoots.set(index, full); else productionRoots.add(full);
        }
        var consumerRequired = new TreeMap<String, Long>();
        for (var date : floors.entrySet()) for (var floor : date.getValue().entrySet()) {
            var root = productionRoots.stream().filter(value -> value.item().equals(floor.getKey())).findFirst();
            long credits = urgentCredits.getOrDefault(floor.getKey(), 0L);
            long previous = consumerRequired.getOrDefault(floor.getKey(), 0L);
            long quantity = Math.max(0, floor.getValue() - credits - previous);
            if (quantity == 0) continue;
            var required = new ProductionChainAllocation.Request(floor.getKey(), quantity, date.getKey(), root.orElseThrow().allowed(), 0);
            requirements.add(new ProductionChainAllocation.Requirement("household:" + date.getKey() + ":" + floor.getKey(), required, true));
            obligationCoverage.add(new DomesticProductionCoverage.Obligation(DomesticProductionCoverage.ObligationKind.HOUSEHOLD_MINIMUM,
                    floor.getKey(), quantity, credits + previous, 0, Math.addExact(input.tick(), date.getKey()), DomesticProductionCoverage.ConstraintStatus.UNKNOWN, ""));
            consumerRequired.merge(floor.getKey(), quantity, Math::addExact);
        }
        var purchaseOptions = new ProductionPurchaseOptions(sourcing.availableMoney(), sourcing.offers().stream()
                .filter(offer -> offer.departure() == io.farfrontier.palemirror.frontier.v3.model.market.ProcurementSelection.Departure.READY)
                .map(ProductionPurchaseOptions.Lot::new).toList());
        var baseProblem = prefix.requiredPortfolio(productionRoots, requirements).withPurchaseOptions(purchaseOptions);
        var capturedProblem = input.commitments().remainder().map(remainder -> baseProblem.withProductionMinima(
                scoped.productionMinima(remainder, input.sourceWitnesses()))).orElse(baseProblem);
        var project = new AllocationProjection() {
        @Override public Result project(ProductionChainAllocation.JointSelection domestic, Optional<ExportRetention> retained, boolean witnessed) {
            var execution = domestic.next().executable(sourceLimits);
            var shared = execution.current();
            boolean conditional = !execution.deferred().isEmpty();
            var effective = new TreeMap<>(domestic.quantities());
            execution.conditionalDemand().forEach((item, n) -> effective.computeIfPresent(item, (k, v) -> Math.max(0, v - n)));
            var selectedRoots = new TreeMap<>(roots);
            var equipmentProducts = equipmentServices.stream().flatMap(service -> service.optionLimits().keySet().stream())
                    .filter(item -> !repairKeys.contains(item)).collect(java.util.stream.Collectors.toSet());
            for (var item : equipmentProducts) {
                long quantity = Math.max(effective.getOrDefault(item, 0L), execution.tools().getOrDefault(item, 0L));
                if (quantity > 0) selectedRoots.put(item, quantity); else selectedRoots.remove(item);
            }
            var executionRoots = new TreeMap<>(selectedRoots);
            for (var step : shared.plannedProcesses()) if (repairKeys.contains(step.product())) {
                step.inputs().forEach((item, quantity) -> executionRoots.merge(item, quantity, Math::addExact));
                step.fuels().forEach((item, quantity) -> executionRoots.merge(item, quantity, Math::addExact));
            }
            var selectedFacts = stockFacts(selectedRoots);
            var selectedPurchases = domestic.purchases().stream().map(ProductionPurchaseOptions.Choice::selection).toList();
            var purchases = new TreeMap<>(timed.purchases());
            ProductionPurchaseOptions.arrivals(domestic.purchases()).forEach((item, lots) -> {
                var combined = new ArrayList<>(purchases.getOrDefault(item, List.of())); combined.addAll(lots); purchases.put(item, List.copyOf(combined));
            });
            var selectedSupply = SupplyPlanner.describeSelected(selectedFacts, scoped.processes(), shared, repairKeys, selectedPurchases, unsecured);
            var plan = scoped.publicPlan(describePlan(selectedFacts, scoped, new SupplyPlanner.Assessment(selectedSupply, List.of(), selectedPurchases)));

            long coveredMeals = effective.getOrDefault(FoodCatalog.BREAD, 0L);
            var coverageTargets = new TreeMap<String, Long>(); var coveragePriorities = new TreeMap<String, Integer>();
            productionRoots.stream().filter(root -> !repairKeys.contains(root.item())).forEach(root -> {
                coverageTargets.put(root.item(), root.maximum()); coveragePriorities.put(root.item(), root.priority()); });
            var covered = new TreeMap<>(effective); covered.keySet().removeAll(repairKeys);
            backedCoverage.forEach((item, quantity) -> { if (quantity > 0) covered.merge(item, quantity, Math::addExact); });
            input.commitments().coveredDemand().forEach((item, quantity) -> covered.merge(item, quantity, Math::addExact));
            var urgentCovered = new TreeMap<>(domestic.nearTerm());
            execution.conditionalDemand().forEach((item, n) -> urgentCovered.computeIfPresent(item,
                    (k, v) -> Math.min(v, effective.getOrDefault(item, 0L))));
            // Only currently held undated food can meet the immediate need.
            if (carriedBread > 0) urgentCovered.merge(FoodCatalog.BREAD, carriedBread, Math::addExact);
            input.commitments().urgentCoverage().forEach((item, quantity) -> urgentCovered.merge(item, quantity, Math::addExact));
            covered.replaceAll((item, quantity) -> Math.min(quantity, Math.max(0, targets.getOrDefault(item, 0L) - input.commitments().addedTargets().getOrDefault(item, 0L))));
            if (urgentCovered.containsKey(FoodCatalog.BREAD)) urgentCovered.computeIfPresent(FoodCatalog.BREAD, (item, quantity) -> Math.min(quantity,
                    nearTermFoodNeed()));
            var publishedPlan = plan;
            List<EconomicExportPlanning.SourceSale> exportOrders = List.of();
            var policy = input.rules().goodsTrade().supplyPlanning();
            long maximum = policy.economics().map(EconomicPlanningRules::maximumExportItems).orElse(0);
            var reserve = new HashMap<String, Long>();
            var sourceCapacity = new TreeMap<String, Integer>();
            var exportable = processes.stream().filter(process -> {
                if (!references.containsKey(process.product())) return false;
                var recipe = byId.get(process.id());
                return recipe == null ? process.inputs().isEmpty() && process.burnTicksPerBatch() == 0
                        : recipe.outcome() instanceof ProductionRecipeOutcome.Fungible;
            }).toList();
            var domesticInputs = new HashMap<String, Long>();
            for (var step : shared.plannedProcesses()) {
                step.inputs().forEach((kind, quantity) -> domesticInputs.merge(kind, quantity, Math::addExact));
                step.fuels().forEach((kind, quantity) -> domesticInputs.merge(kind, quantity, Math::addExact));
            }
            // Each quantity is a standalone upper bound. The accepted portfolio below
            // shares labour across products and applies the buyer's actual deadline.
            var independent = purpose == Purpose.PORTFOLIO && (portfolioReceivables.isPresent() || !exports.isEmpty()) ? independentFoodCapacity(scopedAssessment) : IndependentFoodSupply.EMPTY;
            if (purpose == Purpose.PORTFOLIO && !independent.capacity().isEmpty())
                ProductionPlanningContinuation.publish(ProductionForecast.FoodCapacity.class,
                        new ProductionForecast.FoodCapacity(input.tick(), Math.addExact(input.tick(), input.window().ticks()), independent));
            if (witnessed && !conditional && purpose == Purpose.PORTFOLIO && maximum > 0 && (portfolioReceivables.isPresent() || !exports.isEmpty())) {
                String bread = FoodCatalog.BREAD;
                long householdFood = Math.max(foodRate.over(input.window().ticks()), targets.getOrDefault(bread, 0L));
                var sources = exportable.stream()
                        .collect(java.util.stream.Collectors.groupingBy(SupplyPlanner.Process::product));
                for (var entry : sources.entrySet()) {
                    String item = entry.getKey();
                    long protectedUnits = plan.require(item).protectedInput();
                    if (item.equals("minecraft:wheat")) {
                        var food = HouseholdFoodDemand.calculate(input.rules(), input.workers(), input.activities(), input.stock(), input.tick());
                        protectedUnits = Math.max(protectedUnits, food.wheatTarget());
                    }
                    long local = Math.max(0, protectedUnits - domesticInputs.getOrDefault(item, 0L));
                    if (item.equals(bread)) local = Math.max(local, householdFood - coveredMeals);
                    reserve.put(item, local);
                    var ids = entry.getValue().stream().map(SupplyPlanner.Process::id).collect(java.util.stream.Collectors.toSet());
                    var allowed = scoped.ids(ids);
                    final var base = beforeDomestic;
                    long limit = maximum;
                    optionalAssessment("SOURCE_CAPACITY:" + item, () -> {
                        // Discovery must expose mutually exclusive alternatives,
                        // including exchange of a domestic input for a better meal
                        // supply. Only the complete accepted portfolio spends it.
                        var extra = base.allocateNewOutput(item, limit, input.window().ticks(), allowed);

                        return extra.quantity();
                    }).filter(extra -> extra > 0).ifPresent(extra -> sourceCapacity.put(item, Math.toIntExact(extra)));
                }
            }
            // Execution validates just the quoted products against this same
            // residual allocation. Standalone capacity forecasts are not grants.
            var exportLimits = new TreeMap<>(sourceCapacity);
            if (purpose == Purpose.DOMESTIC && maximum > 0) for (var quote : exports) {
                String item = quote.lane().item();
                if (exportable.stream().noneMatch(process -> process.product().equals(item))) continue;
                long protectedUnits = plan.require(item).protectedInput();
                if (item.equals("minecraft:wheat")) protectedUnits = Math.max(protectedUnits,
                        HouseholdFoodDemand.calculate(input.rules(), input.workers(), input.activities(), input.stock(), input.tick()).wheatTarget());
                long local = Math.max(0, protectedUnits - domesticInputs.getOrDefault(item, 0L));
                if (item.equals(FoodCatalog.BREAD)) local = Math.max(local,
                        Math.max(foodRate.over(input.window().ticks()), targets.getOrDefault(item, 0L)) - coveredMeals);
                reserve.put(item, local);
                exportLimits.put(item, Math.toIntExact(Math.min(Integer.MAX_VALUE, maximum)));
            }
            if (retained.isPresent()) {
                exportOrders = retained.orElseThrow().orders();
                if (plan.economy().isPresent()) publishedPlan = plan.withEconomy(plan.economy().orElseThrow().withExportOutlook(retained.orElseThrow().sales()));
            } else if (witnessed && !conditional && !exports.isEmpty()) {
                final var base = shared;
                var outlook = optionalAssessment("EXPORT_EXTENSION", () -> EconomicExportPlanning.extendSources(base, scoped.processes(), scoped.market(sourcing).processUnitCosts(), exports, reserve, exportLimits, input.tick(),
                    input.window().ticks(),
                        maximum, policy.sourcing().orElseThrow().labourValuePerTick()));
                if (outlook.isPresent() && outlook.get().allocation().executable(sourceLimits).deferred().isEmpty()) {
                    shared = outlook.orElseThrow().allocation(); exportOrders = outlook.orElseThrow().orders();
                    if (plan.economy().isPresent()) publishedPlan = plan.withEconomy(plan.economy().orElseThrow().withExportOutlook(outlook.orElseThrow().sales()));
                } else if (plan.economy().isPresent()) {
                    publishedPlan = plan.withEconomy(plan.economy().orElseThrow().withExportOutlook(List.of()));
                }
            }
            var selectedChain = scoped.recipes(shared);
            var chosen = selectedChain.stream().collect(java.util.stream.Collectors.toMap(ProductionChainAllocation.PlannedProcess::process, java.util.function.Function.identity()));
            var requests = new ArrayList<Request>();
            repairServices.stream().filter(service -> service.completion().isEmpty() && (effective.getOrDefault(service.service().key(), 0L) > 0
                    || execution.tools().containsKey(service.service().key())))
                    .map(RepairService::request).forEach(requests::add);
            var raw = new TreeMap<String, Long>();
            // These are open source-development needs, not work grants. A
            // missing producer must remain discoverable even when the chosen
            // physical programme cannot yet manufacture its downstream output.
            var openTargets = new TreeMap<String, Long>();
            targets.forEach((item, quantity) -> {
                long supplied = effective.getOrDefault(item, 0L)
                        + input.commitments().coveredDemand().getOrDefault(item, 0L)
                        + committedQuantities.getOrDefault(item, 0L);
                if (quantity > supplied) openTargets.put(item, quantity - supplied);
            });
            var openServices = equipmentServices.stream().flatMap(service -> service.remaining(
                    domestic.serviceAssignments().getOrDefault(service.key(), Map.of())).stream()).toList();
            var residual = shared.materialWitness().map(value -> value.balance().unallocatedSharedSupply()).orElse(Map.of());
            var residualFacts = new TreeMap<String, SupplyPlanner.Stock>();
            facts.forEach((item, stock) -> residualFacts.put(item, new SupplyPlanner.Stock(residual.getOrDefault(item, 0L), Math.max(0, backedCoverage.getOrDefault(item, 0L)), 0,
                    0, 0, 0, 1, stock.policy())));
            var openSources = new SupplyPlanner(scoped.local()).quoteAlternatives(residualFacts, scoped.processes(), openTargets, openServices, input.window().ticks());
            for (var entry : openSources.entrySet()) if (recipes.stream().noneMatch(recipe -> recipe.product().itemKind().equals(entry.getKey()))) {
                long missing = entry.getValue().purchase();
                if (missing > 0) raw.put(entry.getKey(), missing);
            }
            for (var entry : plan.demands().entrySet()) {
                var demand = entry.getValue(); var recipe = demand.process().map(byId::get).orElse(null);
                if (recipe == null) {
                    long missing = Math.max(Math.max(0, demand.purchase() - plan.preferredPurchaseQuantities().getOrDefault(entry.getKey(), 0L)), Math.addExact(demand.production(), demand.recoveryProduction()));
                    if (missing > 0) raw.merge(entry.getKey(), missing, Math::max);
                }
            }
            var selectedSources = new TreeMap<String, Long>();
            for (var selected : chosen.values()) {
                var recipe = byId.get(selected.process());
                if (recipe == null) {
                    var process = processes.stream().filter(value -> value.id().equals(selected.process())).findFirst().orElseThrow();
                    selectedSources.merge(selected.product(), Math.multiplyExact(selected.batches(), process.outputPerBatch()), Math::addExact);
                    continue;
                }
                if (requests.stream().anyMatch(request -> request.maintenance().isEmpty() && request.recipe().id().equals(recipe.id()))) continue;
                requests.add(new Request(recipe, selected.batches(), input.stations().stream().anyMatch(station ->
                        ready(input.rules(), input.stock(), input.stores(), station, recipe, 1000, input.tick()))));
            }
            // A selected finite source backs only part of the need. Retain the
            // unfinanced remainder for discovery instead of shrinking it to today's
            // admitted capacity. Neither quantity grants extra extraction capacity.
            selectedSources.forEach((item, quantity) -> raw.merge(item, quantity, Math::max));
            requests.sort(Comparator.comparing(Request::inputsReady).reversed().thenComparing(value -> value.recipe().id().value()));
            if (purpose == Purpose.DOMESTIC) pendingAssessments.add("PORTFOLIO_OUTLOOK");
            var outlook = purpose == Purpose.PORTFOLIO && portfolioReceivables.isPresent() ? optionalAssessment("FOOD_OUTLOOK", () -> foodOutlook(scopedAssessment, independent,
                    purchases, selectedChain, foodRate)).orElse(Optional.empty()) : Optional.<FoodOutlook>empty();
            var constraints = witnessed || requirements.isEmpty() ? DomesticProductionCoverage.ConstraintStatus.FEASIBLE : DomesticProductionCoverage.ConstraintStatus.UNKNOWN;
            var obligations = obligationCoverage.stream().map(need -> new DomesticProductionCoverage.Obligation(need.kind(), need.item(), need.required(), need.credited(),
                    witnessed ? need.required() : 0, need.deadlineTick(), witnessed ? DomesticProductionCoverage.ConstraintStatus.FEASIBLE : DomesticProductionCoverage.ConstraintStatus.UNKNOWN,
                    domestic.query().orElse(""))).toList();
            var coverage = new DomesticProductionCoverage(input.tick(), input.window().ticks(), urgentCovered, covered,
                    coverageTargets, coveragePriorities, constraints == DomesticProductionCoverage.ConstraintStatus.FEASIBLE,
                    witnessed && !conditional && domestic.requestedCoverageComplete(), constraints, obligations, shared.footprint(), shared.expenditure());
            var problem = witnessed ? capturedProblem.withFinished(domestic, conditional ? domestic.next() : shared) : capturedProblem;
            var retainedExports = new ExportRetention(exportOrders, publishedPlan.economy().map(value -> value.exports()).orElse(List.of()));
            var serviceCredits = new TreeMap<String, Long>();
            backedCoverage.forEach((item, quantity) -> { if (quantity > 0) serviceCredits.merge(item, quantity, Math::addExact); });
            input.commitments().coveredDemand().forEach((item, quantity) -> serviceCredits.merge(item, quantity, Math::addExact));
            var serviceLimits = new TreeMap<>(targets);
            serviceLimits.replaceAll((item, quantity) -> Math.max(0, quantity - input.commitments().addedTargets().getOrDefault(item, 0L)));
            equipmentServices.forEach(demand -> demand.optionLimits().keySet().forEach(serviceLimits::remove));
            // Metabolic service is a need, not optional resale profit. Keep it
            // distinct from reserve targets, road provisions and monetary values.
            // This target is for the shared horizon; early household commitments
            // above retain their own real deadlines.
            long urgentTicks = input.rules().goodsTrade().supplyPlanning().urgentFoodTicks();
            var essential = input.consumableTargets().containsKey(FoodCatalog.BREAD) && serviceLimits.containsKey(FoodCatalog.BREAD)
                    ? Map.of(FoodCatalog.BREAD, Math.max(foodRate.over(urgentTicks == 0 ? input.window().ticks() : Math.min(urgentTicks, input.window().ticks())),
                            HouseholdFoodDemand.calculate(input.rules(), input.workers(), input.activities(), input.stock(), input.tick()).breadImmediate()))
                    : Map.<String, Long>of();
            var shares = new TreeMap<String, ReserveSteps.Share>();
            var supplyRules = input.rules().goodsTrade().supplyPlanning();
            var ingredients = !supplyRules.plansAhead() ? Set.<String>of() : input.rules().production().recipes().stream()
                    .flatMap(recipe -> recipe.ingredients().stream()).flatMap(ingredient -> ingredient.acceptedItems().stream())
                    .filter(item -> !supplyRules.fuelPerResident().containsKey(item)).collect(java.util.stream.Collectors.toSet());
            if (urgentTicks > 0) input.consumableTargets().keySet().forEach(item -> {
                long total = serviceLimits.getOrDefault(item, 0L), urgent = essential.getOrDefault(item, 0L);
                if (!restores.containsKey(item) && total > urgent) shares.put(item, new ReserveSteps.Share(urgent, total, ingredients.contains(item)));
            });
            var reserves = shares.isEmpty() ? ReserveSteps.NONE : new ReserveSteps(shares, urgentTicks,
                    input.rules().labour().commonWork().isPresent());
            var earlyServices = new TreeMap<String, ProductionRequirement>();
            var requirementsByItem = new TreeMap<>(input.nearTermNeeds());
            long foodNeed = nearTermFoodNeed();
            if (input.consumableTargets().containsKey(FoodCatalog.BREAD) && foodNeed > 0)
                requirementsByItem.putIfAbsent(FoodCatalog.BREAD, new ProductionRequirement(foodNeed,
                        input.rules().goodsTrade().supplyPlanning().require(FoodCatalog.BREAD).leadTicks()));
            requirementsByItem.forEach((item, requirement) -> {
                long due = Math.min(serviceLimits.getOrDefault(item, 0L), requirement.quantity());
                if (due > 0) earlyServices.put(item, new ProductionRequirement(due, Math.min(input.window().ticks(), requirement.withinTicks())));
            });
            long immediate = Optional.ofNullable(earlyServices.get(FoodCatalog.BREAD)).map(ProductionRequirement::quantity).orElse(0L);
            var earlyCredits = immediate > 0 ? Map.of(FoodCatalog.BREAD, Math.addExact(carriedBread,
                    input.commitments().urgentCoverage().getOrDefault(FoodCatalog.BREAD, 0L))) : Map.<String, Long>of();
            var selectedSourceRequests = SourceProductionRequest.select(input.sourceWitnesses(), sourceLimits.keySet(), selectedChain);
            var materialProgramme = witnessed ? scoped.materialProgramme(shared, selectedSourceRequests, input.stock().owner(), input.tick(), domestic.query(), execution.deferred())
                    : Optional.<ProductionMaterialProgramme>empty();
            return new Result(requests, raw, blocked, deficits, publishedPlan,
                    GoodsProductionPricing.assess(valuations, processes, plan, costs), selectedChain, executionRoots, restores, List.of(), selectedPurchases,
                    independent, sourceCapacity, exportOrders, outlook, scoped.workplaces(shared, input.tick()), pendingAssessments, input.equipmentNeeds(), Optional.of(new Definition(input.sources(), input.sourceExpenses(),
                        processes, costs, input.window(), input.commitments(), Optional.empty(), Optional.empty(),
                            selectedSourceRequests, witnessed ? scoped.selectedCompletions(shared) : List.of(), observedProduction(), ProgrammeStage.FORECAST, labourCalendar(), materialProgramme)), Optional.of(coverage))
                    .withQuoteNeeds(new SupplyPlanner.Plan(discovery))
                    .withPortfolio(new PortfolioAdvice(problem, this, retainedExports, serviceCredits, serviceLimits, essential, equipmentServices, capabilityCredit, continuityCredit, earlyServices, earlyCredits, reserves));
        }
        };
        var seed = project.project(new ProductionChainAllocation.JointSelection(prefix, Map.of(), true), Optional.empty(), false);
        if (comparisonFrame) return seed;
        var values = io.farfrontier.palemirror.frontier.v3.model.economy.HouseholdServiceValuation.read(
                input.rules(), processes, seed.coverage().orElseThrow());
        var choice = ProductionPortfolioChoice.optimize(seed.portfolio().orElseThrow().alternative(0), values.unitValues());
        if (choice.commonWitness()) return project.project(choice.alternatives().getFirst().allocation(), Optional.empty(), true);
        return seed.withoutPlanningWitness(choice.alternatives().getFirst().feasibility()).withPendingAssessment("DOMESTIC_COMMON_OBJECTIVE");
    }
    private long nearTermFoodNeed() {
        var explicit = input.nearTermNeeds().get(FoodCatalog.BREAD);
        if (explicit != null) return explicit.quantity();
        return HouseholdFoodDemand.calculate(input.rules(), input.workers(), input.activities(), input.stock(), input.tick()).breadImmediate();
    }

    /** Planning and physical re-netting retain the same accepted minimum even
     * when a newer, softer consumption target has fallen. */
    private void retainHouseholdMinima(Map<String, Long> targets) {
        input.commitments().minimumUrgent().forEach(minimum -> targets.merge(minimum.item(),
                Math.addExact(minimum.remaining(input.stock().allocations()),
                        input.commitments().addedTargets().getOrDefault(minimum.item(), 0L)), Math::max));
    }
    private Set<SubjectId> observedProduction() {
        var result = new HashSet<SubjectId>();
        for (var station : input.stations()) {
            StationSupplyPlanning.promisedOrder(station, input.stock()).ifPresent(order -> result.add(order.output()));
            station.machine().operation().ifPresent(operation -> result.add(operation.outputId()));
        }
        return Set.copyOf(result);
    }
    /** The lower mark of a reserve decides when to begin refilling it. The selected programme has already begun:
     * carrying it over to current stock finishes at its target. Asking for the lower mark again would cancel
     * every order as soon as the stock rises above it, and the next forecast would only issue them anew. */
    private Map<String, SupplyPlanner.Stock> finishingReplenishment(Map<String, SupplyPlanner.Stock> facts,
            List<ProductionChainAllocation.PlannedProcess> chain) {
        if (input.rules().labour().commonWork().isEmpty()) return facts;
        var result = new TreeMap<>(facts);
        chain.stream().map(ProductionChainAllocation.PlannedProcess::product).distinct().forEach(product ->
                result.computeIfPresent(product, (kind, stock) -> new SupplyPlanner.Stock(stock.available(), stock.incoming(),
                        stock.promisedProduction(), stock.target(), stock.protectedMinimum(), stock.consumptionUnits(),
                        stock.consumptionPeriodTicks(), stock.policy(), stock.arrivals(),
                        OptionalLong.of(Math.max(stock.target(), stock.reorderPoint())), stock.requiredInput())));
        return result;
    }
    private Map<String, SupplyPlanner.Stock> stockFacts(Map<String, Long> targets) {
        var facts = new TreeMap<String, SupplyPlanner.Stock>();
        var foodRate = input.consumableTargets().containsKey(FoodCatalog.BREAD)
                ? HouseholdFoodDemand.breadConsumption(input.rules(), input.workers(), input.tick()) : SupplyReservePlanner.Rate.ZERO;
        input.rules().goodsTrade().supplyPlanning().commodities().forEach((kind, policy) -> {
            var consumption = kind.equals(FoodCatalog.BREAD) ? foodRate : SupplyReservePlanner.Rate.ZERO;
            facts.put(kind, new SupplyPlanner.Stock(available.getOrDefault(kind, 0), incoming.getOrDefault(kind, 0L),
                    promised.getOrDefault(kind, 0L), targets.getOrDefault(kind, 0L), 0,
                    consumption.numerator().longValueExact(), consumption.denominator().longValueExact(), policy,
                    timed.allArrivals().getOrDefault(kind, List.of()), OptionalLong.empty()));
        });
        return facts;
    }
    private Optional<FoodOutlook> foodOutlook(ScopedAllocation scoped, IndependentFoodSupply independent,
            Map<String, List<SupplyPlanner.Arrival>> purchases, List<ProductionChainAllocation.PlannedProcess> chain,
            SupplyReservePlanner.Rate consumption) {
        String bread = FoodCatalog.BREAD;
        if (!input.consumableTargets().containsKey(bread)) return Optional.empty();
        long horizon = input.window().ticks();
        if (!independent.capacity().containsKey(bread)) return Optional.empty();
        long physical = independent.capacity().get(bread);
        long conditional = physical;
        if (!purchases.isEmpty()) {
            var candidate = scoped.planner().withArrivals(timed.arrivals()).withArrivals(purchases);
            conditional = estimatedCapacity(candidate.allocate(bread, Math.max(1, consumption.over(horizon)), horizon, scoped.recipes().keySet()));
        }
        var empty = new TreeMap<>(present());
        empty.replaceAll((item, count) -> 0L);
        var stations = new HashMap<String, ProductionChainAllocation.ProcessStock>();
        scoped.local().forEach((id, stock) -> stations.put(id, new ProductionChainAllocation.ProcessStock(
                stock.scope(), Map.of(), Map.of(), 0, stock.operatingTicks(), stock.predecessors())));
        var sources = new ProductionChainAllocation(scoped.processes(), empty, Map.of(), labour(processes), Map.of(),
                referencesForPresent(), stations).withLabourCalendar(labourCalendar()).withHaul(timed.haul().map(LocalHaul::withoutInbound));
        var freshProducers = scoped.recipes().keySet().stream().filter(id -> !scoped.runningCompletion(id)).collect(java.util.stream.Collectors.toSet());
        long fresh = estimatedCapacity(sources.allocate(bread, Math.max(1, consumption.over(horizon)), horizon, freshProducers));
        var fuel = new TreeMap<String, Long>();
        long baked = 0, harvested = 0;
        var runs = new HashMap<String, SupplyPlanner.Process>();
        processes.forEach(process -> runs.put(process.id(), process));
        for (var step : chain) {
            var process = runs.get(step.process());
            if (process.product().equals(bread)) {
                baked = Math.addExact(baked, Math.multiplyExact(step.batches(), process.outputPerBatch()));
                step.fuels().forEach((kind, quantity) -> fuel.merge(kind, quantity, Math::addExact));
            }
            if (process.product().equals("minecraft:wheat") && process.inputs().isEmpty())
                harvested = Math.addExact(harvested, Math.multiplyExact(step.batches(), process.outputPerBatch()));
        }
        return Optional.of(new FoodOutlook(input.tick(), horizon, consumption.over(horizon),
                available.getOrDefault(bread, 0), baked, harvested, fuel, fresh, physical, conditional,
                fuelProspect(scoped, consumption, conditional, purchases), IndependentFoodSupply.CapacityKind.FEASIBLE_ESTIMATE));
    }

    private static long estimatedCapacity(ProductionChainAllocation.Selection selection) {
        return selection.quantity();
    }

    private FuelProspect fuelProspect(ScopedAllocation scoped, SupplyReservePlanner.Rate consumption, long covered,
            Map<String, List<SupplyPlanner.Arrival>> purchases) {
        long need = consumption.over(input.window().ticks()), outlook = input.rules().goodsTrade().supplyPlanning().fuelOutlookTicks();
        if (covered >= need && outlook == 0) return FuelProspect.NONE;
        var ovens = new HashSet<String>();
        long perBread = 0;
        for (var process : scoped.processes()) {
            var station = scoped.local().get(process.id());
            if (station != null && process.product().equals(FoodCatalog.BREAD) && process.burnTicksPerBatch() > 0) {
                ovens.add(station.scope());
                perBread = Math.max(perBread, Math.ceilDiv(process.burnTicksPerBatch(), process.outputPerBatch()));
            }
        }
        if (ovens.isEmpty()) return FuelProspect.NONE;
        // Advisory counterfactual, not proof that fuel is the sole bottleneck. Relax just oven heat in a private trial. Grain, work, machine time and
        // delivery dates still determine how much food an extra source could unlock.
        long fed = covered;
        if (covered < need) {
            var trial = scoped.planner().withArrivals(timed.arrivals()).withArrivals(purchases)
                    .withAdditionalHeat(ovens, Math.multiplyExact(need, perBread));
            fed = estimatedCapacity(trial.allocate(FoodCatalog.BREAD, need, input.window().ticks(), scoped.recipes().keySet()));
        }
        if (fed <= covered && outlook == 0) return FuelProspect.NONE;
        var fuels = new HashMap<String, Long>();
        input.rules().production().fuels().forEach(fuel -> fuels.put(fuel.itemKind(), fuel.burnTicks()));
        var sourceHeat = new TreeMap<String, Long>(); var burnt = new TreeSet<String>();
        for (var harvest : input.rules().forestry().harvests()) {
            String log = harvest.outputItem();
            long best = fuels.getOrDefault(log, 0L);
            for (var process : processes) {
                if (process.burnTicksPerBatch() == 0 && process.inputs().size() == 1 && process.inputs().containsKey(log)
                        && fuels.containsKey(process.product())) burnt.add(process.product());
                if (process.burnTicksPerBatch() == 0 && process.inputs().size() == 1 && process.inputs().containsKey(log))
                    best = Math.max(best, Math.multiplyExact(fuels.getOrDefault(process.product(), 0L),
                            process.outputPerBatch()) / process.inputs().get(log));
            }
            if (best > 0) sourceHeat.put(log, best);
        }
        input.rules().extraction().nativeSources().stream().flatMap(policy -> policy.materials().stream())
                .flatMap(material -> material.coldOutput().stream()).map(output -> output.itemKind()).distinct()
                .filter(fuels::containsKey).forEach(kind -> sourceHeat.put(kind, fuels.get(kind)));
        if (sourceHeat.isEmpty()) return FuelProspect.NONE;
        var known = new TreeMap<String, Long>();
        for (var source : input.sources()) {
            if (sourceHeat.containsKey(source.product())) {
                long yield = Math.multiplyExact(source.recipesAvailableBy(input.window().ticks()), source.outputPerBatch());
                known.merge(source.product(), yield, Math::addExact);
            }
        }
        long missing = Math.multiplyExact(Math.max(0, fed - covered), perBread);
        if (outlook > 0) {
            // What the ovens burn over the outlook, less the fuel in store and what the window already takes from known
            // sources. A forester or miner compares the rest with everything still standing in their own sources.
            burnt.addAll(sourceHeat.keySet());
            long ahead = Math.multiplyExact(consumption.over(outlook), perBread);
            for (var item : burnt) ahead -= Math.multiplyExact((long) available.getOrDefault(item, 0), fuels.getOrDefault(item, 0L));
            for (var source : known.entrySet()) ahead -= Math.multiplyExact(source.getValue(), sourceHeat.get(source.getKey()));
            missing = Math.max(missing, ahead);
        }
        return missing <= 0 ? FuelProspect.NONE : new FuelProspect(missing, known, sourceHeat);
    }

    /** Finite organizer-owned preparation advice. No unconfirmed market output
     * or unsecured production promise may bootstrap its own collection trip. */
    private IndependentFoodSupply independentFoodCapacity(ScopedAllocation scoped) {
        var planner = scoped.planner().withArrivals(timed.arrivals());
        var capacity = new TreeMap<String, Long>();
        for (var food : input.rules().residentLife().foods().foods().keySet()) {
            optionalAssessment("INDEPENDENT_FOOD:" + food, () -> planner.allocate(food, Math.max(1, Math.max(input.consumableTargets().getOrDefault(food,
                 0L), food.equals(FoodCatalog.BREAD) ? HouseholdFoodDemand.breadConsumption(input.rules(), input.workers(), input.tick()).over(input.window().ticks()) : 0)),
                 input.window().ticks(), scoped.recipes().keySet()))
                    .ifPresent(selection -> {
                        capacity.put(food, selection.quantity());

                    });
        }
        return IndependentFoodSupply.read(capacity, input.stock());
    }
    private SupplyPlanner.Plan describePlan(Map<String, SupplyPlanner.Stock> stocks, ScopedAllocation scoped,
            SupplyPlanner.Assessment assessment) {
        var plan = assessment.plan();
        var rules = input.rules().goodsTrade().supplyPlanning().economics();
        if (portfolioReceivables.isEmpty() || rules.isEmpty()) return plan;

        long day = input.rules().residentLife().dayTicks();
        var needs = new TreeMap<String, SupplyReservePlanner.Need>();
        var catalog = new HashMap<String, GoodsTradeRules.Commodity>();
        input.rules().goodsTrade().policies().get(GoodsPolicyKind.PUBLIC_SETTLEMENT)
                .forEach(commodity -> catalog.put(commodity.itemKind(), commodity));
        long breadImmediate = HouseholdFoodDemand.calculate(input.rules(), input.workers(), input.activities(), input.stock(), input.tick()).breadImmediate();
        var reserves = new TreeMap<String, SupplyReservePlanner.Target>();
        stocks.forEach((item, stock) -> {
            var rate = SupplyReservePlanner.Rate.of(stock.consumptionUnits(), stock.consumptionPeriodTicks());
            long lead = stock.policy().leadTicks();
            long immediate = item.equals(FoodCatalog.BREAD) ? breadImmediate : stock.target();
            needs.put(item, new SupplyReservePlanner.Need(rate, immediate));
            var timing = new SupplyReservePlanner.Timing(Math.max(1, lead), SupplyReservePlanner.TimingBasis.INITIAL_ESTIMATE);
            // The catalog describes a desired stocking level. Only current obligations and
            // the replenishment interval require withholding goods from exchange.
            long protect = stock.protectedMinimum();
            long target = Math.max(Math.max(stock.target(), protect), catalog.get(item).target(input.workers().size()));
            long reorder = Math.max(protect, Math.min(target, stock.reorderPoint()));
            reserves.put(item, new SupplyReservePlanner.Target(target, protect, reorder, Math.max(day, timing.leadTicks()), rate, timing));
        });
        var valuation = new TreeMap<String, Long>();
        stocks.keySet().forEach(item -> valuation.put(item, references.get(item)));
        var snapshot = new EconomicSnapshot(day, stocks, needs, List.of(HouseholdFoodDemand.bakingFlow(input.rules().production().require(BakeryRecipes.BREAD))), reserves, scoped.processes(), List.of(),
                scoped.market(sourcing), valuation, List.of(), portfolioReceivables.orElseThrow()).withLabourCalendar(labourCalendar().orElseThrow());
        return EconomicPlanProjection.describe(snapshot, rules.orElseThrow(), assessment, input.window());
    }

    private Optional<LabourCalendar> labourCalendar() {
        return Optional.of(LabourCalendar.at(SettlementDailySchedule.from(input.rules().residentLife()), input.tick()));
    }
    private Map<String, Long> labour(List<SupplyPlanner.Process> processes) {
        var result = new TreeMap<String, Long>(); processes.forEach(process -> process.labourCapacity().forEach((id, ticks) -> result.merge(id, ticks, Math::max)));
        if (!physicalProjection) input.expansions().forEach(extra -> extra.process().labourCapacity().forEach(result::putIfAbsent));
        timed.haul().ifPresent(haul -> haul.couriers().forEach((id, person) -> result.putIfAbsent(id, person.budget())));
        return input.commitments().remainingLabour(result);
    }
    private Map<String, Long> referencesForPresent() {
        var result = new TreeMap<String, Long>(); present().keySet().forEach(kind -> result.put(kind, Objects.requireNonNull(references.get(kind), "missing material valuation " + kind))); return result;
    }
    private long useful(ProductionRecipe recipe, EquipmentDemand demand) {
        var tool = input.rules().tools().require(recipe.product().itemKind()); return demand.usableWear(tool, tool.pristine());
    }
    public static Map<String, Integer> materialsAt(ResourceStockState stock, Collection<ContainerRecord> stores, ProductionStationSpec station) {
        var result = new TreeMap<>(OwnedStockAvailability.stored(stock, stores)); var resources = stock.resources();
        var account = ContainerResourceAccounts.id(station.custody(ActorContainerItemOrder.StationPort.INPUT));
        if (resources.accounts().containsKey(account)) resources.accounts().get(account).lotQuantities().keySet().stream().map(id -> resources.lots().get(id).itemKind()).distinct()
                .forEach(kind -> result.merge(kind, resources.unclaimedQuantity(account, stock.owner().subject(), kind), Math::addExact));
        return result;
    }
    /** Spent tools for the same work that a workshop of this home can mend. One of another kind counts only while its
     * repair material is in stock, so a spent iron tool without iron does not keep a wooden one from being made. */
    private long wornTools(EquipmentDemand demand, ToolDefinition wanted, Map<String, Integer> available) {
        return input.equipment().stream().filter(state -> !state.retired() && !state.nativePending()).filter(state -> {
            var item = state.item();
            var tool = input.rules().tools().find(item.itemKind()).orElse(null);
            return tool != null && demand.supports(tool) && item.economicOwnerId().equals(input.home()) && item.condition().damage() > 0
                    && demand.usableWear(tool, item.condition()) == 0
                    && repairRecipes.stream().anyMatch(recipe -> recipe.product().itemKind().equals(tool.itemKind())
                        && (tool.itemKind().equals(wanted.itemKind()) || recipe.allocate(available, 1).isPresent())
                        && maintenanceCandidate(state, item, recipe, demand)
                        && input.stations().stream().anyMatch(station -> station.station().maintenanceSlot().isPresent()
                            && input.rules().production().supports(station.station(), recipe)));
        }).count();
    }
    /** Tools worth taking to the workshop under the common choice of work. A mended tool is away from its trade for the
     * whole plan, so one that still works goes only while the trade lacks wear, the most worn first and no more than
     * the spent ones leave open. A trade short of hands' tools alone is helped by the spent ones: sending the good ones too left nobody
     * able to cut the ripe crop. Empty under older rules, where any damaged tool may be offered. */
    private Optional<Set<SubjectId>> worthMending(EquipmentStockProjection.Deficit deficit) {
        if (input.rules().labour().commonWork().isEmpty()) return Optional.empty();
        var demand = deficit.demand(); 
        var spent = new TreeMap<SubjectId, long[]>(); var working = new TreeMap<SubjectId, long[]>();
        for (var recipe : repairRecipes) {
            var tool = input.rules().tools().require(recipe.product().itemKind());
            if (!demand.supports(tool)) continue;
            for (var state : input.equipment()) {
                if (state.retired() || state.nativePending()) continue;
                var item = state.item();
                if (!item.economicOwnerId().equals(input.home()) || !item.itemKind().equals(tool.itemKind()) || item.condition().damage() == 0
                        || !maintenanceCandidate(state, item, recipe, demand)) continue;
                long before = demand.usableWear(tool, item.condition());
                long gain = demand.usableWear(tool, ((ProductionRecipeOutcome.Repair) recipe.outcome()).repaired(item.condition())) - before;
                if (gain <= 0) continue;
                (before == 0 ? spent : working).merge(item.id(), new long[] {before, gain}, (a, b) -> a[1] >= b[1] ? a : b);
            }
        }
        var result = new HashSet<>(spent.keySet());
        long lacking = deficit.missingWear() - spent.values().stream().mapToLong(value -> value[1]).sum();
        for (var entry : working.entrySet().stream().sorted(Comparator.comparingLong((Map.Entry<SubjectId, long[]> value) -> value.getValue()[0])
                .thenComparing(Map.Entry::getKey)).toList()) {
            if (lacking <= 0) break;
            result.add(entry.getKey()); lacking -= entry.getValue()[1];
        }
        return Optional.of(result);
    }
    private boolean maintenanceCandidate(ExactEquipmentState state, ExactItemStack item, ProductionRecipe recipe, EquipmentDemand demand) {
        if (item.custody() instanceof InventoryCustody.Actor carrier)
            return input.workers().stream().anyMatch(worker -> worker.id().equals(carrier.actorId()))
                    && state.reservation().filter(loan -> loan.activity().successor().actorId().equals(carrier.actorId())
                    && demand.maintenanceDuringLoan().filter(loan.activity().successor().activityKind()::equals).isPresent()).isPresent();
        if (state.reservation().isPresent() || !(item.custody() instanceof InventoryCustody.ContainerSlot slot)) return false;
        return input.stores().stream().anyMatch(store -> store.id().equals(slot.containerId())
                        && ResourceStorageSelection.permitsWithdrawal(store, input.home(), Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER)))
                || input.stations().stream().anyMatch(station -> station.station().containerId().equals(slot.containerId())
                        && station.station().maintenanceSlot().orElse(-1) == slot.slot() && input.rules().production().supports(station.station(), recipe));
    }

    public static boolean maintenanceStationAvailable(Collection<ExactEquipmentState> equipment, ProductionStationSpec station, ExactItemStack target) {
        if (station.maintenanceSlot().isEmpty()) return false;
        var destination = new InventoryCustody.ContainerSlot(station.containerId(), station.maintenanceSlot().orElseThrow());
        return ExactEquipmentOccupancy.availableTo(equipment, destination, target.id());
    }
    /** One bounded station supply promise backed by actual inputs and heat.
     * Existing couriers may collect it in multiple exact-account trips; only
     * complete batches delivered to the station port can start manufacture. */
    public static int executableBatches(FrontierRuleset rules, ResourceStockState stock, Collection<ContainerRecord> stores,
            ProductionStationOwnerState station, ProductionRecipe recipe, long requested, int speed, long tick) {
        return executableBatches(rules, stock, stores, station, recipe, requested, speed, tick, 0);
    }
    static int executableBatches(FrontierRuleset rules, ResourceStockState stock, Collection<ContainerRecord> stores,
            ProductionStationOwnerState station, ProductionRecipe recipe, long requested, int speed, long tick, long futureHeat) {
        return executableBatches(rules, stock, stores, station, recipe, requested, speed, tick, futureHeat, null);
    }
    static int executableBatches(FrontierRuleset rules, ResourceStockState stock, Collection<ContainerRecord> stores,
            ProductionStationOwnerState station, ProductionRecipe recipe, long requested, int speed, long tick, long futureHeat, StationDecision.Sink trace) {
        return executableBatches(rules, stock, stores, station, recipe, requested, speed, tick, futureHeat, trace, Set.of());
    }
    static int executableBatches(FrontierRuleset rules, ResourceStockState stock, Collection<ContainerRecord> stores,
            ProductionStationOwnerState station, ProductionRecipe recipe, long requested, int speed, long tick, long futureHeat, StationDecision.Sink trace, Set<String> plannedFuels) {
        if (requested < 1 || futureHeat < 0) throw new IllegalArgumentException("invalid planned station batches");
        int limit = Math.toIntExact(Math.min(requested, Math.min(64 / recipe.inputUnitsPerBatch(), 64 / recipe.product().quantity())));
        if (!(recipe.outcome() instanceof ProductionRecipeOutcome.Fungible)) limit = Math.min(1, limit);
        int batches = limit;
        String rejected = "NONE";
        for (; batches > 0; batches--) {
            var reason = unavailable(rules, stock, stores, station, recipe, batches, speed, tick, futureHeat, plannedFuels);
            if (reason == null) break;
            rejected = reason;
        }
        if (trace != null) trace.accept(new StationDecision(station.station().id().value(), recipe.id().value(), rejected,
                Map.of("requested", requested, "limit", limit, "accepted", batches, "lastRejected", batches == limit ? 0 : batches + 1,
                        "speed", speed, "burnRemaining", station.machine().burnRemaining(tick), "futureHeat", futureHeat,
                        "stockRevision", stock.revision(), "stationRevision", station.revision(),
                        "fuelAtPort", recipe.requiresCombustion() ? StationSupplyPlanning.fuelAtPort(rules.production(), station, stock) : 0)));
        return batches;
    }
    public static boolean ready(FrontierRuleset rules, ResourceStockState stock, Collection<ContainerRecord> stores, ProductionStationOwnerState station,
            ProductionRecipe recipe, int speed, long tick) {
        return unavailable(rules, stock, stores, station, recipe, 1, speed, tick, 0, Set.of()) == null;
    }
    private static String unavailable(FrontierRuleset rules, ResourceStockState stock, Collection<ContainerRecord> stores, ProductionStationOwnerState station,
            ProductionRecipe recipe, int batches, int speed, long tick, long futureHeat, Set<String> plannedFuels) {
        if (!StationSupplyPlanning.accepts(rules, station) || station.machine().outputAdmission().isPresent() || !rules.production().supports(station.station(), recipe)) return "STATION_BUSY_OR_INCOMPATIBLE";
        var materials = recipe.allocate(materialsAt(stock, stores, station.station()), batches); if (materials.isEmpty()) return "MATERIALS";
        if (!recipe.requiresCombustion()) return null;
        var available = new TreeMap<>(OwnedStockAvailability.stored(stock, stores)); var resources = stock.resources(); var home = stock.owner().subject();
        var input = ContainerResourceAccounts.id(station.station().custody(ActorContainerItemOrder.StationPort.INPUT));
        materials.orElseThrow().quantities().forEach((kind, count) -> {
            long held = resources.accounts().containsKey(input) ? resources.unclaimedQuantity(input, home, kind) : 0;
            available.computeIfPresent(kind, (key, quantity) -> Math.max(0, quantity - Math.max(0, count - Math.toIntExact(held))));
        });
        var fuel = ContainerResourceAccounts.id(station.station().custody(ActorContainerItemOrder.StationPort.FUEL));
        long heat = station.machine().burnRemaining(tick);
        for (var definition : rules.production().fuels()) {
            long quantity = rules.production().fires(recipe, definition.itemKind(), plannedFuels) ? available.getOrDefault(definition.itemKind(), 0) : 0;
            if (resources.accounts().containsKey(fuel)) quantity = Math.addExact(quantity, resources.unclaimedQuantity(fuel, home, definition.itemKind()));
            heat = Math.addExact(heat, Math.multiplyExact(quantity, definition.burnTicks()));
        }
        long perBatch = Math.ceilDiv(Math.multiplyExact(rules.workCatalog().require(recipe.product().itemKind(), WorkOperation.PRODUCE).workUnits(), 1000L), speed);
        return Math.addExact(heat, futureHeat) >= Math.multiplyExact(perBatch, batches) ? null : "HEAT";
    }
}
