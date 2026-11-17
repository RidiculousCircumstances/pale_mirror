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

/** Demand-driven manufacture reuses the actual stock-source cursor and shared resumable route
 * preparation. Its cursor survives unrelated stock publications. */
final class FrontierV3OwnedProductionPlanning {
    static final ProductionRecipe.Id RECIPE = BakeryRecipes.BREAD;
    record Input(FrontierWorldState geometry, CanonicalOwnerId controller, ResidentAuthorityState authority, ActorActuationFacts body,
            PersistentResourceStock.Indexed stock, Map<SubjectId,ResourceStockGenesis.Source> sources, List<ProductionStationOwnerState> stations,
            List<ResidentProfile> living, SettlementActivityState household, Set<SubjectId> busyStations, FrontierV3OwnedManufacturing.Input manufacturing) { }
    private record Need(String kind, int count, ActorContainerItemOrder.StationPort port) { }
    private record Result(boolean finished, Optional<HouseholdProductionJob> job) { }
    private final class Planning {
        final Input input;
        final long tick, sequence;
        SubjectId claim, outputLot;
        ProductionOperation existingOutput;
        ActorExecutionId execution;
        final PedestrianPreparationWaitIndex.Key key;
        final List<HouseholdProductionJob.Trip> trips = new ArrayList<>();
        final Map<SubjectId,Integer> inputLots = new TreeMap<>();
        List<Need> needs;
        ProductionRecipe recipe;
        ExactItemStack maintenanceTarget;
        ShipmentEndpoint maintenanceSource;
        boolean maintenanceParked;
        ProductionStationSpec station;
        KnownPedestrianRouteKnowledge knowledge;
        volatile FrontierWorldState geometry, latestGeometry;
        FrontierV3OwnedSupplyPlanning.Selection selected;
        CompletableFuture<PedestrianRoutePlanning.Prepared<Optional<Result>>> future;
        boolean waiting;
        volatile Observation observation = new Observation("SELECTING_RECIPE", 0, 0, false, "", "", 0, 0);
        int requested, readyRequests; boolean breadRequested; String supplyGate = "";
        void note(String stage) { observation = new Observation(stage, requested, readyRequests, breadRequested, recipe == null ? "" : recipe.id().value(), supplyGate, material, needs == null ? 0 : needs.size()); }
        int material, source, contact, batches = 1;
        List<ResourceStockGenesis.Source> receiving;
        List<SurfaceAnchor> contacts;
        Planning(Input input, long tick) {
            this.input = input; geometry = input.geometry(); latestGeometry = geometry;
            this.tick = tick; sequence = input.authority().acceptedSequences().getOrDefault(input.controller(), 0L) + 1;
            claim = new SubjectId("work:production-" + input.authority().owner().subject().value().replace(':', '-') + "-" + sequence);
            outputLot = new SubjectId("lot:production-" + input.authority().owner().subject().value().replace(':', '-') + "-" + sequence);
            execution = new ActorExecutionId(input.authority().owner().subject(), ActorActivityKind.PRODUCTION, claim, input.authority().generation() + 1);
            key = new PedestrianPreparationWaitIndex.Key(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, input.controller().subject()),
                    new CommandId("executor:production-plan/" + claim.value().replace(':', '/')));
        }
        SubjectId pocket(int index) { return new SubjectId("custody:production-" + execution.actorId().value().replace(':', '-') + "-" + sequence + "-" + index); }
        KnownPedestrianRouteKnowledge knowledge() { return knowledge(geometry); }
        KnownPedestrianRouteKnowledge knowledge(FrontierWorldState current) {
            var passages = new ArrayList<>(PedestrianLocalDeparture.interiorPassages(current, input.controller().subject(), input.body().location().supportingSurface()));
            passages.addAll(PedestrianLocalDeparture.interiorPassages(current, input.controller().subject(), station.workerStation()));
            input.sources().values().stream().filter(value -> value.container().storage().isPresent()).forEach(value ->
                    passages.addAll(ShipmentEndpointComposition.passages(current, value.container().storage().orElseThrow().endpoint())));
            return PedestrianLocalDeparture.forOwnedResident(current, input.authority().profile().orElseThrow(), input.body(), passages);
        }
        private Map<String, Integer> materialsAt(ProductionStationSpec candidate) {
            return OwnedProductionDemand.materialsAt(input.stock().state(), input.sources().values().stream().map(ResourceStockGenesis.Source::container).toList(), candidate);
        }
        Optional<Result> advance() {
            var latest = latestGeometry;
            if (!KnownPedestrianRouteKnowledge.sameGeometryInputs(geometry, latest)) { geometry = latest; knowledge = null; }
            var rules = input.geometry().bootstrap().ruleset(); var resources = input.stock().state().resources();
            if (needs != null && knowledge == null) knowledge = knowledge();
            if (needs == null) {
                var completed = input.stations().stream().filter(value -> !input.busyStations().contains(value.station().id()))
                        .filter(value -> value.machine().operation().filter(operation -> operation.transformed() && (rules.production().require(operation.recipeId()).outcome() instanceof ProductionRecipeOutcome.Fungible
                                || repairedOutput(value) || value.machine().outputAdmission().filter(ProductionOutputAdmission::acknowledged).isPresent())).isPresent())
                        .filter(value -> value.machine().outputAdmission().filter(ProductionOutputAdmission::acknowledged).isPresent() || repairedOutput(value)
                                || resources.accounts().containsKey(ContainerResourceAccounts.id(value.station().custody(ActorContainerItemOrder.StationPort.OUTPUT))))
                        .min(Comparator.comparing(value -> value.station().id())).orElse(null);
                if (completed != null) {
                    station = completed.station(); existingOutput = completed.machine().operation().orElseThrow(); claim = existingOutput.orderId(); outputLot = existingOutput.outputId();
                    execution = new ActorExecutionId(input.authority().owner().subject(), ActorActivityKind.PRODUCTION, claim, input.authority().generation() + 1);
                    recipe = rules.production().require(existingOutput.recipeId()); needs = List.of(); knowledge = knowledge(); return Optional.of(new Result(false, Optional.empty()));
                }
                var demand = input.manufacturing().calculate();
                requested = demand.requests().size(); readyRequests = Math.toIntExact(demand.requests().stream().filter(OwnedProductionDemand.Request::inputsReady).count());
                breadRequested = demand.requests().stream().anyMatch(request -> request.recipe().id().equals(BakeryRecipes.BREAD));
                note("SELECTING_READY_STATION");
                for (var request : demand.requests()) {
                    var selected = request.recipe();
                    var candidate = input.stations().stream().filter(value -> value.machine().operation().isEmpty() && value.machine().outputAdmission().isEmpty()
                            && !input.busyStations().contains(value.station().id()) && (request.maintenance().isEmpty()
                                || maintenanceFits(request.maintenance().orElseThrow(), value.station()))
                            && OwnedProductionDemand.executableBatches(rules, input.stock().state(), input.manufacturing().stores(), value, selected, request.batches(),
                                ResidentWorkStatistics.speedPermille(input.authority().profile().orElseThrow(), rules.workCatalog().require(selected.product().itemKind(), WorkOperation.PRODUCE), rules.workCatalog()), tick) > 0)
                            .map(ProductionStationOwnerState::station).filter(value -> selected.allocate(materialsAt(value), 1).isPresent())
                            .min(Comparator.comparingLong((ProductionStationSpec value) -> value.workerStation().manhattanDistance(input.body().location().supportingSurface()))
                                .thenComparing(ProductionStationSpec::id)).orElse(null);
                    if (candidate != null) {
                        recipe = selected; station = candidate; maintenanceTarget = request.maintenance().orElse(null);
                        if (maintenanceTarget != null) outputLot = maintenanceTarget.id();
                        batches = OwnedProductionDemand.executableBatches(rules, input.stock().state(), input.manufacturing().stores(),
                                input.stations().stream().filter(value -> value.station().equals(candidate)).findFirst().orElseThrow(), selected, request.batches(),
                                ResidentWorkStatistics.speedPermille(input.authority().profile().orElseThrow(), rules.workCatalog().require(selected.product().itemKind(), WorkOperation.PRODUCE), rules.workCatalog()), tick);
                        break;
                    }
                }
                if (station == null) { note("NO_READY_STATION"); return Optional.of(new Result(true, Optional.empty())); }
                needs = new ArrayList<>();
                var quantities = recipe.allocate(materialsAt(station), batches).orElseThrow().quantities();
                for (var item : new TreeMap<>(quantities).entrySet()) {
                    var account = ContainerResourceAccounts.id(station.custody(ActorContainerItemOrder.StationPort.INPUT));
                    int available = Math.min(item.getValue(), resources.accounts().containsKey(account) ? resources.unclaimedQuantity(account, input.controller().subject(), item.getKey()) : 0);
                    if (available > 0) FungibleResourceCustodySupport.selectAtAccount(resources, account, input.controller().subject(), item.getKey(), available).orElseThrow()
                            .lotQuantities().forEach((id, count) -> inputLots.merge(id, count, Math::addExact));
                    if (available < item.getValue()) needs.add(new Need(item.getKey(), item.getValue() - available, ActorContainerItemOrder.StationPort.INPUT));
                }
                if (recipe.requiresCombustion()) {
                    var installed = input.stations().stream().filter(value -> value.station().equals(station)).findFirst().orElseThrow();
                    int speed = ResidentWorkStatistics.speedPermille(input.authority().profile().orElseThrow(), rules.workCatalog().require(recipe.product().itemKind(), WorkOperation.PRODUCE), rules.workCatalog());
                    ProductionFuelPolicy.nextDelivery(rules.production(), rules.workCatalog(), recipe, installed.machine(), station, resources, input.controller().subject(),
                            input.sources().values().stream().filter(value -> value.surface().status() == ContainerSurfaceStatus.ACTIVE).map(ResourceStockGenesis.Source::container).toList(), batches, speed, tick)
                            .ifPresent(fuel -> needs.add(new Need(fuel.item(), Math.toIntExact(fuel.quantity()), ActorContainerItemOrder.StationPort.FUEL)));
                }
                knowledge = knowledge(); note("SELECTING_MATERIAL_SOURCE"); return Optional.of(new Result(false, Optional.empty()));
            }
            if (maintenanceTarget != null && maintenanceSource == null) {
                var slot = (InventoryCustody.ContainerSlot) maintenanceTarget.custody();
                ShipmentEndpoint endpoint;
                if (slot.containerId().equals(station.containerId()) && slot.slot() == station.maintenanceSlot().orElse(-1)) {
                    endpoint = maintenancePort(); maintenanceParked = true;
                } else {
                    var source = input.sources().get(slot.containerId()); if (source == null) return Optional.of(new Result(true, Optional.empty()));
                    var storage = new EquipmentContainerMove.Storage(source.container(), source.surface(), source.custody(),
                            EquipmentContainerMove.CapacityAuthority.INDEPENDENT_RESOURCE_OWNERS);
                    endpoint = EquipmentSourceAccess.pickup(storage, maintenanceTarget, input.geometry().bootstrap()).orElse(null);
                    if (endpoint == null) return Optional.of(new Result(true, Optional.empty()));
                    try { knowledge.plannedBetween(input.body().location().supportingSurface(), endpoint.station()); knowledge.plannedBetween(endpoint.station(), station.workerStation()); }
                    catch (KnownPedestrianNavigation.RouteUnavailable wait) {
                        if (wait.awaitable()) return Optional.empty();
                        return Optional.of(new Result(true, Optional.empty()));
                    }
                }
                maintenanceSource = endpoint;
            }
            if (material < needs.size()) {
                if (selected == null) { note("SELECTING_MATERIAL_SOURCE"); return Optional.of(new Result(false, Optional.empty())); }
                note("CHECKING_MATERIAL_ROUTE");
                try {
                    knowledge.plannedBetween(selected.order().station(), station.workerStation());
                    knowledge.plannedBetween(station.workerStation(), selected.order().station());
                } catch (KnownPedestrianNavigation.RouteUnavailable unavailable) {
                    if (unavailable.status() != PedestrianRouteResult.Status.NO_PATH) return Optional.empty();
                    return Optional.of(new Result(true, Optional.empty()));
                }
                var take = selected.order(); var portion = (ActorContainerItemOrder.Portion.Fungible) take.portion(); var need = needs.get(material);
                var destination = station.custody(need.port());
                var place = new ActorContainerItemOrder(claim, execution.actorId(), ActorContainerItemOrder.Direction.PLACE,
                        new ActorContainerItemOrder.Portion.Fungible(portion.destinationAccountId(), portion.destinationCustody(), ContainerResourceAccounts.id(destination), destination,
                                Optional.empty(), need.kind(), portion.lotQuantities()), new ActorContainerItemOrder.ContainerEndpoint.FungibleStation(station, need.port()),
                        station.workerStation(), take.actorSlot(), material * 10L + 4, 1);
                trips.add(new HouseholdProductionJob.Trip(take, place));
                if (need.port() == ActorContainerItemOrder.StationPort.INPUT) portion.lotQuantities().forEach((id, count) -> inputLots.merge(id, count, Math::addExact));
                selected = null; material++; return Optional.of(new Result(false, Optional.empty()));
            }
            note("SELECTING_OUTPUT_STORAGE");
            if (receiving == null) receiving = input.sources().values().stream().filter(value -> ResourceStorageSelection.permits(value.container(), input.controller().subject(), recipe.product().itemKind(),
                    !(recipe.outcome() instanceof ProductionRecipeOutcome.Fungible) ? Set.of(ResourceStorageRole.WAREHOUSE)
                            : Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER)))
                    .filter(value -> recipe.outcome() instanceof ProductionRecipeOutcome.Fungible || value.container().storage().orElseThrow().endpoint() instanceof ShipmentEndpoint.Storage)
                    .sorted(Comparator.comparing(value -> value.container().id())).toList();
            var budget = PreparationSliceBudget.bounded(128);
            while (source < receiving.size()) {
                var store = receiving.get(source);
                if (contacts == null) contacts = StorageInteractionStations.potential(store.surface().position());
                while (contact < contacts.size() && budget.tryAcquire()) {
                    var point = contacts.get(contact);
                    if (!knowledge.surfacesAt(point.x(), point.z()).contains(point) || !knowledge.clearStation(point)) { contact++; continue; }
                    try { knowledge.plannedBetween(station.workerStation(), point); }
                    catch (KnownPedestrianNavigation.RouteUnavailable unavailable) { if (unavailable.status() == PedestrianRouteResult.Status.NO_PATH) { contact++; continue; } return Optional.empty(); }
                    note("RESOURCE_OFFER_READY"); return Optional.of(new Result(true, Optional.of(job(store, point))));
                }
                if (contact < contacts.size()) return Optional.empty();
                source++; contact = 0; contacts = null;
            }
            note("NO_OUTPUT_STORAGE_STATION"); return Optional.of(new Result(true, Optional.empty()));
        }
        private boolean maintenanceFits(ExactItemStack item, ProductionStationSpec candidate) {
            if (!OwnedProductionDemand.maintenanceStationAvailable(input.manufacturing().equipment(), candidate, item)) return false;
            var slot = (InventoryCustody.ContainerSlot) item.custody();
            return input.stations().stream().noneMatch(value -> value.station().containerId().equals(slot.containerId())) || candidate.containerId().equals(slot.containerId());
        }
        private boolean repairedOutput(ProductionStationOwnerState station) {
            var operation = station.machine().operation().orElse(null);
            return operation != null && operation.transformed() && operation.inputCustody() instanceof ProductionOperation.RepairInput
                    && input.manufacturing().equipment().stream().filter(value -> value.owner().subject().equals(operation.outputId()) && !value.nativePending() && value.reservation().isEmpty())
                        .anyMatch(value -> value.currentItem().filter(item -> item.custody().equals(new InventoryCustody.ContainerSlot(station.station().containerId(), station.station().outputSlot()))).isPresent());
        }
        private ShipmentEndpoint.ProductionPort maintenancePort() {
            var facility = FrontierWorldStateSupport.settlement(input.geometry().bootstrap(), input.controller().subject()).structures().stream()
                    .filter(value -> value.id().equals(station.facilityId())).findFirst().orElseThrow();
            return new ShipmentEndpoint.ProductionPort(input.controller().subject(), station, ActorContainerItemOrder.StationPort.MAINTENANCE_TARGET,
                    SettlementWorkshopServicePort.forWorkplace(facility, station.workplaceId()).exteriorApproach());
        }
        private ProductionOperation operation() {
            var allocation = new ProductionOperation.FungibleInput(ContainerResourceAccounts.id(station.custody(ActorContainerItemOrder.StationPort.INPUT)),
                    existingOutput == null ? inputLots : existingOutput.inputCustody().materials().orElseThrow().lots(), Map.of());
            return existingOutput != null ? existingOutput : new ProductionOperation(
                    new ProductionOperation.Id(new SubjectId("production:owned-" + execution.actorId().value().replace(':', '-') + "-" + sequence)), station.id(), claim, recipe.id(),
                    maintenanceTarget == null ? allocation : new ProductionOperation.RepairInput(allocation,
                            new ExactItemStack(maintenanceTarget.id(), maintenanceTarget.economicOwnerId(), maintenanceTarget.itemKind(), 1,
                                new InventoryCustody.ContainerSlot(station.containerId(), station.maintenanceSlot().orElseThrow()), maintenanceTarget.condition())),
                    outputLot, Math.multiplyExact(recipe.inputUnitsPerBatch(), batches), Math.multiplyExact(recipe.product().quantity(), batches),
                    Optional.empty(), false, new ProductionOperation.SettlementInitiator(input.controller().subject()), Optional.empty());
        }
        private HouseholdProductionJob job(ResourceStockGenesis.Source store, SurfaceAnchor point) {
            var operation = operation();
            if (!(recipe.outcome() instanceof ProductionRecipeOutcome.Fungible)) {
                var facility = FrontierWorldStateSupport.settlement(input.geometry().bootstrap(), input.controller().subject()).structures().stream()
                        .filter(value -> value.id().equals(station.facilityId())).findFirst().orElseThrow();
                var service = SettlementWorkshopServicePort.forWorkplace(facility, station.workplaceId());
                var from = new ShipmentEndpoint.ProductionPort(input.controller().subject(), station, ActorContainerItemOrder.StationPort.OUTPUT, service.exteriorApproach());
                var destination = ((ShipmentEndpoint.Storage) store.container().storage().orElseThrow().endpoint()).withStation(point);
                return job(operation, new HouseholdProductionJob.EquipmentDelivery(new CanonicalOwnerId(input.controller().world(), CanonicalOwnerId.Kind.EXACT_CUSTODY, outputLot),
                        from, destination, Optional.empty(), Optional.empty()));
            }
            var slot = ActorConsumables.freePocket(input.stock().state().resources(), execution.actorId()).orElseThrow();
            var carried = pocket(needs.size()); var output = station.custody(ActorContainerItemOrder.StationPort.OUTPUT); var destination = new ResourceCustody.Container(store.container().id());
            var take = new ActorContainerItemOrder(claim, execution.actorId(), ActorContainerItemOrder.Direction.TAKE,
                    new ActorContainerItemOrder.Portion.Fungible(ContainerResourceAccounts.id(output), output, carried, new ResourceCustody.Actor(execution.actorId()), Optional.empty(),
                            recipe.product().itemKind(), Map.of(outputLot, operation.outputQuantity())), new ActorContainerItemOrder.ContainerEndpoint.FungibleStation(station, ActorContainerItemOrder.StationPort.OUTPUT),
                    station.workerStation(), slot, needs.size() * 10L + 2, 1);
            var place = new ActorContainerItemOrder(claim, execution.actorId(), ActorContainerItemOrder.Direction.PLACE,
                    new ActorContainerItemOrder.Portion.Fungible(carried, new ResourceCustody.Actor(execution.actorId()), ContainerResourceAccounts.id(destination), destination, Optional.empty(),
                            recipe.product().itemKind(), Map.of(outputLot, operation.outputQuantity())), new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(store.container().id()), point, slot, needs.size() * 10L + 4, 1);
            return job(operation, new HouseholdProductionJob.Delivery(new HouseholdProductionJob.Trip(take, place)));
        }
        private HouseholdProductionJob job(ProductionOperation operation, HouseholdProductionJob.Output output) {
            var request = new ResidentAuthorityChange.Acquire(input.authority().owner(), new OwnerOperationId(input.controller(), OwnerOperationId.Kind.ACTIVITY_ACQUIRE, sequence),
                    input.authority().generation(), Optional.empty(), new ResidentAuthorityChange.Activity(ActorActivityKind.PRODUCTION, claim,
                            ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.PRODUCTION).interruption()), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
            var maintenance = maintenanceTarget == null ? Optional.<HouseholdProductionJob.Maintenance>empty() : Optional.of(new HouseholdProductionJob.Maintenance(
                    new HouseholdProductionJob.EquipmentDelivery(new CanonicalOwnerId(input.controller().world(), CanonicalOwnerId.Kind.EXACT_CUSTODY, maintenanceTarget.id()),
                        maintenanceSource, maintenancePort(), Optional.empty(), Optional.empty()), maintenanceParked));
            return new HouseholdProductionJob(request, station, operation, trips, output, SettlementActivityState.Stage.ADMITTING, 0,
                    maintenance.filter(value -> !value.delivered()).isPresent() || !trips.isEmpty() ? HouseholdProductionJob.Phase.TO_SOURCE : HouseholdProductionJob.Phase.WORK,
                    input.body().location().supportingSurface(), Optional.empty(), tick, 1, Optional.empty(), maintenance);
        }
    }
    /** Read-only observation of the existing cursor, never a second calculation. */
    private record Observation(String stage, int requests, int readyRequests, boolean breadRequested, String recipe, String supplyGate, int material, int materials) { }
    private Observation last = new Observation("NOT_STARTED", 0, 0, false, "", "", 0, 0);
    String diagnostic() {
        var current = task; var view = current == null ? last : current.observation;
        return ",\"productionPlannerStage\":\"" + view.stage() + "\",\"productionPlannerRequests\":" + view.requests()
                + ",\"productionPlannerReadyRequests\":" + view.readyRequests() + ",\"productionPlannerBreadRequested\":" + view.breadRequested()
                + ",\"productionPlannerRecipe\":\"" + FrontierV3ServerDiagnostic.quote(view.recipe()) + "\",\"productionPlannerSupplyGate\":\"" + view.supplyGate() + "\""
                + ",\"productionPlannerMaterial\":" + view.material() + ",\"productionPlannerMaterials\":" + view.materials()
                + ",\"productionPlannerRouteWait\":" + (current != null && current.waiting)
                + ",\"productionPlannerFuturePending\":" + (current != null && current.future != null && !current.future.isDone());
    }
    private final FrontierV3OwnedSupplyPlanning supply;
    private final Runnable ready;
    private Planning task;
    private long retryAfter;
    FrontierV3OwnedProductionPlanning(Runnable ready) { this.ready = ready; supply = new FrontierV3OwnedSupplyPlanning(ready); }
    Optional<HouseholdProductionJob> advance(FrontierV3ResidentEnvironment environment, Input input, long tick) {
        if (task != null && (!task.input.authority().equals(input.authority()) || !task.input.body().location().equals(input.body().location())
                || task.input.geometry().bootstrap() != input.geometry().bootstrap())) clear();
        if (task == null) { if (tick < retryAfter) return Optional.empty(); task = new Planning(input, tick); }
        var cursor = task;
        cursor.latestGeometry = input.geometry();
        if (cursor.waiting && !FrontierV3ResidentNavigation.nativeReady(cursor.key)
                && KnownPedestrianRouteKnowledge.sameGeometryInputs(cursor.geometry, cursor.latestGeometry)) return Optional.empty();
        cursor.waiting = false;
        if (cursor.future != null) {
            if (!cursor.future.isDone()) return Optional.empty(); var step = cursor.future.join(); cursor.future = null;
            if (step.observation().result().isPresent()) {
                var result = step.observation().result().orElseThrow(); if (!result.finished()) return Optional.empty();
                clear(); if (result.job().isEmpty()) retryAfter = tick + 40;
                return result.job().filter(job -> job.materials().stream().allMatch(trip -> {
                    try { trip.take().requireSourceEvidence(input.stock().state().resources()); return true; } catch (IllegalArgumentException changed) { return false; }
                }));
            }
            cursor.waiting = true; FrontierV3ResidentNavigation.awaitNative(cursor.key, step, ready); return Optional.empty();
        }
        if (cursor.needs != null && cursor.material < cursor.needs.size() && cursor.selected == null) {
            var need = cursor.needs.get(cursor.material);
            var result = supply.advance(environment, new FrontierV3OwnedSupplyPlanning.Input(cursor.geometry, cursor.input.controller().subject(), cursor.execution,
                    cursor.material * 10L + 2, cursor.material + 1, cursor.pocket(cursor.material), need.kind(), cursor.input.body(), input.stock(), input.sources(),
                    cursor::knowledge, need.count(), need.count(), Set.of(), Optional.of(cursor.station.workerStation())), tick);
            cursor.supplyGate = result.gate(); cursor.note("SELECTING_MATERIAL_SOURCE");
            if (result.selected().isEmpty()) {
                if (result.gate().equals("NO_REACHABLE_STOCK_SOURCE") || result.gate().equals("NO_STOCK_POCKET")) { clear(); retryAfter = tick + 40; }
                return Optional.empty();
            }
            cursor.selected = result.selected().orElseThrow();
        }
        var view = PedestrianRoutePlanning.readView(); var reads = FrontierV3ResidentNavigation.nativeReads(cursor.key);
        environment.<PedestrianRoutePlanning.Prepared<Optional<Result>>>prepareOwnerSlices(cursor.key.owner(), ScheduledExecutionUrgency.ORDINARY, () -> {
            var step = PedestrianRoutePlanning.prepare(view, reads, () -> FrontierWorldState.duringUnpublishedTransition(() -> ImmutablePlanningScope.within(cursor::advance)));
            return step.observation().result().isPresent() || !step.observation().requests().isEmpty() ? Optional.of(step) : Optional.empty();
        }).ifPresent(future -> { cursor.future = future; future.whenComplete((ignored, error) -> ready.run()); });
        return Optional.empty();
    }
    long nextReviewTick(long tick) { return Math.max(tick + 1, retryAfter); }
    void clear() { supply.clear(); var old = task; task = null; if (old != null) { last = old.observation; if (old.future != null) old.future.cancel(false); FrontierV3ResidentNavigation.releaseNative(old.key); } }
}
