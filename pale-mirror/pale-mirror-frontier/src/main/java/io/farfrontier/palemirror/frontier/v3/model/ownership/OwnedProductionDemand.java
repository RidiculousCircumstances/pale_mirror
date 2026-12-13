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
            ProductionCommitments commitments, Map<String, ProductionSourceWitness> sourceWitnesses) {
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
                    sources, tick, window, sourceExpenses, commitments, witnesses);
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
            Objects.requireNonNull(window); Objects.requireNonNull(commitments); sourceExpenses = Map.copyOf(sourceExpenses); sourceWitnesses = Map.copyOf(sourceWitnesses);
            stores = List.copyOf(stores); equipmentNeeds = List.copyOf(equipmentNeeds); equipment = List.copyOf(equipment);
            stations = List.copyOf(stations); workers = List.copyOf(workers); consumableTargets = Map.copyOf(consumableTargets); sources = List.copyOf(sources);
            if (tick < 0 || sourceExpenses.values().stream().anyMatch(value -> value < 0) || !stock.owner().subject().equals(home) || !activities.owner().equals(new CanonicalOwnerId(stock.owner().world(), CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, home))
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
    public record Execution(Result demand, Set<SubjectId> continuing, Map<SubjectId, Map<String, Long>> completionFuels) {
        public Execution(Result demand, Set<SubjectId> continuing) { this(demand, continuing, Map.of()); }
        public Execution {
            Objects.requireNonNull(demand); continuing = Set.copyOf(continuing);
            completionFuels = completionFuels.entrySet().stream().collect(java.util.stream.Collectors.toUnmodifiableMap(
                    Map.Entry::getKey, entry -> Map.copyOf(entry.getValue())));
        }
        public Execution consumptions(List<ResourceConsumptionCommitment> values) {
            return new Execution(demand.consumptions(values), continuing, completionFuels);
        }
        /** The same finite reconciliation that prepares work also reports its
         * unsupported remainder. Recipe allowance is not material backing.
         * Quantities refer only to this selected, re-netted chain, not an
         * additional household target or a promise of station output. */
        public Map<String, Long> unbackedProcesses() {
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
        final Map<String, ProductionServiceDemand.Contribution> units = new TreeMap<>(), wear = new TreeMap<>(), work = new TreeMap<>();
        EquipmentServiceOptions(EquipmentStockProjection.Deficit deficit, FrontierRuleset rules, List<EquipmentStockProjection.Unit> working, long windowTicks) {
            this.deficit = deficit; this.rules = rules; this.working = working; this.windowTicks = windowTicks;
        }
        void add(String output, long quantity, long useful, int concurrent, long workPerWear) {
            limits.merge(output, quantity, Math::max);
            if (concurrent > 0) units.put(output, new ProductionServiceDemand.Contribution(concurrent, 0));
            wear.put(output, new ProductionServiceDemand.Contribution(useful, 0));
            work.put(output, new ProductionServiceDemand.Contribution(useful, workPerWear));
        }
        Optional<ProductionServiceDemand> demand() {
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
            return metrics.isEmpty() ? Optional.empty() : Optional.of(new ProductionServiceDemand("equipment:" + deficit.demand().pool(), limits, metrics,
                    deficit.demand().acquisition() == EquipmentDemand.Acquisition.PRODUCE_LOCAL ? limits.keySet() : Set.of()));
        }
    }
    /** Counts cover this economic window. Capacity scenarios share workers,
     * tools and ovens within each trial. An offer grants no right to stock. */
    public record FoodOutlook(long asOfTick, long horizonTicks, long householdNeed,
            long availableBread, long plannedBake, long plannedHarvest, Map<String, Long> plannedFuel,
            long sourceOnlyBread, long localBreadWithStock, long datedBreadWithSelectedPurchases, FuelProspect fuelProspect) {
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
    public record Definition(List<SupplyPlanner.Process> sources, Map<String, Long> sourceExpenses,
            List<SupplyPlanner.Process> processes, Map<String, Long> costs, SupplyPlanningWindow window,
            ProductionCommitments commitments, Optional<TradeMarketPricing.Offer> transport, Optional<EconomicExchangePlanning.Cycle> exchange,
            List<SourceProductionRequest> sourceRequests) {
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
            return new Definition(sources, sourceExpenses, processes, costs, window, commitments, Optional.of(operation), exchange, sourceRequests);
        }
        public Definition { Objects.requireNonNull(commitments); Objects.requireNonNull(transport); Objects.requireNonNull(exchange);
            Objects.requireNonNull(window);
            sources = List.copyOf(sources); sourceExpenses = Map.copyOf(sourceExpenses);
            processes = List.copyOf(processes); costs = Map.copyOf(costs); sourceRequests = List.copyOf(sourceRequests);
        }
    }
    private record ExportRetention(List<EconomicExportPlanning.SourceSale> orders,
            List<io.farfrontier.palemirror.frontier.v3.model.economy.EconomicPlan.Export> sales) {
        ExportRetention { orders = List.copyOf(orders); sales = List.copyOf(sales); }
    }
    private interface AllocationProjection {
        Result project(ProductionChainAllocation.JointSelection domestic, Optional<ExportRetention> retained);
    }
    /** Pure captured allocation plus its ordinary business projection. Never an execution authority. */
    public static final class PortfolioAdvice {
        private final ProductionChainAllocation.PortfolioProblem problem;
        private final AllocationProjection projection;
        private final ExportRetention retained;
        private final Map<String, Long> credits, limits, essentialServices;
        private final List<ProductionServiceDemand> serviceDemands;
        private final long capabilityCredit, continuityCredit;
        private PortfolioAdvice(ProductionChainAllocation.PortfolioProblem problem,
                AllocationProjection projection, ExportRetention retained, Map<String, Long> credits, Map<String, Long> limits,
                Map<String, Long> essentialServices,
                List<ProductionServiceDemand> serviceDemands, long capabilityCredit, long continuityCredit) {
            this.problem = problem; this.projection = projection; this.retained = retained;
            this.credits = Map.copyOf(credits); this.limits = Map.copyOf(limits);
            this.essentialServices = Map.copyOf(essentialServices);
            this.serviceDemands = List.copyOf(serviceDemands);
            this.capabilityCredit = capabilityCredit; this.continuityCredit = continuityCredit;
        }
        public ProductionChainAllocation.PortfolioProblem problem() { return problem; }
        public Map<String, Long> credits() { return credits; }
        public Map<String, Long> limits() { return limits; }
        public Map<String, Long> essentialServices() { return essentialServices; }
        public List<ProductionServiceDemand> serviceDemands() { return serviceDemands; }
        public ProductionPortfolioChoice.Alternative alternative(long cash) {
            return new ProductionPortfolioChoice.Alternative(problem, credits, limits, cash, essentialServices, serviceDemands, capabilityCredit, continuityCredit);
        }
        public Result project(ProductionChainAllocation.JointSelection selected) {
            return projection.project(selected, Optional.of(retained))
                    .withPortfolio(new PortfolioAdvice(problem.withIncumbent(selected), projection, retained, credits, limits, essentialServices, serviceDemands, capabilityCredit, continuityCredit));
        }
        @Override public boolean equals(Object other) { return other instanceof PortfolioAdvice advice && problem.equals(advice.problem) && credits.equals(advice.credits) && limits.equals(advice.limits) && essentialServices.equals(advice.essentialServices) && serviceDemands.equals(advice.serviceDemands) && capabilityCredit == advice.capabilityCredit && continuityCredit == advice.continuityCredit; }
        @Override public int hashCode() { return Objects.hash(problem, credits, limits, essentialServices, serviceDemands, capabilityCredit, continuityCredit); }
    }
    public record Result(List<Request> requests, Map<String, Long> rawShortfalls, Map<String, String> blocked,
            List<EquipmentStockProjection.Deficit> toolDeficits, SupplyPlanner.Plan supply, GoodsProductionPricing.Assessment valuation,
            List<ProductionChainAllocation.PlannedProcess> chain, Map<String, Long> targets,
            Map<String, Set<String>> capacityRestoration, List<ResourceConsumptionCommitment> consumptions, List<SourcingMarket.Selection> sourcingSelections, IndependentFoodSupply independentFoodSupply, Map<String, Integer> sourceCapacity, List<EconomicExportPlanning.SourceSale> exportOrders, Optional<FoodOutlook> foodOutlook, List<ProductionWorkplace> workplaces, Set<String> pendingAssessments, List<EquipmentDemand> equipmentNeeds, Optional<Definition> definition,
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
            Map<String, Set<String>> capacityRestoration, List<ResourceConsumptionCommitment> consumptions, List<SourcingMarket.Selection> sourcingSelections, IndependentFoodSupply independentFoodSupply, Map<String, Integer> sourceCapacity, List<EconomicExportPlanning.SourceSale> exportOrders, Optional<FoodOutlook> foodOutlook, List<ProductionWorkplace> workplaces, Set<String> pendingAssessments, List<EquipmentDemand> equipmentNeeds) {
            this(requests, rawShortfalls, blocked, toolDeficits, supply, valuation, chain, targets, capacityRestoration,
                    consumptions, sourcingSelections, independentFoodSupply, sourceCapacity, exportOrders, foodOutlook,
                    workplaces, pendingAssessments, equipmentNeeds, Optional.empty());
        }
        public Result(List<Request> requests, Map<String, Long> rawShortfalls, Map<String, String> blocked,
            List<EquipmentStockProjection.Deficit> toolDeficits, SupplyPlanner.Plan supply, GoodsProductionPricing.Assessment valuation,
            List<ProductionChainAllocation.PlannedProcess> chain, Map<String, Long> targets,
            Map<String, Set<String>> capacityRestoration, List<ResourceConsumptionCommitment> consumptions, List<SourcingMarket.Selection> sourcingSelections, IndependentFoodSupply independentFoodSupply, Map<String, Integer> sourceCapacity, List<EconomicExportPlanning.SourceSale> exportOrders, Optional<FoodOutlook> foodOutlook, List<ProductionWorkplace> workplaces, Set<String> pendingAssessments) {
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
                            old.commitments(), old.transport(), Optional.of(cycle), old.sourceRequests())), coverage, portfolio, quoteNeeds);
        }
        public Result consumptions(List<ResourceConsumptionCommitment> values) {
            return new Result(requests, rawShortfalls, blocked, toolDeficits, supply, valuation, chain, targets, capacityRestoration, values, sourcingSelections, independentFoodSupply, sourceCapacity, exportOrders, foodOutlook, workplaces, pendingAssessments, equipmentNeeds, definition, coverage, portfolio, quoteNeeds);
        }
        public Result withSources(List<SourcingMarket.Selection> values) {
            return new Result(requests, rawShortfalls, blocked, toolDeficits, supply, valuation, chain, targets, capacityRestoration, consumptions, values, independentFoodSupply, sourceCapacity, exportOrders, foodOutlook, workplaces, pendingAssessments, equipmentNeeds, definition, coverage, portfolio, quoteNeeds);
        }
        public Result withPendingAssessment(String purpose) {
            var pending = new TreeSet<>(pendingAssessments); pending.add(purpose);
            return new Result(requests, rawShortfalls, blocked, toolDeficits, supply, valuation, chain, targets,
                    capacityRestoration, consumptions, sourcingSelections, independentFoodSupply, sourceCapacity, exportOrders,
                    foodOutlook, workplaces, pending, equipmentNeeds, definition, coverage, portfolio, quoteNeeds);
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
                    ProductionCommitments.NONE.protectUrgent(old.commitments().minimumUrgent()), Optional.empty(), Optional.empty(), old.sourceRequests()));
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
            Objects.requireNonNull(foodOutlook); exportOrders = List.copyOf(exportOrders); sourceCapacity = Map.copyOf(sourceCapacity); Objects.requireNonNull(independentFoodSupply); sourcingSelections = List.copyOf(sourcingSelections); consumptions = List.copyOf(consumptions);
            capacityRestoration = Map.copyOf(capacityRestoration); targets = Map.copyOf(targets); Objects.requireNonNull(valuation);
            requests = List.copyOf(requests); rawShortfalls = Map.copyOf(rawShortfalls); blocked = Map.copyOf(blocked);
            toolDeficits = List.copyOf(toolDeficits); chain = List.copyOf(chain);
        }
    }
    /** Explicit arrivals for activity-owned cargo. Only the accepting store makes it available. */
    public record TimedSupply(Set<SubjectId> accounts, Map<String, List<SupplyPlanner.Arrival>> arrivals,
            Map<String, List<SupplyPlanner.Arrival>> purchases) {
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
    private record AcceptedSupply(SupplyPlanner.Plan supply, List<SourcingMarket.Selection> selections) { }
    private final Optional<AcceptedSupply> accepted;
    private final TimedSupply timed;
    /** Execution excludes standalone capacity/outlook probes; PORTFOLIO is advisory. */
    public enum Purpose { DOMESTIC, PORTFOLIO }
    private final Purpose purpose;
    private final OptionalLong portfolioReceivables;
    private final List<TradeMarketPricing.ProspectiveExport> exports;
    private final Set<String> pendingAssessments = new TreeSet<>();
    /** Optional knowledge cannot veto already backed execution. Missing entries
     * mean unconfirmed capability; never publish a timeout as a known zero. */
    private <T> Optional<T> optionalAssessment(String purpose, java.util.function.Supplier<T> calculation) {
        try { return Optional.of(calculation.get()); }
        catch (ProductionPlanningIncomplete incomplete) { pendingAssessments.add(purpose); return Optional.empty(); }
    }
    private record PreparationBasis(Input input,SourcingMarket market,Map<String,Long> incoming,
            Optional<AcceptedSupply> accepted,TimedSupply timed) {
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
            Optional<AcceptedSupply> accepted, TimedSupply timed, List<TradeMarketPricing.ProspectiveExport> exports,
            OptionalLong portfolioReceivables) {
        this(input, market, externalIncoming, accepted, timed, exports, portfolioReceivables, Purpose.PORTFOLIO);
    }
    private OwnedProductionDemand(Input input, SourcingMarket market, Map<String, Long> externalIncoming,
            Optional<AcceptedSupply> accepted, TimedSupply timed, List<TradeMarketPricing.ProspectiveExport> exports,
            OptionalLong portfolioReceivables, Purpose purpose) {
        this(input, market, externalIncoming, accepted, timed, exports, portfolioReceivables, purpose, Optional.empty());
    }
    private OwnedProductionDemand(Input input, SourcingMarket market, Map<String, Long> externalIncoming,
            Optional<AcceptedSupply> accepted, TimedSupply timed, List<TradeMarketPricing.ProspectiveExport> exports,
            OptionalLong portfolioReceivables, Purpose purpose, Optional<Definition> compiled) {
        preparationBasis=new PreparationBasis(input,market,externalIncoming,accepted,timed);
        this.purpose = Objects.requireNonNull(purpose);
        this.portfolioReceivables = portfolioReceivables;
        this.exports = List.copyOf(exports);
        this.accepted = Objects.requireNonNull(accepted);
        this.input = input; this.timed = Objects.requireNonNull(timed); available = OwnedStockAvailability.stored(input.stock(), input.stores());
        input.rules().goodsTrade().policies().get(GoodsPolicyKind.PUBLIC_SETTLEMENT).forEach(value -> references.put(value.itemKind(), value.minimumSellPrice().raw()));
        collectCoverage();
        timed.allArrivals().forEach((kind, forecasts) -> forecasts.forEach(forecast -> incoming.merge(kind, forecast.quantity(), Math::addExact)));
        if (!input.rules().goodsTrade().supplyPlanning().commodities().keySet().containsAll(externalIncoming.keySet()) || externalIncoming.values().stream().anyMatch(value -> value < 0))
            throw new IllegalArgumentException("external supply has an undeclared commodity or negative quantity");
        externalIncoming.forEach((kind, quantity) -> incoming.merge(kind, quantity, Math::addExact));
        recipes = input.rules().production().recipes().stream().filter(value -> !(value.outcome() instanceof ProductionRecipeOutcome.Repair))
                .filter(value -> value.processingMode() == ProductionRecipe.ProcessingMode.AUTOMATIC || input.workers().stream().anyMatch(worker -> worker.capability(HumanCapability.INDUSTRY) > 0))
                .filter(value -> input.stations().stream().anyMatch(station -> supports(input.rules().production(), station.station(), value)))
                .sorted(Comparator.comparing(value -> value.id().value())).toList();
        repairRecipes = input.rules().production().recipes().stream().filter(value -> value.outcome() instanceof ProductionRecipeOutcome.Repair)
                .filter(value -> input.workers().stream().anyMatch(worker -> worker.capability(HumanCapability.INDUSTRY) > 0))
                .filter(value -> input.stations().stream().anyMatch(station -> station.station().maintenanceSlot().isPresent()
                    && supports(input.rules().production(), station.station(), value))).sorted(Comparator.comparing(value -> value.id().value())).toList();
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
            port(station, ActorContainerItemOrder.StationPort.FUEL).forEach((kind, count) -> coveredMaterials.merge(kind, count, Math::addExact));
        }
        incoming.forEach((kind, quantity) -> coveredMaterials.merge(kind, quantity, Math::addExact));
        promised.forEach((kind, quantity) -> coveredMaterials.merge(kind, quantity, Math::addExact));
        var reachable = ProductionReachability.items(candidates, coveredMaterials, Map.of(), Long.MAX_VALUE);
        var fuelChoices = new HashSet<>(reachable);
        market.offers().forEach(offer -> fuelChoices.add(offer.item()));
        accepted.ifPresent(plan -> plan.supply().preferredPurchaseQuantities().forEach((item, quantity) -> {
            if (quantity > 0) fuelChoices.add(item);
        }));
        // A conditional source may name the eventual fuel alternative without
        // supplying any of it to the executable recipe calculation.
        accepted.ifPresent(plan -> plan.selections().forEach(source -> fuelChoices.add(source.item())));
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
    private record ScopedAllocation(ProductionChainAllocation planner, Map<String, String> recipes,
            List<SupplyPlanner.Process> processes, Map<String, ProductionChainAllocation.ProcessStock> local, Map<String, RepairService> services) {
        ScopedAllocation(ProductionChainAllocation planner, Map<String, String> recipes,
                List<SupplyPlanner.Process> processes, Map<String, ProductionChainAllocation.ProcessStock> local) {
            this(planner, recipes, processes, local, Map.of());
        }
        ScopedAllocation withServices(List<RepairService> additions) {
            if (additions.isEmpty()) return this;
            var aliases = new TreeMap<>(recipes); var stocks = new TreeMap<>(local);
            var all = new ArrayList<>(processes); var keys = new HashMap<>(services);
            for (var addition : additions) {
                var service = addition.service();
                keys.put(service.key(), addition); all.addAll(service.alternatives()); stocks.putAll(service.workplaces());
                service.alternatives().forEach(process -> aliases.put(process.id(), service.key()));
            }
            return new ScopedAllocation(planner.withServices(additions.stream().map(RepairService::service).toList()),
                    Map.copyOf(aliases), List.copyOf(all), Map.copyOf(stocks), Map.copyOf(keys));
        }
        SupplyPlanner.Assessment assess(Map<String, SupplyPlanner.Stock> facts, SourcingMarket market,
                Optional<AcceptedSupply> accepted, Map<String, Long> unsecured) {
            var direct = new TreeMap<String, Long>(); facts.forEach((item, value) -> direct.put(item, value.target()));
            var planner = new SupplyPlanner();
            var scoped = market(market);
            return accepted.isPresent()
                    ? planner.reconcileScoped(facts, processes, List.of(), accepted.orElseThrow().supply(), scoped.processUnitCosts(), local, direct, unsecured)
                    : planner.assessScoped(facts, processes, List.of(), scoped, local, direct, unsecured);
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
            plan.backedRecipes().forEach((alias, count) -> backed.merge(recipes.get(alias), count, Math::addExact));
            return new SupplyPlanner.Plan(demands, plan.reserves(), plan.preferredPurchaseSpending(), plan.preferredPurchaseQuantities(),
                    plan.inputRequirements(), plan.economy(), backed);
        }
        private Optional<ProductionWorkplace.Key> workplaceKey(String process) {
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
                long limit = releases.stream().min(Comparator.comparingLong(ProductionWorkplace.Release::releasedAtTick)
                        .thenComparingLong(ProductionWorkplace.Release::startsAtTick)).map(ProductionWorkplace.Release::batches).orElse(workplace.batches());
                return new ProductionWorkplace(workplace.station(), workplace.recipe(), workplace.batches(), workplace.materials(),
                        workplace.fuels(), releases, limit, workplace.maintenanceTarget());
            }).toList();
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
            return List.copyOf(result);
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
    }
    private ScopedAllocation allocation(List<SupplyPlanner.Process> candidates) {
        return ProductionPlanningContinuation.prepared(new AllocationKey(preparationBasis,candidates),()->buildAllocation(candidates));
    }
    private ScopedAllocation buildAllocation(List<SupplyPlanner.Process> candidates) {
        var expanded = new ArrayList<SupplyPlanner.Process>(); var aliases = new TreeMap<String, String>();
        var locals = new TreeMap<String, ProductionChainAllocation.ProcessStock>();
        var stationStocks = new HashMap<SubjectId, ProductionChainAllocation.ProcessStock>();
        var catalog = input.rules().production();
        for (var process : candidates) {
            var recipe = catalog.recipes().stream().filter(value -> value.id().value().equals(process.id())).findFirst();
            if (recipe.isEmpty()) { expanded.add(process); aliases.put(process.id(), process.id()); continue; }
            for (var station : input.stations().stream().sorted(Comparator.comparing(value -> value.station().id())).toList()) {
                if (!supports(catalog, station.station(), recipe.orElseThrow())) continue;
                String id = process.id() + "@" + station.station().id().value();
                expanded.add(new SupplyPlanner.Process(id, process.product(), process.outputPerBatch(), process.inputs(),
                        process.burnTicksPerBatch(), process.fuels(), 0, process.firstOutputDelayTicks(), process.operationTicks(),
                        process.maximumBatches(), process.labourTicksPerOperation(), process.labourCapacity(), process.recipesPerOperation(),
                        process.releases(), process.finite(), process.labourLimits()));
                aliases.put(id, process.id()); locals.put(id, stationStocks.computeIfAbsent(station.station().id(), ignored -> localStock(station)));
            }
        }
        return new ScopedAllocation(new ProductionChainAllocation(expanded, present(), Map.of(), labour(candidates), Map.of(),
                referencesForPresent(), locals), Map.copyOf(aliases), List.copyOf(expanded), Map.copyOf(locals));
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
    private ProductionChainAllocation.ProcessStock localStock(ProductionStationOwnerState station) {
        var materials = port(station, ActorContainerItemOrder.StationPort.INPUT);
        // Current promises already contribute output coverage. Their inputs
        // cannot also fund a new successor during the same finite calculation.
        StationSupplyPlanning.promisedOrder(station, input.stock()).ifPresent(order -> order.materials().forEach((kind, count) ->
                materials.computeIfPresent(kind, (ignored, held) -> Math.max(0, held - count))));
        station.machine().operation().filter(operation -> !operation.transformed() && operation.materialsPresent(input.stock().resources())).flatMap(operation -> operation.inputCustody().materials())
                .ifPresent(bound -> bound.lots().forEach((lot, count) -> {
                    String kind = input.stock().resources().lots().get(lot).itemKind();
                    materials.computeIfPresent(kind, (ignored, held) -> Math.max(0, held - count));
                }));
        var fuel = port(station, ActorContainerItemOrder.StationPort.FUEL);
        long heat = station.machine().burnRemaining(input.tick()), committedHeat = 0;
        var running = station.machine().operation().filter(operation -> !operation.transformed());
        if (running.isPresent()) {
            var recipe = input.rules().production().require(running.orElseThrow().recipeId());
            int speed = StationSupplyPlanning.provisioningSpeed(input.rules(), recipe, input.workers());
            if (speed > 0) committedHeat = ProductionFuelPolicy.remainingBurnTicks(input.rules().workCatalog(), recipe, station.machine(), speed, input.tick());
        }
        if (StationSupplyPlanning.promisedOrder(station, input.stock()).isPresent()) {
            var order = StationSupplyPlanning.promisedOrder(station, input.stock()).orElseThrow(); var recipe = input.rules().production().require(order.recipe());
            if (recipe.requiresCombustion()) committedHeat = Math.addExact(committedHeat,
                    Math.multiplyExact(order.batches(), recipe.nominalBurnTicksPerBatch(input.rules().workCatalog())));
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
        if (StationSupplyPlanning.promisedOrder(station, input.stock()).filter(order -> operation.filter(current -> current.outputId().equals(order.output())).isEmpty()).isPresent()) {
            var order = StationSupplyPlanning.promisedOrder(station, input.stock()).orElseThrow(); var recipe = input.rules().production().require(order.recipe());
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
        var coverage = ProductionEquipmentCoverage.read(input.rules(), input.home(), input.equipment(), input.activities(),
                input.stations(), input.stock(), input.workers(), input.tick());
        coverage.projected().forEach(unit -> equipment.put(unit.id(), unit));
        actualEquipment = coverage.physical();
        var stored = OwnedStockAvailability.supplyCustodies(input.home(), input.stores());
        var livingActors = input.workers().stream().map(ResidentProfile::id).collect(java.util.stream.Collectors.toSet());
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
        for (var station : input.stations()) StationSupplyPlanning.promisedOrder(station, input.stock()).ifPresent(order -> {
            var recipe = input.rules().production().require(order.recipe());
            if (recipe.outcome() instanceof ProductionRecipeOutcome.Individual || recipe.outcome() instanceof ProductionRecipeOutcome.Repair) return;
            if (promisedOutputs.add(order.output()) && input.stock().allocations().retains(station.owner(), order.output())) {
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
            if (recipe.outcome() instanceof ProductionRecipeOutcome.Fungible && !operation.transformed() && promisedOutputs.add(operation.outputId())) promised.merge(recipe.product().itemKind(), (long) operation.outputQuantity(), Math::addExact);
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
                if (workBudget == null) workBudget = input.window().workTicks(SettlementDailySchedule.from(input.rules().residentLife()));
                labour.put(worker.id().value(), workBudget);
            }
        }
        var fuels = new TreeMap<String, Long>();
        if (recipe.requiresCombustion()) input.rules().production().fuels().forEach(fuel -> fuels.put(fuel.itemKind(), fuel.burnTicks()));
        if (fuels.keySet().stream().anyMatch(reachable::contains)) fuels.keySet().removeIf(kind -> !reachable.contains(kind));
        int maximum = Math.toIntExact(Math.max(1, Math.ceilDiv(input.rules().goodsTrade().supplyPlanning().maximumOrderItems(), recipe.product().quantity())));
        return new SupplyPlanner.Process(recipe.id().value(), recipe.product().itemKind(), recipe.product().quantity(), materials,
                ProductionFuelPolicy.batchBurnTicks(input.rules().workCatalog(), recipe,
                        StationSupplyPlanning.provisioningSpeed(input.rules(), recipe, input.workers())),
                fuels, heat(recipe), duration, duration, maximum,
                automatic ? 0 : duration, labour);
    }
    private record RepairService(Request request, FiniteProductionService service) { }
    private RepairService repairService(Request request, Map<String, Integer> materials) {
        var target = request.maintenance().orElseThrow(); var recipe = request.recipe();
        String key = "service:repair:" + target.id().value() + "/" + target.condition() + "/" + recipe.id().value();
        var template = process(recipe, materials);
        var alternatives = new ArrayList<SupplyPlanner.Process>();
        var workplaces = new TreeMap<String, ProductionChainAllocation.ProcessStock>();
        for (var station : input.stations().stream().sorted(Comparator.comparing(valueStation -> valueStation.station().id())).toList()) {
            if (!supports(input.rules().production(), station.station(), recipe)
                    || !maintenanceStationAvailable(input.equipment(), station.station(), target)) continue;
            String id = key + "@" + station.station().id().value();
            alternatives.add(new SupplyPlanner.Process(id, key, 1, materials, template.burnTicksPerBatch(), template.fuels(), 0,
                    template.firstOutputDelayTicks(), template.operationTicks(), 1, template.labourTicksPerOperation(), template.labourCapacity(), 1,
                    List.of(), Optional.of(new FiniteProductionCapacity(Map.of("repair-target:" + target.id().value(), 1L),
                            List.of(new FiniteProductionCapacity.Limit(1, 1))))));
            workplaces.put(id, localStock(station));
        }
        return new RepairService(request, new FiniteProductionService(key, alternatives, workplaces, input.window().ticks()));
    }
    private long heat(ProductionRecipe recipe) {
        if (!recipe.requiresCombustion()) return 0;
        return input.stations().stream().filter(station -> supports(input.rules().production(), station.station(), recipe)).mapToLong(station -> {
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
        return new OwnedProductionDemand(input, Objects.requireNonNull(market), Map.copyOf(incoming), Optional.empty(), timed, exports, OptionalLong.empty()).calculate();
    }
    public static Result calculatePortfolio(Input input, SourcingMarket market, Map<String, Long> incoming, TimedSupply timed,
            List<TradeMarketPricing.ProspectiveExport> exports, long fundedReceivables) {
        return new OwnedProductionDemand(input, market, Map.copyOf(incoming), Optional.empty(), timed, exports,
                OptionalLong.of(fundedReceivables)).calculate();
    }
    /** Mutually exclusive sale alternatives before household allocation. A
     * complete exchange trial must still prove both food prefixes and loading.
     * Existing stock and additional output enter this one finite lot once. */
    public static List<EconomicExportPlanning.SourceSale> exchangeSales(Input input, Map<String, Long> incoming, TimedSupply timed,
            List<TradeMarketPricing.ProspectiveExport> quotes, long labour) {
        var demand = new OwnedProductionDemand(input, SourcingMarket.none(), incoming, Optional.empty(), timed, List.of(), OptionalLong.empty());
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

    /** Add the selected transport's provision need without choosing another
     * procurement portfolio or treating its conditional goods as arrivals. */
    public static Result reconcile(Input input, Result decision, Map<String, Long> incoming, TimedSupply timed) {
        return reconcile(input, decision, incoming, timed, List.of());
    }
    public static Result reconcile(Input input, Result decision, Map<String, Long> incoming, TimedSupply timed,
            List<TradeMarketPricing.ProspectiveExport> exports) {
        return new OwnedProductionDemand(input, SourcingMarket.none(), Map.copyOf(incoming),
                Optional.of(new AcceptedSupply(decision.supply(), decision.sourcingSelections())), timed, exports,
                decision.foodOutlook().isPresent() ? OptionalLong.of(0) : OptionalLong.empty())
                .calculate().withSources(decision.sourcingSelections());
    }
    public static Result calculateDomestic(Input input, SourcingMarket market, Map<String, Long> incoming, TimedSupply timed) {
        return calculateDomestic(input, market, incoming, timed, List.of());
    }
    public static Result calculateDomestic(Input input, SourcingMarket market, Map<String, Long> incoming, TimedSupply timed,
            List<TradeMarketPricing.ProspectiveExport> exports) {
        return new OwnedProductionDemand(input, market, Map.copyOf(incoming), Optional.empty(), timed,
                exports, OptionalLong.empty(), Purpose.DOMESTIC).calculate();
    }
    /** Physical comparison advice, not an executable production decision.
     * Mandatory loads, attainable near-term meals and equipment remain backed;
     * free household roots are left to the shared portfolio objective. The
     * consumer must project the common solver's witness before adoption. */
    public static Result prepareComparison(Input input, SourcingMarket market, Map<String, Long> incoming, TimedSupply timed) {
        return new OwnedProductionDemand(input, market, Map.copyOf(incoming), Optional.empty(), timed,
                List.of(), OptionalLong.empty(), Purpose.DOMESTIC).calculate(true);
    }
    public static Result reconcileDomestic(Input input, Result decision, Map<String, Long> incoming, TimedSupply timed) {
        return reconcileDomestic(input, decision, incoming, timed, List.of());
    }
    public static Result reconcileDomestic(Input input, Result decision, Map<String, Long> incoming, TimedSupply timed,
            List<TradeMarketPricing.ProspectiveExport> exports) {
        return new OwnedProductionDemand(input, SourcingMarket.none(), Map.copyOf(incoming),
                Optional.of(new AcceptedSupply(decision.supply(), decision.sourcingSelections())),
                timed, exports, OptionalLong.empty(), Purpose.DOMESTIC).calculate().withSources(decision.sourcingSelections());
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
                Optional.of(new AcceptedSupply(proposal.supply(), proposal.sourcingSelections())), timed,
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
        var targets = new TreeMap<>(roots);
        var selected = proposal.chain().stream().collect(java.util.stream.Collectors.toMap(ProductionChainAllocation.PlannedProcess::process, value -> value));
        var scoped = allocation(processes.stream().filter(process -> selected.containsKey(process.id())).toList());
        var continuing = new HashSet<SubjectId>();
        var completionFuels = new HashMap<SubjectId, Map<String, Long>>();
        var obligations = completionDependencies(proposal, continuing, completionFuels);
        var facts = stockFacts(targets);
        var limits = new TreeMap<String, SupplyPlanner.ProcessLimit>();
        scoped.recipes().forEach((alias, original) -> limits.put(alias, new SupplyPlanner.ProcessLimit(original,
                Math.min(selected.get(original).batches(), remainingBatches.getOrDefault(original, 0L)), selected.get(original).fuels().keySet())));
        var assessment = new SupplyPlanner().reconcileScoped(facts, scoped.processes(), obligations,
                proposal.supply(), scoped.market(SourcingMarket.none()).processUnitCosts(), scoped.local(), targets, unsecured, limits);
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
        var pending = new TreeSet<>(proposal.pendingAssessments()); pending.add("EXECUTION_REPROJECTED");
        var workplaces = new ArrayList<>(scoped.workplaces(assessment.processes(), proposal.workplaces()));
        workplaces.addAll(repairWorkplaces);
        return new Execution(new Result(requests, raw, proposal.blocked(), currentDeficits, plan, proposal.valuation(), chain, roots,
                proposal.capacityRestoration(), proposal.consumptions(), proposal.sourcingSelections(), IndependentFoodSupply.EMPTY,
                Map.of(), proposal.definition().flatMap(Definition::exchange).isPresent() ? proposal.exportOrders() : List.of(), Optional.empty(), workplaces, pending, proposal.equipmentNeeds(), proposal.definition().map(old -> new Definition(input.sources(), input.sourceExpenses(),
                        processes, costs, input.window(), input.commitments(), old.transport(), old.exchange(), old.sourceRequests()))), continuing, completionFuels);
    }
    /** Missing inputs of admitted work use the existing supply dependency path.
     * Port contents stay local; neither an output promise nor its ingredients
     * are duplicated as another production request. */
    private List<SupplyPlanner.Dependency> completionDependencies(Result proposal, Set<SubjectId> continuing,
            Map<SubjectId, Map<String, Long>> completionFuels) {
        record Heating(SubjectId step, String product, long heat) { }
        var result = new ArrayList<SupplyPlanner.Dependency>();
        var heldFuel = new HashMap<String, Long>();
        available.forEach((item, quantity) -> heldFuel.put(item, (long) quantity));
        // An admitted ingredient is unavailable as another order's combustible.
        for (var station : input.stations()) {
            var materials = port(station, ActorContainerItemOrder.StationPort.INPUT);
            StationSupplyPlanning.promisedOrder(station, input.stock())
                    .filter(value -> input.stock().allocations().retains(station.owner(), value.output()))
                    .ifPresent(order -> order.materials().forEach((item, count) ->
                            heldFuel.computeIfPresent(item, (ignored, held) -> Math.max(0,
                                    held - Math.max(0, count - materials.getOrDefault(item, 0L))))));
        }
        for (var station : input.stations().stream().sorted(Comparator.comparing(value -> value.station().id())).toList()) {
            var heating = new ArrayList<Heating>();
            var operation = station.machine().operation().filter(value -> !value.transformed());
            operation.ifPresent(value -> {
                var recipe = input.rules().production().require(value.recipeId());
                int speed = StationSupplyPlanning.provisioningSpeed(input.rules(), recipe, input.workers());
                if (recipe.requiresCombustion() && speed > 0) heating.add(new Heating(value.outputId(), recipe.product().itemKind(),
                        ProductionFuelPolicy.remainingBurnTicks(input.rules().workCatalog(), recipe, station.machine(), speed, input.tick())));
            });
            var order = StationSupplyPlanning.promisedOrder(station, input.stock())
                    .filter(value -> input.stock().allocations().retains(station.owner(), value.output()));
            order.ifPresent(value -> {
                var recipe = input.rules().production().require(value.recipe());
                var materials = port(station, ActorContainerItemOrder.StationPort.INPUT);
                continuing.add(value.output());
                value.materials().forEach((item, count) -> {
                    long missing = Math.max(0, count - materials.getOrDefault(item, 0L));
                    if (missing > 0) result.add(new SupplyPlanner.Dependency(recipe.product().itemKind(), item, missing, SupplyPlanner.Reason.PRODUCTION_INPUT));
                });
                int speed = StationSupplyPlanning.provisioningSpeed(input.rules(), recipe, input.workers());
                if (recipe.requiresCombustion() && speed > 0) heating.add(new Heating(value.output(), recipe.product().itemKind(),
                        Math.multiplyExact(value.batches(), ProductionFuelPolicy.batchBurnTicks(input.rules().workCatalog(), recipe, speed))));
            });
            var fuel = port(station, ActorContainerItemOrder.StationPort.FUEL);
            long localHeat = StationSupplyPlanning.heatAtPort(input.rules().production(), station, input.stock(), input.tick());
            for (var need : heating) {
                long heat = Math.max(0, need.heat() - localHeat);
                localHeat = Math.max(0, localHeat - need.heat());
                if (heat == 0) continue;
                var fuels = new TreeMap<String, Long>();
                input.rules().production().fuels().stream().filter(value -> !value.itemKind().equals(need.product()))
                        .forEach(value -> fuels.put(value.itemKind(), value.burnTicks()));
                var selectedFuels = new TreeMap<String, Long>();
                proposal.chain().stream().filter(value -> value.product().equals(need.product()))
                        .flatMap(value -> value.fuels().keySet().stream()).filter(fuels::containsKey)
                        .forEach(item -> selectedFuels.put(item, fuels.get(item)));
                var selected = FuelRequirement.select(heat, selectedFuels.isEmpty() ? fuels : selectedFuels,
                        item -> Math.addExact(heldFuel.getOrDefault(item, 0L), incoming.getOrDefault(item, 0L)));
                var provision = FuelRequirement.provision(heat, fuels, selected.item(), item -> heldFuel.getOrDefault(item, 0L));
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
    private Result calculate() {
        return calculate(false);
    }
    private Result calculate(boolean comparisonFrame) {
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
        var repairByKey = new TreeMap<String, RepairService>();
        var equipmentServices = new ArrayList<ProductionServiceDemand>();
        var admittedRecipes = processes.stream().map(SupplyPlanner.Process::id).collect(java.util.stream.Collectors.toSet());
        long labourValue = input.rules().goodsTrade().supplyPlanning().sourcing().orElseThrow().labourValuePerTick();
        for (var deficit : deficits) {
            var serviceOptions = new EquipmentServiceOptions(deficit, input.rules(), actualEquipment, input.window().ticks());
            for (var tool : input.rules().tools().definitions().values().stream().sorted(Comparator.comparing(ToolDefinition::itemKind)).toList()) {
                if (!deficit.demand().supports(tool)) continue;
                long usable = deficit.demand().usableWear(tool, tool.pristine());
                if (usable == 0) continue;
                boolean local = recipes.stream().anyMatch(recipe -> admittedRecipes.contains(recipe.id().value())
                        && recipe.outcome() instanceof ProductionRecipeOutcome.Individual && recipe.product().itemKind().equals(tool.itemKind()));
                if (!local && deficit.demand().acquisition() == EquipmentDemand.Acquisition.PRODUCE_LOCAL) continue;
                long quantity = Math.min(input.rules().goodsTrade().supplyPlanning().maximumOrderItems(),
                        Math.max(deficit.missingUnits(), Math.ceilDiv(deficit.missingWear(), usable)));
                serviceOptions.add(tool.itemKind(), quantity, usable, 1, EquipmentWearValuation.workPerWear(deficit.demand(), tool, labourValue));
            }
            for (var recipe : repairRecipes) {
                var tool = input.rules().tools().require(recipe.product().itemKind());
                if (!deficit.demand().supports(tool)) continue;
                for (var state : input.equipment()) {
                    if (state.retired() || state.nativePending()) continue;
                    var item = state.item();
                    if (!item.economicOwnerId().equals(input.home()) || !item.itemKind().equals(tool.itemKind()) || item.condition().damage() == 0
                            || !maintenanceCandidate(state, item, recipe, deficit.demand())) continue;
                    if (input.stations().stream().noneMatch(station -> supports(input.rules().production(), station.station(), recipe)
                            && maintenanceStationAvailable(input.equipment(), station.station(), item))) continue;
                    long before = deficit.demand().usableWear(tool, item.condition());
                    long after = deficit.demand().usableWear(tool, ((ProductionRecipeOutcome.Repair) recipe.outcome()).repaired(item.condition()));
                    if (after <= before) continue;
                    boolean readyNow = input.stations().stream().anyMatch(station -> ready(input.rules(), input.stock(), input.stores(), station, recipe, 1000, input.tick()));
                    var materials = recipe.allocate(available, 1).map(ProductionMaterialAllocation::quantities)
                            .orElseGet(() -> ProductionRecipeInputs.select(recipe, references::get));
                    var candidate = repairService(new Request(recipe, 1, readyNow, Optional.of(item)), materials);
                    var service = repairByKey.computeIfAbsent(candidate.service().key(), ignored -> candidate);
                    serviceOptions.add(service.service().key(), 1, after - before, before == 0 ? 1 : 0,
                            EquipmentWearValuation.workPerWear(deficit.demand(), tool, labourValue));
                }
            }
            var service = serviceOptions.demand();
            if (service.isEmpty()) blocked.put(deficit.demand().pool(), "NO_SUPPORTED_EQUIPMENT_OPTION");
            service.ifPresent(demand -> {
                equipmentServices.add(demand);
                demand.optionLimits().forEach((item, quantity) -> {
                    if (!item.startsWith("service:")) equipmentBounds.merge(item, quantity, Math::addExact);
                });
            });
        }
        var repairServices = List.copyOf(repairByKey.values());
        // Freeze consumer roots separately from transient station obligations.
        // Every independent current order contributes its own still-undelivered
        // inputs once; completed or already delivered obligations disappear.
        var roots = new TreeMap<>(targets);
        targets.clear(); targets.putAll(roots);
        addStationInputs(targets);
        var facts = stockFacts(targets);
        var foodRate = input.consumableTargets().containsKey(FoodCatalog.BREAD)
                ? HouseholdFoodDemand.breadConsumption(input.rules(), input.workers(), input.tick()) : SupplyReservePlanner.Rate.ZERO;
        var scopedAssessment = allocation(processes);
        var assessment = scopedAssessment.assess(facts, sourcing, accepted, unsecured);
        // Discovery needs no second finance projection. Only the selected
        // physical programme below receives ordinary economic advice.
        var preliminaryPlan = scopedAssessment.publicPlan(assessment.plan());
        var byId = recipes.stream().collect(java.util.stream.Collectors.toMap(recipe -> recipe.id().value(), recipe -> recipe));
        // Select a single finite branch across roots. Retain its actual recursive
        // fuel choices: per-station advice must not independently spend the same
        // conversion feedstock as raw fuel.
        var selections = accepted.map(AcceptedSupply::selections).orElse(assessment.sourcingSelections());
        var selectedPurchases = SourcingMarket.readyArrivals(selections, preliminaryPlan.preferredPurchaseQuantities());
        var purchases = new TreeMap<>(selectedPurchases);
        timed.purchases().forEach((item, lots) -> { var combined = new ArrayList<>(purchases.getOrDefault(item, List.of())); combined.addAll(lots); purchases.put(item, List.copyOf(combined)); });
        // An archer's carried magazine or an accepted order covers its own
        // target. Without an ETA it cannot release inputs for another job.
        var undatedTargets = new HashMap<>(incoming);
        timed.allArrivals().forEach((item, cargo) -> cargo.forEach(lot ->
                undatedTargets.merge(item, -lot.quantity(), Math::addExact)));
        promised.forEach((item, count) -> undatedTargets.merge(item, count - Math.min(
                unsecured.getOrDefault(item, 0L), preliminaryPlan.preferredPurchaseQuantities().getOrDefault(item, 0L)), Math::addExact));
        // Carried goods and already backed orders reduce the household root.
        // Preserve their coverage in the witness; a deferred purchase does not.
        var backedCoverage = new TreeMap<>(incoming);
        timed.allArrivals().forEach((item, cargo) -> cargo.forEach(lot -> backedCoverage.merge(item, -lot.quantity(), Math::addExact)));
        promised.forEach((item, quantity) -> backedCoverage.merge(item, Math.max(0, quantity - unsecured.getOrDefault(item, 0L)), Math::addExact));
        preliminaryPlan.preferredPurchaseQuantities().forEach((item, count) -> {
            long dated = selectedPurchases.getOrDefault(item, List.of()).stream().mapToLong(SupplyPlanner.Arrival::quantity).sum();
            undatedTargets.merge(item, count - dated, Math::addExact);
        });
        var scoped = scopedAssessment.withServices(repairServices);
        var repairKeys = repairServices.stream().map(service -> service.service().key()).collect(java.util.stream.Collectors.toSet());
        var quoteFacts = new TreeMap<>(facts);
        unsecured.forEach((item, quantity) -> {
            var stock = quoteFacts.get(item);
            quoteFacts.put(item, new SupplyPlanner.Stock(stock.available(), stock.incoming(), Math.max(0, stock.promisedProduction() - quantity),
                    stock.target(), stock.protectedMinimum(), stock.consumptionUnits(), stock.consumptionPeriodTicks(), stock.policy(), stock.arrivals(), stock.plannedReorderPoint(), stock.requiredInput()));
        });
        var discovery = new SupplyPlanner().quoteAlternatives(quoteFacts, scoped.processes(), targets, equipmentServices, input.window().ticks());
        var prefix = scoped.planner().costing(new ProductionChainAllocation.Costing(
                input.rules().goodsTrade().supplyPlanning().sourcing().orElseThrow().labourValuePerTick(), input.sourceExpenses()))
                .excludingLabour(input.commitments().absences()).withArrivals(timed.arrivals());
        var obligationCoverage = new ArrayList<DomesticProductionCoverage.Obligation>();
        var datedInputs = new TreeMap<Long, Map<String, Long>>();
        input.commitments().loading().forEach(lot -> datedInputs.computeIfAbsent(Math.min(input.window().ticks(), lot.afterTicks()), ignored -> new TreeMap<>())
                .merge(lot.item(), lot.quantity(), Math::addExact));
        var committedQuantities = new TreeMap<String, Long>(); boolean commitmentsOptimal = true;
        var constraintStatus = DomesticProductionCoverage.ConstraintStatus.FEASIBLE;
        for (var date : datedInputs.entrySet()) {
            var requiredInputs = date.getValue().entrySet().stream().map(lot -> new ProductionChainAllocation.Request(lot.getKey(), lot.getValue(), date.getKey(),
                    scoped.ids(processes.stream().filter(process -> process.product().equals(lot.getKey())).map(SupplyPlanner.Process::id)
                            .collect(java.util.stream.Collectors.toSet())), 0)).toList();
            var committed = prefix.allocateRequiredAll(requiredInputs);
            for (var required : requiredInputs) {
                long allocated = committed.quantities().getOrDefault(required.item(), 0L);
                obligationCoverage.add(new DomesticProductionCoverage.Obligation(DomesticProductionCoverage.ObligationKind.LOADING,
                        required.item(), required.maximum(), 0, allocated, Math.addExact(input.tick(), date.getKey()),
                        DomesticProductionCoverage.ConstraintStatus.FEASIBLE.require(allocated >= required.maximum(), committed.coverageOptimal()),
                        committed.query().orElse("")));
            }
            constraintStatus = constraintStatus.require(requiredInputs.stream().allMatch(required ->
                    committed.quantities().getOrDefault(required.item(), 0L) >= required.maximum()), committed.coverageOptimal());
            committed.quantities().forEach((item, quantity) -> committedQuantities.merge(item, quantity, Math::addExact));
            commitmentsOptimal &= committed.coverageOptimal(); prefix = committed.next();
        }
        var beforeDomestic = prefix;
        prefix = prefix.withPurchases(purchases);
        var productionRoots = new ArrayList<ProductionChainAllocation.Request>();
        for (var root : targets.entrySet()) {
            long wanted = Math.max(0L, root.getValue() - undatedTargets.getOrDefault(root.getKey(), 0L)
                    - input.commitments().addedTargets().getOrDefault(root.getKey(), 0L) - input.commitments().coveredDemand().getOrDefault(root.getKey(), 0L));
            if (wanted == 0) continue;
            var alternatives = processes.stream().filter(process -> process.product().equals(root.getKey()))
                    .map(SupplyPlanner.Process::id).collect(java.util.stream.Collectors.toSet());
            int priority = root.getKey().equals(FoodCatalog.BREAD) ? 0 : restores.containsKey(root.getKey()) ? 1 : 2;
            productionRoots.add(new ProductionChainAllocation.Request(root.getKey(), wanted, input.window().ticks(), scoped.ids(alternatives), priority));
        }
        equipmentBounds.forEach((item, quantity) -> productionRoots.add(new ProductionChainAllocation.Request(item, quantity,
                input.window().ticks(), scoped.ids(processes.stream().filter(process -> process.product().equals(item))
                        .map(SupplyPlanner.Process::id).collect(java.util.stream.Collectors.toSet())), 1)));
        repairServices.forEach(service -> productionRoots.add(new ProductionChainAllocation.Request(service.service().key(), 1,
                service.service().deadline(), service.service().processes(), 1)));
        var due = new ArrayList<ProductionChainAllocation.Request>();
        if (input.consumableTargets().containsKey(FoodCatalog.BREAD)) {
            var food = HouseholdFoodDemand.calculate(input.rules(), input.workers(), input.activities(), input.stock(), input.tick());
            productionRoots.stream().filter(root -> root.item().equals(FoodCatalog.BREAD)).findFirst().ifPresent(root -> {
                long quantity = Math.min(root.maximum(), Math.max(0, food.breadImmediate() - input.commitments().urgentCoverage().getOrDefault(FoodCatalog.BREAD, 0L)));
                long deadline = Math.min(root.deadline(), input.rules().goodsTrade().supplyPlanning().require(FoodCatalog.BREAD).leadTicks());
                if (quantity > 0) due.add(new ProductionChainAllocation.Request(root.item(), quantity, deadline, root.allowed(), root.priority()));
            });
        }
        // These are cumulative household minima, not additional consumption.
        // Previous dated cargo goals remain hard constraints in the same CP
        // model; their ingredients and workers may be rearranged to meet both.
        long carriedBread = Math.max(0, incoming.getOrDefault(FoodCatalog.BREAD, 0L)
                - timed.allArrivals().getOrDefault(FoodCatalog.BREAD, List.of()).stream().mapToLong(SupplyPlanner.Arrival::quantity).sum());
        var urgentCredits = new TreeMap<>(input.commitments().urgentCoverage());
        if (carriedBread > 0) urgentCredits.merge(FoodCatalog.BREAD, carriedBread, Math::addExact);
        var floors = new TreeMap<Long, Map<String, Long>>();
        for (var minimum : input.commitments().minimumUrgent()) {
            long date = Math.min(input.window().ticks(), Math.max(0, minimum.deadlineTick() - input.tick()));
            floors.computeIfAbsent(date, ignored -> new TreeMap<>()).merge(minimum.item(), minimum.remaining(input.stock().allocations()), Math::max);
        }
        var protectedDomestic = new TreeMap<String, Long>();
        boolean floorsOptimal = true;
        for (var date : floors.entrySet()) {
            var required = new ArrayList<ProductionChainAllocation.Request>();
            for (var floor : date.getValue().entrySet()) {
                var root = productionRoots.stream().filter(value -> value.item().equals(floor.getKey())).findFirst();
                long credits = urgentCredits.getOrDefault(floor.getKey(), 0L);
                long need = root.map(ProductionChainAllocation.Request::maximum).orElse(0L) + credits;
                long remaining = Math.max(0, Math.min(need, floor.getValue()) - credits - protectedDomestic.getOrDefault(floor.getKey(), 0L));
                if (remaining > 0) required.add(new ProductionChainAllocation.Request(floor.getKey(), remaining,
                        date.getKey(), root.orElseThrow().allowed(), 0));
            }
            if (required.isEmpty()) continue;
            var selected = prefix.allocateRequiredAll(required);
            for (var minimum : required) {
                long allocated = selected.quantities().getOrDefault(minimum.item(), 0L);
                obligationCoverage.add(new DomesticProductionCoverage.Obligation(DomesticProductionCoverage.ObligationKind.HOUSEHOLD_MINIMUM,
                        minimum.item(), minimum.maximum(), urgentCredits.getOrDefault(minimum.item(), 0L) + protectedDomestic.getOrDefault(minimum.item(), 0L),
                        allocated, Math.addExact(input.tick(), date.getKey()),
                        DomesticProductionCoverage.ConstraintStatus.FEASIBLE.require(allocated >= minimum.maximum(), selected.coverageOptimal()),
                        selected.query().orElse("")));
            }
            constraintStatus = constraintStatus.require(required.stream().allMatch(value ->
                    selected.quantities().getOrDefault(value.item(), 0L) >= value.maximum()), selected.coverageOptimal());
            selected.quantities().forEach((item, quantity) -> protectedDomestic.merge(item, quantity, Math::addExact));
            floorsOptimal &= selected.coverageOptimal(); prefix = selected.next();
        }
        var remainingRoots = productionRoots.stream().map(root -> new ProductionChainAllocation.Request(root.item(),
                Math.max(0, root.maximum() - protectedDomestic.getOrDefault(root.item(), 0L)), root.deadline(), root.allowed(), root.priority()))
                .filter(root -> root.maximum() > 0).toList();
        var remainingDue = due.stream().map(root -> new ProductionChainAllocation.Request(root.item(),
                Math.max(0, root.maximum() - protectedDomestic.getOrDefault(root.item(), 0L)), root.deadline(), root.allowed(), root.priority()))
                .filter(root -> root.maximum() > 0).toList();
        var finalConstraints = constraintStatus;
        boolean finalCommitmentsOptimal = commitmentsOptimal, finalFloorsOptimal = floorsOptimal;
        var portfolioPrefix = prefix;
        var project = new AllocationProjection() {
        @Override public Result project(ProductionChainAllocation.JointSelection domestic, Optional<ExportRetention> retained) {
            var shared = domestic.next();
            var selectedRoots = new TreeMap<>(roots);
            var equipmentProducts = equipmentServices.stream().flatMap(service -> service.optionLimits().keySet().stream())
                    .filter(item -> !repairKeys.contains(item)).collect(java.util.stream.Collectors.toSet());
            for (var item : equipmentProducts) {
                long quantity = domestic.quantities().getOrDefault(item, 0L);
                if (quantity > 0) selectedRoots.put(item, quantity); else selectedRoots.remove(item);
            }
            var executionRoots = new TreeMap<>(selectedRoots);
            for (var step : shared.plannedProcesses()) if (repairKeys.contains(step.product())) {
                step.inputs().forEach((item, quantity) -> executionRoots.merge(item, quantity, Math::addExact));
                step.fuels().forEach((item, quantity) -> executionRoots.merge(item, quantity, Math::addExact));
            }
            addStationInputs(selectedRoots);
            var selectedFacts = stockFacts(selectedRoots);
            var selectedPurchases = domestic.purchases().isEmpty() ? selections
                    : domestic.purchases().stream().map(ProductionPurchaseOptions.Choice::selection).toList();
            var selectedSupply = SupplyPlanner.describeSelected(selectedFacts, scoped.processes(), shared, repairKeys, selectedPurchases, unsecured);
            var plan = scoped.publicPlan(describePlan(selectedFacts, scoped, new SupplyPlanner.Assessment(selectedSupply, List.of(), selectedPurchases)));
            if (!domestic.coverageOptimal()) pendingAssessments.add("DOMESTIC_COVERAGE");
            long coveredMeals = domestic.quantities().getOrDefault(FoodCatalog.BREAD, 0L) + protectedDomestic.getOrDefault(FoodCatalog.BREAD, 0L);
            var coverageTargets = new TreeMap<String, Long>(); var coveragePriorities = new TreeMap<String, Integer>();
            productionRoots.stream().filter(root -> !repairKeys.contains(root.item())).forEach(root -> {
                coverageTargets.put(root.item(), root.maximum()); coveragePriorities.put(root.item(), root.priority()); });
            var covered = new TreeMap<>(domestic.quantities()); covered.keySet().removeAll(repairKeys);
            protectedDomestic.forEach((item, quantity) -> covered.merge(item, quantity, Math::addExact));
            backedCoverage.forEach((item, quantity) -> { if (quantity > 0) covered.merge(item, quantity, Math::addExact); });
            input.commitments().coveredDemand().forEach((item, quantity) -> covered.merge(item, quantity, Math::addExact));
            var urgentCovered = new TreeMap<>(domestic.nearTerm());
            protectedDomestic.forEach((item, quantity) -> urgentCovered.merge(item, quantity, Math::addExact));
            // Only currently held undated food can meet the immediate need.
            if (carriedBread > 0) urgentCovered.merge(FoodCatalog.BREAD, carriedBread, Math::addExact);
            input.commitments().urgentCoverage().forEach((item, quantity) -> urgentCovered.merge(item, quantity, Math::addExact));
            covered.replaceAll((item, quantity) -> Math.min(quantity, Math.max(0, targets.getOrDefault(item, 0L) - input.commitments().addedTargets().getOrDefault(item, 0L))));
            if (urgentCovered.containsKey(FoodCatalog.BREAD)) urgentCovered.computeIfPresent(FoodCatalog.BREAD, (item, quantity) -> Math.min(quantity,
                    HouseholdFoodDemand.calculate(input.rules(), input.workers(), input.activities(), input.stock(), input.tick()).breadImmediate()));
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
            if (purpose == Purpose.PORTFOLIO && maximum > 0 && (portfolioReceivables.isPresent() || !exports.isEmpty() || accepted.isPresent())) {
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
                        if (!extra.coverageOptimal()) pendingAssessments.add("SOURCE_CAPACITY:" + item);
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
            } else if (!exports.isEmpty()) {
                final var base = shared;
                var outlook = optionalAssessment("EXPORT_EXTENSION", () -> EconomicExportPlanning.extendSources(base, scoped.processes(), scoped.market(sourcing).processUnitCosts(), exports, reserve, exportLimits, input.tick(), input.window().ticks(),
                        maximum, policy.sourcing().orElseThrow().labourValuePerTick()));
                if (outlook.isPresent()) {
                    shared = outlook.orElseThrow().allocation(); exportOrders = outlook.orElseThrow().orders();
                    if (plan.economy().isPresent()) publishedPlan = plan.withEconomy(plan.economy().orElseThrow().withExportOutlook(outlook.orElseThrow().sales()));
                } else if (plan.economy().isPresent()) {
                    publishedPlan = plan.withEconomy(plan.economy().orElseThrow().withExportOutlook(List.of()));
                }
            }
            if (exports.isEmpty() && accepted.isPresent() && plan.economy().isPresent())
                publishedPlan = plan.withEconomy(plan.economy().orElseThrow().withExportOutlook(List.of()));
            var selectedChain = scoped.recipes(shared);
            var chosen = selectedChain.stream().collect(java.util.stream.Collectors.toMap(ProductionChainAllocation.PlannedProcess::process, java.util.function.Function.identity()));
            var requests = new ArrayList<Request>();
            repairServices.stream().filter(service -> domestic.quantities().getOrDefault(service.service().key(), 0L) > 0)
                    .map(RepairService::request).forEach(requests::add);
            var raw = new TreeMap<String, Long>();
            // These are open source-development needs, not work grants. A
            // missing producer must remain discoverable even when the chosen
            // physical programme cannot yet manufacture its downstream output.
            var openTargets = new TreeMap<String, Long>();
            targets.forEach((item, quantity) -> {
                long supplied = domestic.quantities().getOrDefault(item, 0L) + protectedDomestic.getOrDefault(item, 0L)
                        + input.commitments().coveredDemand().getOrDefault(item, 0L)
                        + committedQuantities.getOrDefault(item, 0L);
                if (quantity > supplied) openTargets.put(item, quantity - supplied);
            });
            var openServices = equipmentServices.stream().flatMap(service -> service.remaining(
                    domestic.serviceAssignments().getOrDefault(service.key(), Map.of())).stream()).toList();
            var residual = shared.footprint().map(ProductionChainAllocation.Footprint::unallocatedSharedSupply).orElse(Map.of());
            var residualFacts = new TreeMap<String, SupplyPlanner.Stock>();
            facts.forEach((item, stock) -> residualFacts.put(item, new SupplyPlanner.Stock(residual.getOrDefault(item, 0L), Math.max(0, backedCoverage.getOrDefault(item, 0L)), 0,
                    0, 0, 0, 1, stock.policy())));
            var openSources = new SupplyPlanner().quoteAlternatives(residualFacts, scoped.processes(), openTargets, openServices, input.window().ticks());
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
            var coverage = new DomesticProductionCoverage(input.tick(), input.window().ticks(), urgentCovered, covered,
                    coverageTargets, coveragePriorities, finalConstraints == DomesticProductionCoverage.ConstraintStatus.FEASIBLE,
                    finalCommitmentsOptimal && finalFloorsOptimal && domestic.coverageOptimal(), finalConstraints, obligationCoverage, shared.footprint(), shared.expenditure());
            var problem = portfolioPrefix.portfolioProblem(remainingRoots, remainingDue, domestic, shared);
            var retainedExports = new ExportRetention(exportOrders, publishedPlan.economy().map(value -> value.exports()).orElse(List.of()));
            var serviceCredits = new TreeMap<>(protectedDomestic);
            backedCoverage.forEach((item, quantity) -> { if (quantity > 0) serviceCredits.merge(item, quantity, Math::addExact); });
            input.commitments().coveredDemand().forEach((item, quantity) -> serviceCredits.merge(item, quantity, Math::addExact));
            var serviceLimits = new TreeMap<>(targets);
            serviceLimits.replaceAll((item, quantity) -> Math.max(0, quantity - input.commitments().addedTargets().getOrDefault(item, 0L)));
            equipmentServices.forEach(demand -> demand.optionLimits().keySet().forEach(serviceLimits::remove));
            // Metabolic service is a need, not optional resale profit. Keep it
            // distinct from reserve targets, road provisions and monetary values.
            // This target is for the shared horizon; early household commitments
            // above retain their own real deadlines.
            var essential = input.consumableTargets().containsKey(FoodCatalog.BREAD) && serviceLimits.containsKey(FoodCatalog.BREAD)
                    ? Map.of(FoodCatalog.BREAD, Math.max(foodRate.over(input.window().ticks()),
                            HouseholdFoodDemand.calculate(input.rules(), input.workers(), input.activities(), input.stock(), input.tick()).breadImmediate()))
                    : Map.<String, Long>of();
            return new Result(requests, raw, blocked, deficits, publishedPlan,
                    GoodsProductionPricing.assess(valuations, processes, plan, costs), selectedChain, executionRoots, restores, List.of(), selectedPurchases,
                    independent, sourceCapacity, exportOrders, outlook, scoped.workplaces(shared, input.tick()), pendingAssessments, input.equipmentNeeds(), Optional.of(new Definition(input.sources(), input.sourceExpenses(), processes, costs, input.window(), input.commitments(), Optional.empty(), Optional.empty(),
                            SourceProductionRequest.select(input.sourceWitnesses(), selectedChain))), Optional.of(coverage))
                    .withQuoteNeeds(new SupplyPlanner.Plan(discovery))
                    .withPortfolio(new PortfolioAdvice(problem, this, retainedExports, serviceCredits, serviceLimits, essential, equipmentServices, capabilityCredit, continuityCredit));
        }
        };
        if (comparisonFrame) {
            var early = prefix.allocateAll(remainingDue);
            return project.project(new ProductionChainAllocation.JointSelection(early.next(), early.quantities(),
                    early.coverageOptimal(), early.quantities()), Optional.empty());
        }
        var early = prefix.allocateAll(remainingDue);
        var seed = project.project(new ProductionChainAllocation.JointSelection(early.next(), early.quantities(),
                early.coverageOptimal(), early.quantities()), Optional.empty());
        var values = io.farfrontier.palemirror.frontier.v3.model.economy.HouseholdServiceValuation.read(
                input.rules(), processes, seed.coverage().orElseThrow());
        var advice = seed.portfolio().orElseThrow();
        var choice = ProductionPortfolioChoice.optimize(advice.alternative(0), values.unitValues());
        return choice.commonWitness() ? advice.project(choice.alternatives().getFirst().allocation())
                : seed.withPendingAssessment("DOMESTIC_COMMON_OBJECTIVE");
    }
    private void addStationInputs(Map<String, Long> targets) {
        for (var station : input.stations()) StationSupplyPlanning.promisedOrder(station, input.stock()).ifPresent(order -> {
            var account = ContainerResourceAccounts.id(station.station().custody(ActorContainerItemOrder.StationPort.INPUT));
            order.materials().forEach((kind, count) -> {
                int held = input.stock().resources().accounts().containsKey(account) ? input.stock().resources().unclaimedQuantity(account, input.home(), kind) : 0;
                targets.merge(kind, (long) Math.max(0, count - held), Math::addExact);
            });
        });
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
        if (!independent.capacity().containsKey(bread) || pendingAssessments.contains("INDEPENDENT_FOOD:" + bread)) return Optional.empty();
        long physical = independent.capacity().get(bread);
        long conditional = physical;
        if (!purchases.isEmpty()) {
            var candidate = scoped.planner().withArrivals(timed.arrivals()).withArrivals(purchases);
            conditional = provenCapacity(candidate.allocate(bread, 4096, horizon, scoped.recipes().keySet()));
        }
        var empty = new TreeMap<>(present());
        empty.replaceAll((item, count) -> 0L);
        var stations = new HashMap<String, ProductionChainAllocation.ProcessStock>();
        scoped.local().forEach((id, stock) -> stations.put(id, new ProductionChainAllocation.ProcessStock(
                stock.scope(), Map.of(), Map.of(), 0, stock.operatingTicks())));
        var sources = new ProductionChainAllocation(scoped.processes(), empty, Map.of(), labour(processes), Map.of(),
                referencesForPresent(), stations);
        long fresh = provenCapacity(sources.allocate(bread, 4096, horizon, scoped.recipes().keySet()));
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
                fuelProspect(scoped, consumption.over(horizon), conditional, purchases)));
    }

    private static long provenCapacity(ProductionChainAllocation.Selection selection) {
        if (!selection.coverageOptimal()) throw new ProductionPlanningIncomplete("capacity sensitivity is not established by a feasible lower bound");
        return selection.quantity();
    }

    private FuelProspect fuelProspect(ScopedAllocation scoped, long need, long covered,
            Map<String, List<SupplyPlanner.Arrival>> purchases) {
        if (covered >= need) return FuelProspect.NONE;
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
        // Relax just oven heat in a private trial. Grain, work, machine time and
        // delivery dates still determine how much food an extra source could unlock.
        var trial = scoped.planner().withArrivals(timed.arrivals()).withArrivals(purchases)
                .withAdditionalHeat(ovens, Math.multiplyExact(need, perBread));
        long fed = provenCapacity(trial.allocate(FoodCatalog.BREAD, need, input.window().ticks(), scoped.recipes().keySet()));
        if (fed <= covered) return FuelProspect.NONE;
        var fuels = new HashMap<String, Long>();
        input.rules().production().fuels().forEach(fuel -> fuels.put(fuel.itemKind(), fuel.burnTicks()));
        var sourceHeat = new TreeMap<String, Long>();
        for (var harvest : input.rules().forestry().harvests()) {
            String log = harvest.outputItem();
            long best = fuels.getOrDefault(log, 0L);
            for (var process : processes) {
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
        return new FuelProspect(Math.multiplyExact(fed - covered, perBread), known, sourceHeat);
    }

    /** Finite organizer-owned preparation advice. No unconfirmed market output
     * or unsecured production promise may bootstrap its own collection trip. */
    private IndependentFoodSupply independentFoodCapacity(ScopedAllocation scoped) {
        var planner = scoped.planner().withArrivals(timed.arrivals());
        var capacity = new TreeMap<String, Long>();
        for (var food : input.rules().residentLife().foods().foods().keySet()) {
            optionalAssessment("INDEPENDENT_FOOD:" + food, () -> planner.allocate(food, 4096, input.window().ticks(), scoped.recipes().keySet()))
                    .ifPresent(selection -> {
                        capacity.put(food, selection.quantity());
                        if (!selection.coverageOptimal()) pendingAssessments.add("INDEPENDENT_FOOD:" + food);
                    });
        }
        return IndependentFoodSupply.read(capacity, input.stock());
    }
    private SupplyPlanner.Plan describePlan(Map<String, SupplyPlanner.Stock> stocks, ScopedAllocation scoped,
            SupplyPlanner.Assessment assessment) {
        var plan = assessment.plan();
        if (accepted.isPresent()) {
            var portfolio = accepted.orElseThrow().supply();
            return new SupplyPlanner.Plan(plan.demands(), portfolio.reserves(), plan.preferredPurchaseSpending(),
                    plan.preferredPurchaseQuantities(), plan.inputRequirements(), portfolio.economy(), plan.backedRecipes());
        }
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
                scoped.market(sourcing), valuation, List.of(), portfolioReceivables.orElseThrow());
        return EconomicPlanProjection.describe(snapshot, rules.orElseThrow(), assessment, input.window());
    }

    private Map<String, Long> labour() { return labour(processes); }
    private Map<String, Long> labour(List<SupplyPlanner.Process> processes) {
        var result = new TreeMap<String, Long>(); processes.forEach(process -> process.labourCapacity().forEach(result::putIfAbsent));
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
    private boolean maintenanceCandidate(ExactEquipmentState state, ExactItemStack item, ProductionRecipe recipe, EquipmentDemand demand) {
        if (item.custody() instanceof InventoryCustody.Actor carrier)
            return state.reservation().filter(loan -> loan.activity().successor().actorId().equals(carrier.actorId())
                    && demand.maintenanceDuringLoan().filter(loan.activity().successor().activityKind()::equals).isPresent()).isPresent();
        if (state.reservation().isPresent() || !(item.custody() instanceof InventoryCustody.ContainerSlot slot)) return false;
        return input.stores().stream().anyMatch(store -> store.id().equals(slot.containerId())
                        && ResourceStorageSelection.permitsWithdrawal(store, input.home(), Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER)))
                || input.stations().stream().anyMatch(station -> station.station().containerId().equals(slot.containerId())
                        && station.station().maintenanceSlot().orElse(-1) == slot.slot() && supports(input.rules().production(), station.station(), recipe));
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
        if (requested < 1 || futureHeat < 0) throw new IllegalArgumentException("invalid planned station batches");
        int limit = Math.toIntExact(Math.min(requested, Math.min(64 / recipe.inputUnitsPerBatch(), 64 / recipe.product().quantity())));
        if (!(recipe.outcome() instanceof ProductionRecipeOutcome.Fungible)) limit = Math.min(1, limit);
        for (int batches = limit; batches > 0; batches--) if (ready(rules, stock, stores, station, recipe, batches, speed, tick, futureHeat)) return batches;
        return 0;
    }
    public static boolean ready(FrontierRuleset rules, ResourceStockState stock, Collection<ContainerRecord> stores, ProductionStationOwnerState station,
            ProductionRecipe recipe, int speed, long tick) {
        return ready(rules, stock, stores, station, recipe, 1, speed, tick, 0);
    }
    private static boolean ready(FrontierRuleset rules, ResourceStockState stock, Collection<ContainerRecord> stores, ProductionStationOwnerState station,
            ProductionRecipe recipe, int batches, int speed, long tick, long futureHeat) {
        if (!station.canPrepare() || station.machine().outputAdmission().isPresent() || !supports(rules.production(), station.station(), recipe)) return false;
        var materials = recipe.allocate(materialsAt(stock, stores, station.station()), batches); if (materials.isEmpty()) return false;
        if (!recipe.requiresCombustion()) return true;
        var available = new TreeMap<>(OwnedStockAvailability.stored(stock, stores)); var resources = stock.resources(); var home = stock.owner().subject();
        var input = ContainerResourceAccounts.id(station.station().custody(ActorContainerItemOrder.StationPort.INPUT));
        materials.orElseThrow().quantities().forEach((kind, count) -> {
            long held = resources.accounts().containsKey(input) ? resources.unclaimedQuantity(input, home, kind) : 0;
            available.computeIfPresent(kind, (key, quantity) -> Math.max(0, quantity - Math.max(0, count - Math.toIntExact(held))));
        });
        var fuel = ContainerResourceAccounts.id(station.station().custody(ActorContainerItemOrder.StationPort.FUEL));
        long heat = station.machine().burnRemaining(tick);
        for (var definition : rules.production().fuels()) {
            long quantity = available.getOrDefault(definition.itemKind(), 0);
            if (resources.accounts().containsKey(fuel)) quantity = Math.addExact(quantity, resources.unclaimedQuantity(fuel, home, definition.itemKind()));
            heat = Math.addExact(heat, Math.multiplyExact(quantity, definition.burnTicks()));
        }
        long perBatch = Math.ceilDiv(Math.multiplyExact(rules.workCatalog().require(recipe.product().itemKind(), WorkOperation.PRODUCE).workUnits(), 1000L), speed);
        return Math.addExact(heat, futureHeat) >= Math.multiplyExact(perBatch, batches);
    }
    public static boolean supports(ProductionCatalog catalog, ProductionStationSpec station, ProductionRecipe recipe) {
        var equipment = catalog.requireEquipment(station.equipmentType());
        return station.capability() == recipe.capability() && equipment.capabilities().contains(recipe.capability()) && equipment.processingModes().contains(recipe.processingMode());
    }
}
