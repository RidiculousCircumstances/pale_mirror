package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.level.ServerLevel;
import org.apache.pekko.actor.typed.ActorSystem;

/** Independent execution proposals and nonbinding outlooks. Both use the existing
 * bounded forecast service, charged to their settlement at their own urgency. */
final class FrontierV3OwnedProductionAllocation {
    private record Prepared(SettlementProductionPlan plan, OwnedProductionDemand.Result demand, Basis basis, boolean reprojected) { }
    private record StationBasis(SubjectId station, Optional<StationSupplyOrder> supply, Optional<SubjectId> output, boolean transformed, boolean needsFuel, long idleRevision) { }
    private record Basis(Object resources, Object stockBorrows, Object stockPending, Object field, Object forest, Object mine,
            List<MiningSourceOpportunity> mineralOpportunities, ProductionSourceCatalog catalog, Object permissions, long bandages, Object weapons, long arrows, Set<SubjectId> availableStores,
            List<ExactEquipmentState> equipment, List<ResidentProfile> living, List<StationBasis> stations, List<ProductionStationSpec> stationDeclarations, Object incoming, Object market,
            List<SettlementProductionPlanning.DeliveryCommitment> deliveries, List<ResourceConsumptionCommitment> consumptions,
            Map<SubjectId, List<SourcingMarket.Selection>> peerSelections, HouseholdFoodDemand.Demand foodDemand) {
        boolean same(Basis other) {
            return other != null && resources == other.resources && stockBorrows == other.stockBorrows && stockPending == other.stockPending
                    && field == other.field && forest == other.forest && mine == other.mine
                    && mineralOpportunities.equals(other.mineralOpportunities) && permissions.equals(other.permissions)
                    && equipment.equals(other.equipment) && living.equals(other.living)
                    && stations.equals(other.stations) && incoming.equals(other.incoming) && foodDemand.equals(other.foodDemand)
                    && bandages == other.bandages && arrows == other.arrows && availableStores.equals(other.availableStores)
                    && semanticGate(other, ProductionSourceCatalog.SourceUse.all(Set.of()), true).equals("READY")
                    && deliveries.equals(other.deliveries);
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
            if (!peerSelections.equals(before.peerSelections)) changes.add("PEER_SELECTION");
            return Set.copyOf(changes);
        }
        String semanticGate(Basis other, ProductionSourceCatalog.SourceUse sourceUse, boolean usesMarket) {
            if (other == null) return "NO_CURRENT_FACTS";
            var sourceFailure=catalog.retentionFailure(other.catalog,sourceUse);
            if (sourceFailure.isPresent()) return "SOURCE_DECLARATION_CHANGED/"+sourceFailure.orElseThrow();
            for (var worker : living) {
                var current = other.living.stream().filter(value -> value.id().equals(worker.id())).findFirst();
                if (current.isEmpty() || worker.capabilities().entrySet().stream().anyMatch(entry -> current.orElseThrow().capability(entry.getKey()) < entry.getValue()))
                    return "RESIDENT_CAPACITY_CHANGED";
            }
            if (!weapons.equals(other.weapons)) return "GUARD_POLICY_CHANGED";
            if (!other.stationDeclarations.containsAll(stationDeclarations)) return "STATION_DECLARATION_CHANGED";
            if (!consumptions.equals(other.consumptions)) return "CONSUMPTION_INTENT_CHANGED";
            if (!peerSelections.equals(other.peerSelections)) return "PEER_SELECTION_CHANGED";
            if (usesMarket && !market.equals(other.market)) return "MARKET_CHANGED";
            return "READY";
        }
    }
    private record Snapshot(FrontierV3OwnedManufacturing.Input input, FrontierV3OwnedManufacturing.Market market,
            List<LogisticsJob> couriers, Basis basis) { }
    private record Advice(OwnedProductionDemand.Result demand, long validUntil, ProductionSourceCatalog.SourceUse sourceUse) { }
    private record Calculation(Optional<Advice> advice, String incompleteReason) { }
    private record Preparation(Snapshot snapshot, OwnedProductionDemand.Purpose purpose,
            ProductionPlanningContinuation continuation, CompletableFuture<Calculation> future,
            java.util.concurrent.atomic.AtomicReference<ProductionForecast.FoodCapacity> foodCapacity) { }
    private static final class Home {
        final SubjectId id;
        final EnumMap<OwnedProductionDemand.Purpose, Preparation> preparations = new EnumMap<>(OwnedProductionDemand.Purpose.class);
        final EnumMap<OwnedProductionDemand.Purpose, Basis> incomplete = new EnumMap<>(OwnedProductionDemand.Purpose.class);
        final EnumMap<OwnedProductionDemand.Purpose, String> incompleteReasons = new EnumMap<>(OwnedProductionDemand.Purpose.class);
        final EnumMap<OwnedProductionDemand.Purpose, Long> incompleteCounts = new EnumMap<>(OwnedProductionDemand.Purpose.class);
        final EnumMap<OwnedProductionDemand.Purpose, Map<String, Object>> marketAssessments = new EnumMap<>(OwnedProductionDemand.Purpose.class);
        final EnumMap<OwnedProductionDemand.Purpose, Map<String, Object>> completedMarketAssessments = new EnumMap<>(OwnedProductionDemand.Purpose.class);
        CompletableFuture<PersistentSettlementEconomy.Receipt> delivery;
        Prepared delivering;
        Basis acceptedBasis;
        long invocation, lastDomesticTick, rejections, pickupAdoptions, forecasts, foodPublications, projections, projectionCpuNanos, maxProjectionCpuNanos, nextAudit, nextForecast;
        String outcome = "CREATED", admissionGate = "NONE";
        List<SourcingMarket.Selection> acceptedSources = List.of();
        Optional<TradeMarketPricing.Offer> acceptedTransport = Optional.empty();
        final Map<String, Long> rejectionReasons = new TreeMap<>();
        final Map<String, Long> startReasons = new TreeMap<>();
        final Map<String, Long> basisChanges = new TreeMap<>();
        final java.util.concurrent.atomic.AtomicReference<FrontierV3OwnedManufacturing.Market> latestMarket = new java.util.concurrent.atomic.AtomicReference<>();
        Home(SubjectId id) { this.id = id; }
    }
    private final FrontierBootstrap bootstrap;
    private final FrontierV3SecurityOwners.Bindings bindings;
    private final Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents;
    private final ActorSystem<?> system;
    private final Runnable ready;
    private final List<Home> homes;
    private final java.util.function.BiFunction<SubjectId, Long, FrontierV3OwnedManufacturing.Market> market;
    private final java.util.function.Consumer<SubjectId> preparationCapacityChanged;
    private final java.util.function.BiConsumer<SubjectId, Set<String>> exportCapacityChanged;
    FrontierV3OwnedProductionAllocation(FrontierBootstrap bootstrap, FrontierV3SecurityOwners.Bindings bindings,
            Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents, ActorSystem<?> system, Runnable ready,
            java.util.function.BiFunction<SubjectId, Long, FrontierV3OwnedManufacturing.Market> market,
            java.util.function.Consumer<SubjectId> preparationCapacityChanged,
            java.util.function.BiConsumer<SubjectId, Set<String>> exportCapacityChanged) {
        this.exportCapacityChanged = Objects.requireNonNull(exportCapacityChanged);
        this.market = Objects.requireNonNull(market); this.preparationCapacityChanged = Objects.requireNonNull(preparationCapacityChanged);
        this.bootstrap = bootstrap; this.bindings = bindings; this.residents = residents; this.system = system; this.ready = ready;
        homes = bootstrap.settlements().stream().map(settlement -> new Home(settlement.id())).toList();
    }
    private static void traceReleases(ServerLevel level, Prepared prepared, long tick) {
        var scope = FrontierV3ActivityTrace.scope(level, prepared.plan().owner().subject());
        if (!io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.enabled(scope)) return;
        for (var step : prepared.plan().steps()) {
            var order = step.preparation().orElse(null); if (order == null || order.maintenance().isPresent()) continue;
            var workplace = prepared.demand().workplaces().stream().filter(value -> value.station().equals(step.producer().subject())
                    && value.recipe().equals(step.recipe().value())).findFirst().orElse(null);
            if (workplace == null) continue;
            var facts = new LinkedHashMap<String, Object>();
            facts.put("station", workplace.station().value()); facts.put("recipe", workplace.recipe());
            facts.put("planSequence", prepared.plan().sequence()); facts.put("orderBatches", order.batches());
            facts.put("programmeBatches", workplace.batches()); facts.put("operationLimit", workplace.nextOperationBatches());
            facts.put("preexistingPhysicalOrder", prepared.basis().stations().stream().filter(value -> value.station().equals(workplace.station()))
                    .flatMap(value -> value.supply().stream()).anyMatch(value -> value.output().equals(order.output())));
            workplace.releases().stream().min(Comparator.comparingLong(OwnedProductionDemand.WorkplaceRelease::releasedAtTick)
                    .thenComparingLong(OwnedProductionDemand.WorkplaceRelease::startsAtTick)).ifPresent(release -> {
                        facts.put("witnessStartsAt", release.startsAtTick()); facts.put("witnessReleasedAt", release.releasedAtTick());
                    });
            io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.record(scope, null, "production-release",
                    io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.Kind.DECISION, "ACCEPTED",
                    prepared.reprojected() ? "CURRENT_STOCK_PROJECTION" : "CAPTURED_WITNESS", order.output().value(), tick,
                    prepared.plan().sequence(), "ADVISORY", facts);
        }
    }
    /** Completion never launches another optimization or waits for a future. */
    void adoptCompleted(ServerLevel level, int index) {
        var home = homes.get(index); var economy = bindings.economies().get(home.id);
        if (economy == null || economy.state().isEmpty()) return;
        long tick = level.getGameTime();
        var inProgress = home.preparations.get(OwnedProductionDemand.Purpose.PORTFOLIO);
        if (inProgress != null) publishFood(home, economy, inProgress, tick);
        var forecast = completed(home, OwnedProductionDemand.Purpose.PORTFOLIO);
        if (forecast != null) {
            var result = forecast.future().join();
            // The worker may have published between the first drain and its
            // completion. Once joined, this final drain cannot miss a tail.
            publishFood(home, economy, forecast, tick);
            if (result.advice().isPresent()) {
                home.incomplete.remove(forecast.purpose());
                home.incompleteReasons.remove(forecast.purpose());
                publishForecast(home, economy, forecast.snapshot().input(), result.advice().orElseThrow().demand(), tick);
            } else incomplete(home, forecast, result);
            home.nextForecast = tick + bootstrap.ruleset().cadence().strategicReviewInterval();
        }
        if (home.delivery != null && home.delivery.isDone()) {
            var receipt = home.delivery.join(); home.delivery = null;
            economy.published(new PersistentSettlementEconomy.Projection(receipt.state().revision(), receipt.state()));
            economy.discardPrepared(home.delivering.plan());
            if (receipt.accepted() && economy.assessed(home.delivering.plan(), home.delivering.demand())) {
                home.acceptedBasis = home.delivering.basis(); home.lastDomesticTick = tick;
                home.outcome = "ACCEPTED_DOMESTIC";
                traceReleases(level, home.delivering, tick);
                home.nextAudit = home.delivering.reprojected() ? tick : tick + bootstrap.ruleset().cadence().strategicReviewInterval();
                selectionsChanged(home, home.delivering.demand().sourcingSelections());
                var acceptedTransport = home.delivering.demand().definition().flatMap(OwnedProductionDemand.Definition::transport);
                if (!home.acceptedTransport.equals(acceptedTransport)) {
                    home.acceptedTransport = acceptedTransport;
                    preparationCapacityChanged.accept(home.id);
                }
                var trade = bindings.trades().get(home.id);
                if (trade != null) bindings.economicClientReady(trade.owner);
            } else {
                home.acceptedBasis = null; home.outcome = "OWNER_REJECTED_DOMESTIC"; home.rejections++;
            }
            home.delivering = null; bindings.economicClientReady(economy.owner);
        }
        if (home.delivery != null || !admitted(economy)) { describe(home, economy); return; }
        var preparation = home.preparations.get(OwnedProductionDemand.Purpose.DOMESTIC);
        if (preparation == null || !preparation.future().isDone()) { describe(home, economy); return; }
        var snapshot = capture(level, home);
        if (snapshot == null) return;
        home.preparations.remove(preparation.purpose());
        retainMarketAssessment(home, preparation);
        home.completedMarketAssessments.put(preparation.purpose(), home.marketAssessments.getOrDefault(preparation.purpose(), Map.of()));
        var calculation = preparation.future().join();
        var selected = calculation.advice();
        if (selected.isEmpty()) {
            incomplete(home, preparation, calculation);
            home.outcome = "INCOMPLETE_DOMESTIC"; describe(home, economy); return;
        }
        home.incomplete.remove(preparation.purpose());
        home.incompleteReasons.remove(preparation.purpose());
        var before = preparation.snapshot();
        var proposal = selected.orElseThrow().demand();
        String gate = before.basis().semanticGate(snapshot.basis(), selected.orElseThrow().sourceUse(), false);
        if (gate.equals("READY")) gate = before.market().selectedGate(snapshot.market(), proposal, false);
        long sequence = before.input().economy().production().map(SettlementProductionPlan::sequence).orElse(0L);
        if (sequence != snapshot.input().economy().production().map(SettlementProductionPlan::sequence).orElse(0L)) gate = "DECISION_GENERATION_CHANGED";
        if (gate.equals("READY") && tick >= selected.orElseThrow().validUntil()) gate = "INTENT_EXPIRED";
        var releaseStations = proposal.workplaces().stream().filter(value -> !value.releases().isEmpty())
                .map(OwnedProductionDemand.Workplace::station).collect(java.util.stream.Collectors.toSet());
        if (gate.equals("READY") && !releaseStations.isEmpty()
                && ProductionPlanningProgress.manufactureCompleted(
                    before.input().stations().stream().filter(station -> releaseStations.contains(station.station().id())).toList(),
                    snapshot.input().stations().stream().filter(station -> releaseStations.contains(station.station().id())).toList()))
            gate = "PRODUCTION_RELEASE_CONSUMED";
        home.admissionGate = gate;
        if (!gate.equals("READY")) {
            home.acceptedBasis = null; home.nextAudit = 0; home.rejections++;
            home.rejectionReasons.merge(gate, 1L, Math::addExact);
            home.outcome = "REVIEW_REQUIRED_" + gate;
            bindings.economicClientReady(economy.owner); ready.run(); describe(home, economy); return;
        }
        var input = snapshot.input();
        var progress = ProductionPlanningProgress.compare(before.input().stock().resources(), before.couriers(), input.stock().resources(), snapshot.couriers());
        boolean reproject = progress != ProductionPlanningProgress.Result.UNCHANGED
                || !before.basis().stations().equals(snapshot.basis().stations()) || !before.basis().foodDemand().equals(snapshot.basis().foodDemand())
                || !before.basis().equipment().equals(snapshot.basis().equipment()) || !before.basis().incoming().equals(snapshot.basis().incoming())
                || before.basis().bandages() != snapshot.basis().bandages() || before.basis().arrows() != snapshot.basis().arrows()
                || !before.basis().availableStores().equals(snapshot.basis().availableStores());
        long began = FrontierV3CpuTime.read();
        var execution = reproject ? snapshot.market().projectExecution(input, proposal) : new OwnedProductionDemand.Execution(proposal, Set.of());
        var result = execution.demand();
        if (reproject) {
            home.projections++; long cpu = FrontierV3CpuTime.read() - began;
            home.projectionCpuNanos = cpu; home.maxProjectionCpuNanos = Math.max(home.maxProjectionCpuNanos, cpu);
            home.admissionGate = "READY_CURRENT_PREFIX_" + progress;
        }
        if (progress == ProductionPlanningProgress.Result.PICKUP_PROGRESS) home.pickupAdoptions++;
        // Rebuild physical allocations from current publications. Projection has
        // already netted actionable source needs and additional recipe volumes;
        // the resource owner grants only actual stock, never the old CP image.
        var plan = SettlementProductionPlanning.choose(bootstrap.ruleset(), input.economy(), input.stock(), input.stores(),
                input.equipment(), input.living(), input.activities(), input.stations(), snapshot.couriers(), execution, tick);
        home.delivering = new Prepared(plan, result, snapshot.basis(), reproject);
        economy.prepared(plan, result);
        var decision = new SettlementEconomyEvent.ProductionPlanned(plan.sequence() - 1, plan);
        home.delivery = FrontierV3RetainedOwnerAsk.ask(economy.actor, reply -> new PersistentSettlementEconomy.Plan(decision, reply),
                system, economy::failed, timeout -> io.farfrontier.palemirror.PaleMirrorMod.LOGGER.warn(
                        "PMV3_PRODUCTION_PLAN_REPLY_WAIT owner={} sequence={}", economy.owner, plan.sequence()), Duration.ofSeconds(3));
        home.delivery.whenComplete((ignored, failure) -> {
            if (failure != null) economy.discardPrepared(plan);
            bindings.economicCompletionReady(economy.owner); ready.run();
        });
        describe(home, economy);
    }
    private static Preparation completed(Home home, OwnedProductionDemand.Purpose purpose) {
        var preparation = home.preparations.get(purpose);
        if (preparation != null && preparation.future().isDone()) {
            retainMarketAssessment(home, preparation);
            home.completedMarketAssessments.put(purpose, home.marketAssessments.getOrDefault(purpose, Map.of()));
        }
        return preparation != null && preparation.future().isDone() ? home.preparations.remove(purpose) : null;
    }
    private static void incomplete(Home home, Preparation preparation, Calculation result) {
        home.incomplete.put(preparation.purpose(), preparation.snapshot().basis());
        home.incompleteReasons.put(preparation.purpose(), result.incompleteReason());
        home.incompleteCounts.merge(preparation.purpose(), 1L, Math::addExact);
    }
    private void publishFood(Home home, FrontierV3SecurityOwners.EconomyHandle economy, Preparation preparation, long tick) {
        var food = preparation.foodCapacity().getAndSet(null);
        var prior = economy.independentFoodSupply(tick);
        if (food == null || !economy.foodCapacity(food, tick)) return;
        home.foodPublications++;
        if (!prior.equals(food.supply())) preparationCapacityChanged.accept(home.id);
        var trade = bindings.trades().get(home.id);
        if (trade != null) bindings.economicClientReady(trade.owner);
    }
    private void publishForecast(Home home, FrontierV3SecurityOwners.EconomyHandle economy,
            FrontierV3OwnedManufacturing.Input input, OwnedProductionDemand.Result result, long tick) {
        var prior = economy.forecast(tick);
        var priorFood = economy.independentFoodSupply(tick);
        var next = ProductionForecast.read(input.tick(), input.resultHorizon(result), result);
        if (!economy.forecast(next, tick)) return;
        home.forecasts++;
        if (!priorFood.equals(next.food()))
            preparationCapacityChanged.accept(home.id);
        var oldCapacity = prior.map(ProductionForecast::sourceCapacity).orElse(Map.of());
        var changed = new HashSet<>(oldCapacity.keySet()); changed.addAll(next.sourceCapacity().keySet());
        changed.removeIf(item -> Objects.equals(oldCapacity.get(item), next.sourceCapacity().get(item)));
        if (!changed.isEmpty()) exportCapacityChanged.accept(home.id, changed);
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
        if (economy == null || !admitted(economy)) return;
        var snapshot = capture(level, home); if (snapshot == null) return;
        home.latestMarket.set(snapshot.market());
        long tick = level.getGameTime();
        if (home.delivery == null && !home.preparations.containsKey(OwnedProductionDemand.Purpose.DOMESTIC)
                && !snapshot.basis().same(home.incomplete.get(OwnedProductionDemand.Purpose.DOMESTIC))) {
            String reason = !snapshot.basis().same(home.acceptedBasis) ? "BASIS_CHANGED"
                    : tick >= home.nextAudit ? "AUDIT_DUE"
                    : economy.currentProductionAssessment().isEmpty() ? "NO_ASSESSMENT" : null;
            if (reason != null) start(environment, home, snapshot, OwnedProductionDemand.Purpose.DOMESTIC, reason);
        }
        if (!home.preparations.containsKey(OwnedProductionDemand.Purpose.PORTFOLIO) && tick >= home.nextForecast
                && !snapshot.basis().same(home.incomplete.get(OwnedProductionDemand.Purpose.PORTFOLIO)))
            start(environment, home, snapshot, OwnedProductionDemand.Purpose.PORTFOLIO, "FORECAST_DUE");
        describe(home, economy);
    }
    private static boolean admitted(FrontierV3SecurityOwners.EconomyHandle economy) {
        return economy.state().filter(state -> state.production().map(SettlementProductionPlan::sequence).orElse(0L) == state.productionAdmitted()).isPresent();
    }
    private void start(FrontierV3ResidentEnvironment environment, Home home, Snapshot snapshot, OwnedProductionDemand.Purpose purpose, String reason) {
        var foodCapacity = new java.util.concurrent.atomic.AtomicReference<ProductionForecast.FoodCapacity>();
        var continuation = purpose == OwnedProductionDemand.Purpose.PORTFOLIO
                ? new ProductionPlanningContinuation(ProductionForecast.FoodCapacity.class, value -> {
                    foodCapacity.set(value); bindings.economicCompletionReady(bindings.economies().get(home.id).owner); ready.run();
                }) : new ProductionPlanningContinuation();
        environment.<Calculation>prepareForecastSlices(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, home.id),
                purpose == OwnedProductionDemand.Purpose.DOMESTIC ? ScheduledExecutionUrgency.ORDINARY : ScheduledExecutionUrgency.BACKGROUND,
                () -> continuation.advance(() -> {
                    try {
                        var result = snapshot.market().calculate(snapshot.input(), purpose);
                        // A new quote elsewhere must not restart this pure
                        // invocation. Qualify only its chosen dependencies using
                        // the latest immutable capture on this same worker.
                        var current = home.latestMarket.get();
                        if (purpose == OwnedProductionDemand.Purpose.DOMESTIC && current != null) {
                            String gate = snapshot.market().selectedGate(current, result, true);
                            if (!gate.equals("READY")) return new Calculation(Optional.empty(), gate);
                        }
                        return new Calculation(Optional.of(new Advice(result, purpose == OwnedProductionDemand.Purpose.DOMESTIC
                                ? snapshot.market().validUntil(result) : Long.MAX_VALUE,
                                snapshot.input().sourceUse(result))), "");
                    } catch (ProductionPlanningIncomplete incomplete) {
                        return new Calculation(Optional.empty(), Objects.toString(incomplete.getMessage(), incomplete.getClass().getSimpleName()));
                    }
                })).ifPresent(future -> {
                    home.preparations.put(purpose, new Preparation(snapshot, purpose, continuation, future, foodCapacity));
                    home.invocation++; home.outcome = "PREPARING";
                    home.startReasons.merge(purpose.name() + "/" + reason, 1L, Math::addExact);
                    if (purpose == OwnedProductionDemand.Purpose.DOMESTIC && reason.equals("BASIS_CHANGED"))
                        snapshot.basis().changesFrom(home.acceptedBasis).forEach(change -> home.basisChanges.merge(change, 1L, Math::addExact));
                    future.whenComplete((ignored, failure) -> {
                        bindings.economicCompletionReady(bindings.economies().get(home.id).owner); ready.run();
                    });
                });
    }
    private Snapshot capture(ServerLevel level, Home home) {
        var economy = bindings.economies().get(home.id); var stock = bindings.resources().get(home.id);
        var household = bindings.activities().get(home.id);
        if (economy == null || stock == null || household == null || economy.state().isEmpty() || stock.state().isEmpty() || household.state().isEmpty()) return null;
        var economic = economy.state().orElseThrow(); var state = stock.state().orElseThrow(); var activity = household.state().orElseThrow();
        var living = activity.people().keySet().stream().map(residents::get).flatMap(person -> person.authorityView().stream())
                .map(PersistentResidentAuthority.Projection::state).filter(ResidentAuthorityState::alive).map(person -> person.profile().orElseThrow()).toList();
        var stations = bindings.homeStations(home.id).stream().flatMap(station -> station.state().stream()).toList();
        var stores = stock.sources.values().stream().map(ResourceStockGenesis.Source::container).toList();
        var input = FrontierV3OwnedManufacturing.capture(bootstrap, bindings, home.id, state, stores, activity, stations, living, level.getGameTime());
        var sourcing = market.apply(home.id, level.getGameTime());
        var couriers = bindings.logistics().get(home.id).state().map(value -> List.copyOf(value.jobs().values())).orElse(List.of());
        var basis = new Basis(state.resources(), state.access(), state.pending(),
                input.field().map(CultivationOwnerState::fields).orElse(null), input.forest().map(ForestryOwnerState::sources).orElse(null),
                input.mining().map(ExtractionOwnerState::sources).orElse(null), input.mineralOpportunities(), ProductionSourceCatalog.read(input.field(), input.forest(), input.mining(), input.mineralOpportunities()), economic.permissions(),
                OwnedClinicalDemand.bandages(bootstrap.ruleset().clinical(), input.clinical(), living, state),
                OwnedGuardEquipmentDemand.read(economic, input.security()), OwnedGuardAmmunitionDemand.read(bootstrap.ruleset(), economic, input.security()).target(),
                state.sources().containers().values().stream().filter(ResourceStockSource::available).map(ResourceStockSource::container).collect(java.util.stream.Collectors.toSet()), input.equipment(), living,
                stations.stream().map(station -> new StationBasis(station.station().id(), station.supply(), station.machine().operation().map(ProductionOperation::outputId),
                        station.machine().operation().filter(ProductionOperation::transformed).isPresent(),
                        station.machine().operation().filter(operation -> !operation.complete() && !operation.transformed() && station.machine().burnRemaining(level.getGameTime()) == 0).isPresent(),
                        station.canPrepare() ? station.revision() : -1L)).toList(), stations.stream().map(ProductionStationOwnerState::station).toList(),
                List.of(input.incoming(), input.shipment()), sourcing.basis(),
                SettlementProductionPlanning.deliveryCommitments(couriers), sourcing.activeConsumptions(), sourcing.peerSelections(),
                HouseholdFoodDemand.calculate(bootstrap.ruleset(), living, activity, state, level.getGameTime()));
        return new Snapshot(input, sourcing, couriers, basis);
    }
    private static void describe(Home home, FrontierV3SecurityOwners.EconomyHandle economy) {
        home.preparations.values().forEach(preparation -> retainMarketAssessment(home, preparation));
        var facts = new LinkedHashMap<String, Object>();
        facts.put("invocation", home.invocation); facts.put("lastDomesticTick", home.lastDomesticTick);
        facts.put("outcome", home.outcome); facts.put("rejections", home.rejections); facts.put("admissionGate", home.admissionGate);
        facts.put("pickupAdoptions", home.pickupAdoptions); facts.put("forecasts", home.forecasts);
        facts.put("foodPublications", home.foodPublications);
        facts.put("projections", home.projections); facts.put("projectionCpuNanos", home.projectionCpuNanos);
        facts.put("maxProjectionCpuNanos", home.maxProjectionCpuNanos);
        facts.put("rejectionReasons", Map.copyOf(home.rejectionReasons));
        facts.put("startReasons", Map.copyOf(home.startReasons));
        facts.put("basisChanges", Map.copyOf(home.basisChanges));
        facts.put("incompleteReasons", Map.copyOf(home.incompleteReasons));
        facts.put("incompleteCounts", Map.copyOf(home.incompleteCounts));
        facts.put("marketAssessments", Map.copyOf(home.marketAssessments));
        facts.put("completedMarketAssessments", Map.copyOf(home.completedMarketAssessments));
        economy.currentProductionAssessment().ifPresent(decision -> {
            decision.coverage().ifPresent(coverage -> facts.put("domesticCoverage", Map.of(
                    "capturedTick", coverage.capturedTick(), "horizonTicks", coverage.horizon(), "urgent", coverage.urgent(),
                    "covered", coverage.quantities(), "targets", coverage.targets(), "obligationsCovered", coverage.obligationsCovered(),
                    "optimal", coverage.optimal())));
            decision.definition().ifPresent(definition -> {
                var commitments = definition.commitments();
                facts.put("committedInputs", commitments.inputs()); facts.put("committedWorkTicks", commitments.workerTicks());
                facts.put("loading", commitments.loading()); facts.put("crewAbsences", commitments.absences());
                facts.put("minimumUrgent", commitments.minimumUrgent());
                definition.exchange().ifPresent(cycle -> facts.put("exchangeProposal", FrontierV3OwnedTrade.exchangeFacts(
                        TradeExchangeIntent.planned(cycle, definition.exchange().orElseThrow().sale().order().lane().atTick(), definition.window().ticks()))));
                definition.transport().ifPresent(operation -> facts.put("acceptedTransport", Map.of(
                        "quote", operation.reference().value(), "organizer", operation.organizer().value(), "item", operation.item(),
                        "phase", operation.departure().name(), "expires", operation.expires())));
            });
        });
        facts.put("nextAudit", home.nextAudit); facts.put("nextForecast", home.nextForecast);
        var active = new TreeMap<String, Object>();
        home.preparations.forEach((purpose, preparation) -> active.put(purpose.name(), Map.of(
                "capturedTick", preparation.snapshot().input().tick(), "ready", preparation.future().isDone(), "progress", preparation.continuation().progress())));
        facts.put("preparations", active); economy.productionPreparation = Collections.unmodifiableMap(facts);
    }
    private static void retainMarketAssessment(Home home, Preparation preparation) {
        preparation.snapshot().market().publications().ifPresent(value -> home.marketAssessments.put(preparation.purpose(), value.assessments().getOrDefault(preparation.purpose(), Map.of())));
    }
}
