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
    /** A remaining quantity changes the manifest, not the road to the same port.
     * Payload identity contains only the immutable material kind or exact item. */
    private record RequestKey(CanonicalOwnerId requester, SubjectId id, CargoDeliveryNeed.Route route, Object payload) {
        static RequestKey of(CargoDeliveryNeed need) {
            return new RequestKey(need.requester(), need.id(), need.route(), switch (need.payload()) {
                case CargoDeliveryNeed.Material material -> material.kind();
                case CargoDeliveryNeed.Equipment equipment -> equipment;
            });
        }
    }
    record RequestOrder(CanonicalOwnerId requester, SubjectId id) implements Comparable<RequestOrder> {
        static RequestOrder of(CargoDeliveryNeed need) { return new RequestOrder(need.requester(), need.id()); }
        @Override public int compareTo(RequestOrder other) {
            return Comparator.comparing((RequestOrder value) -> value.requester().world().value())
                    .thenComparingInt(value -> value.requester().kind().wireTag())
                    .thenComparing(value -> value.requester().subject()).thenComparing(RequestOrder::id).compare(this, other);
        }
    }
    private record Step(Optional<LogisticsJob> job) { }
    record PreparationEvent(String phase, String reason, Map<String, Object> facts) { }
    private record Completion(Object future, long atNanos) { }
    private static final java.util.concurrent.atomic.AtomicLong LIFETIMES = new java.util.concurrent.atomic.AtomicLong();
    private record PickupEffort(int quantity, long distance) { }
    /** Discovery order only; geometry, custody and the actual manifest are
     * still validated separately. Compare fractions without rounding. */
    static int comparePickupEffort(long leftDistance, int leftQuantity, long rightDistance, int rightQuantity) {
        if (leftDistance < 0 || rightDistance < 0 || leftQuantity < 1 || rightQuantity < 1 || leftQuantity > 64 || rightQuantity > 64)
            throw new IllegalArgumentException("invalid bounded pickup offer");
        return Long.compare(Math.multiplyExact(Math.max(1L, leftDistance), rightQuantity),
                Math.multiplyExact(Math.max(1L, rightDistance), leftQuantity));
    }
    private record Observation(int need, int source, int contact, int receiver, int receiverContact, String gate,
            long geometryRefreshes, Optional<PedestrianRouteCandidates.Progress> sourceProgress, Optional<PedestrianRouteCandidates.Progress> receiverProgress) { }
    private final class Planning {
        final long lifetime = LIFETIMES.incrementAndGet();
        volatile Completion completed;
        long readyWaitMillis = -1;
        final Input input; final SubjectId claim, cargoAccount; final ResidentAuthorityChange.Acquire admission;
        final PedestrianPreparationWaitIndex.Key key;
        volatile FrontierWorldState geometry, latest;
        KnownPedestrianRouteKnowledge knowledge;
        CompletableFuture<PedestrianRoutePlanning.Prepared<Optional<Step>>> future;
        final List<CargoDeliveryNeed> needs;
        int need, sourceIndex, sourceContact, receiverIndex, receiverContact;
        List<ShipmentEndpoint> sources, receivers;
        List<SurfaceAnchor> sourceContacts;
        PedestrianRouteCandidates<SurfaceAnchor> sourceApproaches;
        PedestrianAlternativeRoutes<ShipmentEndpoint> receiverApproaches;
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
            sourceIndex = 0; sourceContact = 0; receiverIndex = 0; receiverContact = 0; sourceContacts = null; sourceApproaches = null; receiverApproaches = null; pickup = null; portion = null;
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
            var pickups = new HashMap<SubjectId, PickupEffort>();
            if (source && need.payload() instanceof CargoDeliveryNeed.Material material) {
                for (var value : input.sources().values()) {
                    if (!ResourceStorageSelection.permitsWithdrawal(value.container(), input.owner().owner().subject(), roles)) continue;
                    // TAKE chooses one account, not the sum of a container's
                    // accounts. Rank exactly the load that this trip can carry.
                    int available = FungibleResourceCustodySupport.accountsAt(input.stock().resources(), value.container().storage().orElseThrow().endpoint().custody()).stream()
                            .mapToInt(account -> pickupQuantity(account, kind)).max().orElse(0);
                    if (available == 0) continue;
                    var pickup = value.container().storage().orElseThrow().endpoint().station().support();
                    long distance = origin.manhattanDistance(pickup);
                    if (need.route() instanceof CargoDeliveryNeed.Supply supply) distance += pickup.manhattanDistance(supply.receiving().station().support());
                    pickups.put(value.container().id(), new PickupEffort(Math.min(material.quantity(), available), distance));
                }
            }
            return input.sources().values().stream().filter(value -> source ? ResourceStorageSelection.permitsWithdrawal(value.container(), input.owner().owner().subject(), roles)
                        : ResourceStorageSelection.permits(value.container(), input.owner().owner().subject(), kind, roles))
                    // Empty/claimed stores cannot supply this immutable offer. Exclude them
                    // before constructing passage geometry or spending route-selection turns.
                    // The selected portion is checked again against current stock at admission.
                    .filter(value -> !source || !(need.payload() instanceof CargoDeliveryNeed.Material)
                        || pickups.containsKey(value.container().id()))
                    .sorted((left, right) -> {
                        if (source && need.payload() instanceof CargoDeliveryNeed.Material && need.route() instanceof CargoDeliveryNeed.Supply) {
                            var a = pickups.get(left.container().id()); var b = pickups.get(right.container().id());
                            int effort = comparePickupEffort(a.distance(), a.quantity(), b.distance(), b.quantity());
                            if (effort != 0) return effort;
                        }
                        int distance = Long.compare(left.surface().position().manhattanDistance(origin), right.surface().position().manhattanDistance(origin));
                        return distance != 0 ? distance : left.container().id().compareTo(right.container().id());
                    }).map(value -> value.container().storage().orElseThrow().endpoint()).toList();
        }
        private int pickupQuantity(CustodyAccount account, String kind) {
            return FungibleResourceCustodySupport.unclaimedQuantity(input.stock().resources(), account.id(), input.owner().owner().subject(), kind,
                    input.owner().unavailablePickupLots(account));
        }
        private List<SurfaceAnchor> contacts(ShipmentEndpoint endpoint) {
            if (endpoint instanceof ShipmentEndpoint.ProductionPort station)
                return needs.get(need).payload() instanceof CargoDeliveryNeed.Material
                        ? ProductionInteractionStations.potential(station.spec(), input.body().location().navigationProfile())
                        : List.of(endpoint.station());
            var source = input.sources().get(endpoint.containerId());
            return source == null ? List.of() : StorageInteractionStations.potential(source.surface().position(), endpoint.station());
        }
        private boolean supported(SurfaceAnchor point) { return knowledge.surfacesAt(point.x(), point.z()).contains(point) && knowledge.clearStation(point); }
        Optional<Step> advance() {
            var budget = PreparationSliceBudget.bounded(128);
            while (budget.tryAcquire()) {
                var result = advanceOne(budget);
                if (result.isPresent()) PedestrianRoutePlanning.retireCompletedReadPhase();
                observation = new Observation(need, sourceIndex, sourceContact, receiverIndex, receiverContact,
                        result.isEmpty() ? "WAITING_ROUTE" : need >= needs.size() ? "NO_DELIVERY" : pickup == null ? "SELECTING_SOURCE" : "SELECTING_RECEIVER",
                        geometryRefreshes, Optional.ofNullable(sourceApproaches).map(PedestrianRouteCandidates::progress), Optional.ofNullable(receiverApproaches).map(PedestrianAlternativeRoutes::progress));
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
                            .filter(value -> pickupQuantity(value, material.kind()) > 0)
                            .max(Comparator.comparingInt(value -> pickupQuantity(value, material.kind()))).orElse(null);
                    if (account == null) { nextSource(); return Optional.of(new Step(Optional.empty())); }
                    int count = Math.min(material.quantity(), pickupQuantity(account, material.kind()));
                    portion = FungibleResourceCustodySupport.selectAtAccount(resources, account.id(), input.owner().owner().subject(), material.kind(), count,
                            input.owner().unavailablePickupLots(account)).orElse(null);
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
            if (receiverApproaches == null) receiverApproaches = new PedestrianAlternativeRoutes<>(receivers, this::contacts, 8);
            var chosen = receiverApproaches.advance(candidate -> {
                receiverIndex = candidate.alternativeIndex(); receiverContact = candidate.contactIndex(); var point = candidate.station();
                return supported(point) ? Optional.of(knowledge.routeRequest(pickupContact, point, PedestrianRouteExtent.COMPLETE)) : Optional.empty();
            }, budget);
            if (chosen.isEmpty()) return Optional.empty();
            if (chosen.orElseThrow().isEmpty()) { nextSource(); return Optional.of(new Step(Optional.empty())); }
            var selectedContact = chosen.orElseThrow().orElseThrow().value();
            var receiving = selectedContact.alternative(); var receivingContact = selectedContact.station(); LogisticsJob.Cargo cargo;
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
            pickup = null; pickupContact = null; receiverIndex = 0; receiverContact = 0; receiverApproaches = null;
        }
        private void next() { need++; sources = null; receivers = null; pickup = null; portion = null; knowledge = null; sourceApproaches = null; receiverApproaches = null; }
    }
    private static ResourceCustody.Container container(ShipmentEndpoint endpoint) {
        if (!(endpoint.custody() instanceof ResourceCustody.Container custody)) throw new IllegalArgumentException("pedestrian delivery requires a declared container endpoint");
        return custody;
    }
    private final Runnable ready;
    private final Runnable preparedReady;
    private final java.util.function.Consumer<PreparationEvent> observer;
    private final Map<RequestKey, Planning> tasks = new LinkedHashMap<>();
    private final Map<RequestKey, Long> retryAfter = new HashMap<>();
    private Input witness;
    private Planning observed;
    private final FrontierV3FairTurn<RequestOrder> turns = new FrontierV3FairTurn<>();
    private final FrontierV3FairTurn<RequestOrder> discoveryTurns;
    FrontierV3OwnedLogisticsPlanning(Runnable ready, Runnable preparedReady, FrontierV3FairTurn<RequestOrder> discoveryTurns,
            java.util.function.Consumer<PreparationEvent> observer) {
        this.ready = ready; this.preparedReady = Objects.requireNonNull(preparedReady); this.discoveryTurns = Objects.requireNonNull(discoveryTurns);
        this.observer = Objects.requireNonNull(observer);
    }
    Optional<LogisticsJob> advance(FrontierV3ResidentEnvironment environment, Input input, long tick) {
        var needs = currentNeeds(input);
        if (needs.isEmpty()) return Optional.empty();
        var runnable = needs.stream().filter(value -> runnable(value, tick)).toList();
        // Keep a finite completion cohort, then service the home's retained
        // discovery order even when existing metadata slices keep completing.
        var selected = turns.nextReady(runnable, RequestOrder::of, value -> completed(tasks.get(RequestKey.of(value))),
                () -> discoveryTurns.next(runnable, RequestOrder::of));
        if (selected.isPresent()) {
            var need = selected.orElseThrow();
            var cursor = tasks.computeIfAbsent(RequestKey.of(need), ignored -> new Planning(input, need)); observed = cursor;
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
    private List<CargoDeliveryNeed> currentNeeds(Input input) {
        if (witness != null) {
            if (!witness.authority().equals(input.authority())) clear("WITNESS_AUTHORITY");
            else if (!witness.body().location().equals(input.body().location())) clear("WITNESS_BODY_LOCATION");
            else if (witness.geometry().bootstrap() != input.geometry().bootstrap()) clear("WITNESS_BOOTSTRAP");
        }
        if (witness != null && (witness.stock().revision() != input.stock().revision() || !witness.needs().equals(input.needs())
                || !KnownPedestrianRouteKnowledge.sameGeometryInputs(witness.geometry(), input.geometry()))) retryAfter.clear();
        witness = input;
        var needs = input.needs().stream().flatMap(value -> value.remainingAfter(input.owner().jobs().values()).stream()).distinct().toList();
        var keys = needs.stream().map(RequestKey::of).collect(java.util.stream.Collectors.toSet());
        tasks.entrySet().removeIf(entry -> {
            if (keys.contains(entry.getKey())) return false;
            boolean raw = input.needs().stream().map(RequestKey::of).anyMatch(entry.getKey()::equals);
            event("RETIRED", raw ? "RESIDUAL_COVERED" : "RAW_NEED_ABSENT", entry.getValue());
            retire(entry.getValue()); return true;
        });
        retryAfter.keySet().retainAll(keys);
        if (needs.isEmpty()) clear("NO_UNCOVERED_NEEDS");
        return needs;
    }
    /** Adopt one existing result or route wake, then enqueue at most one next
     * slice of that same cursor. No candidate discovery or calculation runs here. */
    Optional<LogisticsJob> advanceCompleted(FrontierV3ResidentEnvironment environment, Input input, long tick) {
        var needs = currentNeeds(input);
        var finished = needs.stream().filter(need -> continuationReady(tasks.get(RequestKey.of(need)))).toList();
        var selected = turns.next(finished, RequestOrder::of);
        if (selected.isEmpty()) return Optional.empty();
        var need = selected.orElseThrow(); var key = RequestKey.of(need);
        var cursor = tasks.get(key); observed = cursor;
        try {
            var offer = cursor.future != null ? harvest(input, tick, cursor) : Optional.<LogisticsJob>empty();
            // Harvest can retire this cursor. A current need alone cannot revive it.
            if (offer.isEmpty() && tasks.get(key) == cursor && cursor.future == null && runnable(need, tick))
                return advance(environment, input, tick, cursor);
            return offer;
        } finally {
            if (readyContinuation()) preparedReady.run();
            // Queue admission refusal leaves a CPU cursor with no external wake.
            // Retain the ordinary retry instead of spinning the completion lane.
            if (witness != null && needs.stream().anyMatch(value -> runnable(value, tick))) ready.run();
        }
    }
    private static boolean completed(Planning cursor) { return cursor != null && cursor.future != null && cursor.future.isDone(); }
    private static boolean continuationReady(Planning cursor) {
        return completed(cursor) || cursor != null && cursor.future == null && cursor.waiting && FrontierV3ResidentNavigation.nativeReady(cursor.key);
    }
    boolean completed() { return tasks.values().stream().anyMatch(FrontierV3OwnedLogisticsPlanning::completed); }
    boolean readyContinuation() { return tasks.values().stream().anyMatch(FrontierV3OwnedLogisticsPlanning::continuationReady); }
    private void signalContinuation() { preparedReady.run(); ready.run(); }
    private boolean runnable(CargoDeliveryNeed need, long tick) {
        var key = RequestKey.of(need);
        if (tick < retryAfter.getOrDefault(key, Long.MIN_VALUE)) return false;
        var task = tasks.get(key);
        return task == null || task.future != null && task.future.isDone()
                || task.future == null && (!task.waiting || FrontierV3ResidentNavigation.nativeReady(task.key)
                    || !KnownPedestrianRouteKnowledge.sameGeometryInputs(task.geometry, witness.geometry()));
    }
    private Optional<LogisticsJob> advance(FrontierV3ResidentEnvironment environment, Input input, long tick, Planning cursor) {
        if (cursor.future == null) cursor.latest = input.geometry();
        if (cursor.waiting && !FrontierV3ResidentNavigation.nativeReady(cursor.key) && KnownPedestrianRouteKnowledge.sameGeometryInputs(cursor.geometry, cursor.latest)) return Optional.empty();
        cursor.waiting = false;
        if (cursor.future != null) return harvest(input, tick, cursor);
        var view = PedestrianRoutePlanning.readView(); var reads = FrontierV3ResidentNavigation.nativeReads(cursor.key);
        environment.<PedestrianRoutePlanning.Prepared<Optional<Step>>>prepareOwnerSlices(cursor.key.owner(), ScheduledExecutionUrgency.ORDINARY, () -> {
            if (!cursor.needs.getFirst().route().home().equals(cursor.input.owner().owner().subject()))
                throw new IllegalArgumentException("internal delivery declares another settlement");
            return PedestrianRoutePlanning.forLocalActivityPreparation(() -> FrontierV3ResidentNavigation.captureStep(view, reads,
                    () -> FrontierWorldState.duringUnpublishedTransition(() -> ImmutablePlanningScope.within(cursor::advance))));
        }).ifPresent(future -> {
            cursor.future = future;
            future.whenComplete((ignored, error) -> { cursor.completed = new Completion(future, System.nanoTime()); signalContinuation(); });
        });
        return Optional.empty();
    }
    private Optional<LogisticsJob> harvest(Input input, long tick, Planning cursor) {
        if (!cursor.future.isDone()) return Optional.empty(); var result = cursor.future.join();
        var completion = cursor.completed;
        cursor.readyWaitMillis = completion != null && completion.future() == cursor.future
                ? Math.max(0, (System.nanoTime() - completion.atNanos()) / 1_000_000) : -1;
        cursor.future = null; event("COMPLETED", "RESULT_READY", cursor);
        if (result.observation().result().isPresent()) {
            var job = result.observation().result().orElseThrow().job();
            if (job.isPresent()) {
                var selected = job.orElseThrow();
                var current = input.needs().stream().flatMap(value -> value.remainingAfter(input.owner().jobs().values()).stream())
                        .filter(value -> RequestKey.of(value).equals(RequestKey.of(cursor.needs.getFirst()))).findFirst();
                var refreshed = current.flatMap(value -> forCurrentNeed(cursor.needs.getFirst(), value, selected));
                if (refreshed.isEmpty()) { retry(cursor, input, tick, "NEED_CHANGED"); return Optional.empty(); }
                var offered = refreshed.orElseThrow();
                if (!sourceCurrent(offered, input.stock())) {
                    retry(cursor, input, tick, "SOURCE_CHANGED"); return Optional.empty();
                }
                clear("OFFER_SELECTED"); return Optional.of(offered);
            }
            FrontierV3ResidentNavigation.retainNativeReads(cursor.key, result);
            if (cursor.need >= cursor.needs.size()) {
                retry(cursor, input, tick, "EXHAUSTED");
            }
            return Optional.empty();
        }
        cursor.waiting = FrontierV3ResidentNavigation.awaitNative(cursor.key, result, this::signalContinuation); return Optional.empty();
    }
    private boolean sourceCurrent(LogisticsJob job, ResourceStockState stock) {
        if (job.cargo() instanceof LogisticsJob.Materials material) {
            try { ResourceStockTransferScope.requireSourcePlanningEvidence(stock, material.trip().take()); }
            catch (IllegalArgumentException changed) { return false; }
        }
        return true;
    }
    /** Refresh only an unadmitted manifest. Its route, grant and real source
     * evidence remain subject to the existing current-state admission checks. */
    static Optional<LogisticsJob> forCurrentNeed(CargoDeliveryNeed planned, CargoDeliveryNeed current, LogisticsJob offered) {
        if (!RequestKey.of(planned).equals(RequestKey.of(current)) || !offered.requester().equals(current.requester()) || !offered.request().equals(current.id())) return Optional.empty();
        if (current.payload() instanceof CargoDeliveryNeed.Equipment equipment)
            return offered.cargo() instanceof LogisticsJob.Equipment item && item.item().equals(equipment.item()) ? Optional.of(offered) : Optional.empty();
        if (!(offered.cargo() instanceof LogisticsJob.Materials materials)) return Optional.empty();
        var wanted = (CargoDeliveryNeed.Material) current.payload(); var trip = materials.trip();
        var take = (ActorContainerItemOrder.Portion.Fungible) trip.take().portion();
        var place = (ActorContainerItemOrder.Portion.Fungible) trip.place().portion();
        if (!take.itemKind().equals(wanted.kind()) || !place.itemKind().equals(wanted.kind()) || !take.lotQuantities().equals(place.lotQuantities())) return Optional.empty();
        int quantity = take.lotQuantities().values().stream().mapToInt(Integer::intValue).sum();
        if (quantity <= wanted.quantity()) return Optional.of(offered);
        int remaining = wanted.quantity(); var portion = new TreeMap<SubjectId, Integer>();
        for (var entry : new TreeMap<>(take.lotQuantities()).entrySet()) {
            int count = Math.min(remaining, entry.getValue()); portion.put(entry.getKey(), count); remaining -= count;
            if (remaining == 0) break;
        }
        var nextTake = trip.take().withPortion(new ActorContainerItemOrder.Portion.Fungible(take.sourceAccountId(), take.sourceCustody(), take.destinationAccountId(), take.destinationCustody(), take.claimId(), take.itemKind(), portion));
        var nextPlace = trip.place().withPortion(new ActorContainerItemOrder.Portion.Fungible(place.sourceAccountId(), place.sourceCustody(), place.destinationAccountId(), place.destinationCustody(), place.claimId(), place.itemKind(), portion));
        return Optional.of(offered.cargo(new LogisticsJob.Materials(new CargoTrip(nextTake, nextPlace)), offered.phase()));
    }
    private void retry(Planning cursor, Input input, long tick, String reason) {
        event("RETIRED", reason, cursor);
        var key = RequestKey.of(cursor.needs.getFirst()); tasks.remove(key); retire(cursor);
        retryAfter.put(key, tick + Math.max(1, input.geometry().bootstrap().ruleset().cadence().resourceHarvestRetryInterval()));
    }
    Map<String, Object> observation() {
        return observed == null ? Map.of("gate", "NO_RETAINED_SELECTION") : observation(observed);
    }
    private Map<String, Object> observation(Planning current) {
        var view = current.observation;
        var facts = new LinkedHashMap<String, Object>();
        facts.put("lifetime", current.lifetime); facts.put("completionWaitMillis", current.readyWaitMillis);
        facts.put("gate", view.gate()); facts.put("need", view.need());
        facts.put("requests", tasks.size()); facts.put("requester", current.needs.getFirst().requester()); facts.put("request", current.needs.getFirst().id()); facts.put("source", view.source()); facts.put("contact", view.contact());
        facts.put("receiver", view.receiver()); facts.put("receiverContact", view.receiverContact()); facts.put("waiting", current.waiting);
        facts.put("preparationPending", current.future != null && !current.future.isDone()); facts.put("geometryRefreshes", view.geometryRefreshes());
        if (current.needs.getFirst().payload() instanceof CargoDeliveryNeed.Material material) {
            facts.put("plannedRequestQuantity", material.quantity());
            facts.put("currentRequestQuantity", witness == null ? -1 : witness.needs().stream().filter(value -> RequestKey.of(value).equals(RequestKey.of(current.needs.getFirst())))
                    .map(value -> ((CargoDeliveryNeed.Material) value.payload()).quantity()).findFirst().orElse(-1));
        }
        view.sourceProgress().ifPresent(value -> facts.put("sourceProgress", value)); view.receiverProgress().ifPresent(value -> facts.put("receiverProgress", value));
        return Map.copyOf(facts);
    }
    private void retire(Planning old) { if (old.future != null) old.future.cancel(false); FrontierV3ResidentNavigation.releaseNative(old.key); }
    private void event(String phase, String reason, Planning cursor) { observer.accept(new PreparationEvent(phase, reason, observation(cursor))); }
    void clear() { clear("OWNER_RELEASED"); }
    void clear(String reason) {
        tasks.values().forEach(cursor -> { event("RETIRED", reason, cursor); retire(cursor); });
        tasks.clear(); retryAfter.clear(); witness = null; observed = null;
    }
}
