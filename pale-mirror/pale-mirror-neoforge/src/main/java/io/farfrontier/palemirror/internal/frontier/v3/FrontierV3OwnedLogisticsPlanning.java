package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.BlockInteractionReach;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.LocalHaul;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** One request-owned calculation per transfer/profile, followed by worker
 * matching. It owns neither resident authority nor stock reservations. */
final class FrontierV3OwnedLogisticsPlanning {
    private static final int SEARCH_ALTERNATIVES_PER_LEG = 2;
    record Worker(ResidentAuthorityState authority, ActorActuationFacts body) {
        Worker { if (!authority.owner().subject().equals(body.actorId()) || !authority.owner().world().equals(body.world())) throw new IllegalArgumentException("foreign courier facts"); }
        boolean available() { return available(authority); }
        static boolean available(ResidentAuthorityState authority) {
            return authority.alive() && authority.current().isEmpty() && authority.pending().isEmpty() && authority.continuations().isEmpty();
        }
    }
    record Input(FrontierWorldState geometry, LogisticsOwnerState owner, ResourceStockState stock,
            Map<SubjectId, ResourceStockGenesis.Source> sources, List<ExactEquipmentState> equipment,
            List<Worker> workers, List<CargoDeliveryNeed> needs, Set<SubjectId> buffers) {
        Input(FrontierWorldState geometry, LogisticsOwnerState owner, ResourceStockState stock,
                Map<SubjectId, ResourceStockGenesis.Source> sources, List<ExactEquipmentState> equipment,
                List<Worker> workers, List<CargoDeliveryNeed> needs) {
            this(geometry, owner, stock, sources, equipment, workers, needs, Set.of());
        }
    }
    private record RequestKey(CanonicalOwnerId requester, SubjectId id, CargoDeliveryNeed.Route route, Object payload, Optional<DeliveryObligation> obligation) {
        static RequestKey of(CargoDeliveryNeed need) {
            return new RequestKey(need.requester(), need.id(), need.route(), switch (need.payload()) {
                case CargoDeliveryNeed.Material material -> material.kind();
                case CargoDeliveryNeed.Equipment equipment -> equipment;
            }, need.obligation().map(value -> value.quantity(1)));
        }
    }
    record RequestOrder(CanonicalOwnerId requester, SubjectId id) implements Comparable<RequestOrder> {
        static RequestOrder of(CargoDeliveryNeed need) { return new RequestOrder(need.requester(), need.id()); }
        @Override public int compareTo(RequestOrder other) {
            return Comparator.comparing((RequestOrder value) -> value.requester().world().value())
                    .thenComparingInt(value -> value.requester().kind().wireTag()).thenComparing(value -> value.requester().subject()).thenComparing(RequestOrder::id).compare(this, other);
        }
    }
    private record Need(CargoDeliveryNeed value, UnitNavigationProfile profile) { Key key() { return new Key(RequestKey.of(value), profile); } }
    private record Key(RequestKey request, UnitNavigationProfile profile) implements Comparable<Key> {
        @Override public int compareTo(Key other) {
            int order = new RequestOrder(request.requester(), request.id()).compareTo(new RequestOrder(other.request.requester(), other.request.id()));
            if (order == 0) order = request.obligation().toString().compareTo(other.request.obligation().toString());
            return order != 0 ? order : profile.toString().compareTo(other.profile.toString());
        }
    }
    private record PreparedJob(LogisticsJob job, FrontierWorldState geometry, Set<PedestrianGeometryRevision.Region> regions) { }
    private record Step(Optional<PreparedJob> job, boolean waitingForWorker) {
        static final Step WAITING_FOR_WORKER = new Step(Optional.empty(), true);
        Step(Optional<PreparedJob> job) { this(job, false); }
    }
    record PreparationEvent(String phase, String reason, java.util.function.Supplier<Map<String, Object>> facts) { }
    record PreparationState(CargoDeliveryNeed need, UnitNavigationProfile profile, PedestrianPreparationWaitIndex.Key key,
            long lifetime, String phase, Optional<OwnerWait> condition, OptionalLong retryAtTick, String failure) { }
    private record Completion(Object future, long atNanos) { }
    private static final java.util.concurrent.atomic.AtomicLong LIFETIMES = new java.util.concurrent.atomic.AtomicLong();
    static int comparePickupEffort(long leftDistance, int leftQuantity, long rightDistance, int rightQuantity) {
        if (leftDistance < 0 || rightDistance < 0 || leftQuantity < 1 || rightQuantity < 1 || leftQuantity > 64 || rightQuantity > 64)
            throw new IllegalArgumentException("invalid bounded pickup offer");
        return Long.compare(Math.multiplyExact(Math.max(1L, leftDistance), rightQuantity), Math.multiplyExact(Math.max(1L, rightDistance), leftQuantity));
    }
    /** The consumer can collect finite finished output directly. A separate
     * producer collection into storage is an alternative, not a prerequisite. */
    static List<ResourceStorageSelection.Source> supplySources(Input input, String item) {
        return OwnedStockAvailability.withdrawable(input.geometry().bootstrap(), input.owner().owner().subject(),
                input.stock().resources(), input.sources().values().stream().map(ResourceStockGenesis.Source::container).toList(), item, true);
    }
    private record Endpoint(ShipmentEndpoint value, List<SurfaceAnchor> contacts,
                            List<PedestrianContactComponents.Component> groups) {
        Endpoint { contacts = List.copyOf(contacts); }
    }
    private record ContactRange(Endpoint source, Endpoint receiving, boolean grouped) {
        long size() {
            return receiving.contacts().isEmpty() ? 0 : grouped ? source.groups().size() : source.contacts().size();
        }
        PedestrianContactComponents.Component pickupAt(long index) {
            int contact = Math.toIntExact(index);
            return grouped ? source.groups().get(contact) : PedestrianContactComponents.Component.single(source.contacts().get(contact));
        }
    }
    private static final class ContactSupport {
        final List<SurfaceAnchor> potential;
        final WorldBounds area;
        final List<SurfaceAnchor> accepted = new ArrayList<>();
        KnownPedestrianRouteKnowledge knowledge;
        int next;
        Endpoint ready;
        PedestrianContactComponents components;
        ContactSupport(List<SurfaceAnchor> potential, WorldBounds area) { this.potential = potential; this.area = area; }
    }
    private record Transfer(ShipmentEndpoint pickup, PedestrianContactComponents.Component pickupContacts, ShipmentEndpoint receiving,
            Optional<FungibleResourceCustodySupport.LotSelection> portion, long limit, int available, int excluded) { }
    private record CatalogProgress(int source, int sourceCount, int receiver, int receiverCount,
            int contact, int contactCount, int pairSource, int pairReceiver) { }
    private record Observation(String phase, int sources, int receivers, Optional<PedestrianRouteCandidates.Progress> transfer,
            Optional<PedestrianRouteCandidates.Progress> approach, long choices, int ranges, long catalogRebuilds, long catalogReviews, CatalogProgress catalog) { }
    private final class Planning {
        final long lifetime = LIFETIMES.incrementAndGet();
        final Need selected;
        final PedestrianPreparationWaitIndex.Key key;
        FrontierV3DelayTrace.Task trace = FrontierV3DelayTrace.Task.OFF;
        volatile Completion completed;
        volatile Observation observation = new Observation("PREPARING_ENDPOINTS", 0, 0, Optional.empty(), Optional.empty(), 0, 0, 0, 0, new CatalogProgress(0, 0, 0, 0, 0, 0, 0, 0));
        volatile Input latest;
        long plannedAtTick;
        int deadlineRejectedDetours, effortRejectedDetours;
        long directTicks, selectedPickupTicks;
        // Scalar observations travel with the chosen job, never the last rejected candidate.
        int availableAtPickup, excludedAtPickup, offeredQuantity, acceptedQuantity;
        long permittedAtPickup;
        boolean capacityApplies;
        SubjectId pickupAccount, courierJob;
        boolean waitingForWorker;
        PreparedJob offer;
        Input input;
        CargoDeliveryNeed currentNeed;
        FrontierWorldState geometry;
        CompletableFuture<PedestrianRoutePlanning.Prepared<Optional<Step>>> future;
        final FrontierV3PreparationContinuation continuation = new FrontierV3PreparationContinuation();
        List<ShipmentEndpoint> sources, receivers, latestSources, latestReceivers;
        final List<Endpoint> pickups = new ArrayList<>(), destinations = new ArrayList<>();
        // Stable virtual indices over supported endpoint pairs; memory is
        // proportional to endpoints/ranges, never their Cartesian product.
        final NavigableMap<Long, ContactRange> choices = new TreeMap<>();
        final List<Long> newRangeHeads = new ArrayList<>();
        final Set<ContactRange> indexed = new HashSet<>();
        final Map<ShipmentEndpoint, ContactSupport> support = new HashMap<>();
        long choiceCount, catalogRebuilds, catalogReviews;
        Set<ShipmentEndpoint> currentSources = Set.of(), currentReceivers = Set.of();
        int sourceIndex, receiverIndex, nextPair;
        boolean pairingPickup;
        Endpoint pairing;
        Object catalogResources, catalogJobs, catalogEquipment, catalogSources, catalogSourcePhases;
        Set<SubjectId> catalogBuffers = Set.of();
        List<ExactEquipmentState> equipmentPublications = List.of();
        Map<SubjectId, Set<Integer>> occupiedSlots = Map.of();
        final Map<ShipmentEndpoint, Integer> receivingRoom = new HashMap<>();
        long readyWaitMillis = -1;
        boolean exhausted, catalogRefresh, consumerTurn, initialCatalogComplete;
        boolean compactedCatalog, allContacts, primaryCatalog;
        String portionPhase = "PREPARING_ENDPOINTS";
        PedestrianTransferSelection<Transfer, Worker> selection;
        Planning(Input input, Need selected) {
            this.input = input; latest = input; geometry = input.geometry(); this.selected = selected;
            primaryCatalog = selected.value().route() instanceof CargoDeliveryNeed.Supply supply
                    && supply.receiving() instanceof ShipmentEndpoint.ProductionPort;
            key = new PedestrianPreparationWaitIndex.Key(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, input.owner().owner().subject()),
                    new CommandId("executor:delivery-plan/" + UUID.nameUUIDFromBytes(selected.key().toString().getBytes(java.nio.charset.StandardCharsets.UTF_8))));
        }
        private Map<SubjectId, Integer> unavailablePickupLots(CustodyAccount account) {
            return input.owner().unavailablePickupLots(account);
        }
        private int pickupQuantity(CustodyAccount account, String kind) {
            return FungibleResourceCustodySupport.unclaimedQuantity(input.stock().resources(), account.id(), input.owner().owner().subject(), kind,
                    unavailablePickupLots(account));
        }
        private Map<SubjectId, Set<Integer>> occupiedSlots() {
            if (equipmentPublications != input.equipment()) {
                equipmentPublications = input.equipment();
                var slots = new HashMap<SubjectId, Set<Integer>>();
                for (var item : equipmentPublications) {
                    if (!item.retired() && item.lastItem().custody() instanceof InventoryCustody.ContainerSlot slot)
                        slots.computeIfAbsent(slot.containerId(), ignored -> new HashSet<>()).add(slot.slot());
                }
                occupiedSlots = slots;
            }
            return occupiedSlots;
        }
        /** Optimistic stacking bound for detached advice; execution validates the full capacity proof. */
        private int receivingRoom(ShipmentEndpoint endpoint, String kind) {
            if (!(endpoint instanceof ShipmentEndpoint.Storage || endpoint instanceof ShipmentEndpoint.Depot)) return Integer.MAX_VALUE;
            return receivingRoom.computeIfAbsent(endpoint, target -> coldReceivingRoom(target, kind).orElse(Integer.MAX_VALUE));
        }
        private OptionalInt coldReceivingRoom(ShipmentEndpoint endpoint, String kind) {
            var source = input.stock().sources().containers().get(endpoint.containerId());
            var installed = input.sources().get(endpoint.containerId());
            if (source == null || !source.permitsCold() || installed == null) return OptionalInt.empty();
            var publisher = new CanonicalOwnerId(source.owner().world(), CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, source.owner().subject());
            var capacity = new ColdContainerCapacity(publisher, source, installed.container().compartmentLayout(),
                    occupiedSlots().getOrDefault(endpoint.containerId(), Set.of()));
            return OptionalInt.of(capacity.remaining(input.stock().resources(), container(endpoint), kind));
        }
        private List<ShipmentEndpoint> stores(boolean source) {
            var need = currentNeed;
            boolean draining = need.route() instanceof CargoDeliveryNeed.Drain;
            var roles = Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER);
            var buffers = input.buffers();
            String kind = need.payload() instanceof CargoDeliveryNeed.Material material ? material.kind() : input.equipment().stream()
                    .filter(item -> item.owner().equals(((CargoDeliveryNeed.Equipment) need.payload()).item())).map(ExactEquipmentState::item).map(ExactItemStack::itemKind).findFirst().orElse(null);
            if (kind == null) return List.of();
            var origin = switch (need.route()) {
                case CargoDeliveryNeed.Supply supply -> supply.receiving().station().support();
                case CargoDeliveryNeed.Collect collect -> collect.pickup().station().support();
                case CargoDeliveryNeed.Drain drain -> drain.pickup().station().support();
                case CargoDeliveryNeed.Relocate relocate -> relocate.pickup().station().support();
            };
            if (source && need.payload() instanceof CargoDeliveryNeed.Material material) {
                var quantities = new HashMap<ShipmentEndpoint, Integer>();
                for (var supply : supplySources(input, kind)) {
                    var account = input.stock().resources().accounts().get(supply.accountId());
                    int quantity = pickupQuantity(account, kind);
                    if (quantity > 0) quantities.merge(supply.endpoint(), Math.min(material.quantity(), quantity), Math::max);
                }
                return quantities.keySet().stream().sorted((left, right) -> {
                    int order = comparePickupEffort(origin.manhattanDistance(left.station().support()), quantities.get(left),
                            origin.manhattanDistance(right.station().support()), quantities.get(right));
                    return order != 0 ? order : left.containerId().compareTo(right.containerId());
                }).toList();
            }
            return input.sources().values().stream().filter(value -> source ? ResourceStorageSelection.permitsWithdrawal(value.container(), input.owner().owner().subject(), roles)
                        : ResourceStorageSelection.permits(value.container(), input.owner().owner().subject(), kind, roles))
                    .filter(value -> !draining || LocalBufferDeliveries.isWarehouse(value.container(), buffers))
                    .filter(value -> !(need.payload() instanceof CargoDeliveryNeed.Material) || (source
                            ? true
                            : receivingRoom(value.container().storage().orElseThrow().endpoint(), kind) > 0))
                    .sorted((left, right) -> {
                        int compared = Long.compare(left.surface().position().manhattanDistance(origin), right.surface().position().manhattanDistance(origin));
                        return compared != 0 ? compared : left.container().id().compareTo(right.container().id());
                    }).map(value -> value.container().storage().orElseThrow().endpoint()).toList();
        }
        private List<SurfaceAnchor> contacts(ShipmentEndpoint endpoint) {
            if (endpoint instanceof ShipmentEndpoint.ProductionPort station)
                return selected.value().payload() instanceof CargoDeliveryNeed.Material ? ProductionInteractionStations.potential(station.spec(), selected.profile()) : List.of(endpoint.station());
            var source = catalogSourcesView.get(endpoint.containerId());
            return source == null ? List.of() : StorageInteractionStations.potential(source.surface().position(), endpoint.station());
        }
        Optional<Step> advance() {
            try { return advancePortion(); }
            finally {
                // Publish the actual CPU checkpoint, including early prefix yields;
                // an old selection phase is not evidence that selection ran again.
                var endpoint = sources != null && sourceIndex < sources.size() ? sources.get(sourceIndex)
                        : receivers != null && receiverIndex < receivers.size() ? receivers.get(receiverIndex) : null;
                var contact = endpoint == null ? null : support.get(endpoint);
                var catalog = new CatalogProgress(sourceIndex, sources == null ? 0 : sources.size(),
                        receiverIndex, receivers == null ? 0 : receivers.size(), contact == null ? 0 : contact.next,
                        contact == null ? 0 : contact.potential.size(), pairingPickup ? 0 : nextPair, pairingPickup ? nextPair : 0);
                String phase = exhausted ? "EXHAUSTED" : portionPhase;
                observation = new Observation(phase, pickups.size(), destinations.size(),
                        selection == null ? Optional.empty() : Optional.of(selection.transferProgress()),
                        selection == null ? Optional.empty() : selection.approachProgress(),
                        choiceCount, choices.size(), catalogRebuilds, catalogReviews, catalog);
            }
        }
        private Optional<Step> advancePortion() {
            var budget = PreparationSliceBudget.bounded(128);
            if (!KnownPedestrianRouteKnowledge.sameGeometryInputs(geometry, latest.geometry())) {
                var next = latest.geometry();
                if (catalogGeometry != null && support.values().stream().anyMatch(endpoint ->
                        !KnownPedestrianRouteKnowledge.sameGeometryInputs(catalogGeometry, next, endpoint.area))) {
                    catalogRefresh = true;
                    if (selection != null) selection.refreshDescriptions();
                }
                geometry = next;
            }
            input = latest;
            currentNeed = input.needs().stream().flatMap(value -> value.remainingAfter(input.owner().jobs().values(), input.stock().allocations()).stream())
                    .filter(value -> RequestKey.of(value).equals(selected.key().request())).findFirst().orElse(null);
            if (currentNeed == null) { exhausted = true; return Optional.of(new Step(Optional.empty())); }
            // Warehouse capacity also depends on native item slots owned independently of stock lots.
            boolean returnsMaterial = currentNeed.payload() instanceof CargoDeliveryNeed.Material
                    && !(currentNeed.route() instanceof CargoDeliveryNeed.Supply);
            Object equipmentBasis = returnsMaterial ? occupiedSlots() : selected.value().payload() instanceof CargoDeliveryNeed.Equipment exact
                    ? input.equipment().stream().filter(item -> item.owner().equals(exact.item())).findFirst() : Optional.empty();
            if (sources == null || catalogResources != input.stock().resources()
                    || !Objects.equals(catalogJobs, input.owner().jobs()) || !Objects.equals(catalogEquipment, equipmentBasis)
                    || catalogSources != input.sources() || !catalogBuffers.equals(input.buffers())
                    || returnsMaterial && catalogSourcePhases != input.stock().sources().containers()) {
                receivingRoom.clear();
                catalogReviews++;
                var route = selected.value().route();
                var freshSources = switch (route) {
                    case CargoDeliveryNeed.Collect collect -> List.of(collect.pickup());
                    case CargoDeliveryNeed.Drain drain -> List.of(drain.pickup());
                    case CargoDeliveryNeed.Relocate move -> List.of(move.pickup());
                    case CargoDeliveryNeed.Supply ignored -> stores(true);
                };
                var freshReceivers = route instanceof CargoDeliveryNeed.Supply supply ? List.of(supply.receiving())
                        : route instanceof CargoDeliveryNeed.Relocate move ? List.of(move.receiving()) : stores(false);
                var from = Set.copyOf(freshSources); var to = Set.copyOf(freshReceivers);
                if (!currentSources.equals(from) || !currentReceivers.equals(to)) catalogRefresh = true;
                currentSources = from; currentReceivers = to;
                latestSources = freshSources; latestReceivers = freshReceivers;
                catalogResources = input.stock().resources(); catalogJobs = input.owner().jobs(); catalogEquipment = equipmentBasis; catalogSources = input.sources(); catalogBuffers = input.buffers();
                catalogSourcePhases = input.stock().sources().containers();
            }
            if (sources == null) beginCatalog();
            if (catalogFinished()) {
                if (primaryCatalog) {
                    // The declared contacts have already been published. Discover alternatives
                    // while their searches run, without reopening those acquired requests.
                    primaryCatalog = false;
                    catalogRefresh = true;
                } else initialCatalogComplete = true;
            }
            boolean producerRunnable = !catalogFinished() || catalogRefresh;
            if (selection != null && (!producerRunnable || consumerTurn)) {
                consumerTurn = false;
                selection.deferTransferFallbackAcquisition(!initialCatalogComplete);
                Optional<Optional<PedestrianTransferSelection.Selected<Transfer, Worker>>> result;
                try {
                    result = producerRunnable
                            ? PedestrianRoutePlanning.prefetchWhileRunnable(() -> selection.advance(this::transfer, this::availableWorkers, this::approach, budget))
                            : selection.advance(this::transfer, this::availableWorkers, this::approach, budget);
                } finally { portionPhase = selection.phase(); }
                if (selection.awaitingWorkers() && !producerRunnable) {
                    // Publish the wait to the native owner. A CPU yield would
                    // run this cursor again with the same immutable worker pool.
                    return Optional.of(Step.WAITING_FOR_WORKER);
                }
                if (result.isEmpty()) return Optional.empty();
                if (result.orElseThrow().isEmpty()) {
                    if (producerRunnable) return Optional.empty();
                    if (compactedCatalog && !allContacts) {
                        // An exact search can be inconclusive, or no worker
                        // can reach its proposed pickup under the departure
                        // permission. Give every original contact its chance.
                        allContacts = true;
                        catalogRefresh = true;
                        return Optional.empty();
                    }
                    exhausted = true;
                    return Optional.of(new Step(Optional.empty()));
                }
                var chosen = result.orElseThrow().orElseThrow();
                int halo = selected.profile().footprintRadius() + 3;
                var chosenPickup = chosen.pickup();
                var transfer = chosen.cargo();
                var bridge = transfer.pickupContacts().bridge(chosenPickup, cargoKnowledge(transfer.pickup(), transfer.receiving()));
                if (bridge.isEmpty()) {
                    // Recover only this request. Older grouped choices cannot supply a split component.
                    allContacts = true;
                    catalogRefresh = true;
                    selection.reconsiderChoices();
                    return Optional.empty();
                }
                var regions = new HashSet<>(KnownPedestrianRouteKnowledge.geometryFootprint(chosen.cargoRoute(), halo));
                regions.addAll(KnownPedestrianRouteKnowledge.geometryFootprint(bridge, halo));
                regions.addAll(KnownPedestrianRouteKnowledge.geometryFootprint(chosen.approach(), halo));
                regions.addAll(KnownPedestrianRouteKnowledge.geometryFootprint(List.of(chosenPickup, chosen.destination()), halo));
                return Optional.of(new Step(Optional.of(new PreparedJob(
                        job(transfer, chosen.worker(), chosenPickup, chosen.destination(), chosen.cargoRoute()), geometry, Set.copyOf(regions)))));
            }
            consumerTurn = true;
            if (catalogFinished() && catalogRefresh) beginCatalog();
            try { advanceCatalog(budget); }
            finally { if (selection != null) selection.prefetchPending(); }
            return Optional.empty();
        }
        private boolean catalogFinished() {
            return sources != null && sourceIndex == sources.size() && receiverIndex == receivers.size() && pairing == null;
        }
        private void beginCatalog() {
            // Finish each pure projection on one immutable snapshot. Publications
            // coalesce into the next pass; they cannot rewind its contact cursor.
            if (catalogGeometry != null && !KnownPedestrianRouteKnowledge.sameGeometryInputs(catalogGeometry, geometry)) {
                support.values().removeIf(endpoint ->
                        !KnownPedestrianRouteKnowledge.sameGeometryInputs(catalogGeometry, geometry, endpoint.area));
            }
            sources = latestSources; receivers = latestReceivers; catalogGeometry = geometry; catalogSourcesView = input.sources();
            pickups.clear(); destinations.clear(); sourceIndex = receiverIndex = nextPair = 0; pairing = null;
            support.keySet().removeIf(endpoint -> !currentSources.contains(endpoint) && !currentReceivers.contains(endpoint));
            catalogRefresh = false; compactedCatalog = false; catalogRebuilds++;
            if (selection != null) selection.reconsiderChoices();
        }
        private void advanceCatalog(PreparationSliceBudget budget) {
            while (!catalogFinished()) {
                if (pairing != null) {
                    portionPhase = "PREPARING_PAIRS";
                    var others = pairingPickup ? destinations : pickups;
                    while (nextPair < others.size()) {
                        if (!budget.tryAcquire()) return;
                        var other = others.get(nextPair++);
                        var range = pairingPickup ? new ContactRange(pairing, other, !allContacts)
                                : new ContactRange(other, pairing, !allContacts);
                        compactedCatalog |= range.grouped() && range.source().groups().size() < range.source().contacts().size();
                        if (range.size() > 0 && indexed.add(range)) {
                            newRangeHeads.add(choiceCount);
                            choices.put(choiceCount, range); choiceCount = Math.addExact(choiceCount, range.size());
                            publishChoices(true);
                            return; // A reachable first pair can now dispatch before the remaining catalog.
                        }
                    }
                    pairing = null;
                    continue;
                }
                boolean noPickup = sourceIndex == sources.size() && pickups.isEmpty();
                boolean noDestination = receiverIndex == receivers.size() && destinations.isEmpty();
                if (noPickup || noDestination) {
                    sourceIndex = sources.size(); receiverIndex = receivers.size();
                    break;
                }
                portionPhase = "PREPARING_ENDPOINTS";
                boolean inspectPickup = sourceIndex < sources.size()
                        && (receiverIndex == receivers.size() || pickups.size() <= destinations.size());
                var endpoint = supportedEndpoint(inspectPickup ? sources.get(sourceIndex) : receivers.get(receiverIndex), budget);
                if (endpoint.isEmpty()) return;
                var resolved = endpoint.orElseThrow();
                if (inspectPickup) sourceIndex++; else receiverIndex++;
                if (resolved.contacts().isEmpty()) continue;
                (inspectPickup ? pickups : destinations).add(resolved);
                pairing = resolved; pairingPickup = inspectPickup; nextPair = 0;
            }
            publishChoices(false);
        }
        private FrontierWorldState catalogGeometry;
        private Map<SubjectId, ResourceStockGenesis.Source> catalogSourcesView;
        private void publishChoices(boolean added) {
            if (selection == null) selection = new PedestrianTransferSelection<>(choiceCount, SEARCH_ALTERNATIVES_PER_LEG, worker -> worker.authority().owner());
            else if (added) { selection.extendChoices(choiceCount); selection.reconsiderChoices(); }
            // One endpoint pair must not occupy every acquired search with
            // neighbouring contacts while alternative sources receive none.
            selection.preferTransfers(newRangeHeads); newRangeHeads.clear();
        }
        private List<Worker> availableWorkers() {
            var route = selected.value().route();
            var nearby = switch (route) {
                case CargoDeliveryNeed.Supply supply -> supply.receiving().station().support();
                case CargoDeliveryNeed.Collect collect -> collect.pickup().station().support();
                case CargoDeliveryNeed.Drain drain -> drain.pickup().station().support();
                case CargoDeliveryNeed.Relocate relocate -> relocate.pickup().station().support();
            };
            return input.workers().stream().filter(worker -> eligibleWorker(input, selected.profile(), worker))
                    .sorted(Comparator.comparingLong((Worker worker) -> worker.body().location().supportingSurface().support().manhattanDistance(nearby))
                            .thenComparing(worker -> worker.body().actorId()))
                    .toList();
        }
        private Optional<Endpoint> supportedEndpoint(ShipmentEndpoint endpoint, PreparationSliceBudget budget) {
            var cached = support.computeIfAbsent(endpoint, value -> {
                var points = contacts(value);
                int halo = selected.profile().footprintRadius() + 3;
                int minX = points.stream().mapToInt(SurfaceAnchor::x).min().orElse(value.station().x());
                int maxX = points.stream().mapToInt(SurfaceAnchor::x).max().orElse(value.station().x());
                int minZ = points.stream().mapToInt(SurfaceAnchor::z).min().orElse(value.station().z());
                int maxZ = points.stream().mapToInt(SurfaceAnchor::z).max().orElse(value.station().z());
                return new ContactSupport(points, new WorldBounds(minX - halo, minZ - halo, maxX - minX + 1 + 2 * halo, maxZ - minZ + 1 + 2 * halo));
            });
            if (primaryCatalog) {
                if (!budget.tryAcquire()) return Optional.empty();
                var point = endpoint.station();
                var knowledge = ShipmentEndpointComposition.knowledge(catalogGeometry, List.of(endpoint)).forProfile(selected.profile());
                if (cached.potential.contains(point) && supported(knowledge, point))
                    return Optional.of(new Endpoint(endpoint, List.of(point), List.of(PedestrianContactComponents.Component.single(point))));
                return Optional.of(new Endpoint(endpoint, List.of(), List.of()));
            }
            if (cached.ready != null)
                return budget.tryAcquire() ? Optional.of(cached.ready) : Optional.empty();
            // One checkpoint buys a retained transition: either inspect a contact
            // below, or adopt an already filtered/empty endpoint. Charging both
            // wrapper and contact before advancing either cursor can livelock
            // forever when the immutable-input prefix spends the host grant.
            if (cached.next == cached.potential.size() && !budget.tryAcquire()) return Optional.empty();
            // Filter each endpoint once, resumably. Pairing unfiltered reach
            // envelopes would multiply hundreds of impossible contacts per side.
            while (cached.next < cached.potential.size()) {
                if (!budget.tryAcquire()) return Optional.empty();
                if (cached.knowledge == null) {
                    cached.knowledge = ShipmentEndpointComposition.knowledge(catalogGeometry, List.of(endpoint)).forProfile(selected.profile());
                    cached.components = new PedestrianContactComponents();
                }
                var point = cached.potential.get(cached.next);
                boolean valid = supported(cached.knowledge, point);
                if (valid) {
                    cached.accepted.add(point);
                    cached.components.add(point, cached.knowledge);
                }
                cached.next++;
            }
            cached.ready = new Endpoint(endpoint, cached.accepted,
                    cached.components == null ? List.of() : cached.components.components());
            // A complete endpoint owns only its contacts. The catalog owns the
            // immutable validation basis shared by all endpoints in this pass.
            cached.knowledge = null;
            cached.components = null;
            cached.accepted.clear();
            return Optional.of(cached.ready);
        }
        private KnownPedestrianRouteKnowledge cargoKnowledge(ShipmentEndpoint pickup, ShipmentEndpoint receiver) {
            return ShipmentEndpointComposition.knowledge(geometry, List.of(pickup, receiver)).forProfile(selected.profile());
        }
        private Optional<PedestrianRouteCandidates.Choice<Transfer>> transfer(long index) {
            var range = choices.floorEntry(index);
            if (range == null || index >= choiceCount) throw new IllegalArgumentException("unknown delivery contact index");
            var pair = range.getValue();
            if (allContacts && pair.grouped()) return Optional.empty();
            var pickup = pair.source().value();
            var receiver = pair.receiving().value();
            if (!currentSources.contains(pickup) || !currentReceivers.contains(receiver)) return Optional.empty();
            var contacts = pair.pickupAt(index - range.getKey());
            var portion = Optional.<FungibleResourceCustodySupport.LotSelection>empty();
            long permitted = 0;
            int available = 0, excluded = 0;
            if (currentNeed.payload() instanceof CargoDeliveryNeed.Material material) {
                var allocations = input.stock().allocations();
                var purpose = allocations.purpose(currentNeed.requester(), receiver.custody(), material.kind());
                permitted = allocations.pickupLimit(pickup.custody(), material.kind(), purpose);
                int limit = (int) Math.min(Math.min(material.quantity(), receivingRoom(receiver, material.kind())), permitted);
                if (limit == 0) return Optional.empty();
                var account = FungibleResourceCustodySupport.accountsAt(input.stock().resources(), pickup.custody()).stream()
                        .filter(value -> pickupQuantity(value, material.kind()) > 0).max(Comparator.comparingInt(value -> pickupQuantity(value, material.kind()))).orElse(null);
                if (account == null) return Optional.empty();
                var omitted = unavailablePickupLots(account);
                excluded = omitted.size();
                available = FungibleResourceCustodySupport.unclaimedQuantity(input.stock().resources(), account.id(),
                        input.owner().owner().subject(), material.kind(), omitted);
                portion = FungibleResourceCustodySupport.selectAtAccount(input.stock().resources(), account.id(), input.owner().owner().subject(), material.kind(),
                        Math.min(limit, available), omitted);
                if (portion.isEmpty()) return Optional.empty();
            } else {
                var exact = (CargoDeliveryNeed.Equipment) selected.value().payload();
                if (input.equipment().stream().filter(value -> value.owner().equals(exact.item()) && value.reservation().isEmpty() && !value.nativePending())
                        .flatMap(value -> value.currentItem().stream()).noneMatch(value -> value.custody() instanceof InventoryCustody.ContainerSlot slot
                            && slot.containerId().equals(pickup.containerId()))) return Optional.empty();
            }
            var from = contacts.representative();
            var knowledge = cargoKnowledge(pickup, receiver);
            if (!supported(knowledge, from)) return Optional.empty();
            var targets = pair.receiving().contacts().stream().filter(point -> supported(knowledge, point)).toList();
            if (targets.isEmpty()) return Optional.empty();
            var route = knowledge.localPlaceRequest(input.owner().owner().subject(), from, targets, PedestrianRouteExtent.ESTIMATE);
            if (currentNeed.payload() instanceof CargoDeliveryNeed.Material material
                    && (pickup instanceof ShipmentEndpoint.ProductionPort || receiver instanceof ShipmentEndpoint.ProductionPort)
                    && coldReceivingRoom(receiver, material.kind()).orElse(0) >= portion.orElseThrow().quantity()) {
                // The receiving contact is a nomination. The admitted courier
                // starts the real onward search while approaching the pickup.
                // Retained negative results exclude this pair before admission.
                var target = receivingContact(pickup, receiver, from, targets);
                var offered = new Transfer(pickup, PedestrianContactComponents.Component.single(from), receiver, portion, permitted, available, excluded);
                return target.map(point -> new PedestrianRouteCandidates.Choice<>(offered, route, Optional.of(point)));
            }
            return Optional.of(new PedestrianRouteCandidates.Choice<>(new Transfer(pickup, contacts, receiver, portion, permitted, available, excluded), route));
        }
        private Optional<SurfaceAnchor> receivingContact(ShipmentEndpoint pickup, ShipmentEndpoint receiver,
                SurfaceAnchor from, List<SurfaceAnchor> targets) {
            var passages = new ArrayList<>(FrontierV3FollowingApproach.passages(geometry, pickup));
            passages.addAll(FrontierV3FollowingApproach.passages(geometry, receiver));
            var knowledge = FrontierV3FollowingApproach.knowledge(geometry, passages, selected.profile());
            SurfaceAnchor nearest = null;
            long best = Long.MAX_VALUE;
            for (var target : targets) {
                long distance = from.manhattanDistance(target);
                if (distance >= best) continue;
                var read = PedestrianRoutePlanning.peek(FrontierV3FollowingApproach.request(input.owner().owner().subject(), knowledge, from, target));
                if (read.filter(result -> !result.awaitable() && result.destination().isEmpty()).isPresent()) continue;
                nearest = target;
                best = distance;
            }
            return Optional.ofNullable(nearest);
        }
        private Optional<PedestrianRouteRequest> approach(Worker worker, Transfer transfer) {
            var passages = ShipmentEndpointComposition.passages(geometry, transfer.pickup());
            var knowledge = PedestrianLocalDeparture.forOwnedResident(geometry, worker.authority().profile().orElseThrow(), worker.body(), passages);
            return Optional.of(knowledge.localPlaceRequest(input.owner().owner().subject(), worker.body().location().supportingSurface(), transfer.pickupContacts().contacts(), PedestrianRouteExtent.ACTIVITY_SEGMENT));
        }
        private CargoTrip extraPickup(Transfer first, CargoTrip trip, CargoDeliveryNeed.Material material, SurfaceAnchor pickup, List<SurfaceAnchor> confirmedRoute, Worker worker) {
            directTicks = selectedPickupTicks = 0;
            if (!(currentNeed.route() instanceof CargoDeliveryNeed.Supply supply)) return trip;
            var allocations = input.stock().allocations();
            var purpose = allocations.purpose(currentNeed.requester(), supply.receiving().custody(), material.kind());
            int firstQuantity = trip.take().portion().quantity();
            int headroom = (int) Math.min(material.quantity(), allocations.pickupLimit(first.pickup().custody(), material.kind(), purpose)) - firstQuantity;
            if (headroom <= 0) return trip;
            var destination = trip.place().station();
            long approach = worker.body().location().supportingSurface().manhattanDistance(pickup);
            double pace = ResidentWalkingPace.read(input.geometry().bootstrap().ruleset(), worker.authority().profile().orElseThrow(), LocomotionMode.WALK).blocksPerTick();
            long confirmed = Math.max(pickup.manhattanDistance(destination), confirmedRoute.size() - 1L);
            long direct = LocalHaul.directTicks(approach, confirmed, pace);
            directTicks = selectedPickupTicks = direct;
            record Addition(ShipmentEndpoint endpoint, SurfaceAnchor contact, FungibleResourceCustodySupport.LotSelection portion, long work) { }
            var choices = new ArrayList<Addition>();
            for (var alternative : latestSources) {
                if (alternative.containerId().equals(first.pickup().containerId())) continue;
                var declaration = input.sources().get(alternative.containerId());
                if (declaration == null || Optional.ofNullable(input.stock().sources().containers().get(alternative.containerId()))
                        .filter(source -> source.phase() != ResourceStockSource.Phase.CONFLICT).isEmpty()) continue;
                var account = FungibleResourceCustodySupport.accountsAt(input.stock().resources(), alternative.custody()).stream()
                        .max(Comparator.comparingInt(value -> pickupQuantity(value, material.kind()))).orElse(null);
                if (account == null) continue;
                long allowed = allocations.pickupLimit(alternative.custody(), material.kind(), purpose);
                int quantity = (int) Math.min(Math.max(0L, allowed - firstQuantity), Math.min(headroom, pickupQuantity(account, material.kind())));
                if (quantity <= 0) continue;
                var portion = FungibleResourceCustodySupport.selectAtAccount(input.stock().resources(), account.id(),
                        input.owner().owner().subject(), material.kind(), quantity, unavailablePickupLots(account));
                if (portion.isEmpty()) continue;
                var contact = confirmedRoute.stream().filter(point -> BlockInteractionReach.VANILLA_ADULT_PEDESTRIAN
                        .contains(point, declaration.surface().position())).findFirst().orElse(alternative.station());
                long work = LocalHaul.gatheredTicks(approach, pickup.manhattanDistance(contact),
                        contact.manhattanDistance(destination), confirmed, pace);
                boolean efficient = DeliveryBatching.worthwhile(firstQuantity, firstQuantity + quantity, material.usefulQuantity(), direct, work);
                boolean timely = currentNeed.timing().map(dates -> DeliveryBatching.keepsUsefulDeadline(firstQuantity, material.usefulQuantity(),
                        direct, work, dates.usefulByTick() - plannedAtTick)).orElse(true);
                if (!efficient) effortRejectedDetours++;
                if (efficient && !timely) deadlineRejectedDetours++;
                if (efficient && timely)
                    choices.add(new Addition(alternative, contact, portion.orElseThrow(), work));
            }
            choices.sort((a, b) -> {
                int rate = java.math.BigInteger.valueOf(a.work()).multiply(java.math.BigInteger.valueOf(firstQuantity + b.portion().quantity()))
                        .compareTo(java.math.BigInteger.valueOf(b.work()).multiply(java.math.BigInteger.valueOf(firstQuantity + a.portion().quantity())));
                return rate != 0 ? rate : Long.compare(a.work(), b.work());
            });
            for (var choice : choices) {
                var knowledge = ShipmentEndpointComposition.knowledge(geometry, List.of(first.pickup(), choice.endpoint(), supply.receiving())).forProfile(selected.profile());
                if (!supported(knowledge, choice.contact())) continue;
                var carried = (ActorContainerItemOrder.Portion.Fungible) trip.take().portion();
                var next = new ActorContainerItemOrder(trip.take().ownerId(), trip.take().actorId(), ActorContainerItemOrder.Direction.TAKE,
                        new ActorContainerItemOrder.Portion.Fungible(choice.portion().accountId(), choice.endpoint().custody(), carried.destinationAccountId(),
                                carried.destinationCustody(), Optional.empty(), material.kind(), choice.portion().lotQuantities()),
                        choice.endpoint().pickupPort(), choice.contact(), trip.take().actorSlot(), trip.take().goalOrdinal() + 1, trip.take().goalRevision());
                // Only the next stop is advisory. Its normal staged route and
                // pickup checks still apply; failure delivers the gathered cargo.
                selectedPickupTicks = choice.work();
                return trip.addPickup(next);
            }
            return trip;
        }

        private LogisticsJob job(Transfer transfer, Worker worker, SurfaceAnchor pickup, SurfaceAnchor destination, List<SurfaceAnchor> confirmedRoute) {
            var actor = worker.body().actorId(); long sequence = worker.authority().acceptedSequences().getOrDefault(input.owner().owner(), 0L) + 1;
            var claim = new SubjectId("work:courier-" + actor.value().replace(':', '-') + "-" + sequence);
            var cargoAccount = new SubjectId("custody:courier-" + actor.value().replace(':', '-') + "-" + sequence);
            var admission = new ResidentAuthorityChange.Acquire(worker.authority().owner(), new OwnerOperationId(input.owner().owner(), OwnerOperationId.Kind.ACTIVITY_ACQUIRE, sequence),
                    worker.authority().generation(), Optional.empty(), new ResidentAuthorityChange.Activity(ActorActivityKind.COURIER, claim,
                        ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.COURIER).interruption()), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
            LogisticsJob.Cargo cargo;
            if (currentNeed.payload() instanceof CargoDeliveryNeed.Material material) {
                var pocket = ActorConsumables.freePocket(input.stock().resources(), actor).orElseThrow(); var portion = transfer.portion().orElseThrow(); var carried = new ResourceCustody.Actor(actor);
                var take = new ActorContainerItemOrder(claim, actor, ActorContainerItemOrder.Direction.TAKE,
                        new ActorContainerItemOrder.Portion.Fungible(portion.accountId(), transfer.pickup().custody(), cargoAccount, carried, Optional.empty(), material.kind(), portion.lotQuantities()),
                        transfer.pickup().pickupPort(), pickup, pocket, 2, 1);
                var place = new ActorContainerItemOrder(claim, actor, ActorContainerItemOrder.Direction.PLACE,
                        new ActorContainerItemOrder.Portion.Fungible(cargoAccount, carried, ContainerResourceAccounts.id(container(transfer.receiving())), transfer.receiving().custody(), Optional.empty(), material.kind(), portion.lotQuantities()),
                        transfer.receiving().receivingPort(), destination, pocket, 4, 1);
                var trip = new CargoTrip(take, place);
                var manifest = extraPickup(transfer, trip, material, pickup, confirmedRoute, worker);
                cargo = new LogisticsJob.Materials(manifest);
                pickupAccount = portion.accountId(); courierJob = claim;
                capacityApplies = !(transfer.receiving() instanceof ShipmentEndpoint.ProductionPort);
                availableAtPickup = transfer.available(); excludedAtPickup = transfer.excluded();
                permittedAtPickup = transfer.limit();
                offeredQuantity = manifest.place().portion().quantity();
            } else cargo = new LogisticsJob.Equipment(((CargoDeliveryNeed.Equipment) selected.value().payload()).item(), transfer.pickup().withStation(pickup), transfer.receiving().withStation(destination), Optional.empty(), Optional.empty());
            return new LogisticsJob(admission, selected.value().requester(), selected.value().id(), cargo, LogisticsJob.Phase.ADMITTING,
                    worker.body().location().supportingSurface(), Optional.empty(), 1).forObligation(selected.value().obligation());
        }
    }
    private static boolean eligibleWorker(Input input, UnitNavigationProfile profile, Worker worker) {
        return worker.available() && worker.body().location().navigationProfile().equals(profile)
                && !input.owner().jobs().containsKey(worker.body().actorId())
                && ActorConsumables.freePocket(input.stock().resources(), worker.body().actorId()).isPresent();
    }

    private static boolean supported(KnownPedestrianRouteKnowledge knowledge, SurfaceAnchor point) { return knowledge.surfacesAt(point.x(), point.z()).contains(point) && knowledge.clearStation(point); }
    private static ResourceCustody.Container container(ShipmentEndpoint endpoint) {
        if (!(endpoint.custody() instanceof ResourceCustody.Container custody)) throw new IllegalArgumentException("pedestrian delivery requires a declared container endpoint");
        return custody;
    }
    private final Runnable ready, preparedReady;
    private final java.util.function.Consumer<PreparationEvent> observer;
    private final Map<Key, Planning> tasks = new LinkedHashMap<>();
    private final Map<Key, PreparationState> failures = new LinkedHashMap<>();
    private final Map<Key, Long> retryAfter = new HashMap<>();
    private final DeliveryTurns discovery = new DeliveryTurns();
    private final DeliveryTurns completions = new DeliveryTurns();
    private Input witness;
    private Set<UnitNavigationProfile> readyProfiles = Set.of();
    private Planning observed;
    FrontierV3OwnedLogisticsPlanning(Runnable ready, Runnable preparedReady, java.util.function.Consumer<PreparationEvent> observer) {
        this.ready = ready; this.preparedReady = preparedReady; this.observer = observer;
    }
    private List<Need> currentNeeds(Input input) {
        if (witness != null && witness.geometry().bootstrap() != input.geometry().bootstrap()) clear("WITNESS_BOOTSTRAP");
        if (witness != null && (witness.stock().revision() != input.stock().revision() || !witness.needs().equals(input.needs())
                || !witness.workers().equals(input.workers()) || !KnownPedestrianRouteKnowledge.sameGeometryInputs(witness.geometry(), input.geometry()))) retryAfter.clear();
        witness = input;
        readyProfiles = input.workers().stream().filter(worker -> eligibleWorker(input, worker.body().location().navigationProfile(), worker))
                .map(worker -> worker.body().location().navigationProfile()).collect(java.util.stream.Collectors.toUnmodifiableSet());
        var profiles = input.workers().stream().filter(worker -> worker.authority().alive()).map(worker -> worker.body().location().navigationProfile()).distinct().toList();
        var needs = input.needs().stream().flatMap(value -> value.remainingAfter(input.owner().jobs().values(), input.stock().allocations()).stream()).distinct()
                .flatMap(need -> profiles.stream().map(profile -> new Need(need, profile))).toList();
        var keys = needs.stream().map(Need::key).collect(java.util.stream.Collectors.toSet());
        tasks.entrySet().removeIf(entry -> { if (keys.contains(entry.getKey())) return false; event("RETIRED", "REQUEST_OR_PROFILE_WITHDRAWN", entry.getValue()); retire(entry.getValue()); return true; });
        retryAfter.keySet().retainAll(keys);
        failures.keySet().retainAll(keys);
        return needs;
    }
    Optional<LogisticsJob> advance(FrontierV3ResidentEnvironment environment, Input input, long tick, boolean canAdmit) {
        var needs = currentNeeds(input);
        var candidates = discovery.preferred(needs.stream().filter(need -> runnable(need, tick, canAdmit)).toList());
        var selected = candidates.isEmpty() ? Optional.<Need>empty() : discovery.turn(candidates).nextReady(candidates,
                Need::key, need -> continuation(tasks.get(need.key()), canAdmit));
        return selected.flatMap(need -> advanceSelected(environment, input, tick, canAdmit, need, needs));
    }
    Optional<LogisticsJob> advanceCompleted(FrontierV3ResidentEnvironment environment, Input input, long tick, boolean canAdmit) {
        var needs = currentNeeds(input);
        var candidates = completions.preferred(needs.stream().filter(need -> continuation(tasks.get(need.key()), canAdmit)).toList());
        var selected = candidates.isEmpty() ? Optional.<Need>empty() : completions.turn(candidates).next(candidates, Need::key);
        return selected.flatMap(need -> advanceSelected(environment, input, tick, canAdmit, need, needs));
    }
    // Discovery and ready-result admission run independently. Sharing the alternation
    // lets a regular sequence of calls repeatedly spend one lane's turn in the other.
    private static final class DeliveryTurns {
        private final EnumMap<CargoDeliveryNeed.Priority, FrontierV3FairTurn<Key>> turns = new EnumMap<>(CargoDeliveryNeed.Priority.class);
        private boolean ordinaryNext;
        private boolean partialNext;
        private boolean laterNext;
        FrontierV3FairTurn<Key> turn(List<Need> needs) {
            return turns.computeIfAbsent(needs.getFirst().value().priority(), ignored -> new FrontierV3FairTurn<>());
        }
        List<Need> preferred(List<Need> runnable) {
            return dated(preferredPriority(runnable));
        }
        private List<Need> dated(List<Need> candidates) {
            long first = candidates.stream().flatMap(need -> need.value().timing().stream()).mapToLong(CargoDeliveryNeed.Timing::usefulByTick).min().orElse(Long.MAX_VALUE);
            var earliest = candidates.stream().filter(need -> need.value().timing().map(dates -> dates.usefulByTick() == first).orElse(false)).toList();
            if (earliest.isEmpty() || earliest.size() == candidates.size()) return candidates;
            boolean later = laterNext; laterNext = !laterNext;
            return later ? candidates.stream().filter(need -> !earliest.contains(need)).toList() : earliest;
        }
        private List<Need> preferredPriority(List<Need> runnable) {
            var blocking = runnable.stream().filter(need -> need.value().unblocksWork()).toList();
            if (blocking.isEmpty()) return runnable;
            if (blocking.size() < runnable.size()) {
                boolean ordinary = ordinaryNext;
                ordinaryNext = !ordinaryNext;
                if (ordinary) return runnable.stream().filter(need -> !need.value().unblocksWork()).toList();
            }
            var last = blocking.stream().filter(need -> need.value().priority() == CargoDeliveryNeed.Priority.LAST_INPUT).toList();
            if (last.isEmpty() || last.size() == blocking.size()) return blocking;
            boolean partial = partialNext;
            partialNext = !partialNext;
            return partial ? blocking.stream().filter(need -> need.value().priority() == CargoDeliveryNeed.Priority.BLOCKING).toList() : last;
        }
    }
    private Optional<LogisticsJob> advanceSelected(FrontierV3ResidentEnvironment environment, Input input, long tick,
            boolean canAdmit, Need need, List<Need> needs) {
        if (!tasks.containsKey(need.key())) {
            // Different navigation profiles try the same order in succession.
            // A parked profile with no worker gives way to an available one.
            tasks.entrySet().removeIf(entry -> {
                if (!entry.getKey().request().equals(need.key().request())) return false;
                var displaced = entry.getValue();
                event("RETIRED", "WORKER_PROFILE_UNAVAILABLE", displaced);
                retire(displaced);
                return true;
            });
        }
        var cursor = tasks.computeIfAbsent(need.key(), ignored -> new Planning(input, need)); observed = cursor;
        try { return advance(environment, input, tick, cursor, canAdmit); }
        finally {
            // Offers parked on stock. A stock/review publication wakes admission.
            // Ready route dependencies and computation grants use addresses.
            if (needs.stream().anyMatch(other -> !other.key().equals(need.key())
                    && continuation(tasks.get(other.key()), canAdmit))) preparedReady.run();
            if (needs.stream().anyMatch(value -> runnable(value, tick, canAdmit))) ready.run();
        }
    }
    private static boolean completed(Planning cursor) { return cursor != null && cursor.future != null && cursor.continuation.completed(cursor.future); }
    private static boolean continuation(Planning cursor, boolean canAdmit) {
        return cursor != null && (completed(cursor) || cursor.continuation.inputsReady()
                || canAdmit && cursor.offer != null);
    }
    boolean readyContinuation(boolean canAdmit) { return tasks.values().stream().anyMatch(cursor -> continuation(cursor, canAdmit)); }
    private void signalCompleted() { preparedReady.run(); ready.run(); }
    private boolean runnable(Need need, long tick, boolean canAdmit) {
        if (failures.containsKey(need.key())) return false;
        if (tick < retryAfter.getOrDefault(need.key(), Long.MIN_VALUE)) return false;
        var cursor = tasks.get(need.key());
        if (cursor == null) {
            if (!hasEligibleWorker(need.profile())) return false;
            return tasks.values().stream().noneMatch(other -> other.selected.key().request().equals(need.key().request())
                    && (!other.waitingForWorker || hasEligibleWorker(other.selected.profile())));
        }
        if (cursor.offer != null) return canAdmit;
        if (completed(cursor)) return true;
        if (cursor.waitingForWorker) return hasEligibleWorker(need.profile());
        boolean poolChanged = !cursor.latest.workers().equals(witness.workers()) || cursor.latest.stock().revision() != witness.stock().revision();
        return cursor.future == null && (!cursor.continuation.awaitingInputs() || cursor.continuation.inputsReady()
                || poolChanged || !KnownPedestrianRouteKnowledge.sameGeometryInputs(cursor.geometry, witness.geometry()));
    }
    private boolean hasEligibleWorker(UnitNavigationProfile profile) {
        return readyProfiles.contains(profile);
    }
    private Optional<LogisticsJob> advance(FrontierV3ResidentEnvironment environment, Input input, long tick, Planning cursor, boolean canAdmit) {
        if (!FrontierV3DelayTrace.pointsEnabled()) return advancePreparation(environment, input, tick, cursor, canAdmit);
        var request = cursor.selected.value();
        try (var scope = FrontierV3DelayTrace.operation(request.requester(), request.id(), tick, input.owner().revision())) {
            if (cursor.trace.id == 0) {
                cursor.trace = FrontierV3DelayTrace.task("DELIVERY_PREPARATION", request.requester().world().value(), cursor.key.owner());
                cursor.trace.mark("OBSERVED_PREPARATION", cursor.key.command().value(), cursor.lifetime);
            }
            return cursor.trace.call(() -> {
                try (var current = FrontierV3DelayTrace.operation(request.requester(), request.id(), tick, input.owner().revision())) {
                    return advancePreparation(environment, input, tick, cursor, canAdmit);
                }
            });
        }
    }
    private Optional<LogisticsJob> advancePreparation(FrontierV3ResidentEnvironment environment, Input input, long tick, Planning cursor, boolean canAdmit) {
        if (cursor.future != null) {
            if (!cursor.future.isDone()) return Optional.empty();
            harvest(input, tick, cursor, canAdmit);
        }
        if (cursor.offer != null) {
            if (!canAdmit) return Optional.empty();
            var offer = takeOffer(input, tick, cursor);
            if (offer.isPresent()) return offer;
        }
        if (tasks.get(cursor.selected.key()) != cursor || !runnable(cursor.selected, tick, canAdmit)) return Optional.empty();
        cursor.plannedAtTick = tick;
        var view = PedestrianRoutePlanning.readView(); var reads = FrontierV3ResidentNavigation.nativeReads(cursor.key);
        environment.<PedestrianRoutePlanning.Prepared<Optional<Step>>>prepareAssignedSlices(cursor.key.owner(), cursor.key.command(), ScheduledExecutionUrgency.ORDINARY,
                () -> PedestrianRoutePlanning.forLocalActivityPreparation(() -> FrontierV3ResidentNavigation.captureStep(view, reads,
                        () -> FrontierWorldState.duringUnpublishedTransition(() -> ImmutablePlanningScope.within(() -> { cursor.latest = input; return cursor.advance(); })))))
                .ifPresent(future -> {
                    cursor.trace.mark("PORTION_GRANTED");
                    if (cursor.waitingForWorker) cursor.trace.mark("WORKER_WAIT_RESUMED");
                    cursor.waitingForWorker = false; cursor.future = future;
                    cursor.continuation.submitted(future, "DELIVERY_PREPARATION", tick,
                            () -> { cursor.completed = new Completion(future, System.nanoTime()); signalCompleted(); });
                });
        return Optional.empty();
    }
    private void harvest(Input input, long tick, Planning cursor, boolean canAdmit) {
        var result = cursor.continuation.read(cursor.future);
        if (result instanceof FrontierV3PreparationContinuation.Result.Failed<PedestrianRoutePlanning.Prepared<Optional<Step>>> failed) {
            var failure = failed.failure();
            failures.put(cursor.selected.key(), new PreparationState(cursor.selected.value(), cursor.selected.profile(), cursor.key, cursor.lifetime,
                    failure.state(), Optional.of(failure.condition()), OptionalLong.empty(), failure.description()));
            event(failure.state(), "CALCULATION_NOT_A_ROUTE_RESULT", cursor);
            tasks.remove(cursor.selected.key()); retire(cursor);
            return;
        }
        var prepared = ((FrontierV3PreparationContinuation.Result.Completed<PedestrianRoutePlanning.Prepared<Optional<Step>>>) result).value();
        var attempt = cursor.continuation.consume(cursor.future); var completion = cursor.completed;
        FrontierV3DelayTrace.observed(cursor.future);
        cursor.readyWaitMillis = completion != null && completion.future() == cursor.future ? Math.max(0, (System.nanoTime() - completion.atNanos()) / 1_000_000) : -1;
        cursor.future = null; event("COMPLETED", "RESULT_READY", cursor);
        if (prepared.observation().result().isPresent()) {
            FrontierV3ResidentNavigation.retainNativeReads(cursor.key, prepared);
            var step = prepared.observation().result().orElseThrow();
            if (step.waitingForWorker()) {
                cursor.waitingForWorker = true;
                cursor.trace.mark("WAITING_FOR_WORKER");
                event("WAITING", "NO_ELIGIBLE_WORKER", cursor);
                return;
            }
            if (step.job().isEmpty()) {
                if (cursor.exhausted) retry(cursor, input, tick, "EXHAUSTED");
                return;
            }
            cursor.offer = step.job().orElseThrow();
            cursor.trace.mark("OFFER_PREPARED");
            String gate = canAdmit ? "READY" : input.owner().stock().isPresent() ? "WAIT_STOCK" : "WAIT_OWNER_REVIEW";
            event("OFFER_PREPARED", gate, cursor);
            return;
        }
        cursor.continuation.awaitInputs(attempt, cursor.key, prepared, "DELIVERY_NAVIGATION_INPUT", tick, this::signalCompleted);
    }
    private Optional<LogisticsJob> takeOffer(Input input, long tick, Planning cursor) {
        var prepared = cursor.offer;
        cursor.offer = null;
        var offered = prepared.job();
        if (!(prepared.regions().size() <= PedestrianGeometryRevision.MAX_REGIONS
                ? KnownPedestrianRouteKnowledge.sameGeometryInputs(prepared.geometry(), input.geometry(), prepared.regions())
                : KnownPedestrianRouteKnowledge.sameGeometryInputs(prepared.geometry(), input.geometry()))) {
            event("RECONSIDERED", "ROUTE_GEOMETRY_CHANGED", cursor);
            return Optional.empty();
        }
        var worker = input.workers().stream().filter(value -> value.body().actorId().equals(offered.actor()) && value.available()
                && value.body().location().supportingSurface().equals(offered.returnTo()) && value.body().location().navigationProfile().equals(cursor.selected.profile())
                && value.authority().generation() == offered.admission().expectedGeneration()).findFirst();
        if (worker.isEmpty()) { event("RECONSIDERED", "WORKER_CHANGED", cursor); return Optional.empty(); }
        var need = input.needs().stream().flatMap(value -> value.remainingAfter(input.owner().jobs().values(), input.stock().allocations()).stream())
                .filter(value -> RequestKey.of(value).equals(cursor.selected.key().request())).findFirst();
        var current = need.flatMap(value -> forCurrentNeed(cursor.selected.value(), value, offered));
        if (current.isPresent() && current.orElseThrow().cargo() instanceof LogisticsJob.Materials material
                && material.trip().following().isPresent() && !sourceCurrent(current.orElseThrow(), input.stock())) {
            var job = current.orElseThrow();
            current = Optional.of(job.cargo(new LogisticsJob.Materials(material.trip().firstOnly()), job.phase()));
        }
        if (current.isEmpty() || !sourceCurrent(current.orElseThrow(), input.stock())) { retry(cursor, input, tick, "NEED_OR_SOURCE_CHANGED"); return Optional.empty(); }
        if (current.orElseThrow().cargo() instanceof LogisticsJob.Materials materials)
            cursor.acceptedQuantity = materials.trip().place().portion().quantity();
        cursor.trace.mark("OFFERED", offered.id().value(), 0);
        event("OFFER", "WORKER_MATCHED", cursor);
        return current;
    }
    private boolean sourceCurrent(LogisticsJob job, ResourceStockState stock) {
        if (job.cargo() instanceof LogisticsJob.Materials material) {
            try {
                for (var pickup : material.trip().pendingStops()) ResourceStockTransferScope.requireSourcePlanningEvidence(stock, pickup);
            }
            catch (IllegalArgumentException changed) { return false; }
        }
        return true;
    }
    /** Refresh only an unadmitted manifest. Its route, grant and real source
     * evidence remain subject to the existing current-state admission checks. */
    static Optional<LogisticsJob> forCurrentNeed(CargoDeliveryNeed planned, CargoDeliveryNeed current, LogisticsJob offered) {
        if (!RequestKey.of(planned).equals(RequestKey.of(current)) || !offered.requester().equals(current.requester()) || !offered.request().equals(current.id())
                || !current.sameObligation(offered)) return Optional.empty();
        if (current.payload() instanceof CargoDeliveryNeed.Equipment equipment)
            return offered.cargo() instanceof LogisticsJob.Equipment item && item.item().equals(equipment.item()) ? Optional.of(offered) : Optional.empty();
        if (!(offered.cargo() instanceof LogisticsJob.Materials materials)) return Optional.empty();
        var wanted = (CargoDeliveryNeed.Material) current.payload(); var trip = materials.trip();
        var take = (ActorContainerItemOrder.Portion.Fungible) trip.take().portion();
        var place = (ActorContainerItemOrder.Portion.Fungible) trip.place().portion();
        if (!take.itemKind().equals(wanted.kind()) || !place.itemKind().equals(wanted.kind()) || !trip.gathered().isEmpty()) return Optional.empty();
        if (!take.lotQuantities().equals(place.lotQuantities()) && trip.following().isEmpty()) return Optional.empty();
        var resized = trip.limit(wanted.quantity());
        return Optional.of(resized == trip ? offered : offered.cargo(new LogisticsJob.Materials(resized), offered.phase()));
    }

    private void retry(Planning cursor, Input input, long tick, String reason) {
        event("RETIRED", reason, cursor); tasks.remove(cursor.selected.key()); retire(cursor);
        retryAfter.put(cursor.selected.key(), tick + Math.max(1, input.geometry().bootstrap().ruleset().cadence().resourceHarvestRetryInterval()));
    }
    Map<String, Object> observation() { return observed == null ? Map.of("gate", "NO_RETAINED_SELECTION", "requests", tasks.size()) : boundedObservation(observation(observed)); }
    /** Copies actual retained gates, not only the last cursor selected for a visit.
     * No readiness predicate, native query, matching or new admission runs here. */
    List<PreparationState> preparationStates() {
        var result = new ArrayList<PreparationState>(failures.values());
        for (var cursor : tasks.values()) {
            var wait = cursor.continuation.observation();
            String phase = wait.map(FrontierV3PreparationContinuation.Observation::state).orElse(cursor.offer != null
                    ? "OFFER_PREPARED" : cursor.waitingForWorker ? "WAITING_FOR_WORKER" : "CALCULATION_NOT_ADMITTED");
            result.add(new PreparationState(cursor.selected.value(), cursor.selected.profile(), cursor.key, cursor.lifetime, phase,
                    wait.map(FrontierV3PreparationContinuation.Observation::condition), OptionalLong.empty(), ""));
        }
        if (witness != null) retryAfter.forEach((key, tick) -> witness.needs().stream().filter(need -> RequestKey.of(need).equals(key.request())).findFirst()
                .ifPresent(need -> result.add(new PreparationState(need, key.profile(),
                        new PedestrianPreparationWaitIndex.Key(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, witness.owner().owner().subject()),
                                new CommandId("executor:delivery-plan/" + UUID.nameUUIDFromBytes(key.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)))),
                        -1, "RETRY_SCHEDULED", Optional.empty(), OptionalLong.of(tick), ""))));
        return List.copyOf(result);
    }
    private Map<String, Object> observation(Planning cursor) {
        var view = cursor.observation; var facts = new LinkedHashMap<String, Object>();
        facts.put("lifetime", cursor.lifetime); facts.put("completionWaitMillis", cursor.readyWaitMillis); facts.put("gate", view.phase());
        facts.put("requests", tasks.size()); facts.put("requester", cursor.selected.value().requester()); facts.put("request", cursor.selected.value().id());
        cursor.selected.value().obligation().ifPresent(value -> facts.put("intentKey", value.consumer().resultKey()));
        if (cursor.future instanceof FrontierV3CalculationFuture<?> calculation) {
            facts.put("resultKey", calculation.identity().resultKey()); facts.put("service", calculation.service());
        }
        facts.put("profile", cursor.selected.profile()); facts.put("sources", view.sources()); facts.put("receivers", view.receivers());
        facts.put("contactChoices", view.choices()); facts.put("contactRanges", view.ranges()); facts.put("catalogRebuilds", view.catalogRebuilds()); facts.put("catalogReviews", view.catalogReviews());
        facts.put("catalogProgress", view.catalog());
        facts.put("waiting", cursor.continuation.awaitingInputs()); facts.put("preparationPending", cursor.future != null && !cursor.future.isDone());
        facts.put("deadlineRejectedDetours", cursor.deadlineRejectedDetours);
        facts.put("effortRejectedDetours", cursor.effortRejectedDetours);
        facts.put("directTicks", cursor.directTicks);
        facts.put("pickupTicks", cursor.selectedPickupTicks);
        if (cursor.selected.value().payload() instanceof CargoDeliveryNeed.Material material) {
            facts.put("item", material.kind()); facts.put("remainingAfter", material.quantity());
            facts.put("usefulQuantity", material.usefulQuantity());
            cursor.selected.value().timing().ifPresent(t -> facts.put("usefulByTick", t.usefulByTick()));
        }
        if (cursor.pickupAccount != null) {
            facts.put("pickupAccount", cursor.pickupAccount.value()); facts.put("courierJob", cursor.courierJob.value());
            facts.put("availableAtPickup", cursor.availableAtPickup); facts.put("excludedLotCount", cursor.excludedAtPickup);
            facts.put("allocationLimit", cursor.permittedAtPickup); facts.put("receivingRoomApplies", cursor.capacityApplies);
            facts.put("offeredQuantity", cursor.offeredQuantity); facts.put("acceptedQuantity", cursor.acceptedQuantity);
        }
        facts.put("workerWaitProven", cursor.waitingForWorker);
        facts.put("routeWait", FrontierV3ResidentNavigation.diagnostic(cursor.key, 1));
        var current = witness;
        if (current != null) {
            current.needs().stream().filter(need -> RequestKey.of(need).equals(cursor.selected.key().request())).findFirst()
                    .flatMap(CargoDeliveryNeed::timing).ifPresent(dates -> facts.put("milestones", dates.milestones()));
            facts.put("workerPoolSize", current.workers().size());
            facts.put("workerPool", current.workers().stream().limit(3).map(worker -> {
                var actor = worker.body().actorId();
                boolean pocket = ActorConsumables.freePocket(current.stock().resources(), actor).isPresent();
                var carried = pocket ? List.of() : ActorCarriedResources.accounts(current.stock().resources(), actor).stream().limit(2).map(account -> Map.of(
                        "account", account.id().value(), "slot", account.actorPresentation().map(Object::toString).orElse("NONE"),
                        "items", account.lotQuantities().entrySet().stream().limit(4).map(lot ->
                                current.stock().resources().lots().get(lot.getKey()).itemKind() + " x" + lot.getValue()).toList())).toList();
                return Map.of("actor", actor.value(), "vacant", worker.available(),
                        "current", worker.authority().current().map(value -> value.execution().activityKind().name()).orElse("NONE"),
                        "handoff", worker.authority().pending().isPresent(), "continuations", worker.authority().continuations().size(),
                        "job", current.owner().jobs().containsKey(actor),
                        "profileMatches", worker.body().location().navigationProfile().equals(cursor.selected.profile()),
                        "freePocket", pocket, "blockedPockets", carried);
            }).toList());
        }
        view.transfer().ifPresent(value -> facts.put("transferProgress", value)); view.approach().ifPresent(value -> facts.put("workerProgress", value));
        return facts;
    }
    static Map<String, Object> preparationObservation(Map<String, Object> facts, long economyRevision) {
        var complete = new TreeMap<>(facts);
        complete.put("economyRevision", economyRevision);
        return boundedObservation(complete);
    }
    static Map<String, Object> boundedObservation(Map<String, Object> facts) {
        return io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.boundedSamples(
                facts, "workerPool", "milestones", "routeWait", "workerProgress", "transferProgress", "catalogProgress");
    }
    private void retire(Planning cursor) {
        if (observed == cursor) observed = null;
        cursor.trace.mark("PREPARATION_RETIRED");
        cursor.continuation.clear();
        if (cursor.future != null) cursor.future.cancel(false);
        FrontierV3ResidentNavigation.releaseNative(cursor.key);
    }
    private void event(String phase, String reason, Planning cursor) { observer.accept(new PreparationEvent(phase, reason, () -> observation(cursor))); }
    void clear() { clear("OWNER_RELEASED"); }
    void clear(String reason) { tasks.values().forEach(cursor -> { event("RETIRED", reason, cursor); retire(cursor); }); tasks.clear(); failures.clear(); retryAfter.clear(); witness = null; observed = null; }
}
