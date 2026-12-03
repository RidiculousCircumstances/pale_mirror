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
    private record Prepared(SettlementProductionPlan plan, OwnedProductionDemand.Result demand, Basis basis) { }
    private record StationBasis(SubjectId station, Object supply, Object output, boolean transformed, boolean needsFuel, long idleRevision) { }
    private record Basis(Object resources, Object stockBorrows, Object stockPending, Object field, Object forest, Object mine,
            List<MiningSourceOpportunity> mineralOpportunities, ProductionSourceCatalog catalog, Object permissions, long bandages, Object weapons, long arrows, Set<SubjectId> availableStores,
            List<ExactEquipmentState> equipment, List<ResidentProfile> living, List<StationBasis> stations, Object incoming, Object market,
            List<SettlementProductionPlanning.DeliveryCommitment> deliveries, List<ResourceConsumptionCommitment> consumptions,
            Map<SubjectId, List<SourcingMarket.Selection>> peerSelections, HouseholdFoodDemand.Demand foodDemand) {
        boolean same(Basis other) {
            return other != null && resources == other.resources && stockBorrows == other.stockBorrows && stockPending == other.stockPending
                    && field == other.field && forest == other.forest && mine == other.mine
                    && mineralOpportunities.equals(other.mineralOpportunities) && permissions.equals(other.permissions)
                    && equipment.equals(other.equipment) && living.equals(other.living)
                    && semanticGate(other).equals("READY") && deliveries.equals(other.deliveries);
        }
        String semanticGate(Basis other) { return semanticGate(other, Set.of()); }
        String semanticGate(Basis other, Set<String> selected) {
            if (other == null) return "NO_CURRENT_FACTS";
            if (!catalog.retainedBy(other.catalog, selected)) return "SOURCE_DECLARATION_CHANGED";
            for (var worker : living) {
                var current = other.living.stream().filter(value -> value.id().equals(worker.id())).findFirst();
                if (current.isEmpty() || worker.capabilities().entrySet().stream().anyMatch(entry -> current.orElseThrow().capability(entry.getKey()) < entry.getValue()))
                    return "RESIDENT_CAPACITY_CHANGED";
            }
            if (bandages != other.bandages || !weapons.equals(other.weapons) || arrows != other.arrows) return "DOMAIN_NEEDS_CHANGED";
            if (!availableStores.equals(other.availableStores)) return "STORAGE_AVAILABILITY_CHANGED";
            if (!stations.equals(other.stations)) return "STATION_OPERATION_CHANGED";
            if (!incoming.equals(other.incoming)) return "INCOMING_CHANGED";
            if (!consumptions.equals(other.consumptions)) return "CONSUMPTION_INTENT_CHANGED";
            if (!peerSelections.equals(other.peerSelections)) return "PEER_SELECTION_CHANGED";
            if (!foodDemand.equals(other.foodDemand)) return "HOUSEHOLD_DEMAND_CHANGED";
            if (!market.equals(other.market)) return "MARKET_CHANGED";
            return "READY";
        }
    }
    private record Snapshot(FrontierV3OwnedManufacturing.Input input, FrontierV3OwnedManufacturing.Market market,
            List<LogisticsJob> couriers, Basis basis) { }
    private record Advice(OwnedProductionDemand.Result demand, long validUntil) { }
    private record Preparation(Snapshot snapshot, OwnedProductionDemand.Purpose purpose,
            ProductionPlanningContinuation continuation, CompletableFuture<Optional<Advice>> future) { }
    private record Proposal(OwnedProductionDemand.Result demand, Snapshot snapshot) { }
    private static final class Home {
        final SubjectId id;
        final EnumMap<OwnedProductionDemand.Purpose, Preparation> preparations = new EnumMap<>(OwnedProductionDemand.Purpose.class);
        final EnumMap<OwnedProductionDemand.Purpose, Basis> incomplete = new EnumMap<>(OwnedProductionDemand.Purpose.class);
        CompletableFuture<PersistentSettlementEconomy.Receipt> delivery;
        Prepared delivering;
        Proposal proposal;
        Basis acceptedBasis;
        long invocation, lastDomesticTick, rejections, pickupAdoptions, forecasts, reconciliations, nextAudit, nextForecast;
        String outcome = "CREATED", admissionGate = "NONE";
        List<SourcingMarket.Selection> acceptedSources = List.of();
        final Map<String, Long> rejectionReasons = new TreeMap<>();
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
    /** Completion never launches another optimization or waits for a future. */
    void adoptCompleted(ServerLevel level, int index) {
        var home = homes.get(index); var economy = bindings.economies().get(home.id);
        if (economy == null || economy.state().isEmpty()) return;
        long tick = level.getGameTime();
        var forecast = completed(home, OwnedProductionDemand.Purpose.PORTFOLIO);
        if (forecast != null) {
            var result = forecast.future().join();
            if (result.isPresent()) publishForecast(home, economy, forecast.snapshot().input(), result.orElseThrow().demand(), tick);
            else home.incomplete.put(forecast.purpose(), forecast.snapshot().basis());
            home.nextForecast = tick + bootstrap.ruleset().cadence().strategicReviewInterval();
        }
        if (home.delivery != null && home.delivery.isDone()) {
            var receipt = home.delivery.join(); home.delivery = null;
            economy.published(new PersistentSettlementEconomy.Projection(receipt.state().revision(), receipt.state()));
            economy.discardPrepared(home.delivering.plan());
            if (receipt.accepted() && economy.assessed(home.delivering.plan(), home.delivering.demand())) {
                home.acceptedBasis = home.delivering.basis(); home.lastDomesticTick = tick;
                home.outcome = "ACCEPTED_DOMESTIC";
                home.nextAudit = tick + bootstrap.ruleset().cadence().strategicReviewInterval();
                selectionsChanged(home, home.delivering.demand().sourcingSelections());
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
        var selected = preparation.future().join();
        if (selected.isEmpty()) {
            home.incomplete.put(preparation.purpose(), preparation.snapshot().basis());
            home.outcome = "INCOMPLETE_DOMESTIC"; describe(home, economy); return;
        }
        home.incomplete.remove(preparation.purpose());
        var before = preparation.snapshot();
        var selectedProcesses = selected.orElseThrow().demand().chain().stream().map(ProductionChainAllocation.PlannedProcess::process)
                .collect(java.util.stream.Collectors.toSet());
        String gate = before.basis().semanticGate(snapshot.basis(), selectedProcesses);
        long sequence = before.input().economy().production().map(SettlementProductionPlan::sequence).orElse(0L);
        if (sequence != snapshot.input().economy().production().map(SettlementProductionPlan::sequence).orElse(0L)) gate = "DECISION_GENERATION_CHANGED";
        if (gate.equals("READY")) {
            var input = snapshot.input();
            var coverage = ProductionEquipmentCoverage.read(bootstrap.ruleset(), home.id, input.equipment(), input.activities(),
                    input.stations(), input.stock(), input.living(), tick);
            if (!coverage.stillNeeds(bootstrap.ruleset().tools(), selected.orElseThrow().demand().equipmentNeeds(), selected.orElseThrow().demand().toolDeficits())) gate = "EQUIPMENT_NEED_REDUCED";
            for (var request : selected.orElseThrow().demand().requests()) if (request.maintenance().isPresent()) {
                var target = request.maintenance().orElseThrow();
                if (input.equipment().stream().flatMap(value -> value.currentItem().stream())
                        .noneMatch(item -> item.id().equals(target.id()) && item.condition().equals(target.condition()))) gate = "MAINTENANCE_TARGET_CHANGED";
            }
        }
        boolean sameMeaning = gate.equals("READY") || gate.equals("EQUIPMENT_NEED_REDUCED") || gate.equals("MAINTENANCE_TARGET_CHANGED");
        if (gate.equals("READY")) {
            var progress = ProductionPlanningProgress.compare(before.input().stock().resources(), before.couriers(),
                    snapshot.input().stock().resources(), snapshot.couriers());
            gate = switch (progress) {
                case UNCHANGED -> "READY";
                case PICKUP_PROGRESS -> "READY_PICKUP_PROGRESS";
                default -> progress.name();
            };
        }
        if ((gate.equals("READY") || gate.equals("READY_PICKUP_PROGRESS")) && tick >= selected.orElseThrow().validUntil()) gate = "INTENT_EXPIRED";
        home.admissionGate = gate;
        if (!gate.equals("READY") && !gate.equals("READY_PICKUP_PROGRESS")) {
            // A custody transition can change actual station deficits. Retain
            // the chosen portfolio for off-thread reconfirmation; never wave it
            // through or rebuild every market alternative on the native thread.
            home.proposal = sameMeaning && !gate.equals("INTENT_EXPIRED") ? new Proposal(selected.orElseThrow().demand(), snapshot) : null;
            home.acceptedBasis = null; home.nextAudit = 0; home.rejections++;
            home.rejectionReasons.merge(gate, 1L, Math::addExact);
            home.outcome = "REVIEW_REQUIRED_" + gate;
            bindings.economicClientReady(economy.owner); ready.run(); describe(home, economy); return;
        }
        if (gate.equals("READY_PICKUP_PROGRESS")) home.pickupAdoptions++;
        home.proposal = null;
        var input = snapshot.input(); var result = selected.orElseThrow().demand();
        // The witness selects work, but it cannot reuse an old physical allocation.
        // Retained pickups, pending effects, station generations and stock budgets
        // are projected again over current owner publications without another solve.
        var plan = SettlementProductionPlanning.choose(bootstrap.ruleset(), input.economy(), input.stock(), input.stores(),
                input.equipment(), input.living(), input.activities(), input.stations(), snapshot.couriers(), result, tick);
        home.delivering = new Prepared(plan, result, snapshot.basis());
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
        return preparation != null && preparation.future().isDone() ? home.preparations.remove(purpose) : null;
    }
    private void publishForecast(Home home, FrontierV3SecurityOwners.EconomyHandle economy,
            FrontierV3OwnedManufacturing.Input input, OwnedProductionDemand.Result result, long tick) {
        var prior = economy.forecast(tick);
        var next = ProductionForecast.read(input.tick(), input.window().ticks(), result);
        if (!economy.forecast(next, tick)) return;
        home.forecasts++;
        if (!prior.map(ProductionForecast::food).orElse(IndependentFoodSupply.EMPTY).equals(next.food()))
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
        long tick = level.getGameTime();
        if (home.delivery == null && !home.preparations.containsKey(OwnedProductionDemand.Purpose.DOMESTIC)
                && !snapshot.basis().same(home.incomplete.get(OwnedProductionDemand.Purpose.DOMESTIC))
                && (!snapshot.basis().same(home.acceptedBasis) || tick >= home.nextAudit || economy.currentProductionAssessment().isEmpty()))
            start(environment, home, snapshot, OwnedProductionDemand.Purpose.DOMESTIC);
        if (!home.preparations.containsKey(OwnedProductionDemand.Purpose.PORTFOLIO) && tick >= home.nextForecast
                && !snapshot.basis().same(home.incomplete.get(OwnedProductionDemand.Purpose.PORTFOLIO)))
            start(environment, home, snapshot, OwnedProductionDemand.Purpose.PORTFOLIO);
        describe(home, economy);
    }
    private static boolean admitted(FrontierV3SecurityOwners.EconomyHandle economy) {
        return economy.state().filter(state -> state.production().map(SettlementProductionPlan::sequence).orElse(0L) == state.productionAdmitted()).isPresent();
    }
    private void start(FrontierV3ResidentEnvironment environment, Home home, Snapshot snapshot, OwnedProductionDemand.Purpose purpose) {
        var continuation = new ProductionPlanningContinuation();
        var proposal = home.proposal;
        boolean reconcile = purpose == OwnedProductionDemand.Purpose.DOMESTIC && proposal != null
                && proposal.snapshot().basis().semanticGate(snapshot.basis()).equals("READY")
                && proposal.snapshot().input().economy().production().equals(snapshot.input().economy().production());
        environment.<Optional<Advice>>prepareForecastSlices(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, home.id),
                purpose == OwnedProductionDemand.Purpose.DOMESTIC ? ScheduledExecutionUrgency.ORDINARY : ScheduledExecutionUrgency.BACKGROUND,
                () -> continuation.advance(() -> {
                    try {
                        var result = reconcile ? snapshot.market().reconcile(snapshot.input(), proposal.demand())
                                : snapshot.market().calculate(snapshot.input(), purpose);
                        return Optional.of(new Advice(result, purpose == OwnedProductionDemand.Purpose.DOMESTIC
                                ? snapshot.market().validUntil(result) : Long.MAX_VALUE));
                    } catch (ProductionPlanningIncomplete incomplete) { return Optional.<Advice>empty(); }
                })).ifPresent(future -> {
                    home.preparations.put(purpose, new Preparation(snapshot, purpose, continuation, future));
                    if (purpose == OwnedProductionDemand.Purpose.DOMESTIC) {
                        if (reconcile) home.reconciliations++;
                        home.proposal = null;
                    }
                    home.invocation++; home.outcome = "PREPARING";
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
                        station.canPrepare() ? station.revision() : -1L)).toList(), List.of(input.incoming(), input.shipment()), sourcing.basis(),
                SettlementProductionPlanning.deliveryCommitments(couriers), sourcing.activeConsumptions(), sourcing.peerSelections(),
                HouseholdFoodDemand.calculate(bootstrap.ruleset(), living, activity, state, level.getGameTime()));
        return new Snapshot(input, sourcing, couriers, basis);
    }
    private static void describe(Home home, FrontierV3SecurityOwners.EconomyHandle economy) {
        var facts = new LinkedHashMap<String, Object>();
        facts.put("invocation", home.invocation); facts.put("lastDomesticTick", home.lastDomesticTick);
        facts.put("outcome", home.outcome); facts.put("rejections", home.rejections); facts.put("admissionGate", home.admissionGate);
        facts.put("pickupAdoptions", home.pickupAdoptions); facts.put("forecasts", home.forecasts);
        facts.put("reconciliations", home.reconciliations);
        facts.put("rejectionReasons", Map.copyOf(home.rejectionReasons));
        var active = new TreeMap<String, Object>();
        home.preparations.forEach((purpose, preparation) -> active.put(purpose.name(), Map.of(
                "capturedTick", preparation.snapshot().input().tick(), "ready", preparation.future().isDone(), "progress", preparation.continuation().progress())));
        facts.put("preparations", active); economy.productionPreparation = Collections.unmodifiableMap(facts);
    }
}
