package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.SourcingMarket;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.level.ServerLevel;
import org.apache.pekko.actor.typed.ActorSystem;

/** Preparation for the existing economic owners. Each settlement has one
 * coalesced preparation and independent actor delivery; no world-wide barrier. */
final class FrontierV3OwnedProductionAllocation {
    private record Prepared(SettlementProductionPlan plan, OwnedProductionDemand.Result demand) { }
    private record StationBasis(SubjectId station, Object supply, Object output, boolean transformed, boolean needsFuel, long idleRevision) { }
    private record Basis(Object resources, Object stockBorrows, Object stockPending, Object field, Object forest, Object mine, List<MiningSourceOpportunity> mineralOpportunities, Object permissions,
            List<ExactEquipmentState> equipment, List<ResidentProfile> living, List<StationBasis> stations, Object incoming, Object market,
            List<SettlementProductionPlanning.DeliveryCommitment> deliveries, List<ResourceConsumptionCommitment> consumptions,
            Map<SubjectId, List<SourcingMarket.Selection>> peerSelections, HouseholdFoodDemand.Demand foodDemand) {
        boolean same(Basis other) {
            return other != null && resources == other.resources && stockBorrows == other.stockBorrows && stockPending == other.stockPending
                    && field == other.field && forest == other.forest && mine == other.mine && mineralOpportunities.equals(other.mineralOpportunities)
                    && permissions == other.permissions && equipment.equals(other.equipment) && living.equals(other.living)
                    && stations.equals(other.stations) && incoming.equals(other.incoming) && market.equals(other.market) && deliveries.equals(other.deliveries)
                    && consumptions.equals(other.consumptions) && peerSelections.equals(other.peerSelections) && foodDemand.equals(other.foodDemand);
        }
    }
    private final class Home {
        final SubjectId id;
        CompletableFuture<Optional<Prepared>> preparing;
        CompletableFuture<PersistentSettlementEconomy.Receipt> delivery;
        Prepared delivering;
        Basis preparedBasis, acceptedBasis;
        final EnumMap<OwnedProductionDemand.Purpose, Basis> incomplete = new EnumMap<>(OwnedProductionDemand.Purpose.class);
        io.farfrontier.palemirror.frontier.v3.model.supply.ProductionPlanningContinuation continuation;
        long invocation, capturedTick, lastDomesticTick, preemptions, rejections;
        String outcome = "CREATED";
        List<SourcingMarket.Selection> acceptedSources = List.of();
        IndependentFoodSupply acceptedFoodCapacity = IndependentFoodSupply.EMPTY;
        Map<String, Integer> acceptedSourceCapacity = Map.of();
        long nextAudit, observedTick;
        OwnedProductionDemand.Purpose nextPurpose = OwnedProductionDemand.Purpose.DOMESTIC;
        OwnedProductionDemand.Purpose preparingPurpose;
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
    /** Adopt only completed immutable work/replies; never start another search
     * in the reserved physical completion pass. */
    void adoptCompleted(int index) {
        var home = homes.get(index); var economy = bindings.economies().get(home.id);
        if (economy == null || economy.state().isEmpty()) return;
        if (home.delivery != null && home.delivery.isDone()) {
            var receipt = home.delivery.join(); home.delivery = null;
            economy.published(new PersistentSettlementEconomy.Projection(receipt.state().revision(), receipt.state()));
            economy.discardPrepared(home.delivering.plan());
            if (receipt.accepted() && economy.assessed(home.delivering.plan(), home.delivering.demand())) {
                home.acceptedBasis = home.preparedBasis;
                home.outcome = "ACCEPTED_" + home.preparingPurpose;
                if (home.preparingPurpose == OwnedProductionDemand.Purpose.DOMESTIC) home.lastDomesticTick = home.observedTick;
                home.nextAudit = home.observedTick + bootstrap.ruleset().cadence().strategicReviewInterval();
                home.nextPurpose = home.preparingPurpose == OwnedProductionDemand.Purpose.DOMESTIC
                        ? OwnedProductionDemand.Purpose.PORTFOLIO : OwnedProductionDemand.Purpose.DOMESTIC;
                // A directory publication may already have woken this reader
                // before the derived assessment was available.
                var trade = bindings.trades().get(home.id);
                if (trade != null) bindings.economicClientReady(trade.owner);
                var foodCapacity = home.delivering.demand().independentFoodSupply();
                if (!home.acceptedFoodCapacity.equals(foodCapacity)) {
                    home.acceptedFoodCapacity = foodCapacity;
                    preparationCapacityChanged.accept(home.id);
                }
                var capacity = home.delivering.demand().sourceCapacity();
                if (!home.acceptedSourceCapacity.equals(capacity)) {
                    var changed = new HashSet<>(capacity.keySet());
                    changed.addAll(home.acceptedSourceCapacity.keySet());
                    changed.removeIf(item -> Objects.equals(capacity.get(item), home.acceptedSourceCapacity.get(item)));
                    home.acceptedSourceCapacity = capacity;
                    exportCapacityChanged.accept(home.id, changed);
                }
                var organizers = new HashSet<SubjectId>();
                var selectedSources = home.delivering.demand().sourcingSelections();
                if (!home.acceptedSources.equals(selectedSources)) {
                    home.acceptedSources.forEach(value -> value.preparationGroup().ifPresent(organizers::add));
                    selectedSources.forEach(value -> value.preparationGroup().ifPresent(organizers::add));
                    home.acceptedSources = selectedSources;
                }
                for (var organizer : organizers) if (!organizer.equals(home.id)) {
                    var peer = bindings.economies().get(organizer);
                    if (peer != null) bindings.economicClientReady(peer.owner);
                }
            } else {
                home.acceptedBasis = null; home.nextPurpose = OwnedProductionDemand.Purpose.DOMESTIC;
                home.outcome = "OWNER_REJECTED_" + home.preparingPurpose; home.rejections++;
            }
            home.delivering = null;
            bindings.economicClientReady(economy.owner);
        }
        if (home.preparing != null && home.preparing.isDone() && home.delivery == null) {
            var selected = home.preparing.join(); home.preparing = null;
            if (selected.isEmpty()) {
                home.incomplete.put(home.preparingPurpose, home.preparedBasis);
                home.nextPurpose = OwnedProductionDemand.Purpose.DOMESTIC;
                home.outcome = "INCOMPLETE_" + home.preparingPurpose;
                return;
            }
            home.incomplete.remove(home.preparingPurpose);
            var couriers = bindings.logistics().get(home.id).state().map(value -> List.copyOf(value.jobs().values())).orElse(List.of());
            var actualConsumptions = FrontierV3OwnedManufacturing.activeConsumptions(bindings, home.id);
            if (!home.preparedBasis.peerSelections().equals(FrontierV3OwnedManufacturing.peerSelections(bindings, home.id))
                    || !home.preparedBasis.consumptions().equals(actualConsumptions)
                    || !home.preparedBasis.deliveries().equals(SettlementProductionPlanning.deliveryCommitments(couriers))) {
                // An old absence cannot revoke a newly accepted/loaded delivery.
                // Revisit only this home's preparation, not a world revision.
                home.acceptedBasis = null; home.nextAudit = 0;
                home.nextPurpose = OwnedProductionDemand.Purpose.DOMESTIC;
                home.outcome = "OBLIGATIONS_CHANGED_" + home.preparingPurpose; home.rejections++;
                bindings.economicClientReady(economy.owner); ready.run(); return;
            }
            home.delivering = selected.orElseThrow();
            var plan = home.delivering.plan();
            economy.prepared(plan, home.delivering.demand());
            var decision = new SettlementEconomyEvent.ProductionPlanned(plan.sequence() - 1, plan);
            home.delivery = FrontierV3RetainedOwnerAsk.ask(economy.actor, reply -> new PersistentSettlementEconomy.Plan(decision, reply),
                    system, economy::failed, timeout -> io.farfrontier.palemirror.PaleMirrorMod.LOGGER.warn(
                            "PMV3_PRODUCTION_PLAN_REPLY_WAIT owner={} sequence={}", economy.owner, plan.sequence()), Duration.ofSeconds(3));
            home.delivery.whenComplete((ignored, failure) -> {
                if (failure != null) economy.discardPrepared(plan);
                bindings.economicCompletionReady(economy.owner); ready.run();
            });
        }
    }
    void advance(ServerLevel level, FrontierV3ResidentEnvironment environment, int index) {
        adoptCompleted(index);
        var home = homes.get(index); home.observedTick = level.getGameTime();
        var economy = bindings.economies().get(home.id); var stock = bindings.resources().get(home.id);
        if (economy == null || stock == null || economy.state().isEmpty() || stock.state().isEmpty()
                || home.delivery != null) return;
        var economic = economy.state().orElseThrow();
        if (economic.production().map(SettlementProductionPlan::sequence).orElse(0L) > economic.productionAdmitted()) return;
        var household = bindings.activities().get(home.id); if (household == null || household.state().isEmpty()) return;
        var state = stock.state().orElseThrow(); var activity = household.state().orElseThrow();
        var living = activity.people().keySet().stream().map(residents::get).flatMap(person -> person.authorityView().stream())
                .map(PersistentResidentAuthority.Projection::state).filter(ResidentAuthorityState::alive).map(person -> person.profile().orElseThrow()).toList();
        var stations = bindings.homeStations(home.id).stream().flatMap(station -> station.state().stream()).toList();
        var stores = stock.sources.values().stream().map(ResourceStockGenesis.Source::container).toList();
        var input = FrontierV3OwnedManufacturing.capture(bootstrap, bindings, home.id, state, stores, activity, stations, living, level.getGameTime());
        var sourcing = market.apply(home.id, level.getGameTime());
        var couriers = bindings.logistics().get(home.id).state().map(value -> List.copyOf(value.jobs().values())).orElse(List.of());
        var basis = new Basis(state.resources(), state.access(), state.pending(),
                input.field().map(CultivationOwnerState::fields).orElse(null), input.forest().map(ForestryOwnerState::sources).orElse(null),
                input.mining().map(ExtractionOwnerState::sources).orElse(null), input.mineralOpportunities(), economic.permissions(), input.equipment(), living,
                stations.stream().map(station -> new StationBasis(station.station().id(), station.supply(), station.machine().operation().map(ProductionOperation::outputId),
                        station.machine().operation().filter(ProductionOperation::transformed).isPresent(),
                        station.machine().operation().filter(operation -> !operation.complete() && !operation.transformed() && station.machine().burnRemaining(level.getGameTime()) == 0).isPresent(),
                        station.canPrepare() ? station.revision() : -1L)).toList(), List.of(input.incoming(), input.shipment()), sourcing.basis(), SettlementProductionPlanning.deliveryCommitments(couriers), sourcing.activeConsumptions(), sourcing.peerSelections(),
                HouseholdFoodDemand.calculate(bootstrap.ruleset(), living, activity, state, level.getGameTime()));
        if (home.preparing != null) {
            if (home.preparingPurpose == OwnedProductionDemand.Purpose.PORTFOLIO && !basis.same(home.preparedBasis)) {
                // Cancellation stops this pure invocation after its running phase
                // returns. The existing owner key keeps the successor serialized.
                home.preparing.cancel(false); home.preparing = null;
                home.nextPurpose = OwnedProductionDemand.Purpose.DOMESTIC;
                home.outcome = "MANDATORY_INPUT_CHANGED"; home.preemptions++;
            } else {
                describe(home, economy, !basis.same(home.preparedBasis));
                return;
            }
        }
        // Identical UNKNOWN is retained knowledge, not another runnable search.
        // Material, demand, capacity or market changes admit a fresh invocation.
        if (basis.same(home.incomplete.get(home.nextPurpose))) { describe(home, economy, false); return; }
        if (home.nextPurpose == OwnedProductionDemand.Purpose.DOMESTIC && basis.same(home.acceptedBasis) && level.getGameTime() < home.nextAudit
                && economic.production().flatMap(economy::productionAssessment).isPresent()) { describe(home, economy, false); return; }
        home.preparedBasis = basis;
        var purpose = home.nextPurpose;
        long tick = level.getGameTime();
        var continuation = new io.farfrontier.palemirror.frontier.v3.model.supply.ProductionPlanningContinuation();
        environment.<Optional<Prepared>>prepareForecastSlices(new io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner(
                io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner.Kind.SETTLEMENT, home.id),
                purpose == OwnedProductionDemand.Purpose.DOMESTIC ? io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionUrgency.ORDINARY
                        : io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionUrgency.BACKGROUND,
                () -> continuation.advance(() -> {
                    try {
                        var result = sourcing.calculate(input, purpose);
                        return Optional.of(new Prepared(SettlementProductionPlanning.choose(bootstrap.ruleset(), economic, state, stores, input.equipment(), living, activity, stations, couriers, result, tick), result));
                    } catch (io.farfrontier.palemirror.frontier.v3.model.supply.ProductionPlanningIncomplete incomplete) {
                        // A bounded solver attempt must not erase accepted work or
                        // publish zero capability as if a shortage had been proved.
                        io.farfrontier.palemirror.PaleMirrorMod.LOGGER.debug("PMV3_PRODUCTION_SEARCH_PENDING home={} reason={}", home.id, incomplete.getMessage());
                        return Optional.<Prepared>empty();
                    }
                })).ifPresent(future -> {
                    home.continuation = continuation; home.invocation++; home.capturedTick = tick;
                    home.outcome = "PREPARING";
                    home.preparingPurpose = purpose; home.preparing = future; home.nextAudit = tick + Math.max(1, bootstrap.ruleset().cadence().resourceHarvestRetryInterval());
                    future.whenComplete((ignored, failure) -> { bindings.economicCompletionReady(economy.owner); ready.run(); });
                });
        describe(home, economy, false);
    }
    private static void describe(Home home, FrontierV3SecurityOwners.EconomyHandle economy, boolean changed) {
        var facts = new LinkedHashMap<String, Object>();
        facts.put("invocation", home.invocation); facts.put("purpose", home.preparingPurpose);
        facts.put("capturedTick", home.capturedTick); facts.put("lastDomesticTick", home.lastDomesticTick);
        facts.put("active", home.preparing != null); facts.put("mandatoryInputChanged", changed);
        facts.put("outcome", home.outcome); facts.put("preemptions", home.preemptions); facts.put("rejections", home.rejections);
        if (home.continuation != null) facts.put("progress", home.continuation.progress());
        economy.productionPreparation = Collections.unmodifiableMap(facts);
    }
}
