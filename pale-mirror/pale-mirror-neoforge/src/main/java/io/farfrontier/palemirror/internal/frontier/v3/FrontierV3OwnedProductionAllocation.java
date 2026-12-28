package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.ownership.SettlementManufacturing;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.SettlementManufacturing.Market.DomesticCheckpoint;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.*;
import java.time.Duration;
import java.util.*;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import net.minecraft.server.level.ServerLevel;
import org.apache.pekko.actor.typed.ActorSystem;

/** Independent execution proposals and nonbinding outlooks. Both use the existing
 * bounded forecast service, charged to their settlement at their own urgency. */
final class FrontierV3OwnedProductionAllocation {
    record Choice(Advice advice, Basis basis, SettlementManufacturing.Market market, ProductionExecutionProgramme programme,
            OwnerCalculationDependency origin) {
        Choice observed(List<ProductionStationOwnerState> stations, ProductionCatalog catalog) {
            var next = programme.observe(stations, catalog);
            return next == programme ? this : new Choice(advice, basis, market, next, origin);
        }
    }
    record Prepared(SettlementProductionPlan plan, OwnedProductionDemand.Result demand, Basis basis, boolean reprojected,
            Choice choice, boolean continuation, Preparation refining) {
        Prepared(SettlementProductionPlan plan, OwnedProductionDemand.Result demand, Basis basis, boolean reprojected,
                Choice choice, boolean continuation) { this(plan, demand, basis, reprojected, choice, continuation, null); }
    }
    private record StationBasis(SubjectId station, Optional<StationSupplyOrder> supply, Optional<SubjectId> output, boolean transformed, boolean needsFuel, long idleRevision) { }
    record Basis(Object resources, Object stockBorrows, Object stockPending, Object field, Object forest, Object mine,
            List<MiningSourceOpportunity> mineralOpportunities, ProductionSourceCatalog catalog, Object permissions, long bandages, Object weapons, long arrows, Set<SubjectId> availableStores,
            List<ExactEquipmentState> equipment, List<ResidentProfile> living, List<StationBasis> stations, List<ProductionStationSpec> stationDeclarations, Object incoming, Object market,
            List<SettlementProductionPlanning.DeliveryCommitment> deliveries, List<ResourceConsumptionCommitment> consumptions,
            Map<SubjectId, List<SourcingMarket.Selection>> peerSelections, HouseholdFoodDemand.Demand foodDemand,
            List<SourceProductionPursuit> sourcePursuits, List<ProductionMaterialTransit> materialTransits,
            Map<SubjectId, String> sourceWorkerBasis) {
        boolean same(Basis other) {
            return other != null && sourceWorkerBasis.equals(other.sourceWorkerBasis) && resources == other.resources && stockBorrows == other.stockBorrows && stockPending == other.stockPending
                    && field == other.field && forest == other.forest && mine == other.mine
                    && mineralOpportunities.equals(other.mineralOpportunities) && permissions.equals(other.permissions)
                    && equipment.equals(other.equipment) && living.equals(other.living)
                    && stations.equals(other.stations) && incoming.equals(other.incoming) && foodDemand.equals(other.foodDemand)
                    && bandages == other.bandages && arrows == other.arrows && availableStores.equals(other.availableStores)
                    && semanticGate(other, ProductionSourceCatalog.SourceUse.all(Set.of()), true).equals("READY")
                    && deliveries.equals(other.deliveries);
        }
        boolean sameExecution(Basis other) {
            return other != null && sourceWorkerBasis.equals(other.sourceWorkerBasis) && sourcePursuits.equals(other.sourcePursuits) && materialTransits.equals(other.materialTransits) && resources == other.resources && stockBorrows == other.stockBorrows && stockPending == other.stockPending
                    && stations.equals(other.stations) && equipment.equals(other.equipment) && foodDemand.equals(other.foodDemand)
                    && availableStores.equals(other.availableStores) && deliveries.equals(other.deliveries) && permissions.equals(other.permissions)
                    && incoming.equals(other.incoming);
        }
        /** Clock/market changes alone cannot retry a fruitless local renewal. */
        boolean sameRenewalInputs(Basis other) {
            return other != null && sourceWorkerBasis.equals(other.sourceWorkerBasis) && sourcePursuits.equals(other.sourcePursuits) && materialTransits.equals(other.materialTransits) && resources == other.resources && stockBorrows == other.stockBorrows && stockPending == other.stockPending
                    && field == other.field && forest == other.forest && mine == other.mine
                    && mineralOpportunities.equals(other.mineralOpportunities) && catalog.equals(other.catalog)
                    && equipment.equals(other.equipment) && stations.equals(other.stations) && incoming.equals(other.incoming)
                    && availableStores.equals(other.availableStores) && permissions.equals(other.permissions)
                    && living.equals(other.living) && consumptions.equals(other.consumptions)
                    && foodDemand.breadImmediate() == other.foodDemand.breadImmediate();
        }
        /** Diagnostic differences match the identity/value comparisons used
         * by admission. They are not independently sufficient to permit work. */
        Set<String> changesFrom(Basis before) {
            if (before == null) return Set.of("NO_ACCEPTED_BASIS");
            var changes = new TreeSet<String>();
            if (resources != before.resources) changes.add("RESOURCE_LEDGER_IMAGE");
            if (stockBorrows != before.stockBorrows) changes.add("STOCK_BORROWS_IMAGE");
            if (stockPending != before.stockPending) changes.add("STOCK_PENDING_IMAGE");
            if (field != before.field) changes.add("FIELD_OWNER_IMAGE");
            if (forest != before.forest) changes.add("FOREST_OWNER_IMAGE");
            if (mine != before.mine) changes.add("MINING_OWNER_IMAGE");
            if (!mineralOpportunities.equals(before.mineralOpportunities)) changes.add("MINERAL_OPPORTUNITIES");
            if (!permissions.equals(before.permissions)) changes.add("PERMISSIONS");
            if (!equipment.equals(before.equipment)) changes.add("EQUIPMENT");
            if (!living.equals(before.living)) changes.add("RESIDENT_PROFILES");
            if (!stations.equals(before.stations)) changes.add("STATION_STATE");
            if (!stationDeclarations.equals(before.stationDeclarations)) changes.add("STATION_DECLARATIONS");
            if (!incoming.equals(before.incoming)) changes.add("INCOMING");
            if (!foodDemand.equals(before.foodDemand)) changes.add("FOOD_DEMAND");
            if (bandages != before.bandages || arrows != before.arrows) changes.add("SUPPLY_TARGETS");
            if (!availableStores.equals(before.availableStores)) changes.add("AVAILABLE_STORES");
            if (!deliveries.equals(before.deliveries)) changes.add("DELIVERY_COMMITMENTS");
            if (!market.equals(before.market)) changes.add("MARKET");
            if (!weapons.equals(before.weapons)) changes.add("GUARD_POLICY");
            if (!consumptions.equals(before.consumptions)) changes.add("CONSUMPTION_INTENT");
            if (!sourcePursuits.equals(before.sourcePursuits)) changes.add("SOURCE_EXECUTION_PURSUIT");
            if (!sourceWorkerBasis.equals(before.sourceWorkerBasis)) changes.add("SOURCE_WORKER_OCCUPANCY");
            if (!materialTransits.equals(before.materialTransits)) changes.add("MATERIAL_TRANSIT");
            if (!peerSelections.equals(before.peerSelections)) changes.add("PEER_SELECTION");
            return Set.copyOf(changes);
        }
        private ProductionAdmissionFacts admissionFacts() {
            return new ProductionAdmissionFacts(catalog, living, weapons, stationDeclarations, consumptions);
        }
        String continuationGate(Basis other, ProductionSourceCatalog.SourceUse sourceUse) {
            return semanticGate(other, sourceUse, false);
        }
        String semanticGate(Basis other, ProductionSourceCatalog.SourceUse sourceUse, boolean usesMarket) {
            if (other == null) return "NO_CURRENT_FACTS";
            String premise = admissionFacts().gate(other.admissionFacts(), sourceUse);
            if (!premise.equals(ProductionAdmissionFacts.READY)) return premise;
            // All provisional wishes are a reason to reconsider, not a veto
            // on unrelated work. Admission checks only the chosen seller's
            // buyer intent in Market.selectedGate, alongside its exact terms.
            if (usesMarket && !peerSelections.equals(other.peerSelections)) return "PEER_SELECTION_CHANGED";
            if (usesMarket && !market.equals(other.market)) return "MARKET_CHANGED";
            return "READY";
        }
    }
    /** Native-owner local view. The source map is an immutable publication;
     * availability changes (including a lease or load) replace its image. */
    static final class StoreAvailability {
        private Map<SubjectId, ResourceStockSource> sources = Map.of();
        private Set<SubjectId> available = Set.of();
        private long builds, reuses;
        Set<SubjectId> read(ResourceStockSources image) {
            var current = image.containers();
            if (sources == current) { reuses++; return available; }
            var next = current.values().stream().filter(ResourceStockSource::available).map(ResourceStockSource::container)
                    .collect(java.util.stream.Collectors.toUnmodifiableSet());
            if (!available.equals(next)) available = next;
            sources = current;
            builds++;
            return available;
        }
    }
    record Snapshot(SettlementManufacturing.Input input, SettlementManufacturing.Market market,
            List<LogisticsJob> couriers, Basis basis) { }
    record Advice(OwnedProductionDemand.Result demand, long validUntil, ProductionSourceCatalog.SourceUse sourceUse, DomesticCheckpoint checkpoint) { }
    sealed interface Calculation permits ExecutionCalculated, ForecastCalculated, IncompleteCalculation { }
    record ExecutionCalculated(Advice advice) implements Calculation { }
    private record ForecastCalculated(SettlementManufacturing.Market.ForecastAssessment assessment) implements Calculation { }
    private record IncompleteCalculation(String reason) implements Calculation { }
    enum PreparationScope { DOMESTIC, CURRENT_SUPPLY, LOCAL_RENEWAL, PORTFOLIO }
    record PreparationState(String scope, long generation, long capturedTick, OwnerWait condition, String phase, String failure, boolean current, String retry,
            Optional<FrontierV3CalculationFuture.Service> service) {
        PreparationState(String scope, long generation, long capturedTick, OwnerWait condition, String phase, String failure, boolean current, String retry) {
            this(scope, generation, capturedTick, condition, phase, failure, current, retry, Optional.empty());
        }
    }
    record PreparationFault(long generation, long capturedTick, Basis basis, FrontierV3PreparationContinuation.Failure failure) {
        boolean blocks(long currentGeneration, Basis current) {
            return failure.runtimeRestartRequired() || generation == currentGeneration
                    && (current == null || basis.same(current) && basis.sameExecution(current));
        }
    }
    // The owner advances this invocation's generation only after admitting its
    // own prefix; publication alone cannot supersede another economic choice.
    record Preparation(Snapshot snapshot, OwnedProductionDemand.Purpose purpose,
            ProductionPlanningContinuation continuation, CompletableFuture<Calculation> future,
            java.util.concurrent.atomic.AtomicReference<ProductionForecast.FoodCapacity> foodCapacity,
            java.util.concurrent.atomic.AtomicReference<Calculation> prefix, java.util.concurrent.atomic.AtomicLong choiceGeneration,
            boolean currentSupplyStage, boolean localRenewal, PreparationScope scope, FrontierV3PreparationContinuation completion) {
        OwnerCalculationDependency identity() {
            if (!(future instanceof FrontierV3CalculationFuture<?> calculation)) throw new IllegalStateException("economic preparation lacks its result address");
            return calculation.identity();
        }
        Preparation primaryContinuation() {
            return new Preparation(snapshot, purpose, continuation, future, foodCapacity, prefix, choiceGeneration, false, false, scope, completion);
        }
        void retire() { continuation.cancel(); completion.clear(); future.cancel(false); prefix.set(null); foodCapacity.set(null); }
    }
    /** Only timing and ordering survive a terminal refusal. A successor always recaptures facts. */
    record Review(Basis basis, String reason, long due, int repeats) {
        boolean waiting(Basis current, long tick) {
            return tick < due && current.same(basis) && current.sameExecution(basis);
        }
    }

    record CompletedSearch(String key, long tick, long generation, ProductionPlanningContinuation.SearchSummary search) {}

    static final class Home {
        final SubjectId id;
        final EnumMap<OwnedProductionDemand.Purpose, Preparation> preparations = new EnumMap<>(OwnedProductionDemand.Purpose.class);
        final EnumMap<OwnedProductionDemand.Purpose, Review> reviews = new EnumMap<>(OwnedProductionDemand.Purpose.class);
        final EnumMap<OwnedProductionDemand.Purpose, CompletedSearch> searches = new EnumMap<>(OwnedProductionDemand.Purpose.class);
        record Pending(Basis basis, ProductionPlanningContinuation.ProgressToken progress) {}
        final EnumMap<OwnedProductionDemand.Purpose, Pending> pending = new EnumMap<>(OwnedProductionDemand.Purpose.class);
        String awaiting = "";
        long waitingSince;
        void waitFor(String side, long tick) {
            if (!awaiting.equals(side)) { awaiting = side; waitingSince = tick; }
        }
        boolean waiting(OwnedProductionDemand.Purpose purpose, Basis current, long tick) {
            var review = reviews.get(purpose);
            return review != null && review.waiting(current, tick);
        }
        void defer(OwnedProductionDemand.Purpose purpose, Basis basis, String reason, long tick, long interval) {
            var old = reviews.get(purpose);
            boolean same = old != null && old.reason().equals(reason) && basis.same(old.basis()) && basis.sameExecution(old.basis());
            if (same && tick < old.due()) return;
            int repeats = same ? Math.min(2, old.repeats() + 1) : 0;
            reviews.put(purpose, new Review(basis, reason, tick + interval * (1L << repeats), repeats));
        }
        Optional<ProductionSearchReview.Focus> next(OwnedProductionDemand.Purpose purpose) {
            return Optional.ofNullable(searches.get(purpose)).flatMap(value -> value.search().demand())
                    .flatMap(ProductionSearchReview::next);
        }
        void record(Preparation preparation, long tick) {
            preparation.continuation().progressToken().ifPresentOrElse(token ->
                    pending.put(preparation.purpose(), new Pending(preparation.snapshot().basis(), token)),
                    () -> pending.remove(preparation.purpose()));
            searches.put(preparation.purpose(), new CompletedSearch(preparation.identity().resultKey(), tick,
                    preparation.choiceGeneration().get(), preparation.continuation().summary()));
        }
        final EnumMap<OwnedProductionDemand.Purpose, String> incompleteReasons = new EnumMap<>(OwnedProductionDemand.Purpose.class);
        final EnumMap<OwnedProductionDemand.Purpose, Long> incompleteCounts = new EnumMap<>(OwnedProductionDemand.Purpose.class);
        final EnumMap<OwnedProductionDemand.Purpose, Map<String, Object>> marketAssessments = new EnumMap<>(OwnedProductionDemand.Purpose.class);
        final EnumMap<OwnedProductionDemand.Purpose, Map<String, Object>> completedMarketAssessments = new EnumMap<>(OwnedProductionDemand.Purpose.class);
        FrontierV3ProductionPlanDelivery delivery;
        final EnumMap<PreparationScope, PreparationFault> faults = new EnumMap<>(PreparationScope.class);
        Prepared delivering;
        Basis acceptedBasis;
        Basis observedBasis;
        Basis continuationBasis;
        Map<String, Long> unreadyProcesses = Map.of();
        ProductionMaterialContinuation.Assessment materialContinuation = ProductionMaterialContinuation.Assessment.UNKNOWN;
        long projectedAtTick;
        Choice choice;
        Preparation localRenewal;
        Basis localRenewalBasis;
        long nextLocalRenewal, localRenewals;
        long choiceGeneration, continuations, lastContinuationTick;
        long supplyContinuations, lastSupplySequence;
        String continuationGate = "NONE";
        String continuationStatus = "UNOBSERVED";
        long continuationSince, continuationObservations, continuationObservedAt;
        long acceptedTradeWithdrawals;
        Map<String, Object> lastTradeWithdrawal = Map.of();
        final ProductionSourceCatalog.Reader sourceCatalog = new ProductionSourceCatalog.Reader();
        final StoreAvailability storeAvailability = new StoreAvailability();
        long captureParityChecks, projectionParityChecks;
        /** When the last full review began, not when it ended or was accepted. */
        long domesticStartedTick;
        long invocation, lastDomesticTick, rejections, pickupAdoptions, forecasts, foodPublications, prefixPublications, projections, projectionCpuNanos, maxProjectionCpuNanos, nextAudit, nextForecast;
        String outcome = "CREATED", admissionGate = "NONE";
        List<SourcingMarket.Selection> acceptedSources = List.of();
        Optional<TradeMarketPricing.Offer> acceptedTransport = Optional.empty();
        Optional<SettlementManufacturing.Market.CurrentSupply> consideredSupply = Optional.empty();
        boolean fullReviewPending;
        FrontierV3ReplanEvidence.FullReviewOrigin fullReviewOrigin = FrontierV3ReplanEvidence.FullReviewOrigin.NONE;
        long fullReviewOriginTick = -1;
        String fullReviewOriginResult = "";
        final EnumMap<FrontierV3ReplanEvidence.FullReviewOrigin, FrontierV3OutstandingReview.Request> outstandingReviews =
                new EnumMap<>(FrontierV3ReplanEvidence.FullReviewOrigin.class);
        Map<String,Object> lastRetainedPrimaryReview = Map.of();
        OptionalLong provenReviewWakeup = OptionalLong.empty();
        long reviewOverdueTicks;
        Map<String,Object> reviewDeadlineEvidence = Map.of();
        Map<String,Object> reviewDecisionEvidence = Map.of();
        final EnumMap<FrontierV3ReplanEvidence.Cause, Long> observedReviewCauses = new EnumMap<>(FrontierV3ReplanEvidence.Cause.class);
        long reviewRequests, reviewNotAdmitted, reviewBlocked;
        String lastBlockedReview = "";
        Map<String, Object> lastReviewRequest = Map.of();
        Optional<FrontierV3ReplanEvidence.Difference> reviewProposal = Optional.empty();
        long reviewProposalStockRevision = -1;
        long reviewProposals, reviewProposalReceipts;
        final Map<String, Long> observedProposalComparisons = new TreeMap<>();
        final Map<String, Long> observedReceiptInputs = new TreeMap<>();
        final Map<String, Long> rejectionReasons = new TreeMap<>();
        long currentProjectionCpuNanos, adoptionProjectionCpuNanos;
        final Map<String, Long> startReasons = new TreeMap<>();
        final Map<PreparationScope, Long> startScopes = new EnumMap<>(PreparationScope.class);
        final Map<PreparationScope, WorkerCost> preparationWorkerCost = new EnumMap<>(PreparationScope.class);
        private static final class WorkerCost {
            private long cpuNanos, slices, maximumSliceNanos;
            synchronized void record(long cpu) {
                slices++; cpuNanos += cpu; maximumSliceNanos = Math.max(maximumSliceNanos, cpu);
            }
            synchronized Map<String, Long> facts() {
                return Map.of("slices", slices, "cpuNanos", cpuNanos, "maximumSliceNanos", maximumSliceNanos);
            }
        }
        Supplier<Optional<Calculation>> profiledSlices(PreparationScope scope, Supplier<Optional<Calculation>> work, boolean profile) {
            if (!profile) return work;
            var cost = preparationWorkerCost.get(scope);
            return () -> {
                long before = FrontierV3CpuTime.read();
                try { return work.get(); }
                finally { cost.record(Math.max(0L, FrontierV3CpuTime.read() - before)); }
            };
        }
        Map<String, Map<String, Long>> preparationWorkerCost() {
            var result = new TreeMap<String, Map<String, Long>>();
            preparationWorkerCost.forEach((scope, cost) -> result.put(scope.name(), cost.facts()));
            return result;
        }

        final Map<String, Long> basisChanges = new TreeMap<>();
        final java.util.concurrent.atomic.AtomicReference<SettlementManufacturing.Market> latestMarket = new java.util.concurrent.atomic.AtomicReference<>();
        Home(SubjectId id) {
            this.id = id;
            for (var scope : PreparationScope.values()) preparationWorkerCost.put(scope, new WorkerCost());
        }
        void rejected(Preparation preparation) {
            preparation.retire();
            preparations.remove(preparation.purpose(), preparation);
            if (localRenewal == preparation) localRenewal = null;
            if (preparation.localRenewal() && localRenewal == null) localRenewalBasis = null;
        }
        boolean reconsiderSources(ProductionSourceCatalog.SourceUse selected, Basis current) {
            var candidates = new ArrayList<Preparation>();
            if (localRenewal != null) candidates.add(localRenewal);
            var domestic = preparations.get(OwnedProductionDemand.Purpose.DOMESTIC);
            if (domestic != null) candidates.add(domestic);
            boolean retired = false;
            for (var preparation : candidates)
                if (preparation.snapshot().basis().catalog().retentionFailure(current.catalog(), selected).isPresent()) {
                    rejected(preparation); retired = true;
                }
            return retired;
        }
    }
    private final FrontierV3PerformanceMetrics metrics;
    private final FrontierBootstrap bootstrap;
    private final FrontierV3SecurityOwners.Bindings bindings;
    private final Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents;
    private final ActorSystem<?> system;
    private final Runnable ready;
    private final List<Home> homes;
    private final java.util.function.BiFunction<SubjectId, Long, SettlementManufacturing.Market> market;
    private final java.util.function.Consumer<SubjectId> preparationCapacityChanged;
    private final java.util.function.BiConsumer<SubjectId, Set<String>> exportCapacityChanged;
    private final java.util.function.BiConsumer<CanonicalOwnerId, Long> ownerDeadline;
    FrontierV3OwnedProductionAllocation(FrontierBootstrap bootstrap, FrontierV3SecurityOwners.Bindings bindings,
            Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents, ActorSystem<?> system, Runnable ready,
            java.util.function.BiFunction<SubjectId, Long, SettlementManufacturing.Market> market,
            java.util.function.Consumer<SubjectId> preparationCapacityChanged,
            java.util.function.BiConsumer<SubjectId, Set<String>> exportCapacityChanged, FrontierV3PerformanceMetrics metrics,
            java.util.function.BiConsumer<CanonicalOwnerId, Long> ownerDeadline) {
        this.metrics = Objects.requireNonNull(metrics);
        this.ownerDeadline = Objects.requireNonNull(ownerDeadline);
        this.exportCapacityChanged = Objects.requireNonNull(exportCapacityChanged);
        this.market = Objects.requireNonNull(market); this.preparationCapacityChanged = Objects.requireNonNull(preparationCapacityChanged);
        this.bootstrap = bootstrap; this.bindings = bindings; this.residents = residents; this.system = system; this.ready = ready;
        homes = bootstrap.settlements().stream().map(settlement -> new Home(settlement.id())).toList();
        homes.forEach(home -> {
            var owner = Objects.requireNonNull(bindings.economies().get(home.id));
            owner.executionPreparations = () -> preparationStates(home);
            owner.planDelivery = () -> Optional.ofNullable(home.delivery).map(FrontierV3ProductionPlanDelivery::observation);
        });
    }
    private static StationDecision.Sink decisionSink(ServerLevel level, Home home, String result, long generation, long tick, long revision) {
        var scope = FrontierV3ActivityTrace.scope(level, home.id);
        if (!ActivityTrace.enabled(scope)) return null;
        return new StationDecision.Sink() {
            int count;
            public void accept(StationDecision decision) {
                if (++count > 65) return;
                var facts = new LinkedHashMap<String,Object>(decision.facts());
                facts.put("resultKey", result); facts.put("choiceGeneration", generation);
                facts.put("station", decision.station()); facts.put("recipe", decision.recipe());
                ActivityTrace.record(scope, null, "production-checkpoint", ActivityTrace.Kind.DECISION, "PROJECTION",
                        count == 65 ? "EVIDENCE_TRUNCATED" : decision.reason(), decision.station(), tick, revision, "ADVISORY", facts);
            }
        };
    }
    private static void traceReleases(ServerLevel level, Home home, Prepared prepared, long tick) {
        var scope = FrontierV3ActivityTrace.scope(level, prepared.plan().owner().subject());
        if (!io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.enabled(scope)) return;
        if (home.lastSupplySequence == prepared.plan().sequence())
            io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.record(scope, null, "production-supply",
                    io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.Kind.DECISION, "ACCEPTED", "CURRENT_INPUT_REFRESH",
                    Long.toString(prepared.plan().sequence()), tick, prepared.plan().sequence(), "OWNER_ADMITTED",
                    Map.of("rawRequirements", prepared.plan().shortfalls(), "choiceGeneration", prepared.choice().programme().generation(),
                            "remainingBatches", prepared.choice().programme().remaining()));
        io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.record(scope, null, "production-checkpoint",
                io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.Kind.DECISION, "ACCEPTED", "OWNER_RECEIPT",
                Long.toString(prepared.choice().programme().generation()), tick, prepared.plan().sequence(), "OWNER_ADMITTED",
                Map.of("checkpoint", prepared.choice().advice().checkpoint().name(), "pending", prepared.demand().pendingAssessments(),
                        "continuation", prepared.continuation(), "remaining", prepared.choice().programme().remaining(),
                        "resultKey", prepared.choice().origin().resultKey(), "chargedOrders", prepared.choice().programme().charges().size()));
        for (var step : prepared.plan().steps()) {
            var order = step.preparation().orElse(null); if (order == null) continue;
            var workplace = ProductionWorkplace.find(prepared.demand().workplaces(), step.producer().subject(), step.recipe().value(),
                    order.maintenance().map(ExactItemStack::id)).orElse(null);
            if (workplace == null) continue;
            var facts = new LinkedHashMap<String, Object>();
            facts.put("station", workplace.station().value()); facts.put("recipe", workplace.recipe());
            facts.put("intentKey", order.intent().resultKey()); facts.put("resultKey", prepared.choice().origin().resultKey());
            workplace.maintenanceTarget().ifPresent(target -> facts.put("maintenanceTarget", target.value()));
            facts.put("selectedMaterials", workplace.materials()); facts.put("selectedFuels", workplace.fuels());
            facts.put("choiceGeneration", prepared.choice().programme().generation());
            facts.put("remainingBatches", prepared.choice().programme().remaining().getOrDefault(workplace.recipe(), 0L));
            var pending = home.preparations.get(OwnedProductionDemand.Purpose.DOMESTIC);
            facts.put("pendingDomesticCapturedAt", pending == null ? -1L : pending.snapshot().input().tick());
            facts.put("pendingDomesticReady", pending != null && pending.future().isDone());
            facts.put("planSequence", prepared.plan().sequence()); facts.put("orderBatches", order.batches());
            facts.put("programmeBatches", workplace.batches()); facts.put("operationLimit", workplace.nextOperationBatches());
            facts.put("preexistingPhysicalOrder", prepared.basis().stations().stream().filter(value -> value.station().equals(workplace.station()))
                    .flatMap(value -> value.supply().stream()).anyMatch(value -> value.output().equals(order.output())));
            workplace.releases().stream().min(Comparator.comparingLong(ProductionWorkplace.Release::releasedAtTick)
                    .thenComparingLong(ProductionWorkplace.Release::startsAtTick)).ifPresent(release -> {
                        facts.put("witnessStartsAt", release.startsAtTick()); facts.put("witnessReleasedAt", release.releasedAtTick());
                    });
            io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.record(scope, null, "production-release",
                    io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.Kind.DECISION, "ACCEPTED",
                    prepared.continuation() ? "ACCEPTED_CHOICE_CONTINUATION" : prepared.reprojected() ? "CURRENT_STOCK_PROJECTION" : "CAPTURED_WITNESS", order.output().value(), tick,
                    prepared.plan().sequence(), "ADVISORY", facts);
        }
    }
    /** Completion never launches another optimization or waits for a future. */
    void adoptCompleted(ServerLevel level, int index) {
        try (var ignored = metrics.economicPhase(FrontierV3PerformanceMetrics.EconomicPhase.APPLY, homes.get(index).id)) {
            applyCompleted(level, index);
        }
    }
    private void applyCompleted(ServerLevel level, int index) {
        var home = homes.get(index); var economy = bindings.economies().get(home.id);
        if (economy == null || economy.state().isEmpty()) return;
        long tick = level.getGameTime();
        var inProgress = home.preparations.get(OwnedProductionDemand.Purpose.PORTFOLIO);
        if (inProgress != null && !inProgress.future().isCompletedExceptionally()) publishFood(home, economy, inProgress, tick);
        var forecast = completed(home, OwnedProductionDemand.Purpose.PORTFOLIO);
        if (forecast != null) {
            FrontierV3DelayTrace.observed(forecast.future());
            var result = calculation(home, forecast);
            if (result != null) forecast.completion().consume(forecast.future());
            // The worker may have published between the first drain and its
            // completion. Once joined, this final drain cannot miss a tail.
            if (result != null) publishFood(home, economy, forecast, tick);
            if (result != null) home.record(forecast, tick);
            if (result instanceof ForecastCalculated calculated) {
                home.reviews.remove(forecast.purpose());
                home.incompleteReasons.remove(forecast.purpose());
                if (publishForecast(home, economy, calculated.assessment().forecast(), tick))
                    FrontierV3Observatory.forecast(level, home.id, calculated.assessment().forecast(), calculated.assessment().evidence(), tick);
            } else if (result != null) incomplete(home, forecast, result, tick);
            home.nextForecast = tick + bootstrap.ruleset().cadence().strategicReviewInterval();
        }
        var acknowledgement = home.delivery == null ? Optional.<FrontierV3ProductionPlanDelivery.Resolution>empty()
                : home.delivery.advance(economy.ownerPublication(), economy.failed());
        if (acknowledgement.isPresent()) {
            var receipt = acknowledgement.orElseThrow(); home.delivery.retire(); home.delivery = null;
            economy.published(new PersistentSettlementEconomy.Projection(receipt.state().revision(), receipt.state()));
            economy.discardPrepared(home.delivering.plan());
            boolean confirmed = receipt.disposition() == FrontierV3ProductionPlanDelivery.Disposition.CONFIRMED
                    && economy.assessed(home.delivering.plan(), home.delivering.demand());
            if (confirmed) {
                if (home.delivering.continuation() && home.choice != null
                        && !home.continuationGate.startsWith("WITHDRAWING_")
                        && home.delivering.choice().programme().charges().size() == home.choice.programme().charges().size()) {
                    home.supplyContinuations++; home.lastSupplySequence = home.delivering.plan().sequence();
                }
                home.acceptedBasis = home.delivering.basis(); home.choice = home.delivering.choice();
                home.choiceGeneration = home.choice.programme().generation();
                var refining = home.delivering.refining();
                if (refining != null && refining.localRenewal()) {
                    // Only the accepted replacement supersedes the old choice.
                    // A cancelled slice may still publish; removing its identity
                    // prevents that late prefix/result from entering adoption.
                    var tail = home.preparations.remove(OwnedProductionDemand.Purpose.DOMESTIC);
                    if (tail != null) tail.retire();
                    if (home.localRenewal == refining) {
                        // The prefix was admitted while this same invocation still
                        // had a tail. Preserve its cursor, result slot and future,
                        // even if completion raced with the owner's Plan receipt.
                        home.preparations.put(OwnedProductionDemand.Purpose.DOMESTIC, refining.primaryContinuation());
                        refining.choiceGeneration().set(home.choiceGeneration);
                        home.localRenewal = null;
                        home.fullReviewPending = true;
                        home.fullReviewOrigin = FrontierV3ReplanEvidence.FullReviewOrigin.LOCAL_PREFIX_ACCEPTED;
                        home.fullReviewOriginTick = tick;
                        home.fullReviewOriginResult = home.choice.origin().resultKey();
                        home.lastRetainedPrimaryReview = Map.of("resultKey", refining.identity().resultKey(),
                                "choiceGeneration", home.choiceGeneration, "cursorAvailable", refining.continuation().progressToken().isPresent(),
                                "futureDone", refining.future().isDone(), "acceptedTick", tick);
                        openOutstandingReview(home, FrontierV3ReplanEvidence.FullReviewOrigin.LOCAL_PREFIX_ACCEPTED, tick,
                                home.fullReviewOriginResult, Optional.of(home.delivering.plan()));
                    }
                    home.localRenewals++;
                } else if (home.localRenewal != null && !home.delivering.continuation()) {
                    home.localRenewal.retire(); home.localRenewal = null;
                }
                if (refining != null && home.preparations.get(OwnedProductionDemand.Purpose.DOMESTIC) == refining)
                    refining.choiceGeneration().set(home.choiceGeneration);
                if (home.delivering.continuation()) {
                    home.continuations++; home.lastContinuationTick = tick; home.outcome = "ACCEPTED_CONTINUATION";
                } else {
                    home.lastDomesticTick = tick; home.outcome = refining != null && refining.localRenewal() ? "ACCEPTED_LOCAL_RENEWAL"
                            : refining == null ? "ACCEPTED_DOMESTIC" : "ACCEPTED_DOMESTIC_PREFIX"; home.continuationBasis = null;
                    home.unreadyProcesses = Map.of();
                    home.materialContinuation = ProductionMaterialContinuation.Assessment.UNKNOWN;
                    home.projectedAtTick = 0;
                    if (refining != null && !refining.localRenewal()) home.prefixPublications++;
                    home.nextAudit = home.delivering.reprojected() ? tick : tick + bootstrap.ruleset().cadence().strategicReviewInterval();
                }
                traceReleases(level, home, home.delivering, tick);
                selectionsChanged(home, home.delivering.demand().sourcingSelections());
                var acceptedTransport = home.delivering.demand().definition().flatMap(OwnedProductionDemand.Definition::transport);
                if (!home.acceptedTransport.equals(acceptedTransport)) {
                    if (home.delivering.continuation() && home.acceptedTransport.isPresent() && acceptedTransport.isEmpty()) {
                        home.acceptedTradeWithdrawals++;
                        home.lastTradeWithdrawal = Map.of("quote", home.acceptedTransport.orElseThrow().reference().value(),
                                "tick", tick, "planSequence", home.delivering.plan().sequence(), "gate", home.continuationGate);
                    }
                    home.acceptedTransport = acceptedTransport;
                    preparationCapacityChanged.accept(home.id);
                }
                var trade = bindings.trades().get(home.id);
                if (trade != null) bindings.economicClientReady(trade.owner);
            } else {
                boolean superseded = receipt.disposition() != FrontierV3ProductionPlanDelivery.Disposition.REFUSED;
                home.acceptedBasis = null; home.outcome = superseded ? "OWNER_SUPERSEDED_DOMESTIC" : "OWNER_REFUSED_DOMESTIC"; home.rejections++;
                // A refused continuation did not spend its proposed allowance.
                // Its projection is not a successfully published decision, even
                // when the next snapshot has the same economic/physical facts.
                home.continuationBasis = null;
                if (superseded) home.choice = null;
            }
            FrontierV3ActivityTrace.choiceOutcome(level, home.id, home.delivering.choice().origin().resultKey(),
                    () -> Map.of("outcome", home.outcome, "tick", tick, "plan", home.delivering.plan(),
                            "disposition", receipt.disposition().name(), "economyRevision", economy.state().orElseThrow().revision(),
                            "productionAdmitted", economy.state().orElseThrow().productionAdmitted()));
            observeReviewReceipt(level, home, economy, home.delivering, receipt, confirmed, tick);
            if (!home.outstandingReviews.isEmpty()) {
                var delivery = home.delivering;
                boolean unchangedStock = bindings.resources().get(home.id).state()
                        .map(stock -> stock.resources() == delivery.basis().resources()).orElse(false);
                home.outstandingReviews.replaceAll((origin, request) -> request.receipt(delivery.choice().origin().resultKey(),
                        confirmed, delivery.choice().advice().checkpoint() == DomesticCheckpoint.COMPLETE, delivery.reprojected(),
                        delivery.demand().pendingAssessments(), unchangedStock));
            }
            home.delivering = null; bindings.economicClientReady(economy.owner);
        }
        if (home.delivery != null || !admitted(economy)) {
            home.waitFor(home.delivery != null ? "PLAN_RECEIPT" : "PRODUCTION_ADMISSION", tick);
            describe(home, economy); return;
        }
        boolean localRenewal = home.localRenewal != null
                && (home.localRenewal.future().isDone() || home.localRenewal.prefix().get() != null);
        var preparation = localRenewal ? home.localRenewal : home.preparations.get(OwnedProductionDemand.Purpose.DOMESTIC);
        if (preparation == null) { describe(home, economy); return; }
        boolean prefix = !preparation.future().isDone();
        if (!prefix) FrontierV3DelayTrace.observed(preparation.future());
        var calculation = prefix ? preparation.prefix().getAndSet(null) : calculation(home, preparation);
        if (calculation == null) {
            if (!prefix) {
                FrontierV3ActivityTrace.choiceOutcome(level, home.id, preparation.identity().resultKey(),
                        () -> Map.of("outcome", "PREPARATION_FAILED", "tick", tick,
                                "failure", String.valueOf(home.faults.get(preparation.scope()))));
                if (home.localRenewal == preparation) home.localRenewal = null;
                home.preparations.remove(preparation.purpose(), preparation);
            }
            describe(home, economy); return;
        }
        if (prefix) FrontierV3DelayTrace.prefixObserved(preparation.future(), calculation instanceof ExecutionCalculated execution
                ? execution.advice().checkpoint().name() : "REVIEW_REQUIRED");
        var snapshot = capture(level, home);
        if (snapshot == null) {
            if (prefix) preparation.prefix().compareAndSet(null, calculation);
            describe(home, economy); return;
        }
        if (!prefix) preparation.completion().consume(preparation.future());
        if (localRenewal && !prefix) home.localRenewal = null;
        if (!prefix && !localRenewal) {
            home.preparations.remove(preparation.purpose());
            retainMarketAssessment(home, preparation);
            home.completedMarketAssessments.put(preparation.purpose(), home.marketAssessments.getOrDefault(preparation.purpose(), Map.of()));
        }
        var selected = calculation instanceof ExecutionCalculated calculated ? Optional.of(calculated.advice()) : Optional.<Advice>empty();
        if (selected.isEmpty()) {
            if (!prefix && !localRenewal && preparation.choiceGeneration().get() == home.choiceGeneration) {
                if (!preparation.currentSupplyStage()) home.record(preparation, tick);
                incomplete(home, preparation, calculation, tick);
            }
            home.outcome = prefix ? "PREFIX_REVIEW_REQUIRED" : "INCOMPLETE_DOMESTIC";
            if (!prefix) FrontierV3ActivityTrace.choiceOutcome(level, home.id, preparation.identity().resultKey(),
                    () -> Map.of("outcome", home.outcome, "tick", tick, "calculation", calculation));
            describe(home, economy); return;
        }
        var observedChoice = FrontierV3ActivityTrace.choice(level, home.id);
        if (observedChoice != null && observedChoice.observes(preparation.identity().resultKey())) {
            var advice = selected.orElseThrow().demand();
            observedChoice.proposal(preparation.identity().resultKey(), Map.of("originalProposal", advice.withoutPortfolio(),
                    "materialQuery", advice.definition().flatMap(OwnedProductionDemand.Definition::materialProgramme)
                            .flatMap(ProductionMaterialProgramme::query).orElse(""), "current", choiceContext(snapshot, home, tick)));
        }
        // A due-only witness has not compared the rest of the programme yet.
        // Keep executing accepted work until the common choice can replace it.
        // Bootstrap/expired/exhausted programmes still admit urgent work early.
        if (home.choice != null) home.choice = home.choice.observed(snapshot.input().stations(), bootstrap.ruleset().production());
        boolean refiningAccepted = home.choice != null && preparation.identity().equals(home.choice.origin());
        if (!refiningAccepted && selected.orElseThrow().checkpoint() == DomesticCheckpoint.COMPATIBLE) {
            var preserved = selected.orElseThrow().demand().definition().flatMap(value -> value.commitments().remainder());
            if (preserved.isEmpty() || snapshot.input().canonicalRemainder().filter(preserved.orElseThrow()::covers).isEmpty()) {
                home.outcome = "CANONICAL_REMAINDER_CHANGED";
                FrontierV3ActivityTrace.choiceOutcome(level, home.id, preparation.identity().resultKey(),
                        () -> Map.of("outcome", home.outcome, "tick", tick));
                describe(home, economy); return;
            }
        }
        var incumbent = Optional.ofNullable(home.choice).filter(choice ->
                choice.basis().continuationGate(snapshot.basis(), choice.advice().sourceUse()).equals("READY")
                && choice.market().selectedGate(snapshot.market(), choice.advice().demand(), false).equals("READY"));
        boolean canonicalIncumbent = keepsCanonicalIncumbent(selected.orElseThrow().checkpoint(), snapshot.input());
        if (!refiningAccepted && (canonicalIncumbent || keepsIncumbent(selected.orElseThrow().checkpoint(), incumbent.map(Choice::programme),
                incumbent.map(choice -> choice.advice().demand().requests()).orElse(List.of()), tick))) {
            home.outcome = "KEEPING_PROGRAMME_DURING_URGENT_PREFIX";
            var scope = FrontierV3ActivityTrace.scope(level, home.id);
            if (io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.enabled(scope))
                io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.record(scope, null, "production-checkpoint",
                    io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.Kind.DECISION, "DEFERRED", "INCUMBENT_REMAINDER",
                    Long.toString(home.choiceGeneration), tick, economy.state().orElseThrow().revision(), "ADVISORY",
                    Map.of("checkpoint", selected.orElseThrow().checkpoint().name(), "pending", selected.orElseThrow().demand().pendingAssessments(),
                            "remaining", home.choice == null ? Map.of() : home.choice.programme().remaining(),
                            "canonicalIncumbent", canonicalIncumbent, "canonicalPlanSequence", snapshot.input().economy().productionAdmitted(),
                            "recipes", selected.orElseThrow().demand().requests().stream().map(request -> request.recipe().id().value() + ":" + request.batches()).toList()));
            describe(home, economy); return;
        }
        var before = preparation.snapshot();
        var proposal = before.market().refreshForeignIntents(home.id, snapshot.market(), selected.orElseThrow().demand(), false);
        var capturedChoice = FrontierV3ActivityTrace.choice(level, home.id);
        if (capturedChoice != null && capturedChoice.observes(preparation.identity().resultKey()))
            capturedChoice.proposal(preparation.identity().resultKey(), Map.of("originalProposal", proposal.withoutPortfolio(),
                    "materialQuery", proposal.definition().flatMap(OwnedProductionDemand.Definition::materialProgramme)
                            .flatMap(ProductionMaterialProgramme::query).orElse(""), "current", choiceContext(snapshot, home, tick)));
        String gate = before.basis().semanticGate(snapshot.basis(), selected.orElseThrow().sourceUse(), false);
        if (gate.equals("READY")) gate = before.market().selectedGate(snapshot.market(), proposal, false);
        // Physical continuations advance the canonical allocation sequence but
        // do not replace this calculation's economic choice. Only a newer
        // accepted choice supersedes it; Plan still fences the current sequence.
        if (preparation.choiceGeneration().get() != home.choiceGeneration) gate = "DECISION_GENERATION_CHANGED";
        if (gate.equals("READY") && tick >= selected.orElseThrow().validUntil()) gate = "INTENT_EXPIRED";
        if (gate.equals("READY") && ProductionExecutionProgramme.needsFreshForecast(proposal,
                snapshot.input().stock(), snapshot.input().stations())) gate = "PREPARATION_BASIS_CHANGED";
        home.admissionGate = gate;
        if (!gate.equals("READY")) {
            // This invocation is pure over its captured inputs. More solver
            // slices cannot repair a rejected source declaration or expired
            // intent. Release its slot before requesting a current calculation;
            // late publications remain addressed to the retired preparation.
            String refusedGate = gate;
            FrontierV3ActivityTrace.choiceOutcome(level, home.id, preparation.identity().resultKey(),
                    () -> Map.of("outcome", "ADMISSION_REFUSED", "gate", refusedGate, "tick", tick,
                            "originalProposal", proposal.withoutPortfolio(), "current", choiceContext(snapshot, home, tick)));
            home.rejected(preparation);
            home.acceptedBasis = null; home.nextAudit = 0; home.rejections++;
            home.rejectionReasons.merge(gate, 1L, Math::addExact);
            home.outcome = "REVIEW_REQUIRED_" + gate;
            bindings.economicClientReady(economy.owner); ready.run(); describe(home, economy); return;
        }
        if (proposal.coverage().filter(value -> !value.obligationsCovered()).isPresent()) {
            if (!prefix && !localRenewal && !preparation.currentSupplyStage()) {
                home.record(preparation, tick);
                home.defer(preparation.purpose(), before.basis(), "UNCHECKED_OBLIGATIONS", tick,
                        bootstrap.ruleset().cadence().strategicReviewInterval());
            }
            home.outcome = "RETAINED_UNCHECKED_OBLIGATIONS";
            describe(home, economy); return;
        }
        if (!prefix && !localRenewal && !preparation.currentSupplyStage()) {
            home.record(preparation, tick);
            var summary = preparation.continuation().summary();
            boolean empty = proposal.requests().isEmpty() && proposal.chain().isEmpty()
                    && proposal.sourcingSelections().isEmpty() && proposal.exportOrders().isEmpty();
            boolean exhausted = summary.exhausted();
            if (empty) {
                String reason = exhausted ? "WORK_LIMIT" : "NO_NEW_WORK";
                home.defer(preparation.purpose(), before.basis(), reason, tick, bootstrap.ruleset().cadence().strategicReviewInterval());
                // Withdrawals still use resumeCurrent and its live source/market gates.
                if (exhausted && (keepsCanonicalIncumbent(DomesticCheckpoint.URGENT, snapshot.input())
                        || incumbent.filter(choice -> choice.programme().current(home.choiceGeneration, tick)
                                && !choice.programme().remaining().isEmpty()).isPresent())) {
                    home.outcome = "RETAINED_" + reason;
                    describe(home, economy); return;
                }
            } else home.reviews.remove(preparation.purpose());
            home.incompleteReasons.remove(preparation.purpose());
        }
        var input = snapshot.input();
        long expiresAt = Math.min(selected.orElseThrow().validUntil(), Math.addExact(before.input().tick(), before.input().resultHorizon(proposal)));
        // A refinement is another result of this same invocation, not a fresh
        // allowance. Retain spent orders even after their station has moved on.
        var refinedAllowance = refiningAccepted ? home.choice.programme().refine(home.choiceGeneration + 1, expiresAt, proposal) : null;
        var progress = ProductionPlanningProgress.compare(before.input().stock().resources(), before.couriers(), input.stock().resources(), snapshot.couriers());
        // These are effects of the previously admitted plan, not execution of
        // this pending proposal. Reconcile its remaining work against current
        // stock and station obligations instead of restarting optimization.
        boolean reproject = localRenewal || progress != ProductionPlanningProgress.Result.UNCHANGED
                || !before.basis().stations().equals(snapshot.basis().stations()) || !before.basis().foodDemand().equals(snapshot.basis().foodDemand())
                || !before.basis().equipment().equals(snapshot.basis().equipment()) || !before.basis().incoming().equals(snapshot.basis().incoming())
                || before.basis().bandages() != snapshot.basis().bandages() || before.basis().arrows() != snapshot.basis().arrows()
                || !before.basis().availableStores().equals(snapshot.basis().availableStores());
        long began = FrontierV3CpuTime.read();
        reproject |= refiningAccepted;
        var execution = refinedAllowance != null ? snapshot.market().projectExecution(input, proposal, refinedAllowance.remaining())
                : reproject ? snapshot.market().projectExecution(input, proposal) : new OwnedProductionDemand.Execution(proposal, Set.of());
        var result = execution.demand();
        if (reproject) {
            home.projections++; long cpu = FrontierV3CpuTime.read() - began;
            home.projectionCpuNanos = cpu; home.maxProjectionCpuNanos = Math.max(home.maxProjectionCpuNanos, cpu);
            home.adoptionProjectionCpuNanos += cpu;
            home.admissionGate = "READY_CURRENT_PREFIX_" + progress;
        }
        if (progress == ProductionPlanningProgress.Result.PICKUP_PROGRESS) home.pickupAdoptions++;
        // Rebuild physical allocations from current publications. Projection has
        // already netted actionable source needs and additional recipe volumes;
        // the resource owner grants only actual stock, never the old CP image.
        var plan = SettlementProductionPlanning.choose(bootstrap.ruleset(), input.economy(), input.stock(), input.stores(),
                input.equipment(), input.living(), input.activities(), input.stations(), snapshot.couriers(), execution, tick,
                decisionSink(level, home, preparation.identity().resultKey(), home.choiceGeneration + 1, tick, input.stock().revision()));
        if (FrontierV3ProductionCaptureComparison.enabled() && home.projectionParityChecks < 64 && reproject) {
            var limits = refinedAllowance != null ? refinedAllowance.remaining() : ProductionExecutionProgramme.limits(proposal);
            FrontierV3ProductionCaptureComparison.verify(snapshot, proposal, limits, execution, plan, tick);
            home.projectionParityChecks++;
        }
        if (selected.orElseThrow().checkpoint() == DomesticCheckpoint.COMPATIBLE
                && selected.orElseThrow().demand().definition().filter(definition -> definition.materialProgramme().equals(plan.materialProgramme())
                    && definition.sourceRequests().equals(plan.sourceRequests())).isEmpty()) {
            home.outcome = "CANONICAL_REMAINDER_PROJECTION_CHANGED";
            FrontierV3ActivityTrace.choiceOutcome(level, home.id, preparation.identity().resultKey(),
                    () -> Map.of("outcome", home.outcome, "tick", tick, "plan", plan,
                            "originalProposal", proposal.withoutPortfolio(), "projectedResult", result.withoutPortfolio()));
            describe(home, economy); return;
        }
        if (prefix && deferReplacement(selected.orElseThrow().checkpoint(), input, plan)) {
            home.outcome = "AWAITING_JOINT_PRODUCTION";
            FrontierV3ActivityTrace.choiceOutcome(level, home.id, preparation.identity().resultKey(),
                    () -> Map.of("outcome", home.outcome, "tick", tick, "plan", plan));
            describe(home, economy); return;
        }
        var existing = ProductionExecutionProgramme.existing(input.economy(), input.stations());
        // Readiness selects this pass's physical prefix. It cannot shrink the
        // accepted economic intention or erase its unstarted finite budget.
        var allowance = (refinedAllowance != null ? refinedAllowance : ProductionExecutionProgramme.open(economy.owner, home.choiceGeneration + 1, expiresAt, proposal))
                .admit(plan, existing);
        if (allowance.isEmpty() || tick >= expiresAt) {
            FrontierV3ActivityTrace.choiceOutcome(level, home.id, preparation.identity().resultKey(),
                    () -> Map.of("outcome", "EXECUTION_ALLOWANCE_REVIEW_REQUIRED", "tick", tick,
                            "originalProposal", proposal.withoutPortfolio(), "projectedResult", result.withoutPortfolio(), "plan", plan));
            home.acceptedBasis = null; home.nextAudit = 0; home.outcome = "EXECUTION_ALLOWANCE_REVIEW_REQUIRED";
            bindings.economicClientReady(economy.owner); describe(home, economy); return;
        }
        if (localRenewal && allowance.orElseThrow().charges().isEmpty()
                && !addsSupplyWork(plan, input.economy().production())) {
            home.outcome = "LOCAL_RENEWAL_NO_NEW_ORDER";
            FrontierV3ActivityTrace.choiceOutcome(level, home.id, preparation.identity().resultKey(),
                    () -> Map.of("outcome", home.outcome, "tick", tick, "originalProposal", proposal.withoutPortfolio(),
                            "projectedResult", result.withoutPortfolio(), "plan", plan, "current", choiceContext(snapshot, home, tick)));
            describe(home, economy); return;
        }
        var choice = new Choice(new Advice(proposal, expiresAt, selected.orElseThrow().sourceUse(), selected.orElseThrow().checkpoint()), snapshot.basis(), snapshot.market(), allowance.orElseThrow(), preparation.identity());
        if (FrontierV3ActivityTrace.openingEnabled("production")) {
            var facts = new LinkedHashMap<String, Object>();
            facts.put("capturedAt", preparation.snapshot().input().tick());
            facts.put("projectedAt", input.tick());
            facts.put("checkpoint", selected.orElseThrow().checkpoint());
            facts.put("stockRevision", input.stock().revision());
            facts.put("economyRevision", input.economy().revision());
            facts.put("fields", input.field().map(value -> value.fields().declarations().size()).orElse(0));
            facts.put("trees", input.forest().map(value -> value.sources().size()).orElse(0));
            facts.put("living", input.living().size());
            facts.put("targets", result.targets());
            facts.put("shortfalls", result.rawShortfalls());
            facts.put("capacity", result.sourceCapacity());
            facts.put("blocked", result.blocked());
            facts.put("sources", plan.sourceRequests().size());
            facts.put("steps", plan.steps().stream().map(step -> Map.of("id", step.id().value(),
                    "recipe", step.recipe().value(), "phase", step.phase().name())).toList());
            facts.put("prefix", prefix);
            facts.put("quantity", result.requests().stream().map(order -> Map.of("recipe", order.recipe().id().value(),
                    "batches", order.batches(), "ready", order.inputsReady())).toList());
            FrontierV3ActivityTrace.opening("production", home.id, tick, facts);
        }
        var evidence = FrontierV3ActivityTrace.choice(level, home.id);
        if (evidence != null && evidence.observes(preparation.identity().resultKey())) {
            var facts = new LinkedHashMap<String, Object>();
            facts.put("originalProposal", proposal.withoutPortfolio()); facts.put("projectedResult", result.withoutPortfolio()); facts.put("plan", plan);
            facts.put("materialQuery", proposal.definition().flatMap(OwnedProductionDemand.Definition::materialProgramme)
                    .flatMap(ProductionMaterialProgramme::query).orElse(""));
            facts.put("current", choiceContext(snapshot, home, tick)); facts.put("progress", progress);
            facts.put("reprojected", reproject); facts.put("checkpoint", selected.orElseThrow().checkpoint());
            facts.put("gate", home.admissionGate); facts.put("prefix", prefix); facts.put("remaining", allowance.orElseThrow().remaining());
            evidence.proposal(preparation.identity().resultKey(), facts);
        }
        submit(level, home, economy, new Prepared(plan, result, snapshot.basis(), reproject, choice, false, prefix || localRenewal ? preparation : null), tick);
        describe(home, economy);
    }
    private void submit(ServerLevel level, Home home, FrontierV3SecurityOwners.EconomyHandle economy, Prepared prepared, long tick) {
        observeReviewProposal(level, home, economy, prepared, tick);
        var plan = prepared.plan(); var result = prepared.demand(); home.delivering = prepared;
        economy.prepared(plan, result);
        home.delivery = new FrontierV3ProductionPlanDelivery(plan, tick,
                decision -> FrontierV3RetainedOwnerAsk.ask(economy.actor, reply -> new PersistentSettlementEconomy.Plan(decision, reply),
                        system, economy::failed, timeout -> io.farfrontier.palemirror.PaleMirrorMod.LOGGER.warn(
                                "PMV3_PRODUCTION_PLAN_REPLY_WAIT owner={} sequence={}", economy.owner, plan.sequence()), Duration.ofSeconds(3)),
                () -> FrontierV3RetainedOwnerAsk.ask(economy.actor, PersistentSettlementEconomy.Read::new,
                        system, economy::failed, timeout -> io.farfrontier.palemirror.PaleMirrorMod.LOGGER.warn(
                                "PMV3_PRODUCTION_PLAN_READ_WAIT owner={} sequence={}", economy.owner, plan.sequence()), Duration.ofSeconds(3)),
                () -> { bindings.economicCompletionReady(economy.owner); ready.run(); });
    }
    private void observeReviewProposal(ServerLevel level, Home home, FrontierV3SecurityOwners.EconomyHandle economy,
            Prepared prepared, long tick) {
        home.reviewProposals++; home.reviewProposal = Optional.empty(); home.reviewProposalStockRevision = -1;
        var trace = FrontierV3ActivityTrace.scope(level, home.id);
        if (!ActivityTrace.enabled(trace)) return;
        var previous = economy.state().flatMap(SettlementEconomyState::production);
        var difference = FrontierV3ReplanEvidence.compare(previous, prepared.plan());
        home.reviewProposal = Optional.of(difference);
        home.observedProposalComparisons.merge(difference.quality(), 1L, Math::addExact);
        home.reviewProposalStockRevision = bindings.resources().get(home.id).state().map(ResourceStockState::revision).orElse(-1L);
        var facts = new LinkedHashMap<String, Object>();
        facts.put("comparison", difference.quality()); facts.put("changedTerms", difference.fields());
        facts.put("stepIdentitiesChanged", difference.stepIdentitiesChanged());
        facts.put("beforeSequence", previous.map(SettlementProductionPlan::sequence).orElse(0L));
        facts.put("proposedSequence", prepared.plan().sequence()); facts.put("proposalStockRevision", home.reviewProposalStockRevision);
        facts.put("choiceGeneration", prepared.choice().programme().generation()); facts.put("continuation", prepared.continuation());
        boolean selectionChanged = !home.acceptedSources.equals(prepared.demand().sourcingSelections());
        boolean transportChanged = !home.acceptedTransport.equals(prepared.demand().definition().flatMap(OwnedProductionDemand.Definition::transport));
        facts.put("selectionChanged", selectionChanged);
        facts.put("transportChanged", transportChanged);
        facts.put("comparisonScope", selectionChanged || transportChanged ? "TRADE_TERMS_CHANGED_OR_REBOUND" : "PLAN_AND_OBSERVED_TRADE_TERMS");
        facts.put("unansweredAssessments", prepared.demand().pendingAssessments());
        facts.put("admissionGate", home.admissionGate); facts.put("reprojected", prepared.reprojected());
        facts.put("oldRemaining", home.choice == null ? Map.of() : home.choice.programme().remaining());
        facts.put("newRemaining", prepared.choice().programme().remaining());
        facts.put("oldExpiry", home.choice == null ? -1L : home.choice.programme().expiresAt());
        facts.put("newExpiry", prepared.choice().programme().expiresAt());
        facts.put("reviewOrigin", home.fullReviewOrigin.name());
        facts.put("materialReviewTick", home.materialContinuation.reviewAtTick());
        facts.put("affectedStepIds", prepared.plan().steps().stream().limit(64).map(SettlementProductionPlan.Step::id).toList());
        facts.put("stepsTruncated", prepared.plan().steps().size() > 64);
        facts.put("proposedOrders", prepared.plan().steps().stream().flatMap(step -> step.preparation().stream())
                .limit(64).map(order -> Map.of("output", order.output(), "intent", order.intent(),
                        "producer", order.producer(), "recipe", order.recipe(), "batches", order.batches(),
                        "materials", order.materials())).toList());
        ActivityTrace.record(trace, null, "production-review", ActivityTrace.Kind.DECISION, "PROPOSAL", difference.quality(),
                prepared.choice().origin().resultKey(), tick, economy.state().map(SettlementEconomyState::revision).orElse(0L), "ADVISORY",
                ActivityTrace.boundedSamples(facts, "oldRemaining", "newRemaining", "affectedStepIds", "proposedOrders", "unansweredAssessments"));
    }
    private void observeReviewReceipt(ServerLevel level, Home home, FrontierV3SecurityOwners.EconomyHandle economy,
            Prepared prepared, FrontierV3ProductionPlanDelivery.Resolution receipt, boolean confirmed, long tick) {
        home.reviewProposalReceipts++;
        var trace = FrontierV3ActivityTrace.scope(level, home.id);
        if (ActivityTrace.enabled(trace)) {
            var state = bindings.resources().get(home.id).state();
            var basis = prepared.basis();
            boolean stockChanged = state.filter(value -> value.resources() != basis.resources() || value.access() != basis.stockBorrows()
                    || value.pending() != basis.stockPending()).isPresent();
            var facts = new LinkedHashMap<String, Object>();
            facts.put("beforeComparison", home.reviewProposal.map(FrontierV3ReplanEvidence.Difference::quality).orElse("PROPOSAL_NOT_OBSERVED"));
            facts.put("proposalStockRevision", home.reviewProposalStockRevision);
            facts.put("receiptStockRevision", state.map(ResourceStockState::revision).orElse(-1L));
            String input = stockChanged ? "STOCK_CHANGED" : "OTHER_DEPENDENCIES_NOT_CLOSED_AT_RECEIPT";
            facts.put("physicalInput", input); home.observedReceiptInputs.merge(input, 1L, Math::addExact);
            facts.put("planSequence", prepared.plan().sequence()); facts.put("disposition", receipt.disposition().name());
            facts.put("outcome", home.outcome); facts.put("choiceGeneration", home.choiceGeneration);
            facts.put("accepted", confirmed);
            facts.put("proposedStepIds", prepared.plan().steps().stream().limit(64).map(SettlementProductionPlan.Step::id).toList());
            facts.put("proposedSourceRequestIds", prepared.plan().sourceRequests().stream().limit(64).map(SourceProductionRequest::id).toList());
            facts.put("stepsTruncated", prepared.plan().steps().size() > 64); facts.put("sourcesTruncated", prepared.plan().sourceRequests().size() > 64);
            ActivityTrace.record(trace, null, "production-review", ActivityTrace.Kind.DECISION, "RECEIPT", receipt.disposition().name(),
                    prepared.choice().origin().resultKey(), tick, economy.state().map(SettlementEconomyState::revision).orElse(0L), "OWNER_RESPONSE",
                    ActivityTrace.boundedSamples(facts, "proposedStepIds", "proposedSourceRequestIds"));
        }
        home.reviewProposal = Optional.empty(); home.reviewProposalStockRevision = -1;
    }
    private static Preparation completed(Home home, OwnedProductionDemand.Purpose purpose) {
        var preparation = home.preparations.get(purpose);
        if (preparation != null && preparation.completion().completed(preparation.future())) {
            retainMarketAssessment(home, preparation);
            home.completedMarketAssessments.put(purpose, home.marketAssessments.getOrDefault(purpose, Map.of()));
        }
        return preparation != null && preparation.completion().completed(preparation.future()) ? home.preparations.remove(purpose) : null;
    }
    private static Calculation calculation(Home home, Preparation preparation) {
        var outcome = preparation.completion().read(preparation.future());
        if (outcome instanceof FrontierV3PreparationContinuation.Result.Failed<Calculation> failed) {
            home.faults.put(preparation.scope(), new PreparationFault(preparation.choiceGeneration().get(), preparation.snapshot().input().tick(), preparation.snapshot().basis(), failed.failure()));
            if (preparation.scope() == PreparationScope.LOCAL_RENEWAL) home.localRenewalBasis = null;
            if (preparation.scope() == PreparationScope.CURRENT_SUPPLY) home.consideredSupply = Optional.empty();
            // No change to the accepted choice/assessment, no false zero capacity
            // and no reclassification as an infeasible economic alternative.
            preparation.retire(); home.outcome = "PREPARATION_FAILED/" + preparation.scope();
            return null;
        }
        return ((FrontierV3PreparationContinuation.Result.Completed<Calculation>) outcome).value();
    }
    private static boolean faulted(Home home, PreparationScope scope) {
        var fault = home.faults.get(scope);
        return fault != null && fault.blocks(home.choiceGeneration, home.observedBasis);
    }
    private void arm(Home home, FrontierV3SecurityOwners.EconomyHandle economy, Preparation preparation, long tick) {
        home.faults.remove(preparation.scope());
        preparation.completion().submitted(preparation.future(), "ECONOMIC_" + preparation.scope(), tick,
                () -> { bindings.economicCompletionReady(economy.owner); ready.run(); });
        // A checkpoint can arrive before the future was returned/registered.
        if (preparation.prefix().get() != null || preparation.foodCapacity().get() != null) {
            bindings.economicCompletionReady(economy.owner); ready.run();
        }
    }
    private void incomplete(Home home, Preparation preparation, Calculation result, long tick) {
        // A bounded current-window search may be unresolved while the full
        // future-production problem is feasible. Do not fence that successor.
        home.incompleteReasons.put(preparation.purpose(), result instanceof IncompleteCalculation incomplete
                ? incomplete.reason() : "UNEXPECTED_PREPARATION_RESULT:" + result.getClass().getSimpleName());
        if (!preparation.currentSupplyStage())
            home.defer(preparation.purpose(), preparation.snapshot().basis(), home.incompleteReasons.get(preparation.purpose()),
                    tick, bootstrap.ruleset().cadence().strategicReviewInterval());
        home.incompleteCounts.merge(preparation.purpose(), 1L, Math::addExact);
    }
    private void publishFood(Home home, FrontierV3SecurityOwners.EconomyHandle economy, Preparation preparation, long tick) {
        var food = preparation.foodCapacity().getAndSet(null);
        var prior = economy.independentFoodSupply(tick);
        if (food == null || !economy.foodCapacity(food, tick)) return;
        home.foodPublications++;
        foodCapacityChanged(home, prior, food.supply());
        wakeTrade(home);
    }
    private boolean publishForecast(Home home, FrontierV3SecurityOwners.EconomyHandle economy,
            ProductionForecast next, long tick) {
        var prior = economy.forecast(tick);
        var priorFood = economy.independentFoodSupply(tick);
        if (!economy.forecast(next, tick)) return false;
        home.forecasts++;
        foodCapacityChanged(home, priorFood, next.food());
        var oldCapacity = prior.map(ProductionForecast::sourceCapacity).orElse(Map.of());
        var changed = new HashSet<>(oldCapacity.keySet()); changed.addAll(next.sourceCapacity().keySet());
        changed.removeIf(item -> Objects.equals(oldCapacity.get(item), next.sourceCapacity().get(item)));
        if (!changed.isEmpty()) exportCapacityChanged.accept(home.id, changed);
        wakeTrade(home);
        return true;
    }
    private void foodCapacityChanged(Home home, IndependentFoodSupply prior, IndependentFoodSupply next) {
        if (!prior.equals(next)) preparationCapacityChanged.accept(home.id);
    }
    private void wakeTrade(Home home) {
        var trade = bindings.trades().get(home.id);
        if (trade != null) bindings.economicClientReady(trade.owner);
    }
    private void selectionsChanged(Home home, List<SourcingMarket.Selection> selected) {
        if (home.acceptedSources.equals(selected)) return;
        var organizers = new HashSet<SubjectId>();
        home.acceptedSources.forEach(value -> value.preparationGroup().ifPresent(organizers::add));
        selected.forEach(value -> value.preparationGroup().ifPresent(organizers::add)); home.acceptedSources = selected;
        for (var organizer : organizers) if (!organizer.equals(home.id)) {
            var peer = bindings.economies().get(organizer);
            if (peer != null) bindings.economicClientReady(peer.owner);
        }
    }
    void advance(ServerLevel level, FrontierV3ResidentEnvironment environment, int index) {
        adoptCompleted(level, index);
        var home = homes.get(index); var economy = bindings.economies().get(home.id);
        if (economy == null) return;
        if (!admitted(economy)) {
            recordContinuation(level, home, economy, null, "AWAITING_PRODUCTION_ADMISSION");
            describe(home, economy); return;
        }
        var snapshot = capture(level, home);
        if (snapshot == null) {
            recordContinuation(level, home, economy, null, "AWAITING_CURRENT_FACTS");
            describe(home, economy); return;
        }
        home.observedBasis = snapshot.basis();
        home.latestMarket.set(snapshot.market());
        var wake = home.provenReviewWakeup;
        if (wake.isPresent()) {
            long now = snapshot.input().tick();
            if (wake.getAsLong() <= now) home.reviewOverdueTicks = Math.max(home.reviewOverdueTicks, now - wake.getAsLong());
            else FrontierV3ReviewWakeup.schedule(economy.owner, now, wake, ownerDeadline);
        }
        // A source-owner publication can invalidate the accepted choice before
        // another optimizer checkpoint exists. Do not wait for that stale search
        // to finish before asking from the new source facts. A calculation that
        // already captured the revocation keeps its cursor and service position.
        boolean sourceInvalidated = home.delivery == null && home.choice != null
                && home.reconsiderSources(home.choice.advice().sourceUse(), snapshot.basis());
        if (sourceInvalidated) {
            home.acceptedBasis = null; home.nextAudit = 0;
        }
        long tick = level.getGameTime();
        var currentSupply = snapshot.market().currentSupply(home.id);
        if (currentSupply.isEmpty()) home.consideredSupply = Optional.empty();
        boolean currentSupplyChanged = currentSupply.isPresent() && !currentSupply.equals(home.consideredSupply);
        long invocationBefore = home.invocation;
        if (home.delivery == null && currentSupplyChanged
                && !faulted(home, PreparationScope.CURRENT_SUPPLY)) {
            var tail = home.preparations.get(OwnedProductionDemand.Purpose.DOMESTIC);
            // Provisional price/crew changes wait behind the retained local
            // invocation. A newly executable incoming delivery may overtake it;
            // an already confirmed search still coalesces later refreshes.
            if (tail != null && currentSupply.orElseThrow().newlyReadyIncomingFor(home.id,
                    tail.snapshot().market().currentSupply(home.id))
                    && !tail.future().isDone() && tail.prefix().get() == null) {
                home.preparations.remove(OwnedProductionDemand.Purpose.DOMESTIC);
                tail.retire();
            }
            if (!home.preparations.containsKey(OwnedProductionDemand.Purpose.DOMESTIC))
                start(level, environment, home, snapshot, OwnedProductionDemand.Purpose.DOMESTIC, "CURRENT_SUPPLY_CHANGED", true,
                        reviewReasons(home, economy, snapshot, tick, currentSupplyChanged, false, false, false, sourceInvalidated,
                                home.choice != null && tick >= home.choice.programme().expiresAt()));
        }
        if (home.delivery == null && !home.preparations.containsKey(OwnedProductionDemand.Purpose.DOMESTIC)
                && (home.fullReviewPending || !home.waiting(OwnedProductionDemand.Purpose.DOMESTIC, snapshot.basis(), tick))) {
            var reasons = reviewReasons(home, economy, snapshot, tick, currentSupplyChanged, false, false, false, sourceInvalidated,
                    home.choice != null && tick >= home.choice.programme().expiresAt());
            String reason = reasons.preferredDomestic();
            // People take and return things every second. Searching the whole plan again for each of them costs half a core
            // per settlement and changes nothing that carrying out the accepted plan does not already see.
            long routineAt = home.choice == null || home.nextAudit == 0 || home.acceptedBasis == null || !reasons.routine() ? tick
                    : home.domesticStartedTick + bootstrap.ruleset().cadence().strategicReviewInterval();
            if (tick < routineAt) FrontierV3ReviewWakeup.schedule(economy.owner, tick, OptionalLong.of(routineAt), ownerDeadline);
            else if (reason != null) start(level, environment, home, snapshot, OwnedProductionDemand.Purpose.DOMESTIC, reason, false, reasons);
        }
        if (invocationBefore == home.invocation) observeBlockedDomestic(level, home, economy, snapshot, tick, currentSupplyChanged, sourceInvalidated);
        else home.lastBlockedReview = "";
        if (!home.preparations.containsKey(OwnedProductionDemand.Purpose.PORTFOLIO) && tick >= home.nextForecast
                && !home.waiting(OwnedProductionDemand.Purpose.PORTFOLIO, snapshot.basis(), tick))
            start(level, environment, home, snapshot, OwnedProductionDemand.Purpose.PORTFOLIO, "FORECAST_DUE", false,
                    reviewReasons(home, economy, snapshot, tick, currentSupplyChanged, false, false, false, sourceInvalidated,
                            home.choice != null && tick >= home.choice.programme().expiresAt()));
        String continuation = resumeCurrent(level, home, economy, snapshot);
        recordContinuation(level, home, economy, snapshot, continuation);
        startLocalRenewal(level, environment, home, economy, snapshot, tick, continuation.equals("PREPARATION_BASIS_CHANGED"), currentSupplyChanged);
        describe(home, economy);
    }
    /** Reconcile an accepted finite choice on the ordinary economic lane;
     * rebuilding its execution projection is not a short physical continuation. */
    private String resumeCurrent(ServerLevel level, Home home, FrontierV3SecurityOwners.EconomyHandle economy, Snapshot snapshot) {
        if (home.delivery != null) return "AWAITING_PLAN_RECEIPT";
        if (!admitted(economy)) return "AWAITING_PRODUCTION_ADMISSION";
        if (home.choice == null) return "NO_ACCEPTED_CHOICE";
        long tick = level.getGameTime();
        return reconcileCurrent(home, snapshot, tick, gate -> observeSourceInvalidation(home, economy, snapshot, tick, gate),
                decisionSink(level, home, home.choice.origin().resultKey(), home.choiceGeneration, tick, snapshot.input().stock().revision()),
                prepared -> submit(level, home, economy, prepared, tick));
    }
    /** The accepted programme is evaluated against current facts. The single
     * publication callback runs only after the physical projection and finite
     * allowance agree. Optional search state is independent of this path. */
    static String reconcileCurrent(Home home, Snapshot snapshot, long tick, java.util.function.Consumer<String> sourceInvalidation,
            StationDecision.Sink trace, java.util.function.Consumer<Prepared> publication) {
        if (home.delivery != null) return "AWAITING_PLAN_RECEIPT";
        if (home.choice == null) return "NO_ACCEPTED_CHOICE";
        if (snapshot.input().economy().production().map(SettlementProductionPlan::sequence).orElse(0L)
                != snapshot.input().economy().productionAdmitted()) return "AWAITING_PRODUCTION_ADMISSION";
        var input = snapshot.input();
        home.choice = home.choice.observed(input.stations(), input.rules().production());
        var choice = home.choice; var programme = choice.programme();
        boolean current = programme.current(home.choiceGeneration, tick);
        boolean preparationWasInvalid = home.continuationGate.equals("PREPARATION_BASIS_CHANGED");
        String gate = choice.basis().continuationGate(snapshot.basis(), choice.advice().sourceUse());
        sourceInvalidation.accept(gate);
        boolean physicalBasisCurrent = gate.equals("READY");
        if (physicalBasisCurrent) gate = choice.market().selectedGate(snapshot.market(), choice.advice().demand(), false);
        boolean withdraw = !gate.equals("READY") && snapshot.market().canWithdrawTradePreparation(choice.advice().demand());
        home.continuationGate = gate;
        if (!gate.equals("READY") && !withdraw) return gate;
        if (!current && !withdraw) { home.continuationGate = "CHOICE_EXPIRED"; return home.continuationGate; }
        // A peer withdrawal alone must release its unused preparation, even
        // without stock/station changes or another newly admitted recipe.
        if (!withdraw && snapshot.basis().sameExecution(home.continuationBasis) && home.materialContinuation.current(tick)) return "UNCHANGED_EXECUTION";
        if (!withdraw && ProductionExecutionProgramme.needsFreshForecast(choice.advice().demand(), input.stock(), input.stations())) {
            home.continuationGate = "PREPARATION_BASIS_CHANGED";
            if (!preparationWasInvalid) home.nextLocalRenewal = 0;
            home.nextAudit = 0;
            return home.continuationGate;
        }
        // Changed physical prerequisites prohibit new work, but do not make an
        // unused advisory reservation irrevocable. Reconcile cleanup only.
        var remaining = current && physicalBasisCurrent ? programme.remaining() : Map.<String, Long>of();
        var existing = ProductionExecutionProgramme.existing(input.economy(), input.stations());
        boolean open = input.stations().stream().anyMatch(station -> StationSupplyPlanning.accepts(input.rules(), station)
                && StationSupplyPlanning.promisedOrder(station, input.stock()).isEmpty()
                && choice.advice().demand().requests().stream().anyMatch(request -> remaining.getOrDefault(request.recipe().id().value(), 0L) > 0
                    && input.rules().production().supports(station.station(), request.recipe())));
        // Existing orders can lose their fuel/material backing without opening
        // another workplace. Their finite completion needs must still reach the
        // stock owner even when this pass starts no additional recipe.
        boolean retained = input.stations().stream().anyMatch(station -> StationSupplyPlanning.promisedOrder(station, input.stock()).isPresent()
                || station.machine().operation().filter(operation -> !operation.transformed()).isPresent());
        if (!open && !retained && !withdraw) return remaining.values().stream().noneMatch(quantity -> quantity > 0)
                ? "NO_REMAINING_ALLOWANCE" : "NO_OPEN_WORKPLACE";
        home.continuationBasis = snapshot.basis();
        long began = FrontierV3CpuTime.read();
        var proposal = withdraw ? choice.advice().demand().withoutTradeAdvice() : choice.advice().demand();
        var execution = snapshot.market().projectExecution(input, proposal, remaining);
        home.unreadyProcesses = execution.unreadyProcesses();
        home.materialContinuation = execution.materialContinuation();
        home.projectedAtTick = tick;
        home.projections++; long cpu = FrontierV3CpuTime.read() - began;
        home.projectionCpuNanos = cpu; home.maxProjectionCpuNanos = Math.max(home.maxProjectionCpuNanos, cpu);
        home.currentProjectionCpuNanos += cpu;
        var plan = SettlementProductionPlanning.choose(input.rules(), input.economy(), input.stock(), input.stores(),
                input.equipment(), input.living(), input.activities(), input.stations(), snapshot.couriers(), execution, tick,
                trace);
        if (FrontierV3ProductionCaptureComparison.enabled() && home.projectionParityChecks < 64) {
            FrontierV3ProductionCaptureComparison.verify(snapshot, proposal, remaining, execution, plan, tick);
            home.projectionParityChecks++;
        }
        var next = programme.admit(plan, existing);
        if (next.isEmpty()) { home.continuationGate = "ALLOWANCE_EXHAUSTED"; return home.continuationGate; }
        if (!withdraw && next.orElseThrow().charges().size() == programme.charges().size()
                && input.economy().production().filter(plan::sameSupplyDecision).isPresent()) {
            home.continuationGate = "NO_CHANGED_EXECUTION"; return home.continuationGate;
        }
        home.continuationGate = withdraw ? "WITHDRAWING_UNSTARTED_TRADE/" + gate : "READY";
        // The local remainder uses a subset of the validated source budget.
        // Cleanup-only admits no new source work. Do not rediscover capacities
        // on the native thread just to rebuild this dependency descriptor.
        var sources = physicalBasisCurrent ? choice.advice().sourceUse() : ProductionSourceCatalog.SourceUse.NONE;
        var advice = withdraw ? new Advice(execution.demand(), choice.advice().validUntil(), sources, choice.advice().checkpoint()) : choice.advice();
        if (withdraw) home.nextAudit = 0;
        publication.accept(new Prepared(plan, execution.demand(), snapshot.basis(), true,
                new Choice(advice, withdraw ? snapshot.basis() : choice.basis(), withdraw ? snapshot.market() : choice.market(), next.orElseThrow(), choice.origin()), true));
        return "PLAN_SUBMITTED";
    }
    private void observeSourceInvalidation(Home home, FrontierV3SecurityOwners.EconomyHandle economy, Snapshot snapshot,
            long tick, String gate) {
        var choice = home.choice; var input = snapshot.input();
        if (gate.startsWith("SOURCE_DECLARATION_CHANGED/OPPORTUNITY/") && economy.productionSourceInvalidation.isEmpty()) {
            var facts = new LinkedHashMap<String, Object>();
            facts.put("tick", tick); facts.put("gate", gate); facts.put("generation", home.choiceGeneration);
            facts.put("sourceUse", choice.advice().sourceUse());
            facts.put("previousOpportunities", choice.basis().mineralOpportunities()); facts.put("currentOpportunities", snapshot.basis().mineralOpportunities());
            facts.put("previousCatalog", choice.basis().catalog()); facts.put("currentCatalog", snapshot.basis().catalog());
            facts.put("mine", input.mining());
            var land = bindings.land().flatMap(value -> value.state());
            facts.put("land", land); facts.put("fields", bindings.managedFields());
            facts.put("opportunityPredicates", land.flatMap(value -> input.mining().map(mines -> choice.basis().mineralOpportunities().stream()
                    .filter(opportunity -> choice.advice().sourceUse().opportunities().contains(opportunity.processId()))
                    .map(opportunity -> Map.of("process", opportunity.processId(), "predicates", opportunity.currency(mines, value.rights(), bindings.managedFields().values(), tick))).toList())));
            var extraction = bindings.extractions().get(home.id);
            facts.put("reviewRevocations", extraction == null ? Map.of() : extraction.opportunities.firstRevocations());
            economy.productionSourceInvalidation = Map.copyOf(facts);
        }
    }
    /** Status describes the actual first blocking transition. Strategy and
     * publication have separate observations and must not overwrite it. */
    private static void materialCoverageFacts(Map<String,Object> facts, ProductionMaterialContinuation.Assessment assessment) {
        facts.put("materialCoverageEvents", assessment.coverage().stream()
                .sorted(Comparator.comparingLong(ProductionMaterialContinuation.EventCoverage::lost).reversed()
                        .thenComparing(Comparator.comparingLong(ProductionMaterialContinuation.EventCoverage::unknown).reversed())
                        .thenComparing(ProductionMaterialContinuation.EventCoverage::event))
                .limit(4).map(event -> Map.ofEntries(
                Map.entry("event", event.event()), Map.entry("process", event.process()),
                Map.entry("station", event.station().map(SubjectId::value).orElse("")),
                Map.entry("outputPerBatch", event.outputPerBatch()), Map.entry("fulfilledUnits", event.fulfilledUnits()),
                Map.entry("completedBatches", event.completedBatches()), Map.entry("remainingBatches", event.remainingBatches()),
                Map.entry("checkedBatches", event.checkedBatches()), Map.entry("boundOrderBatches", event.boundOrderBatches()),
                Map.entry("availableNow", event.availableNow()), Map.entry("confirmedWaiting", event.confirmedWaiting()),
                Map.entry("unknown", event.unknown()), Map.entry("lost", event.lost()),
                Map.entry("reason", event.reason()), Map.entry("dependencies", event.dependencies().stream().sorted().limit(4).toList()),
                Map.entry("dependenciesTruncated", event.dependencies().size() > 4), Map.entry("reviewAtTick", event.reviewAtTick()))).toList());
        facts.put("materialCoverageTruncated", assessment.coverage().size() > 4);
        facts.put("materialCoverageEventCount", assessment.coverage().size());
    }

    private static void recordContinuation(ServerLevel level, Home home, FrontierV3SecurityOwners.EconomyHandle economy,
            Snapshot snapshot, String reason) {
        long tick = level.getGameTime();
        home.continuationObservedAt = tick;
        if (home.continuationStatus.equals(reason)) {
            home.continuationObservations++;
            return;
        }
        long previousSince = home.continuationSince, previousCount = home.continuationObservations;
        String previous = home.continuationStatus;
        home.continuationStatus = reason; home.continuationSince = tick; home.continuationObservations = 1;
        var scope = FrontierV3ActivityTrace.scope(level, home.id);
        if (!ActivityTrace.enabled(scope)) return;
        var facts = new LinkedHashMap<String, Object>();
        facts.put("previous", previous); facts.put("previousSince", previousSince); facts.put("previousCount", previousCount);
        facts.put("choiceGeneration", home.choiceGeneration);
        facts.put("domesticPreparing", home.preparations.containsKey(OwnedProductionDemand.Purpose.DOMESTIC));
        facts.put("localRenewalPreparing", home.localRenewal != null);
        facts.put("productionAdmitted", economy.state().map(SettlementEconomyState::productionAdmitted).orElse(0L));
        if (home.choice != null) {
            facts.put("resultKey", home.choice.origin().resultKey());
            facts.put("expiresAt", home.choice.programme().expiresAt());
            facts.put("remainingBatches", home.choice.programme().remaining());
        }
        if (snapshot != null) {
            facts.put("stockRevision", snapshot.input().stock().revision());
            facts.put("materialReviewAt", home.materialContinuation.reviewAtTick());
            materialCoverageFacts(facts, home.materialContinuation);
        }
        if (home.delivering != null) {
            facts.put("proposedSequence", home.delivering.plan().sequence());
            facts.put("proposedRemaining", home.delivering.choice().programme().remaining());
        }
        ActivityTrace.record(scope, null, "production-checkpoint", ActivityTrace.Kind.DECISION, "CONTINUATION",
                reason, home.choice == null ? home.id.value() : home.choice.origin().resultKey(), tick,
                economy.state().map(SettlementEconomyState::revision).orElse(0L), "ADVISORY",
                ActivityTrace.boundedSamples(facts, "materialCoverageEvents", "remainingBatches", "proposedRemaining"));
    }
    private static boolean admitted(FrontierV3SecurityOwners.EconomyHandle economy) {
        return economy.state().filter(state -> state.production().map(SettlementProductionPlan::sequence).orElse(0L) == state.productionAdmitted()).isPresent();
    }
    private void startLocalRenewal(ServerLevel level, FrontierV3ResidentEnvironment environment, Home home,
            FrontierV3SecurityOwners.EconomyHandle economy, Snapshot snapshot, long tick, boolean preparationChanged, boolean currentSupplyChanged) {
        if (faulted(home, PreparationScope.LOCAL_RENEWAL)) return;
        var tail = home.preparations.get(OwnedProductionDemand.Purpose.DOMESTIC);
        if (home.choice == null || home.localRenewal != null || home.delivery != null || tail == null || tail.future().isDone()
                || snapshot.basis().sameRenewalInputs(home.localRenewalBasis)) return;
        // The ordinary domestic calculation already owns this exact baseline.
        // A local renewal overtakes an older optional search, not a second
        // copy of the calculation just started from these same physical facts.
        if (snapshot.basis().sameRenewalInputs(tail.snapshot().basis())) return;
        var sourceChange = sourceSupportChange(snapshot.input()).or(() -> home.choice.basis().catalog()
                .retentionFailure(snapshot.basis().catalog(), home.choice.advice().sourceUse()));
        boolean sourceLost = sourceChange.isPresent();
        // Withdrawal of a preparation debited by the accepted forecast
        // requires a fresh baseline. The old positive allowance cannot
        // justify waiting for an optional search over the retired facts.
        if (tick < home.nextLocalRenewal && !sourceLost) return;
        // An already selected journey is a real economic commitment, not the
        // optional search that this renewal is allowed to supersede.
        var demand = home.choice.advice().demand();
        if (demand.definition().flatMap(OwnedProductionDemand.Definition::transport).isPresent()
                || demand.definition().flatMap(OwnedProductionDemand.Definition::exchange).isPresent()) return;
        home.choice = home.choice.observed(snapshot.input().stations(), bootstrap.ruleset().production());
        var programme = home.choice.programme();
        var unready = snapshot.basis().sameExecution(home.continuationBasis) ? home.unreadyProcesses : Map.<String, Long>of();
        var support = snapshot.basis().sameExecution(home.continuationBasis) ? home.materialContinuation : ProductionMaterialContinuation.Assessment.UNKNOWN;
        var unbacked = unsupported(unready, support, tick);
        boolean localRenewalRequired = false;
        boolean localAllowanceObserved = false;
        if (!sourceLost && !preparationChanged) {
            localRenewalRequired = needsLocalRenewal(snapshot.input(), demand, programme.remaining(), tick >= programme.expiresAt(),
                    snapshot.basis().foodDemand(), unready, support);
            if (!localRenewalRequired) return;
            localAllowanceObserved = true;
        } else if (ActivityTrace.enabled(FrontierV3ActivityTrace.scope(level, home.id))) {
            // The original short circuit remains authoritative. Only an active
            // observation inspects the independent residual predicate here.
            try {
                localRenewalRequired = needsLocalRenewal(snapshot.input(), demand, programme.remaining(), tick >= programme.expiresAt(),
                        snapshot.basis().foodDemand(), unready, support);
                localAllowanceObserved = true;
            } catch (RuntimeException unavailable) {
                localAllowanceObserved = false;
            }
        }
        var prefix = new java.util.concurrent.atomic.AtomicReference<Calculation>();
        var completion = new FrontierV3PreparationContinuation();
        var continuation = domesticContinuation(home, snapshot, prefix, completion);
        // Opt-in diagnostics observe one eligible immutable invocation. They own no economic state.
        var evidence = FrontierV3ActivityTrace.choice(level, home.id);
        boolean captureChoice = evidence != null && snapshot.basis().foodDemand().breadMissing() > 0
                && snapshot.input().economy().production().isPresent()
                && evidence.claim(choiceContext(snapshot, home, tick));
        if (captureChoice) continuation.evidence(evidence);
        long generation = home.choiceGeneration;
        String reviewReason = sourceChange.map(change -> "SOURCE_" + change)
                .orElse(preparationChanged ? "PREPARATION_CHANGED" : unbacked.isEmpty() ? "LOCAL_ALLOWANCE_RENEWAL" : "UNBACKED_REMAINDER");
        var reasons = reviewReasons(home, economy, snapshot, tick, currentSupplyChanged, preparationChanged,
                !unbacked.isEmpty(), localRenewalRequired, sourceLost, tick >= programme.expiresAt())
                .withNotEvaluated(localAllowanceObserved ? Set.of() : Set.of(FrontierV3ReplanEvidence.Cause.LOCAL_ALLOWANCE_RENEWAL));
        var scheduled = environment.<Calculation>prepareForecastSlices(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, home.id),
                ScheduledExecutionUrgency.ORDINARY, home.profiledSlices(PreparationScope.LOCAL_RENEWAL, () -> continuation.advance(() -> {
                    try { return qualify(home, snapshot, snapshot.market().calculateLocalRenewal(snapshot.input())); }
                    catch (ProductionPlanningIncomplete incomplete) { return new IncompleteCalculation(incomplete.getMessage()); }
                }, new FrontierV3PlanningVisit()), metrics.economicProfiling()));
        observeReviewRequest(level, home, economy, snapshot, PreparationScope.LOCAL_RENEWAL, reviewReason,
                reasons, scheduled, scheduled.isPresent() ? "QUEUE_ACCEPTED" : "QUEUE_BUSY");
        scheduled.ifPresent(future -> {
            home.localRenewal = new Preparation(snapshot, OwnedProductionDemand.Purpose.DOMESTIC, continuation, future,
                    new java.util.concurrent.atomic.AtomicReference<>(), prefix,
                    new java.util.concurrent.atomic.AtomicLong(generation), false, true, PreparationScope.LOCAL_RENEWAL, completion);
            if (captureChoice) evidence.bind(home.localRenewal.identity().resultKey());
            home.localRenewalBasis = snapshot.basis();
            home.nextLocalRenewal = tick + bootstrap.ruleset().cadence().strategicReviewInterval();
            home.startReasons.merge("DOMESTIC/" + reviewReason, 1L, Math::addExact);
            home.startScopes.merge(PreparationScope.LOCAL_RENEWAL, 1L, Math::addExact);
            arm(home, economy, home.localRenewal, tick);
        });
        if (captureChoice && scheduled.isEmpty()) evidence.releaseUnsubmitted();
    }
    private static Map<String, Object> choiceContext(Snapshot snapshot, Home home, long tick) {
        var input = snapshot.input();
        var data = new LinkedHashMap<String, Object>();
        data.put("scope", "LOCAL_RENEWAL"); data.put("home", home.id.value()); data.put("tick", tick);
        data.put("choiceGeneration", home.choiceGeneration); data.put("window", input.window());
        data.put("foodDemand", snapshot.basis().foodDemand()); data.put("priorPlan", input.economy().production());
        data.put("economyRevision", input.economy().revision()); data.put("stock", input.stock());
        data.put("activities", input.activities()); data.put("living", input.living());
        data.put("equipment", input.equipment()); data.put("stations", input.stations()); data.put("incoming", input.incoming());
        data.put("couriers", snapshot.couriers()); data.put("stores", input.stores());
        data.put("sourcePursuits", input.sourcePursuits()); data.put("materialTransits", input.materialTransits());
        return Map.copyOf(data);
    }
    private static Map<String, Long> unsupported(Map<String, Long> unready, ProductionMaterialContinuation.Assessment support, long tick) {
        var result = new TreeMap<>(unready);
        if (support.current(tick)) result.entrySet().removeIf(entry -> support.covers(entry.getKey(), entry.getValue()));
        return Map.copyOf(result);
    }
    static boolean needsLocalRenewal(SettlementManufacturing.Input input, OwnedProductionDemand.Result demand,
            Map<String, Long> remaining, boolean expired, HouseholdFoodDemand.Demand food, Map<String, Long> unbackedProcesses) {
        return needsLocalRenewal(input, demand, remaining, expired, food, unbackedProcesses, ProductionMaterialContinuation.Assessment.UNKNOWN);
    }
    static boolean needsLocalRenewal(SettlementManufacturing.Input input, OwnedProductionDemand.Result demand,
            Map<String, Long> remaining, boolean expired, HouseholdFoodDemand.Demand food, Map<String, Long> unbackedProcesses,
            ProductionMaterialContinuation.Assessment materialContinuation) {
        // Missing supply of selected work must not disappear just because no
        // station order could yet be funded. Reuse execution reconciliation;
        // an old positive allowance is not a reason to suppress this review.
        if (unbackedProcesses.entrySet().stream().anyMatch(entry -> !materialContinuation.current(input.tick())
                || !materialContinuation.covers(entry.getKey(), entry.getValue()))) return true;
        // A blocked accepted order is also a consumer. A new source/fuel branch
        // for it needs a fresh economic choice, not an idle second machine.
        if (hasUnbackedWork(input, materialContinuation.current(input.tick()) ? materialContinuation.stations() : Set.of())) return true;
        if (input.forest().filter(forest -> TimberProductionRequests.needsRenewal(
                demand.definition().map(OwnedProductionDemand.Definition::sourceRequests).orElse(List.of()), input.stock(), forest,
                input.stock().allocations().rawRequirements())).isPresent()) return true;
        if (input.mining().filter(mines -> MiningProductionRequests.needsRenewal(
                demand.definition().map(OwnedProductionDemand.Definition::sourceRequests).orElse(List.of()), input.stock(), mines,
                input.stock().allocations().rawRequirements())).isPresent()) return true;
        if (input.field().filter(field -> CultivationProductionRequests.needsRenewal(
                demand.definition().map(OwnedProductionDemand.Definition::sourceRequests).orElse(List.of()), input.stock(), field,
                input.stock().allocations().rawRequirements(), input.rules(), input.equipment(), input.living())).isPresent()) return true;
        // Execution projection deliberately drops diagnostic coverage. Targets
        // survive it; current household demand also renews a formerly unmet
        // food goal even when the old witness authorized no bread at all.
        var targets = new TreeMap<>(demand.targets());
        targets.put(FoodCatalog.BREAD, food.breadTarget());
        var stock = OwnedStockAvailability.stored(input.stock(), input.stores());
        return input.rules().production().recipes().stream().anyMatch(recipe ->
                (remaining.getOrDefault(recipe.id().value(), 0L) == 0 || expired)
                && targets.getOrDefault(recipe.product().itemKind(), 0L) > stock.getOrDefault(recipe.product().itemKind(), 0)
                && input.stations().stream().anyMatch(station -> StationSupplyPlanning.accepts(input.rules(), station)
                    && StationSupplyPlanning.promisedOrder(station, input.stock()).isEmpty()
                    && input.rules().production().supports(station.station(), recipe)));
    }
    static boolean hasUnbackedWork(SettlementManufacturing.Input input) {
        return hasUnbackedWork(input, Set.of());
    }
    private static boolean hasUnbackedWork(SettlementManufacturing.Input input, Set<SubjectId> expectedStations) {
        for (var station : input.stations()) {
            if (expectedStations.contains(station.owner().subject())) continue;
            var order = StationSupplyPlanning.promisedOrder(station, input.stock());
            var operation = station.machine().operation().filter(value -> !value.transformed());
            if (order.isEmpty() && operation.isEmpty()) continue;
            var port = ContainerResourceAccounts.id(station.station().custody(ActorContainerItemOrder.StationPort.INPUT));
            if (order.filter(value -> value.materials().entrySet().stream().anyMatch(material ->
                    (input.stock().resources().accounts().containsKey(port)
                        ? input.stock().resources().unclaimedQuantity(port, input.home(), material.getKey()) : 0) < material.getValue())).isPresent()
                    || operation.filter(value -> !value.materialsPresent(input.stock().resources())).isPresent()) return true;
            long requiredHeat = 0;
            if (order.isPresent()) {
                var value = order.orElseThrow(); var recipe = input.rules().production().require(value.recipe());
                int speed = StationSupplyPlanning.provisioningSpeed(input.rules(), recipe, input.living());
                requiredHeat = Math.multiplyExact(value.batches(), ProductionFuelPolicy.batchBurnTicks(
                        input.rules().workCatalog(), recipe, speed > 0 ? speed : 1000));
            }
            if (operation.isPresent()) {
                var recipe = input.rules().production().require(operation.orElseThrow().recipeId());
                int speed = StationSupplyPlanning.provisioningSpeed(input.rules(), recipe, input.living());
                requiredHeat = Math.addExact(requiredHeat, ProductionFuelPolicy.remainingBurnTicks(
                        input.rules().workCatalog(), recipe, station.machine(), speed > 0 ? speed : 1000, input.tick()));
            }
            if (requiredHeat > StationSupplyPlanning.heatAtPort(input.rules().production(), station, input.stock(), input.tick())) return true;
        }
        return false;
    }
    /** A fresh baseline may enable only the inputs of already accepted work.
     * Clock-only heat changes and identical/unfunded advice do not supersede
     * an optional search; new extraction needs or resource grants do. */
    static boolean addsSupplyWork(SettlementProductionPlan plan, Optional<SettlementProductionPlan> before) {
        var oldSources = before.map(SettlementProductionPlan::sourceRequests).orElse(List.of());
        if (plan.sourceRequests().stream().anyMatch(request -> oldSources.stream().noneMatch(request::sameWorkAs))) return true;
        var previousRaw = before.map(SettlementProductionPlan::shortfalls).orElse(Map.of());
        if (plan.shortfalls().entrySet().stream().anyMatch(entry -> entry.getValue() > previousRaw.getOrDefault(entry.getKey(), 0L))) return true;
        var previous = before.map(FrontierV3OwnedProductionAllocation::supplyQuantities).orElse(Map.of());
        return supplyQuantities(plan).entrySet().stream().anyMatch(entry -> entry.getValue() > previous.getOrDefault(entry.getKey(), 0L));
    }
    private record SupplyInput(SubjectId step, String item, boolean fuel) { }
    private static Map<SupplyInput, Long> supplyQuantities(SettlementProductionPlan plan) {
        var result = new HashMap<SupplyInput, Long>();
        for (var group : plan.allocations()) {
            group.materials().forEach((item, quantity) -> result.merge(new SupplyInput(group.step(), item, false), quantity, Math::addExact));
            group.fuel().forEach((item, quantity) -> result.merge(new SupplyInput(group.step(), item, true), quantity, Math::addExact));
        }
        return result;
    }
    /** A local checkpoint is a lower bound on service. While the same
     * search is still visiting goals, omission is not a decision to abandon
     * an admitted preparation. Keep the first joint witness eligible, without
     * merging quotas or delaying an unrelated bootstrap. The terminal answer
     * is consumed separately and can replace conflicting or obsolete work. */
    static boolean deferReplacement(DomesticCheckpoint checkpoint, ResourceStockState stock,
            Collection<ProductionStationOwnerState> stations, SettlementProductionPlan plan) {
        return checkpoint == DomesticCheckpoint.LOCAL_RENEWAL
                && ProductionExecutionProgramme.omitsUncontestedPreparation(stock, stations, plan);
    }

    static boolean deferReplacement(DomesticCheckpoint checkpoint, SettlementManufacturing.Input input,
            SettlementProductionPlan plan) {
        if (deferReplacement(checkpoint, input.stock(), input.stations(), plan)) return true;
        if (checkpoint != DomesticCheckpoint.LOCAL_RENEWAL) return false;
        var canonical = input.canonicalProduction().orElse(null);
        if (canonical == null) return false;
        // Local prefixes have not compared all source work yet. Dropping a
        // still-admitted source can remove its staffing scope before the next
        // checkpoint restores it, even when there is no station preparation.
        for (var request : canonical.plan().sourceRequests()) {
            if (omitsUnfinishedSource(request, remainingSource(canonical, request), plan.sourceRequests())
                    && !requestBackingLost(input, canonical.plan(), request)) return true;
        }
        return false;
    }

    private static long remainingSource(SettlementManufacturing.CanonicalProduction canonical, SourceProductionRequest request) {
        var progress = canonical.sourceProgress(request);
        return progress.producerMatches() ? progress.remaining().orElse(request.quantity()) : request.quantity();
    }

    /** A loss in one producer's admitted request says nothing about another.
     * Shared tool losses identify a request only if there is exactly one request
     * for that producer. Otherwise the full comparison must resolve the pool. */
    private static boolean requestBackingLost(SettlementManufacturing.Input input,
            SettlementProductionPlan plan, SourceProductionRequest request) {
        var producer = request.witness().producer();
        boolean soleRequest = plan.sourceRequests().stream().filter(value -> value.witness().producer().equals(producer)).count() == 1;
        var quotedTools = quotedSourceTools(request);
        boolean toolsExhausted = soleRequest && !quotedTools.isEmpty() && knownSourceTools(input.equipment()).containsAll(quotedTools)
                && input.equipment().stream().filter(item -> quotedTools.contains(item.owner().subject().value()))
                    .flatMap(item -> item.currentItem().stream()).noneMatch(item -> input.rules().tools().find(item.itemKind())
                            .map(rule -> item.condition().remaining() > rule.maintenanceReserve()).orElse(false));
        return switch (request.witness()) {
            case CultivationProductionWitness crop -> input.field().filter(owner -> owner.owner().equals(producer)).map(field -> {
                if (field.jobs().values().stream().anyMatch(CultivationJob::retainsToolClaim)) return false;
                boolean layoutsLost = !crop.layouts().isEmpty() && crop.layouts().entrySet().stream().allMatch(entry ->
                        !field.fields().declarations().containsKey(entry.getKey())
                        || CultivationProductionRequests.quotedCellLimit(field.fields().cycle(entry.getKey()).layout(), entry.getValue()) == 0);
                return layoutsLost || toolsExhausted && CultivationProductionRequests.supportChange(field, input.stock(), input.rules(), input.equipment())
                        .filter(change -> change == CultivationProductionRequests.SupportChange.TOOL_CAPACITY_LOST).isPresent();
            }).orElse(false);
            case MiningProductionWitness ignored -> input.mining().filter(owner -> owner.owner().equals(producer)).map(mine -> {
                if (!mine.jobs().isEmpty()) return false;
                var progress = MiningProductionRequests.progress(request, input.stock(), mine);
                boolean depleted = progress.remainingBatches() > 0 && progress.availableBatches() + progress.awaitingAdmission() == 0;
                return depleted || toolsExhausted && MiningProductionRequests.supportChange(mine, input.stock(), input.rules(), input.equipment())
                        .filter(change -> change == MiningProductionRequests.SupportChange.TOOL_CAPACITY_LOST).isPresent();
            }).orElse(false);
            case TimberProductionWitness ignored -> false;
        };
    }

    static boolean omitsUnfinishedSource(SourceProductionRequest request, long remaining,
            Collection<SourceProductionRequest> successor) {
        if (remaining == 0) return false;
        // Mining progress counts the full contact release, which can exceed
        // its selected demand. Compare only the admitted quantity; the mining
        // witness still expands its prefix to the complete physical visit.
        var unfinished = new ProductionRemainder.Source(request, Math.min(request.quantity(), remaining));
        return successor.stream().noneMatch(next -> unfinished.matches(next.witness()));
    }

    /** A partial food witness cannot cancel still-authorized recipe work.
     * Source forecast limits are not charged as station orders; they alone
     * cannot keep an otherwise exhausted programme alive. */
    static boolean keepsIncumbent(DomesticCheckpoint checkpoint, Optional<ProductionExecutionProgramme> incumbent,
            Collection<OwnedProductionDemand.Request> requests, long tick) {
        if (checkpoint != DomesticCheckpoint.URGENT || incumbent.isEmpty()) return false;
        var programme = incumbent.orElseThrow();
        if (!programme.current(programme.generation(), tick)) return false;
        var remaining = programme.remaining();
        return requests.stream().anyMatch(request -> remaining.getOrDefault(request.recipe().id().value(), 0L) > 0);
    }
    private static Optional<String> sourceSupportChange(SettlementManufacturing.Input input) {
        return input.field().flatMap(field -> CultivationProductionRequests.supportChange(field, input.stock(), input.rules(), input.equipment(), input.living()).map(Enum::name))
                .or(() -> input.mining().flatMap(mines -> MiningProductionRequests.supportChange(mines, input.stock(), input.rules(), input.equipment(), input.living()).map(Enum::name)))
                .or(() -> input.forest().flatMap(forest -> TimberProductionRequests.supportChange(forest, input.stock(), input.rules(), input.equipment(), input.living()).map(Enum::name)));
    }
    /** Recovery discards transient allowances, not admitted owner work. An
     * urgent-only prefix has not compared this continuing canonical remainder.
     * Keep it intact; never union its quotas with a new bootstrap allowance. */
    static boolean keepsCanonicalIncumbent(DomesticCheckpoint checkpoint, SettlementManufacturing.Input input) {
        if (checkpoint != DomesticCheckpoint.URGENT) return false;
        var canonical = input.canonicalProduction().orElse(null);
        if (canonical == null) return false;
        var plan = canonical.plan();
        // Rate drift calls for a fresh forecast, not erasure of work still
        // allowed to proceed at its actual rate. Only lost physical backing
        // bypasses protection before the ordinary comparison has completed.
        if (canonicalSourceBackingLost(input, plan)) {
            // An urgent prefix can replace a lost source, but has not compared
            // independent unfinished sources. Keep those until the joint answer.
            return plan.sourceRequests().stream().anyMatch(request -> remainingSource(canonical, request) > 0
                    && !requestBackingLost(input, plan, request));
        }
        for (var step : plan.steps()) for (var station : input.stations()) if (step.producer().equals(station.owner())) {
            if (station.machine().operation().filter(operation -> !operation.transformed() && operation.outputId().equals(step.id())).isPresent()) return true;
            if (step.preparation().filter(order -> StationSupplyPlanning.promisedOrder(station, input.stock()).filter(order::equals).isPresent()).isPresent()) return true;
        }
        if (plan.materialProgramme().isPresent()) {
            var material = plan.materialProgramme().orElseThrow(); var progress = input.stock().allocations().materialProgress();
            // A source can be fulfilled while its actual cargo or downstream
            // transformation is still pending. Preserve the chosen remainder,
            // not just the source counter. Unknown receipts are not completion.
            if (!progress.complete() || progress.programme().filter(material::equals).isEmpty()) return true;
            if (material.witness().events().stream().anyMatch(event -> progress.fulfilled().getOrDefault(event.id(), 0L) < event.output())) return true;
        }
        for (var request : plan.sourceRequests()) {
            var remaining = canonical.sourceProgress(request).remaining();
            // Before the first producer turn, no job/pursuit/publication may
            // exist yet. UNKNOWN is not exhaustion and grants nothing new.
            if (remaining.isEmpty() || remaining.orElseThrow() > 0) return true;
        }
        return false;
    }
    private static boolean canonicalSourceBackingLost(SettlementManufacturing.Input input, SettlementProductionPlan plan) {
        var cropChange = input.field().flatMap(field -> CultivationProductionRequests.supportChange(field, input.stock(), input.rules(), input.equipment()));
        var miningChange = input.mining().flatMap(mines -> MiningProductionRequests.supportChange(mines, input.stock(), input.rules(), input.equipment()));
        boolean toolFacts = canonicalSourceToolsKnown(plan, input.equipment());
        return cropChange.filter(change -> change == CultivationProductionRequests.SupportChange.FIELD_LAYOUT_CHANGED || toolFacts).isPresent()
                || miningChange.filter(change -> change == MiningProductionRequests.SupportChange.DEPLETED || toolFacts).isPresent();
    }
    private static boolean canonicalSourceToolsKnown(SettlementProductionPlan plan, List<ExactEquipmentState> equipment) {
        var known = knownSourceTools(equipment);
        return plan.sourceRequests().stream().allMatch(request -> sourceToolsKnown(request, known));
    }
    private static Set<String> knownSourceTools(List<ExactEquipmentState> equipment) {
        return equipment.stream().filter(item -> !item.nativePending()).map(item -> item.owner().subject().value())
                .collect(java.util.stream.Collectors.toSet());
    }
    private static boolean sourceToolsKnown(SourceProductionRequest request, Set<String> known) {
        return known.containsAll(quotedSourceTools(request));
    }
    private static Set<String> quotedSourceTools(SourceProductionRequest request) {
        return switch (request.witness()) {
            case CultivationProductionWitness crop -> crop.tools().available().keySet();
            case TimberProductionWitness forest -> Set.of(forest.tool().value());
            case MiningProductionWitness mine -> mine.cuts().values().stream().map(cut -> cut.tool().value())
                    .collect(java.util.stream.Collectors.toUnmodifiableSet());
        };
    }
    /** Worker-only qualification of an immutable proposal, including early prefixes. */
    private static Calculation qualify(Home home, Snapshot snapshot, OwnedProductionDemand.Result result) {
        return qualify(home, snapshot, result, DomesticCheckpoint.COMPLETE);
    }
    private static Calculation qualify(Home home, Snapshot snapshot, OwnedProductionDemand.Result result, DomesticCheckpoint checkpoint) {
        var current = home.latestMarket.get();
        if (current != null) result = snapshot.market().refreshForeignIntents(home.id, current, result, true);
        if (current != null) {
            String gate = snapshot.market().selectedGate(current, result, true);
            if (!gate.equals("READY")) return new IncompleteCalculation(gate);
        }
        return new ExecutionCalculated(new Advice(result, snapshot.market().validUntil(result), snapshot.input().sourceUse(result), checkpoint));
    }
    private void start(ServerLevel level, FrontierV3ResidentEnvironment environment, Home home, Snapshot snapshot,
            OwnedProductionDemand.Purpose purpose, String reason, boolean currentSupplyStage, FrontierV3ReplanEvidence.Reasons reasons) {
        var scope = currentSupplyStage ? PreparationScope.CURRENT_SUPPLY : purpose == OwnedProductionDemand.Purpose.PORTFOLIO ? PreparationScope.PORTFOLIO : PreparationScope.DOMESTIC;
        var economy = bindings.economies().get(home.id);
        if (faulted(home, scope)) {
            observeReviewRequest(level, home, economy, snapshot, scope, reason, reasons, Optional.empty(), "FAULTED");
            return;
        }
        long choiceGeneration = home.choiceGeneration;
        var completion = new FrontierV3PreparationContinuation();
        var foodCapacity = new java.util.concurrent.atomic.AtomicReference<ProductionForecast.FoodCapacity>();
        var prefix = new java.util.concurrent.atomic.AtomicReference<Calculation>();
        var continuation = purpose == OwnedProductionDemand.Purpose.PORTFOLIO
                ? new ProductionPlanningContinuation(ProductionForecast.FoodCapacity.class, value -> {
                    foodCapacity.set(value);
                    if (completion.active()) { bindings.economicCompletionReady(bindings.economies().get(home.id).owner); ready.run(); }
                }) : domesticContinuation(home, snapshot, prefix, completion);
        if (!currentSupplyStage) {
            continuation.resumeAt(home.next(purpose));
            var pending = home.pending.get(purpose);
            if (pending != null && snapshot.basis().same(pending.basis()) && snapshot.basis().sameExecution(pending.basis()))
                continuation.carry(pending.progress());
        }
        var scheduled = environment.<Calculation>prepareForecastSlices(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, home.id),
                purpose == OwnedProductionDemand.Purpose.DOMESTIC ? ScheduledExecutionUrgency.ORDINARY : ScheduledExecutionUrgency.BACKGROUND,
                home.profiledSlices(scope, () -> continuation.advance(() -> {
                    try {
                        if (purpose == OwnedProductionDemand.Purpose.PORTFOLIO)
                            return new ForecastCalculated(snapshot.market().forecastAssessment(snapshot.input(), FrontierV3OwnedManufacturing::evidence));
                        var result = currentSupplyStage ? snapshot.market().calculateCurrentSupply(snapshot.input())
                                : snapshot.market().calculate(snapshot.input(), purpose);
                        return qualify(home, snapshot, result);
                    } catch (ProductionPlanningIncomplete incomplete) {
                        return new IncompleteCalculation(Objects.toString(incomplete.getMessage(), incomplete.getClass().getSimpleName()));
                    }
                }, new FrontierV3PlanningVisit()), metrics.economicProfiling()));
        observeReviewRequest(level, home, economy, snapshot, scope, reason, reasons, scheduled, scheduled.isPresent() ? "QUEUE_ACCEPTED" : "QUEUE_BUSY");
        scheduled.ifPresent(future -> {
                    var preparation = new Preparation(snapshot, purpose, continuation, future, foodCapacity, prefix, new java.util.concurrent.atomic.AtomicLong(choiceGeneration), currentSupplyStage, false, scope, completion);
                    home.preparations.put(purpose, preparation);
                    if (purpose == OwnedProductionDemand.Purpose.DOMESTIC) {
                        home.domesticStartedTick = snapshot.input().tick();
                        home.fullReviewPending = currentSupplyStage;
                        home.fullReviewOrigin = currentSupplyStage ? FrontierV3ReplanEvidence.FullReviewOrigin.CURRENT_SUPPLY_STARTED : FrontierV3ReplanEvidence.FullReviewOrigin.NONE;
                        home.fullReviewOriginTick = currentSupplyStage ? snapshot.input().tick() : -1;
                        home.fullReviewOriginResult = currentSupplyStage ? preparation.identity().resultKey() : "";
                        if (currentSupplyStage) openOutstandingReview(home, FrontierV3ReplanEvidence.FullReviewOrigin.CURRENT_SUPPLY_STARTED,
                                snapshot.input().tick(), home.fullReviewOriginResult, snapshot.input().economy().production());
                        if (currentSupplyStage) home.consideredSupply = snapshot.market().currentSupply(home.id);
                    }
                    home.invocation++; home.outcome = "PREPARING";
                    home.startReasons.merge(purpose.name() + "/" + reason, 1L, Math::addExact);
                    home.startScopes.merge(scope, 1L, Math::addExact);
                    if (purpose == OwnedProductionDemand.Purpose.DOMESTIC && reason.equals("BASIS_CHANGED"))
                        snapshot.basis().changesFrom(home.acceptedBasis).forEach(change -> home.basisChanges.merge(change, 1L, Math::addExact));
                    arm(home, bindings.economies().get(home.id), preparation, snapshot.input().tick());
                });
    }
    private static FrontierV3ReplanEvidence.Reasons reviewReasons(Home home, FrontierV3SecurityOwners.EconomyHandle economy,
            Snapshot snapshot, long tick, boolean currentSupply, boolean preparation, boolean unbacked,
            boolean localAllowance, boolean sourceLost, boolean expired) {
        var basis = home.choice == null ? home.acceptedBasis : home.choice.basis();
        var unresolved = EnumSet.of(FrontierV3ReplanEvidence.Cause.PREPARATION_CHANGED, FrontierV3ReplanEvidence.Cause.UNBACKED_REMAINDER,
                FrontierV3ReplanEvidence.Cause.LOCAL_ALLOWANCE_RENEWAL);
        if (!sourceLost) unresolved.add(FrontierV3ReplanEvidence.Cause.SOURCE_LOST);
        return new FrontierV3ReplanEvidence.Reasons(currentSupply, home.fullReviewPending,
                home.reviews.containsKey(OwnedProductionDemand.Purpose.DOMESTIC), !snapshot.basis().same(basis),
                tick >= home.nextAudit, economy.currentProductionAssessment().isEmpty(), tick >= home.nextForecast,
                preparation, unbacked, localAllowance, sourceLost, expired, snapshot.basis().foodDemand().breadMissing() > 0, unresolved);
    }
    private static void observeBlockedDomestic(ServerLevel level, Home home, FrontierV3SecurityOwners.EconomyHandle economy,
            Snapshot snapshot, long tick, boolean currentSupplyChanged, boolean sourceInvalidated) {
        var trace = FrontierV3ActivityTrace.scope(level, home.id);
        if (!ActivityTrace.enabled(trace)) return;
        var retained = home.preparations.get(OwnedProductionDemand.Purpose.DOMESTIC);
        String blocked = home.delivery != null ? "WAITING_OWNER_RECEIPT" : retained != null ? "COALESCED_ACTIVE_PREPARATION"
                : home.waiting(OwnedProductionDemand.Purpose.DOMESTIC, snapshot.basis(), tick) ? "REVIEW_BACKOFF" : "";
        if (blocked.isEmpty()) { home.lastBlockedReview = ""; return; }
        var reasons = reviewReasons(home, economy, snapshot, tick, currentSupplyChanged, false, false, false, sourceInvalidated,
                home.choice != null && tick >= home.choice.programme().expiresAt());
        String selected = currentSupplyChanged ? "CURRENT_SUPPLY_CHANGED" : reasons.preferredDomestic();
        if (selected == null) { home.lastBlockedReview = ""; return; }
        String retainedResult = retained == null ? "" : retained.identity().resultKey();
        String signature = blocked + "/" + selected + "/" + retainedResult + "/" + home.choiceGeneration + "/" + reasons.all().stream().sorted().toList();
        if (signature.equals(home.lastBlockedReview)) return;
        home.lastBlockedReview = signature; home.reviewBlocked++;
        var facts = new LinkedHashMap<String, Object>();
        facts.put("selectedReason", selected); facts.put("allReasons", reasons.all()); facts.put("disposition", blocked);
        facts.put("reasonsNotEvaluatedAtThisStage", reasons.notEvaluated());
        facts.put("retainedResultKey", retainedResult); facts.put("choiceGeneration", home.choiceGeneration);
        facts.put("acceptedResultKey", home.choice == null ? "" : home.choice.origin().resultKey());
        facts.put("acceptedSequence", snapshot.input().economy().productionAdmitted());
        facts.put("stockRevision", snapshot.input().stock().revision());
        if (retained != null) facts.putAll(FrontierV3DelayTrace.preparationIdentity(retained.future()));
        ActivityTrace.record(trace, null, "production-review", ActivityTrace.Kind.DECISION, "WAITING", blocked,
                retainedResult.isEmpty() ? home.id.value() : retainedResult, tick, snapshot.input().economy().revision(), "ADVISORY", facts);
    }

    private static long reviewBoundary(Home home, long tick) {
        if (home.choice == null) return tick;
        return Math.min(Math.min(home.nextAudit, home.choice.programme().expiresAt()), home.materialContinuation.reviewAtTick());
    }
    private static void openOutstandingReview(Home home, FrontierV3ReplanEvidence.FullReviewOrigin origin, long tick, String result,
            Optional<SettlementProductionPlan> plan) {
        var existing = home.outstandingReviews.get(origin);
        var expected = new TreeSet<String>();
        plan.ifPresent(selected -> {
            for (var step : selected.steps()) step.preparation().ifPresent(order -> expected.add(order.intent().toString()));
            for (var source : selected.sourceRequests()) expected.add(source.use().toString());
            for (var use : selected.consumptions()) expected.add(use.id().value());
        });
        var current = FrontierV3OutstandingReview.Request.open(origin, home.choiceGeneration, result, tick, reviewBoundary(home, tick),
                home.choice == null ? Map.of() : home.choice.programme().remaining(),
                home.choice == null ? List.of() : home.choice.advice().demand().pendingAssessments(), expected);
        // Keep the oldest unresolved intent and earliest boundary across a
        // generation change until the new obligations have been reconciled.
        home.outstandingReviews.put(origin, existing == null ? current : existing.reopen(current));
    }

    /** A dated material requirement is not an available worker, tool or an
     * upper bound on finishing the asynchronous search in game ticks. */
    private static Map<String,Object> reviewDeadline(Home home, Snapshot snapshot) {
        long tick = snapshot.input().tick();
        var programme = snapshot.input().stock().allocations().plan().flatMap(SettlementProductionPlan::materialProgramme);
        var material = home.materialContinuation;
        boolean currentCoverage = home.choice != null && programme.isPresent() && material.current(tick)
                && snapshot.basis().sameExecution(home.continuationBasis) && !material.coverage().isEmpty();
        OptionalLong earliest = OptionalLong.empty();
        if (currentCoverage) {
            var selected = programme.orElseThrow();
            var events = new HashMap<String, io.farfrontier.palemirror.frontier.v3.model.supply.ProductionMaterialWitness.Event>();
            selected.witness().events().forEach(event -> events.put(event.id(), event));
            for (var coverage : material.coverage()) {
                if (coverage.remainingBatches() == 0) continue;
                var event = events.get(coverage.event());
                if (event == null) { currentCoverage = false; earliest = OptionalLong.empty(); break; }
                try {
                    long need = Math.addExact(selected.capturedAtTick(), event.startsAt());
                    earliest = OptionalLong.of(earliest.isPresent() ? Math.min(earliest.getAsLong(), need) : need);
                } catch (ArithmeticException unavailable) {
                    currentCoverage = false; earliest = OptionalLong.empty(); break;
                }
            }
        }
        var paths = earliest.isPresent() ? List.of(new FrontierV3SafeReviewDeadline.CriticalPath(earliest.getAsLong(),
                OptionalLong.empty(), OptionalLong.empty(), OptionalLong.empty())) : List.<FrontierV3SafeReviewDeadline.CriticalPath>of();
        // Forecast service has no finite worst-case completion in world ticks.
        // Transport commitments retain an actual manifest, not a guaranteed
        // delivery date. Do not infer these bounds from observed percentiles.
        var assessed = FrontierV3SafeReviewDeadline.assess(tick, paths,
                home.choice == null ? tick : home.choice.programme().expiresAt(), material.reviewAtTick(), Long.MAX_VALUE, home.nextAudit);
        return Map.of("currentMaterialCoverage", currentCoverage, "earliestWitnessNeed", earliest.orElse(-1L),
                "searchCompletionBoundKnown", false, "deliveryCompletionBoundKnown", false,
                "workerAndToolCapacityProven", false, "mandatoryAudit", home.nextAudit,
                "materialReview", material.reviewAtTick(), "result", assessed.reason(),
                "lastSafeStart", assessed.lastSafeStart().orElse(-1L));
    }

    private static Map<String,Object> evaluateReview(Home home, Snapshot snapshot, FrontierV3ReplanEvidence.Reasons reasons) {
        long tick = snapshot.input().tick();
        var material = home.materialContinuation;
        var programme = snapshot.input().stock().allocations().plan().flatMap(SettlementProductionPlan::materialProgramme);
        boolean matching = programme.isPresent() && material.current(tick) && snapshot.basis().sameExecution(home.continuationBasis);
        var items = new TreeSet<String>(); var stations = new HashSet<SubjectId>();
        if (matching) {
            var selected = programme.orElseThrow();
            var events = new HashMap<String, io.farfrontier.palemirror.frontier.v3.model.supply.ProductionMaterialWitness.Event>();
            selected.witness().events().forEach(event -> events.put(event.id(), event));
            for (var coverage : material.coverage()) if (coverage.unknown() > 0 || coverage.lost() > 0 || home.unreadyProcesses.containsKey(coverage.process())) {
                Optional.ofNullable(events.get(coverage.event())).ifPresent(event -> items.add(event.product()));
                coverage.station().ifPresent(stations::add);
            }
        }
        var affected = programme.map(plan -> FrontierV3ReviewDependencies.affected(plan, items, stations));
        boolean localLoss = matching && material.coverage().stream().anyMatch(event -> event.lost() > 0);
        boolean confirmedWaiting = matching && material.coverage().stream().anyMatch(event -> event.confirmedWaiting() > 0);
        long lastSafeStart = ((Number) home.reviewDeadlineEvidence.getOrDefault("lastSafeStart", -1L)).longValue();
        // The baseline provides neither a hard calculation completion bound
        // nor proof of jointly available worker, tool and transportation slots.
        // R07 does not install suppression on such a partial observation.
        var proof = new FrontierV3ReviewDecision.Evidence(home.choice != null && !reasons.expired() && !reasons.sourceLost()
                && !reasons.noAssessment(), false, confirmedWaiting, true, localLoss, false, true,
                home.fullReviewOrigin == FrontierV3ReplanEvidence.FullReviewOrigin.LOCAL_PREFIX_ACCEPTED,
                reasons.all(), lastSafeStart < 0 ? OptionalLong.empty() : OptionalLong.of(lastSafeStart));
        var decision = FrontierV3ReviewDecision.evaluate(tick, proof);
        var facts = new LinkedHashMap<String,Object>();
        facts.put("health", decision.health().name()); facts.put("action", decision.action().name());
        facts.put("unresolved", decision.unresolved()); facts.put("lastSafeStart", decision.lastSafeStart().orElse(-1L));
        facts.put("affectedEventCount", affected.map(area -> area.events().size()).orElse(0));
        facts.put("affectedEvents", affected.map(area -> area.events().stream().sorted().limit(64).toList()).orElse(List.of()));
        facts.put("affectedItems", affected.map(area -> area.items().stream().sorted().limit(64).toList()).orElse(List.of()));
        facts.put("dependencyUnknown", affected.map(area -> area.unresolved().stream().sorted().limit(64).toList()).orElse(List.of("NO_MATERIAL_PROGRAMME")));
        facts.put("sharedCapacityUnproved", true);
        return Map.copyOf(facts);
    }

    private static void observeReviewRequest(ServerLevel level, Home home, FrontierV3SecurityOwners.EconomyHandle economy,
            Snapshot snapshot, PreparationScope scope, String selected, FrontierV3ReplanEvidence.Reasons reasons,
            Optional<CompletableFuture<Calculation>> scheduled, String disposition) {
        var observed = reasons.all(); home.reviewRequests++;
        if (home.fullReviewOrigin == FrontierV3ReplanEvidence.FullReviewOrigin.LOCAL_PREFIX_ACCEPTED
                && scope == PreparationScope.DOMESTIC && reasons.optional()) {
            home.reviewDeadlineEvidence = reviewDeadline(home, snapshot);
            home.reviewDecisionEvidence = evaluateReview(home, snapshot, reasons);
        }
        if (scope == PreparationScope.DOMESTIC && !home.outstandingReviews.isEmpty()) {
            var result = scheduled.filter(FrontierV3CalculationFuture.class::isInstance)
                    .map(future -> ((FrontierV3CalculationFuture<?>) future).identity().resultKey());
            home.outstandingReviews.replaceAll((origin, request) -> request.signal(home.choiceGeneration, observed,
                    reviewBoundary(home, snapshot.input().tick()), result));
        }
        if (scheduled.isEmpty()) home.reviewNotAdmitted++;
        observed.forEach(cause -> home.observedReviewCauses.merge(cause, 1L, Math::addExact));
        var facts = new LinkedHashMap<String, Object>();
        facts.put("reviewScope", scope.name()); facts.put("selectedReason", selected); facts.put("allReasons", observed);
        facts.put("reasonsNotEvaluatedAtThisStage", reasons.notEvaluated());
        facts.put("reviewPending", home.fullReviewPending); facts.put("reviewOrigin", home.fullReviewOrigin.name());
        facts.put("reviewOriginTick", home.fullReviewOriginTick); facts.put("reviewOriginResult", home.fullReviewOriginResult);
        facts.put("disposition", disposition); facts.put("proposedAction", "ORIGINAL_REVIEW");
        if (reasons.optional() && scope == PreparationScope.DOMESTIC
                && home.fullReviewOrigin == FrontierV3ReplanEvidence.FullReviewOrigin.LOCAL_PREFIX_ACCEPTED) {
            facts.put("reviewHealth", home.reviewDecisionEvidence.get("health"));
            facts.put("reviewAction", home.reviewDecisionEvidence.get("action"));
            facts.put("reviewDeadlineReason", home.reviewDeadlineEvidence.get("result"));
            facts.put("lastSafeStart", home.reviewDeadlineEvidence.get("lastSafeStart"));
            facts.put("deadlineEvidence", home.reviewDeadlineEvidence);
            facts.put("reviewDecisionEvidence", home.reviewDecisionEvidence);
        }
        facts.put("choiceGeneration", home.choiceGeneration); facts.put("capturedTick", snapshot.input().tick());
        facts.put("acceptedResultKey", home.choice == null ? "" : home.choice.origin().resultKey());
        facts.put("acceptedSequence", snapshot.input().economy().productionAdmitted());
        facts.put("nextAudit", home.nextAudit); facts.put("nextForecast", home.nextForecast);
        facts.put("materialReviewTick", home.materialContinuation.reviewAtTick());
        facts.put("programmeExpiry", home.choice == null ? -1L : home.choice.programme().expiresAt());
        facts.put("stockRevision", snapshot.input().stock().revision());
        if (scheduled.isEmpty()) facts.put("resultLink", "NO_FUTURE_EXPOSED");
        scheduled.ifPresent(future -> {
            facts.putAll(FrontierV3DelayTrace.preparationIdentity(future));
            if (future instanceof FrontierV3CalculationFuture<?> calculation) facts.put("resultKey", calculation.identity().resultKey());
        });
        home.lastReviewRequest = Map.copyOf(facts);
        var trace = FrontierV3ActivityTrace.scope(level, home.id);
        if (ActivityTrace.enabled(trace)) {
            facts.put("basisChanges", snapshot.basis().changesFrom(home.choice == null ? home.acceptedBasis : home.choice.basis()));
            facts.put("canonicalDeliveryPending", home.delivery != null);
            facts.put("domesticBackoff", home.waiting(OwnedProductionDemand.Purpose.DOMESTIC, snapshot.basis(), snapshot.input().tick()));
            facts.put("activeScopes", home.preparations.values().stream().map(Preparation::scope).toList());
            facts.put("localRenewalActive", home.localRenewal != null);
            facts.put("remaining", home.choice == null ? Map.of() : home.choice.programme().remaining());
            facts.put("unreadyProcesses", home.unreadyProcesses);
            materialCoverageFacts(facts, home.materialContinuation);
            facts.put("foodDemand", snapshot.basis().foodDemand());
            ActivityTrace.record(trace, null, "production-review", ActivityTrace.Kind.DECISION, "REQUEST", disposition,
                    Objects.toString(facts.getOrDefault("resultKey", home.id.value())), level.getGameTime(), snapshot.input().economy().revision(), "ADVISORY",
                    ActivityTrace.boundedSamples(facts, "materialCoverageEvents", "remaining", "unreadyProcesses", "basisChanges", "reviewDecisionEvidence", "deadlineEvidence"));
        }
    }
    private ProductionPlanningContinuation domesticContinuation(Home home, Snapshot snapshot,
            java.util.concurrent.atomic.AtomicReference<Calculation> prefix, FrontierV3PreparationContinuation completion) {
        return new ProductionPlanningContinuation(SettlementManufacturing.Market.DomesticPrefix.class, value -> {
            prefix.set(qualify(home, snapshot, value.demand(), value.checkpoint()));
            if (completion.active()) { bindings.economicCompletionReady(bindings.economies().get(home.id).owner); ready.run(); }
        });
    }
    static boolean allocationPublished(SettlementEconomyState economy, ResourceStockState stock) {
        return economy.production().map(SettlementProductionPlan::sequence).orElse(0L) == economy.productionAdmitted()
                && economy.production().equals(stock.allocations().plan());
    }
    private Snapshot capture(ServerLevel level, Home home) {
        try (var ignored = metrics.economicPhase(FrontierV3PerformanceMetrics.EconomicPhase.CAPTURE, home.id)) {
            return captureFacts(level, home);
        }
    }
    private Snapshot captureFacts(ServerLevel level, Home home) {
        var economy = bindings.economies().get(home.id); var stock = bindings.resources().get(home.id);
        var household = bindings.activities().get(home.id);
        if (economy == null || stock == null || household == null || economy.state().isEmpty() || stock.state().isEmpty() || household.state().isEmpty()) return null;
        var economic = economy.state().orElseThrow(); var state = stock.state().orElseThrow(); var activity = household.state().orElseThrow();
        var living = activity.people().keySet().stream().map(residents::get).flatMap(person -> person.authorityView().stream())
                .map(PersistentResidentAuthority.Projection::state).filter(ResidentAuthorityState::alive).map(person -> person.profile().orElseThrow()).toList();
        var stations = bindings.homeStations(home.id).stream().flatMap(station -> station.state().stream()).toList();
        var stores = stock.containers;
        metrics.captureInputs(home.id, living.size(), stations.size(), stores.size());
        var input = FrontierV3OwnedManufacturing.capture(bootstrap, bindings, home.id, state, stores, activity, stations, living, level.getGameTime(), residents);
        // A reconciled economy receipt may overtake the stock publication.
        // Retain completed preparation until the stock owner publishes this plan.
        economic = input.economy();
        if (!allocationPublished(economic, state)) {
            home.waitFor("STOCK_PUBLICATION", level.getGameTime());
            return null;
        }
        if (home.delivery == null) home.waitFor("", level.getGameTime());
        var sourcing = market.apply(home.id, level.getGameTime());
        var couriers = bindings.logistics().get(home.id).state().map(LogisticsOwnerState::deliveries).orElse(List.of());
        var catalog = home.sourceCatalog.read(input.field(), input.forest(), input.mining(), input.mineralOpportunities());
        var availableStores = home.storeAvailability.read(state.sources());
        if (FrontierV3ProductionCaptureComparison.enabled() && home.captureParityChecks < 128) {
            if (!catalog.equals(ProductionSourceCatalog.read(input.field(), input.forest(), input.mining(), input.mineralOpportunities()))
                    || !availableStores.equals(state.sources().containers().values().stream().filter(ResourceStockSource::available)
                            .map(ResourceStockSource::container).collect(java.util.stream.Collectors.toSet())))
                throw new IllegalStateException("production capture differs from complete reference for " + home.id);
            home.captureParityChecks++;
        }
        var basis = new Basis(state.resources(), state.access(), state.pending(),
                input.field().map(CultivationOwnerState::fields).orElse(null), input.forest().map(ForestryOwnerState::sources).orElse(null),
                input.mining().map(ExtractionOwnerState::sources).orElse(null), input.mineralOpportunities(), catalog, economic.permissions(),
                OwnedClinicalDemand.bandages(bootstrap.ruleset().clinical(), input.clinical(), living, state),
                OwnedGuardEquipmentDemand.read(economic, input.security()), OwnedGuardAmmunitionDemand.read(bootstrap.ruleset(), economic, input.security()).target(),
                availableStores, input.equipment(), living,
                stations.stream().map(station -> new StationBasis(station.station().id(), station.supply(), station.machine().operation().map(ProductionOperation::outputId),
                        station.machine().operation().filter(ProductionOperation::transformed).isPresent(),
                        station.machine().operation().filter(operation -> !operation.complete() && !operation.transformed() && station.machine().burnRemaining(level.getGameTime()) == 0).isPresent(),
                        StationSupplyPlanning.accepts(bootstrap.ruleset(), station) ? station.revision() : -1L)).toList(), stations.stream().map(ProductionStationOwnerState::station).toList(),
                List.of(input.incoming(), input.shipment()), sourcing.basis(),
                SettlementProductionPlanning.deliveryCommitments(couriers), sourcing.activeConsumptions(), sourcing.peerSelections(),
                HouseholdFoodDemand.calculate(bootstrap.ruleset(), living, activity, state, level.getGameTime()), input.sourcePursuits(), input.materialTransits(), input.sourceWorkerBasis());
        return new Snapshot(input, sourcing, couriers, basis);
    }
    private static void describe(Home home, FrontierV3SecurityOwners.EconomyHandle economy) {
        home.preparations.values().forEach(preparation -> retainMarketAssessment(home, preparation));
        var facts = new LinkedHashMap<String, Object>();
        facts.put("invocation", home.invocation); facts.put("lastDomesticTick", home.lastDomesticTick);
        facts.put("outcome", home.outcome); facts.put("rejections", home.rejections); facts.put("admissionGate", home.admissionGate);
        facts.put("pickupAdoptions", home.pickupAdoptions); facts.put("forecasts", home.forecasts);
        facts.put("foodPublications", home.foodPublications); facts.put("prefixPublications", home.prefixPublications);
        facts.put("localRenewals", home.localRenewals);
        facts.put("supplyContinuations", home.supplyContinuations); facts.put("lastSupplySequence", home.lastSupplySequence);
        facts.put("projections", home.projections); facts.put("projectionCpuNanos", home.projectionCpuNanos);
        facts.put("currentProjectionCpuNanos", home.currentProjectionCpuNanos);
        facts.put("adoptionProjectionCpuNanos", home.adoptionProjectionCpuNanos);
        facts.put("timberCatalogueBuilds", home.sourceCatalog.builds()); facts.put("timberCatalogueReuses", home.sourceCatalog.reuses());
        facts.put("availableStoreBuilds", home.storeAvailability.builds); facts.put("availableStoreReuses", home.storeAvailability.reuses);
        facts.put("captureParityChecks", home.captureParityChecks); facts.put("projectionParityChecks", home.projectionParityChecks);
        facts.put("maxProjectionCpuNanos", home.maxProjectionCpuNanos);
        facts.put("rejectionReasons", Map.copyOf(home.rejectionReasons));
        facts.put("choiceGeneration", home.choiceGeneration); facts.put("continuations", home.continuations);
        facts.put("lastContinuationTick", home.lastContinuationTick); facts.put("continuationGate", home.continuationGate);
        facts.put("continuationStatus", home.continuationStatus); facts.put("continuationSince", home.continuationSince);
        facts.put("continuationObservations", home.continuationObservations); facts.put("continuationObservedAt", home.continuationObservedAt);
        facts.put("unreadyProcesses", home.unreadyProcesses);
        facts.put("unbackedProcesses", unsupported(home.unreadyProcesses, home.materialContinuation, home.projectedAtTick));
        facts.put("awaitingSelectedPredecessors", home.materialContinuation.awaiting());
        facts.put("materialCoverageByProcess", home.materialContinuation.coverageByProcess());
        facts.put("materialCoverageEventCount", home.materialContinuation.coverage().size());
        facts.put("materialResultKeys", home.materialContinuation.results());
        facts.put("materialUnknown", home.materialContinuation.unknown());
        facts.put("materialReviewAtTick", home.materialContinuation.reviewAtTick());
        facts.put("acceptedTradeWithdrawals", home.acceptedTradeWithdrawals); facts.put("lastTradeWithdrawal", home.lastTradeWithdrawal);
        if (home.choice != null) facts.put("executionAllowance", Map.of("expiresAt", home.choice.programme().expiresAt(),
                "remainingBatches", home.choice.programme().remaining(), "chargedOrders", home.choice.programme().charges().size(),
                "resultKey", home.choice.origin().resultKey()));
        // Keep immutable references, not a second decision or a recomputation.
        // The detailed diagnostic distinguishes the accepted branch/charges
        // from the currently re-netted physical execution advice.
        economy.productionExecution = home.choice == null ? Map.of() : Map.ofEntries(
                Map.entry("resultKey", home.choice.origin().resultKey()),
                Map.entry("generation", home.choice.programme().generation()), Map.entry("expiresAt", home.choice.programme().expiresAt()),
                Map.entry("processes", home.choice.advice().demand().chain()), Map.entry("limits", home.choice.programme().limits()),
                Map.entry("charges", home.choice.programme().charges()), Map.entry("remaining", home.choice.programme().remaining()),
                Map.entry("remainingOrigin", "ACCEPTED_PROGRAMME_LIMITS_MINUS_CHARGES"), Map.entry("remainingUnit", "PROCESS_BATCHES"),
                Map.entry("checkpoint", home.choice.advice().checkpoint().name()), Map.entry("pendingAssessments", home.choice.advice().demand().pendingAssessments()),
                Map.entry("unreadyProcesses", home.unreadyProcesses),
                Map.entry("unbackedProcesses", unsupported(home.unreadyProcesses, home.materialContinuation, home.projectedAtTick)), Map.entry("projectedAtTick", home.projectedAtTick));
        facts.put("startReasons", Map.copyOf(home.startReasons));
        facts.put("startScopes", Map.copyOf(home.startScopes));
        facts.put("preparationWorkerCost", home.preparationWorkerCost());
        facts.put("observedReviewCauses", Map.copyOf(home.observedReviewCauses)); facts.put("reviewRequests", home.reviewRequests);
        facts.put("reviewNotAdmitted", home.reviewNotAdmitted); facts.put("reviewBlocked", home.reviewBlocked); facts.put("lastReviewRequest", home.lastReviewRequest);
        facts.put("reviewProposals", home.reviewProposals); facts.put("reviewProposalReceipts", home.reviewProposalReceipts);
        facts.put("observedProposalComparisons", Map.copyOf(home.observedProposalComparisons));
        facts.put("observedReceiptInputs", Map.copyOf(home.observedReceiptInputs));
        facts.put("fullReviewPending", home.fullReviewPending); facts.put("fullReviewOrigin", home.fullReviewOrigin.name());
        facts.put("outstandingReviews", Map.copyOf(home.outstandingReviews));
        facts.put("lastRetainedPrimaryReview", home.lastRetainedPrimaryReview);
        facts.put("provenReviewWakeup", home.provenReviewWakeup.orElse(-1L));
        facts.put("reviewOverdueTicks", home.reviewOverdueTicks);
        facts.put("reviewDeadlineEvidence", home.reviewDeadlineEvidence);
        facts.put("reviewDecisionEvidence", home.reviewDecisionEvidence);
        facts.put("basisChanges", Map.copyOf(home.basisChanges));
        if (!home.awaiting.isEmpty()) {
            facts.put("waitingFor", home.awaiting);
            facts.put("waitingSince", home.waitingSince);
        }
        var reviews = new TreeMap<String, Object>();
        home.reviews.forEach((purpose, review) -> reviews.put(purpose.name(), Map.of(
                "reason", review.reason(), "due", review.due(), "repeats", review.repeats())));
        facts.put("reviews", reviews);
        facts.put("completedSearches", Map.copyOf(home.searches));
        facts.put("incompleteReasons", Map.copyOf(home.incompleteReasons));
        facts.put("incompleteCounts", Map.copyOf(home.incompleteCounts));
        facts.put("marketAssessments", Map.copyOf(home.marketAssessments));
        facts.put("completedMarketAssessments", Map.copyOf(home.completedMarketAssessments));
        economy.currentProductionAssessment().ifPresent(decision -> {
            decision.coverage().ifPresent(coverage -> facts.put("domesticCoverage", Map.of(
                    "capturedTick", coverage.capturedTick(), "horizonTicks", coverage.horizon(), "urgent", coverage.urgent(),
                    "covered", coverage.quantities(), "targets", coverage.targets(), "obligationsCovered", coverage.obligationsCovered(),
                    "demandCovered", coverage.demandCovered())));
            decision.definition().ifPresent(definition -> {
                var commitments = definition.commitments();
                facts.put("committedInputs", commitments.inputs()); facts.put("committedWorkTicks", commitments.workerTicks());
                facts.put("loading", commitments.loading()); facts.put("crewAbsences", commitments.absences());
                facts.put("minimumUrgent", commitments.minimumUrgent());
                definition.exchange().ifPresent(cycle -> facts.put("exchangeProposal", FrontierV3OwnedTrade.exchangeFacts(
                        TradeExchangeIntent.planned(cycle, definition.exchange().orElseThrow().sale().order().lane().atTick(), definition.window().ticks()))));
                definition.transport().ifPresent(operation -> {
                    var terms = new LinkedHashMap<>(SettlementManufacturing.Market.offerFacts(operation));
                    terms.put("phase", operation.departure().name()); facts.put("acceptedTransport", Collections.unmodifiableMap(terms));
                });
            });
        });
        facts.put("nextAudit", home.nextAudit); facts.put("nextForecast", home.nextForecast);
        var active = new TreeMap<String, Object>();
        home.preparations.forEach((purpose, preparation) -> active.put(purpose.name(), preparationFacts(preparation)));
        if (home.localRenewal != null) active.put("LOCAL_RENEWAL", preparationFacts(home.localRenewal));
        facts.put("preparations", active);
        facts.put("preparationFaults", preparationStates(home).stream().filter(state -> !state.failure().isEmpty()).toList());
        if (home.delivery != null) facts.put("planDelivery", home.delivery.observation());
        economy.productionPreparation = Collections.unmodifiableMap(facts);
    }
    private static Map<String, Object> preparationFacts(Preparation preparation) {
        var facts = new LinkedHashMap<String, Object>();
        facts.put("capturedTick", preparation.snapshot().input().tick()); facts.put("ready", preparation.future().isDone());
        facts.put("decisionScope", preparation.scope().name());
        facts.put("progress", preparation.continuation().progress());
        facts.put("choiceGeneration", preparation.choiceGeneration().get());
        facts.putAll(FrontierV3DelayTrace.preparationIdentity(preparation.future()));
        if (preparation.future() instanceof FrontierV3CalculationFuture<?> calculation) facts.put("service", calculation.service());
        return Collections.unmodifiableMap(facts);
    }
    private static List<PreparationState> preparationStates(Home home) {
        var states = new ArrayList<PreparationState>();
        var preparations = new ArrayList<>(home.preparations.values());
        if (home.localRenewal != null) preparations.add(home.localRenewal);
        for (var preparation : preparations) preparation.completion().observation().ifPresent(observed ->
                states.add(new PreparationState(preparation.scope().name(), preparation.choiceGeneration().get(), preparation.snapshot().input().tick(),
                        observed.condition(), observed.state(), "", true, "", observed.service())));
        home.faults.forEach((scope, fault) -> states.add(new PreparationState(scope.name(), fault.generation(), fault.capturedTick(),
                fault.failure().condition(), faulted(home, scope) ? fault.failure().state() : "SUPERSEDED_FAULT",
                fault.failure().description(), faulted(home, scope), fault.failure().runtimeRestartRequired()
                        ? "RUNTIME_RESTART" : "CHANGED_INPUTS_OR_NEW_ACCEPTED_CHOICE_GENERATION")));
        return List.copyOf(states);
    }
    private static void retainMarketAssessment(Home home, Preparation preparation) {
        preparation.snapshot().market().publications().ifPresent(value -> home.marketAssessments.put(preparation.purpose(), value.assessments().getOrDefault(preparation.purpose(), Map.of())));
    }
}
