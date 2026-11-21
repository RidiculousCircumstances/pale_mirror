package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** A neutral, resumable pedestrian delivery selector. It sees declared needs,
 * source custody and supported ports; it cannot select production recipes. */
final class FrontierV3OwnedLogisticsPlanning {
    record Input(FrontierWorldState geometry, LogisticsOwnerState owner, ResidentAuthorityState authority, ActorActuationFacts body,
            ResourceStockState stock, Map<SubjectId, ResourceStockGenesis.Source> sources, List<ExactEquipmentState> equipment, List<CargoDeliveryNeed> needs) { }
    private record Step(Optional<LogisticsJob> job) { }
    private record Observation(int need, int source, int contact, int receiver, int receiverContact, String gate,
            long geometryRefreshes, Optional<PedestrianRouteCandidates.Progress> sourceProgress, Optional<PedestrianRouteCandidates.Progress> receiverProgress) { }
    private final class Planning {
        final Input input; final SubjectId claim, cargoAccount; final ResidentAuthorityChange.Acquire admission;
        final PedestrianPreparationWaitIndex.Key key;
        volatile FrontierWorldState geometry, latest;
        KnownPedestrianRouteKnowledge knowledge;
        CompletableFuture<PedestrianRoutePlanning.Prepared<Optional<Step>>> future;
        final List<CargoDeliveryNeed> needs;
        int need, sourceIndex, sourceContact, receiverIndex, receiverContact;
        List<ShipmentEndpoint> sources, receivers;
        List<SurfaceAnchor> sourceContacts, receiverContacts;
        PedestrianRouteCandidates<SurfaceAnchor> sourceApproaches, receiverApproaches;
        ShipmentEndpoint pickup;
        SurfaceAnchor pickupContact;
        FungibleResourceCustodySupport.LotSelection portion;
        ActorItemSlot.Pocket pocket;
        boolean waiting;
        long geometryRefreshes;
        volatile Observation observation = new Observation(0, 0, 0, 0, 0, "SELECTING_NEED", 0, Optional.empty(), Optional.empty());
        Planning(Input input, CargoDeliveryNeed selected) {
            this.input = input; geometry = input.geometry(); latest = geometry;
            long sequence = input.authority().acceptedSequences().getOrDefault(input.owner().owner(), 0L) + 1;
            claim = new SubjectId("work:courier-" + input.authority().owner().subject().value().replace(':', '-') + "-" + sequence);
            cargoAccount = new SubjectId("custody:courier-" + input.authority().owner().subject().value().replace(':', '-') + "-" + sequence);
            admission = new ResidentAuthorityChange.Acquire(input.authority().owner(), new OwnerOperationId(input.owner().owner(), OwnerOperationId.Kind.ACTIVITY_ACQUIRE, sequence), input.authority().generation(),
                    Optional.empty(), new ResidentAuthorityChange.Activity(ActorActivityKind.COURIER, claim, ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.COURIER).interruption()),
                    ResidentAuthorityChange.Admission.VACANT, Optional.empty());
            needs = List.of(selected);
            key = new PedestrianPreparationWaitIndex.Key(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, input.owner().owner().subject()),
                    new CommandId("executor:courier-plan/" + claim.value().replace(':', '/') + "/" + UUID.nameUUIDFromBytes((selected.requester() + "\0" + selected.id()).getBytes(java.nio.charset.StandardCharsets.UTF_8))));
        }
        private void initialize(CargoDeliveryNeed selected) {
            var from = selected.route() instanceof CargoDeliveryNeed.Collect collect ? Optional.of(collect.pickup())
                    : selected.route() instanceof CargoDeliveryNeed.Relocate move ? Optional.of(move.pickup()) : Optional.<ShipmentEndpoint>empty();
            var to = selected.route() instanceof CargoDeliveryNeed.Supply supply ? Optional.of(supply.receiving())
                    : selected.route() instanceof CargoDeliveryNeed.Relocate move ? Optional.of(move.receiving()) : Optional.<ShipmentEndpoint>empty();
            sources = from.map(List::of).orElseGet(() -> stores(selected, true)); receivers = to.map(List::of).orElseGet(() -> stores(selected, false));
            sourceIndex = 0; sourceContact = 0; receiverIndex = 0; receiverContact = 0; sourceContacts = null; receiverContacts = null; sourceApproaches = null; receiverApproaches = null; pickup = null; portion = null;
            pocket = ActorConsumables.freePocket(input.stock().resources(), admission.target().subject()).orElse(null);
        }
        private List<ShipmentEndpoint> stores(CargoDeliveryNeed need, boolean source) {
            var roles = Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER);
            String kind = need.payload() instanceof CargoDeliveryNeed.Material material ? material.kind() : input.equipment().stream()
                    .filter(item -> item.owner().equals(((CargoDeliveryNeed.Equipment) need.payload()).item())).map(ExactEquipmentState::item).map(ExactItemStack::itemKind).findFirst().orElse(null);
            if (kind == null) return List.of();
            // Receiving follows pickup, not the courier's earlier departure.
            var origin = !source && need.route() instanceof CargoDeliveryNeed.Collect collect ? collect.pickup().station().support()
                    : input.body().location().supportingSurface().support();
            return input.sources().values().stream().filter(value -> source ? ResourceStorageSelection.permitsWithdrawal(value.container(), input.owner().owner().subject(), roles)
                        : ResourceStorageSelection.permits(value.container(), input.owner().owner().subject(), kind, roles))
                    // Empty/claimed stores cannot supply this immutable offer. Exclude them
                    // before constructing passage geometry or spending route-selection turns.
                    // The selected portion is checked again against current stock at admission.
                    .filter(value -> !source || !(need.payload() instanceof CargoDeliveryNeed.Material)
                        || FungibleResourceCustodySupport.accountsAt(input.stock().resources(), value.container().storage().orElseThrow().endpoint().custody()).stream()
                            .anyMatch(account -> input.stock().resources().unclaimedQuantity(account.id(), input.owner().owner().subject(), kind) > 0))
                    .filter(value -> !source || input.owner().jobs().values().stream().noneMatch(job -> job.cargo() instanceof LogisticsJob.Materials material
                        && material.trip().take().portion().itemKind().equals(kind) && material.trip().take().containerEndpoint().containerId().equals(value.container().id())
                        && (job.phase() == LogisticsJob.Phase.ADMITTING || job.phase() == LogisticsJob.Phase.TO_SOURCE || job.phase() == LogisticsJob.Phase.TAKE)))
                    .sorted(Comparator.comparingLong((ResourceStockGenesis.Source value) -> value.surface().position().manhattanDistance(origin))
                        .thenComparing(value -> value.container().id())).map(value -> value.container().storage().orElseThrow().endpoint()).toList();
        }
        private List<SurfaceAnchor> contacts(ShipmentEndpoint endpoint) {
            if (endpoint instanceof ShipmentEndpoint.ProductionPort station)
                return needs.get(need).payload() instanceof CargoDeliveryNeed.Material
                        ? ProductionInteractionStations.potential(station.spec(), input.body().location().navigationProfile())
                        : List.of(endpoint.station());
            var source = input.sources().get(endpoint.containerId());
            return source == null ? List.of() : StorageInteractionStations.potential(source.surface().position());
        }
        private boolean supported(SurfaceAnchor point) { return knowledge.surfacesAt(point.x(), point.z()).contains(point) && knowledge.clearStation(point); }
        Optional<Step> advance() {
            var budget = PreparationSliceBudget.bounded(128);
            while (budget.tryAcquire()) {
                var result = advanceOne(budget);
                if (result.isPresent()) PedestrianRoutePlanning.retireCompletedReadPhase();
                observation = new Observation(need, sourceIndex, sourceContact, receiverIndex, receiverContact,
                        result.isEmpty() ? "WAITING_ROUTE" : need >= needs.size() ? "NO_DELIVERY" : pickup == null ? "SELECTING_SOURCE" : "SELECTING_RECEIVER",
                        geometryRefreshes, Optional.ofNullable(sourceApproaches).map(PedestrianRouteCandidates::progress), Optional.ofNullable(receiverApproaches).map(PedestrianRouteCandidates::progress));
                if (result.isEmpty() || result.orElseThrow().job().isPresent() || need >= needs.size()) return result;
            }
            return Optional.of(new Step(Optional.empty()));
        }
        Optional<Step> advanceOne(PreparationSliceBudget budget) {
            if (!KnownPedestrianRouteKnowledge.sameGeometryInputs(geometry, latest)) {
                geometry = latest; knowledge = null; geometryRefreshes++;
                if (sourceApproaches != null) sourceApproaches.refreshDescriptions();
                if (receiverApproaches != null) receiverApproaches.refreshDescriptions();
            }
            if (need >= needs.size()) return Optional.of(new Step(Optional.empty())); var selected = needs.get(need);
            if (sources == null) { initialize(selected); return Optional.of(new Step(Optional.empty())); }
            if (selected.payload() instanceof CargoDeliveryNeed.Material && pocket == null) { next(); return Optional.of(new Step(Optional.empty())); }
            if (knowledge == null) {
                var passages = new ArrayList<>(PedestrianLocalDeparture.interiorPassages(geometry, input.owner().owner().subject(), input.body().location().supportingSurface()));
                sources.forEach(value -> passages.addAll(ShipmentEndpointComposition.passages(geometry, value)));
                receivers.forEach(value -> passages.addAll(ShipmentEndpointComposition.passages(geometry, value)));
                knowledge = PedestrianLocalDeparture.forOwnedResident(geometry, input.authority().profile().orElseThrow(), input.body(), passages);
            }
            if (pickup == null) {
                if (sourceIndex >= sources.size()) { next(); return Optional.of(new Step(Optional.empty())); }
                var source = sources.get(sourceIndex);
                if (sourceContacts == null) sourceContacts = contacts(source);
                if (selected.payload() instanceof CargoDeliveryNeed.Material material && portion == null) {
                    var resources = input.stock().resources();
                    var account = FungibleResourceCustodySupport.accountsAt(resources, source.custody()).stream()
                            .filter(value -> resources.unclaimedQuantity(value.id(), input.owner().owner().subject(), material.kind()) > 0)
                            .max(Comparator.comparingInt(value -> resources.unclaimedQuantity(value.id(), input.owner().owner().subject(), material.kind()))).orElse(null);
                    if (account == null) { nextSource(); return Optional.of(new Step(Optional.empty())); }
                    int count = Math.min(material.quantity(), resources.unclaimedQuantity(account.id(), input.owner().owner().subject(), material.kind()));
                    portion = FungibleResourceCustodySupport.selectAtAccount(resources, account.id(), input.owner().owner().subject(), material.kind(), count).orElse(null);
                    if (portion == null) { nextSource(); return Optional.of(new Step(Optional.empty())); }
                }
                if (selected.payload() instanceof CargoDeliveryNeed.Equipment equipment) {
                    var exact = input.equipment().stream().filter(value -> value.owner().equals(equipment.item())).findFirst().orElse(null);
                    if (exact == null || exact.reservation().isPresent() || exact.nativePending() || !(exact.item().custody() instanceof InventoryCustody.ContainerSlot slot)
                            || !slot.containerId().equals(source.containerId())) { next(); return Optional.of(new Step(Optional.empty())); }
                }
                if (sourceApproaches == null) sourceApproaches = new PedestrianRouteCandidates<>(sourceContacts.size(), 8);
                var chosen = sourceApproaches.advance(index -> {
                    sourceContact = Math.toIntExact(index); var point = sourceContacts.get(sourceContact);
                    return supported(point) ? Optional.of(new PedestrianRouteCandidates.Choice<>(point,
                            knowledge.routeRequest(input.body().location().supportingSurface(), point, PedestrianRouteExtent.COMPLETE))) : Optional.empty();
                }, budget);
                if (chosen.isEmpty()) return Optional.empty();
                if (chosen.orElseThrow().isEmpty()) { nextSource(); return Optional.of(new Step(Optional.empty())); }
                pickup = source; pickupContact = chosen.orElseThrow().orElseThrow().value(); sourceApproaches = null;
                return Optional.of(new Step(Optional.empty()));
            }
            if (receiverIndex >= receivers.size()) { next(); return Optional.of(new Step(Optional.empty())); }
            var destination = receivers.get(receiverIndex); if (receiverContacts == null) receiverContacts = contacts(destination);
            if (receiverApproaches == null) receiverApproaches = new PedestrianRouteCandidates<>(receiverContacts.size(), 8);
            var chosen = receiverApproaches.advance(index -> {
                receiverContact = Math.toIntExact(index); var point = receiverContacts.get(receiverContact);
                return supported(point) ? Optional.of(new PedestrianRouteCandidates.Choice<>(point,
                        knowledge.routeRequest(pickupContact, point, PedestrianRouteExtent.COMPLETE))) : Optional.empty();
            }, budget);
            if (chosen.isEmpty()) return Optional.empty();
            if (chosen.orElseThrow().isEmpty()) {
                receiverIndex++; receiverContact = 0; receiverContacts = null; receiverApproaches = null;
                return Optional.of(new Step(Optional.empty()));
            }
            var receiving = destination; var receivingContact = chosen.orElseThrow().orElseThrow().value(); LogisticsJob.Cargo cargo;
            if (selected.payload() instanceof CargoDeliveryNeed.Material material) {
                var carried = new ResourceCustody.Actor(admission.target().subject());
                var take = new ActorContainerItemOrder(claim, admission.target().subject(), ActorContainerItemOrder.Direction.TAKE,
                        new ActorContainerItemOrder.Portion.Fungible(portion.accountId(), pickup.custody(), cargoAccount, carried, Optional.empty(), material.kind(), portion.lotQuantities()),
                        pickup.pickupPort(), pickupContact, pocket, 2, 1);
                var place = new ActorContainerItemOrder(claim, admission.target().subject(), ActorContainerItemOrder.Direction.PLACE,
                        new ActorContainerItemOrder.Portion.Fungible(cargoAccount, carried, ContainerResourceAccounts.id(container(receiving)), receiving.custody(), Optional.empty(), material.kind(), portion.lotQuantities()),
                        receiving.receivingPort(), receivingContact, pocket, 4, 1);
                cargo = new LogisticsJob.Materials(new CargoTrip(take, place));
            } else cargo = new LogisticsJob.Equipment(((CargoDeliveryNeed.Equipment) selected.payload()).item(), pickup.withStation(pickupContact), receiving.withStation(receivingContact), Optional.empty(), Optional.empty());
            return Optional.of(new Step(Optional.of(new LogisticsJob(admission, selected.requester(), selected.id(), cargo, LogisticsJob.Phase.ADMITTING, input.body().location().supportingSurface(), Optional.empty(), 1))));
        }
        private void nextSource() {
            sourceIndex++; sourceContact = 0; sourceContacts = null; sourceApproaches = null; portion = null;
        }
        private void next() { need++; sources = null; receivers = null; pickup = null; portion = null; knowledge = null; sourceApproaches = null; receiverApproaches = null; }
    }
    private static ResourceCustody.Container container(ShipmentEndpoint endpoint) {
        if (!(endpoint.custody() instanceof ResourceCustody.Container custody)) throw new IllegalArgumentException("pedestrian delivery requires a declared container endpoint");
        return custody;
    }
    private final Runnable ready;
    private final Map<CargoDeliveryNeed, Planning> tasks = new LinkedHashMap<>();
    private final Map<CargoDeliveryNeed, Long> retryAfter = new HashMap<>();
    private Input witness;
    private Planning observed;
    private int nextNeed;
    FrontierV3OwnedLogisticsPlanning(Runnable ready) { this.ready = ready; }
    Optional<LogisticsJob> advance(FrontierV3ResidentEnvironment environment, Input input, long tick) {
        if (witness != null && (!witness.authority().equals(input.authority()) || !witness.body().location().equals(input.body().location())
                || witness.geometry().bootstrap() != input.geometry().bootstrap())) clear();
        if (witness != null && (witness.stock().revision() != input.stock().revision()
                || !KnownPedestrianRouteKnowledge.sameGeometryInputs(witness.geometry(), input.geometry()))) retryAfter.clear();
        witness = input;
        var needs = input.needs().stream().filter(value -> input.owner().jobs().values().stream().noneMatch(job ->
                job.requester().equals(value.requester()) && job.request().equals(value.id())
                || value.payload() instanceof CargoDeliveryNeed.Equipment item && job.cargo() instanceof LogisticsJob.Equipment carried && item.item().equals(carried.item())))
                .distinct().toList();
        tasks.entrySet().removeIf(entry -> { if (needs.contains(entry.getKey())) return false; retire(entry.getValue()); return true; });
        retryAfter.keySet().retainAll(needs);
        if (needs.isEmpty()) { clear(); return Optional.empty(); }
        for (int visit = 0; visit < needs.size(); visit++) {
            var need = needs.get(Math.floorMod(nextNeed++, needs.size()));
            if (!runnable(need, tick)) continue;
            var cursor = tasks.computeIfAbsent(need, value -> new Planning(input, value)); observed = cursor;
            try { return advance(environment, input, tick, cursor); }
            finally {
                // Waiting for one delivery never monopolizes the worker's discovery.
                // Only another runnable calculation queues a successor; all-external
                // waits and exhausted retry windows rely on their existing wakes.
                if (witness != null && needs.stream().anyMatch(value -> runnable(value, tick))) ready.run();
            }
        }
        return Optional.empty();
    }
    private boolean runnable(CargoDeliveryNeed need, long tick) {
        if (tick < retryAfter.getOrDefault(need, Long.MIN_VALUE)) return false;
        var task = tasks.get(need);
        return task == null || task.future != null && task.future.isDone()
                || task.future == null && (!task.waiting || FrontierV3ResidentNavigation.nativeReady(task.key)
                    || !KnownPedestrianRouteKnowledge.sameGeometryInputs(task.geometry, witness.geometry()));
    }
    private Optional<LogisticsJob> advance(FrontierV3ResidentEnvironment environment, Input input, long tick, Planning cursor) {
        if (cursor.future == null) cursor.latest = input.geometry();
        if (cursor.waiting && !FrontierV3ResidentNavigation.nativeReady(cursor.key) && KnownPedestrianRouteKnowledge.sameGeometryInputs(cursor.geometry, cursor.latest)) return Optional.empty();
        cursor.waiting = false;
        if (cursor.future != null) {
            if (!cursor.future.isDone()) return Optional.empty(); var result = cursor.future.join(); cursor.future = null;
            if (result.observation().result().isPresent()) {
                var job = result.observation().result().orElseThrow().job();
                if (job.isPresent()) {
                    var offered = job.orElseThrow();
                    if (input.owner().jobs().values().stream().anyMatch(value -> value.requester().equals(offered.requester()) && value.request().equals(offered.request()))
                            || input.needs().stream().noneMatch(value -> value.equals(cursor.needs.getFirst()))
                            || !sourceCurrent(offered, input.stock())) {
                        retry(cursor, input, tick); return Optional.empty();
                    }
                    clear(); return job;
                }
                FrontierV3ResidentNavigation.retainNativeReads(cursor.key, result);
                if (cursor.need >= cursor.needs.size()) {
                    retry(cursor, input, tick);
                }
                return Optional.empty();
            }
            cursor.waiting = FrontierV3ResidentNavigation.awaitNative(cursor.key, result, ready); return Optional.empty();
        }
        var view = PedestrianRoutePlanning.readView(); var reads = FrontierV3ResidentNavigation.nativeReads(cursor.key);
        environment.<PedestrianRoutePlanning.Prepared<Optional<Step>>>prepareOwnerSlices(cursor.key.owner(), ScheduledExecutionUrgency.ORDINARY, () -> {
            if (!cursor.needs.getFirst().route().home().equals(cursor.input.owner().owner().subject()))
                throw new IllegalArgumentException("internal delivery declares another settlement");
            var result = PedestrianRoutePlanning.forLocalActivityPreparation(() -> PedestrianRoutePlanning.prepare(view, reads,
                    () -> FrontierWorldState.duringUnpublishedTransition(() -> ImmutablePlanningScope.within(cursor::advance))));
            return result.observation().result().isPresent() || !result.observation().requests().isEmpty() ? Optional.of(result) : Optional.empty();
        }).ifPresent(future -> { cursor.future = future; future.whenComplete((ignored, error) -> ready.run()); });
        return Optional.empty();
    }
    private boolean sourceCurrent(LogisticsJob job, ResourceStockState stock) {
        if (job.cargo() instanceof LogisticsJob.Materials material) {
            try { ResourceStockTransferScope.requireSourceEvidence(stock, material.trip().take()); }
            catch (IllegalArgumentException changed) { return false; }
        }
        return true;
    }
    private void retry(Planning cursor, Input input, long tick) {
        var need = cursor.needs.getFirst(); tasks.remove(need); retire(cursor);
        retryAfter.put(need, tick + Math.max(1, input.geometry().bootstrap().ruleset().cadence().resourceHarvestRetryInterval()));
    }
    Map<String, Object> observation() {
        var current = observed; if (current == null) return Map.of("gate", "NO_RETAINED_SELECTION"); var view = current.observation;
        var facts = new LinkedHashMap<String, Object>();
        facts.put("gate", view.gate()); facts.put("need", view.need());
        facts.put("requests", tasks.size()); facts.put("requester", current.needs.getFirst().requester()); facts.put("request", current.needs.getFirst().id()); facts.put("source", view.source()); facts.put("contact", view.contact());
        facts.put("receiver", view.receiver()); facts.put("receiverContact", view.receiverContact()); facts.put("waiting", current.waiting);
        facts.put("preparationPending", current.future != null && !current.future.isDone()); facts.put("geometryRefreshes", view.geometryRefreshes());
        view.sourceProgress().ifPresent(value -> facts.put("sourceProgress", value)); view.receiverProgress().ifPresent(value -> facts.put("receiverProgress", value));
        return Map.copyOf(facts);
    }
    private void retire(Planning old) { if (old.future != null) old.future.cancel(false); FrontierV3ResidentNavigation.releaseNative(old.key); }
    void clear() { tasks.values().forEach(this::retire); tasks.clear(); retryAfter.clear(); witness = null; observed = null; nextNeed = 0; }
}
