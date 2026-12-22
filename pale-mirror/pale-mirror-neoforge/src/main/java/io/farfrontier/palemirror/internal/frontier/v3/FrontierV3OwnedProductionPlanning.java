package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentResourceStock;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Masters accept supplied station orders. Transport is independently owned;
 * a route wait retains this candidate instead of reserving a waiting worker. */
final class FrontierV3OwnedProductionPlanning {
    private static final com.google.gson.Gson JSON = new com.google.gson.Gson();
    static final ProductionRecipe.Id RECIPE = BakeryRecipes.BREAD;
    record Input(FrontierWorldState geometry, CanonicalOwnerId controller, ResidentAuthorityState authority, ActorActuationFacts body,
            PersistentResourceStock.Indexed stock, Map<SubjectId, ResourceStockGenesis.Source> sources, List<ProductionStationOwnerState> stations,
            List<ResidentProfile> living, SettlementActivityState household, Set<SubjectId> busyStations, List<LogisticsJob> arrivedSupplies,
            List<StationSupplyPlanning.Delivery> approaching, FrontierV3OwnedManufacturing.Input manufacturing) { }
    private record Step(Optional<HouseholdProductionJob> job) { }
    private record StationOffer(SubjectId station, Optional<StationSupplyOrder> order, Optional<ProductionOperation.Id> parked) { }
    record PreparationState(SubjectId actor, CommandId command, String phase, Optional<OwnerWait> condition, String failure) { }
    private record Failed(ResidentAuthorityState authority, ActorLocation location, List<StationOffer> offered,
            PreparationState observation) {
        boolean matches(Input input) { return authority.equals(input.authority()) && location.equals(input.body().location()) && offered.equals(offers(input)); }
    }
    private static List<StationOffer> offers(Input input) {
        return input.stations().stream().filter(value -> value.home().equals(input.controller().subject())
                        && !input.busyStations().contains(value.station().id()) && value.pending().isEmpty()
                        && (value.machine().operation().filter(operation -> !operation.transformed()).isEmpty()
                            || value.parkedOperation(input.geometry().bootstrap().ruleset().production()).isPresent()))
                .filter(value -> StationSupplyPlanning.requiresWorker(input.geometry().bootstrap().ruleset().production(), value))
                .filter(value -> ready(input, value))
                .map(value -> new StationOffer(value.station().id(), value.supply(),
                        value.parkedOperation(input.geometry().bootstrap().ruleset().production()).map(ProductionOperation::id)))
                .sorted(Comparator.comparing(StationOffer::station)).toList();
    }
    private static boolean ready(Input input, ProductionStationOwnerState station) {
        var rules = input.geometry().bootstrap().ruleset();
        var parked = station.parkedOperation(rules.production());
        if (parked.isPresent()) {
            int speed = StationSupplyPlanning.attendanceSpeed(rules, parked.orElseThrow().recipeId(), input.authority().profile().orElseThrow());
            return StationSupplyPlanning.parkedReady(rules, station, input.stock().state(), speed, input.manufacturing().tick());
        }
        if (station.supply().isEmpty()) return false;
        int speed = StationSupplyPlanning.attendanceSpeed(rules, station.supply().orElseThrow().recipe(), input.authority().profile().orElseThrow());
        return StationSupplyPlanning.approachReadyAt(rules, station, input.stock().state(), input.manufacturing().equipment(), speed,
                input.manufacturing().tick(), input.arrivedSupplies(), input.approaching()).isPresent();
    }
    private final class Planning {
        final Input input; final long tick, sequence; final SubjectId claim; List<SubjectId> stations;
        final PedestrianPreparationWaitIndex.Key key;
        PedestrianRouteCandidates<ProductionStationOwnerState> routes;
        List<StationOffer> offered;
        volatile Input latestInput;
        volatile FrontierWorldState geometry, latest;
        KnownPedestrianRouteKnowledge knowledge;
        CompletableFuture<PedestrianRoutePlanning.Prepared<Optional<Step>>> future;
        final FrontierV3PreparationContinuation continuation = new FrontierV3PreparationContinuation();
        int station; boolean exhausted;
        Planning(Input input, long tick) {
            this.input = input; latestInput = input; this.tick = tick; geometry = input.geometry(); latest = geometry;
            sequence = input.authority().acceptedSequences().getOrDefault(input.controller(), 0L) + 1;
            claim = new SubjectId("work:production-" + input.authority().owner().subject().value().replace(':', '-') + "-" + sequence);
            stations = ordered(input);
            key = new PedestrianPreparationWaitIndex.Key(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, input.controller().subject()),
                    new CommandId("executor:production-plan/" + claim.value().replace(':', '/')));
            routes = new PedestrianRouteCandidates<>(stations.size(), 4); offered = offers(input);
        }
        Optional<Step> advance() {
            var current = offers(latestInput);
            if (!current.equals(offered)) {
                offered = current;
                var updatedStations = ordered(latestInput);
                if (stations.equals(updatedStations)) {
                    // The route belongs to the workplace, even when its supply
                    // changes. Revisit eligibility without dropping other searches.
                    routes.reconsiderDescriptions();
                } else {
                    stations = updatedStations;
                    routes = new PedestrianRouteCandidates<>(stations.size(), 4);
                }
            }
            if (!KnownPedestrianRouteKnowledge.sameGeometryInputs(geometry, latest)) {
                geometry = latest; routes.refreshDescriptions();
            }
            var result = routes.advance(this::candidate, PreparationSliceBudget.bounded(4));
            if (result.isEmpty()) return Optional.empty();
            if (result.orElseThrow().isEmpty()) { exhausted = true; return Optional.of(new Step(Optional.empty())); }
            var selected = result.orElseThrow().orElseThrow().value();
            var rules = geometry.bootstrap().ruleset();
            var parked = selected.parkedOperation(rules.production());
            var workId = parked.map(ProductionOperation::orderId).orElse(claim);
            var admission = new ResidentAuthorityChange.Acquire(input.authority().owner(), new OwnerOperationId(input.controller(), OwnerOperationId.Kind.ACTIVITY_ACQUIRE, sequence),
                    input.authority().generation(), Optional.empty(), new ResidentAuthorityChange.Activity(ActorActivityKind.PRODUCTION, workId,
                        ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.PRODUCTION).interruption()), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
            if (parked.isPresent()) {
                var operation = parked.orElseThrow();
                return Optional.of(new Step(Optional.of(new HouseholdProductionJob(admission, selected.station(), operation, List.of(),
                        new HouseholdProductionJob.StationOutput(operation.outputId()), SettlementActivityState.Stage.ADMITTING, 0,
                        HouseholdProductionJob.Phase.WORK, input.body().location().supportingSurface(), Optional.empty(), tick, 1, Optional.empty()))));
            }
            var order = selected.supply().orElseThrow(); var recipe = rules.production().require(order.recipe());
            if (order.maintenance().isEmpty())
                return Optional.of(new Step(Optional.of(HouseholdProductionJob.approaching(admission, selected.station(), order, input.body().location().supportingSurface(), tick))));
            var batch = order.readyBatch(recipe, latestInput.stock().state(), selected.station(), selected.home()).orElseThrow();
            var lots = new TreeMap<SubjectId, Integer>(); var account = ContainerResourceAccounts.id(selected.station().custody(ActorContainerItemOrder.StationPort.INPUT));
            batch.materials().forEach((kind, count) -> FungibleResourceCustodySupport.selectAtAccount(latestInput.stock().state().resources(), account, selected.home(), kind, count).orElseThrow()
                    .lotQuantities().forEach((id, quantity) -> lots.merge(id, quantity, Math::addExact)));
            var materials = new ProductionOperation.FungibleInput(account, lots, Map.of());
            var maintenance = Optional.<HouseholdProductionJob.Maintenance>empty();
            var target = order.maintenance().flatMap(item -> latestInput.manufacturing().equipment().stream().filter(value -> value.owner().subject().equals(item.id())).findFirst()).map(ExactEquipmentState::item);
            if (target.isPresent()) {
                var facility = FrontierWorldStateSupport.settlement(geometry.bootstrap(), selected.home()).structures().stream().filter(value -> value.id().equals(selected.station().facilityId())).findFirst().orElseThrow();
                var port = new ShipmentEndpoint.ProductionPort(selected.home(), selected.station(), ActorContainerItemOrder.StationPort.MAINTENANCE_TARGET,
                        SettlementWorkshopServicePort.forWorkplace(facility, selected.station().workplaceId()).exteriorApproach());
                maintenance = Optional.of(new HouseholdProductionJob.Maintenance(new HouseholdProductionJob.EquipmentDelivery(new CanonicalOwnerId(input.controller().world(), CanonicalOwnerId.Kind.EXACT_CUSTODY, target.orElseThrow().id()),
                        port, port, Optional.empty(), Optional.empty()), true));
            }
            var operation = new ProductionOperation(new ProductionOperation.Id(new SubjectId("production:station-" + selected.station().id().value().replace(':', '-') + "-" + order.sequence())),
                    selected.station().id(), claim, recipe.id(), target.<ProductionOperation.InputCustody>map(item -> new ProductionOperation.RepairInput(materials, item)).orElse(materials),
                    order.output(), Math.multiplyExact(recipe.inputUnitsPerBatch(), batch.batches()), Math.multiplyExact(recipe.product().quantity(), batch.batches()),
                    Optional.empty(), false, new ProductionOperation.SettlementInitiator(selected.home()), Optional.empty(), Optional.of(order.intent()));
            return Optional.of(new Step(Optional.of(new HouseholdProductionJob(admission, selected.station(), operation, List.of(), new HouseholdProductionJob.StationOutput(order.output()),
                    SettlementActivityState.Stage.ADMITTING, 0, HouseholdProductionJob.Phase.WORK, input.body().location().supportingSurface(), Optional.empty(), tick, 1, Optional.empty(), maintenance))));
        }
        private List<SubjectId> ordered(Input source) {
            return source.stations().stream().filter(value -> value.home().equals(source.controller().subject()))
                    .sorted(Comparator.comparingLong((ProductionStationOwnerState value) -> value.station().workerStation().manhattanDistance(source.body().location().supportingSurface()))
                        .thenComparing(value -> value.station().id())).map(value -> value.station().id()).toList();
        }
        private Optional<PedestrianRouteCandidates.Choice<ProductionStationOwnerState>> candidate(long index) {
            station = Math.toIntExact(index); var id = stations.get(station);
            if (offered.stream().noneMatch(value -> value.station().equals(id))) return Optional.empty();
            var selected = latestInput.stations().stream().filter(value -> value.station().id().equals(id)).findFirst().orElseThrow();
            if (!ready(latestInput, selected)) return Optional.empty();
            var passages = new ArrayList<>(PedestrianLocalDeparture.interiorPassages(geometry, input.controller().subject(), input.body().location().supportingSurface()));
            passages.addAll(PedestrianLocalDeparture.interiorPassages(geometry, input.controller().subject(), selected.station().workerStation()));
            knowledge = PedestrianLocalDeparture.forOwnedResident(geometry, input.authority().profile().orElseThrow(), input.body(), passages);
            return Optional.of(new PedestrianRouteCandidates.Choice<>(selected,
                    knowledge.localPlaceRequest(input.controller().subject(), input.body().location().supportingSurface(), List.of(selected.station().workerStation()), PedestrianRouteExtent.ACTIVITY_SEGMENT)));
        }

    }
    private final Runnable ready; private Planning task; private Failed failed; private long retryAfter; private String stage = "NOT_STARTED";
    FrontierV3OwnedProductionPlanning(Runnable ready) { this.ready = ready; }
    Optional<HouseholdProductionJob> advance(FrontierV3ResidentEnvironment environment, Input input, long tick) {
        if (failed != null) { if (failed.matches(input)) return Optional.empty(); clear(); }
        if (task != null && (!task.input.authority().equals(input.authority()) || !task.input.body().location().equals(input.body().location())
                || task.input.geometry().bootstrap() != input.geometry().bootstrap())) clear();
        if (task == null) { if (tick < retryAfter) return Optional.empty(); task = new Planning(input, tick); stage = "SELECTING_SUPPLIED_STATION"; }
        var cursor = task;
        if (cursor.future == null || cursor.future.isDone()) { cursor.latest = input.geometry(); cursor.latestInput = input; }
        if (cursor.continuation.awaitingInputs() && !cursor.continuation.inputsReady()
                && KnownPedestrianRouteKnowledge.sameGeometryInputs(cursor.geometry, cursor.latest)
                && cursor.offered.equals(offers(input))) return Optional.empty();
        if (cursor.future != null) {
            if (!cursor.continuation.completed(cursor.future)) return Optional.empty();
            var result = cursor.continuation.read(cursor.future);
            if (result instanceof FrontierV3PreparationContinuation.Result.Failed<PedestrianRoutePlanning.Prepared<Optional<Step>>> failed) {
                var fault = failed.failure();
                var failure = new Failed(cursor.input.authority(), cursor.input.body().location(), List.copyOf(cursor.offered), new PreparationState(input.authority().owner().subject(),
                        cursor.key.command(), fault.state(), Optional.of(fault.condition()), fault.description()));
                clear(); this.failed = failure; stage = fault.state();
                return Optional.empty();
            }
            var step = ((FrontierV3PreparationContinuation.Result.Completed<PedestrianRoutePlanning.Prepared<Optional<Step>>>) result).value();
            var attempt = cursor.continuation.consume(cursor.future); cursor.future = null;
            if (step.observation().result().isPresent()) {
                var offered = step.observation().result().orElseThrow().job();
                if (offered.isPresent()) {
                    var job = offered.orElseThrow();
                    var station = input.stations().stream().filter(value -> value.station().equals(job.station())
                            && (value.supply().filter(value2 -> value2.output().equals(job.outputId())).isPresent()
                                || job.processing().isPresent() && value.parkedOperation(input.geometry().bootstrap().ruleset().production())
                                    .filter(operation -> operation.samePlan(job.operation())).isPresent())
                            && ready(input, value)).findFirst();
                    clear(); stage = "SUPPLIED_ORDER_READY";
                    return station.isPresent() && !input.busyStations().contains(job.station().id()) ? offered : Optional.empty();
                }
                if (cursor.exhausted) { clear(); retryAfter = tick + 40; stage = "AWAITING_STATION_SUPPLY"; }
                return Optional.empty();
            }
            cursor.continuation.awaitInputs(attempt, cursor.key, step, "PRODUCTION_WORKER_NAVIGATION_INPUT", tick, ready); return Optional.empty();
        }
        var view = PedestrianRoutePlanning.readView(); var reads = FrontierV3ResidentNavigation.nativeReads(cursor.key);
        environment.<PedestrianRoutePlanning.Prepared<Optional<Step>>>prepareAssignedSlices(cursor.key.owner(), cursor.key.command(), ScheduledExecutionUrgency.ORDINARY, () -> {
            return PedestrianRoutePlanning.forLocalActivityPreparation(() -> FrontierV3ResidentNavigation.captureStep(view, reads,
                    () -> FrontierWorldState.duringUnpublishedTransition(() -> ImmutablePlanningScope.within(cursor::advance))));
        }).ifPresent(future -> { cursor.future = future; cursor.continuation.submitted(future, "PRODUCTION_WORKER_PREPARATION", tick, ready); });
        return Optional.empty();
    }
    String diagnostic() {
        var cursor = task;
        var station = cursor != null && cursor.station < cursor.stations.size() ? cursor.stations.get(cursor.station).value() : "";
        return ",\"productionPlannerStage\":\"" + stage + "\",\"productionPlannerRouteWait\":" + (cursor != null && cursor.continuation.awaitingInputs())
                + ",\"productionPlannerStation\":" + JSON.toJson(station)
                + ",\"productionPlannerFuture\":" + JSON.toJson(cursor == null || cursor.future == null ? "ABSENT" : cursor.future.isDone() ? "READY" : "PENDING")
                + ",\"productionPlannerRouteWaitDetails\":" + JSON.toJson(cursor == null ? Map.of("registered", false) : FrontierV3ResidentNavigation.diagnostic(cursor.key));
    }
    long nextReviewTick(long tick) { return Math.max(tick + 1, retryAfter); }
    Optional<PreparationState> observation() {
        if (failed != null) return Optional.of(failed.observation());
        var cursor = task; if (cursor == null) return Optional.empty();
        var wait = cursor.continuation.observation();
        return Optional.of(new PreparationState(cursor.input.authority().owner().subject(), cursor.key.command(),
                wait.map(FrontierV3PreparationContinuation.Observation::state).orElse(stage),
                wait.map(FrontierV3PreparationContinuation.Observation::condition), ""));
    }
    void clear() { var old = task; task = null; failed = null; if (old != null) { old.continuation.clear(); if (old.future != null) old.future.cancel(false); FrontierV3ResidentNavigation.releaseNative(old.key); } }
}
