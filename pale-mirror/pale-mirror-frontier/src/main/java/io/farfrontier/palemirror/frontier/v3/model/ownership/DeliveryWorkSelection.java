package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.BlockInteractionReach;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.LocalHaul;
import java.util.*;

/** One request-owned calculation per transfer/profile, followed by worker matching, in COLD and native
 * hosts. It owns neither resident authority nor stock reservations. */
public final class DeliveryWorkSelection {
    private DeliveryWorkSelection() { }

    private static final int SEARCH_ALTERNATIVES_PER_LEG = 2;
    public record Worker(ResidentAuthorityState authority, ActorActuationFacts body) {
        public Worker { if (!authority.owner().subject().equals(body.actorId()) || !authority.owner().world().equals(body.world())) throw new IllegalArgumentException("foreign courier facts"); }
        public boolean available() { return available(authority); }
        public static boolean available(ResidentAuthorityState authority) {
            return authority.alive() && authority.current().isEmpty() && authority.pending().isEmpty() && authority.continuations().isEmpty();
        }
    }
    public record Input(FrontierWorldState geometry, LogisticsOwnerState owner, ResourceStockState stock,
            Map<SubjectId, ResourceStockGenesis.Source> sources, List<ExactEquipmentState> equipment,
            List<Worker> workers, List<CargoDeliveryNeed> needs, Set<SubjectId> buffers) {
        public Input(FrontierWorldState geometry, LogisticsOwnerState owner, ResourceStockState stock,
                Map<SubjectId, ResourceStockGenesis.Source> sources, List<ExactEquipmentState> equipment,
                List<Worker> workers, List<CargoDeliveryNeed> needs) {
            this(geometry, owner, stock, sources, equipment, workers, needs, Set.of());
        }
    }
    public record RequestKey(CanonicalOwnerId requester, SubjectId id, CargoDeliveryNeed.Route route, Object payload, Optional<DeliveryObligation> obligation) {
        public static RequestKey of(CargoDeliveryNeed need) {
            return new RequestKey(need.requester(), need.id(), need.route(), switch (need.payload()) {
                case CargoDeliveryNeed.Material material -> material.kind();
                case CargoDeliveryNeed.Equipment equipment -> equipment;
            }, need.obligation().map(value -> value.quantity(1)));
        }
    }
    public record RequestOrder(CanonicalOwnerId requester, SubjectId id) implements Comparable<RequestOrder> {
        public static RequestOrder of(CargoDeliveryNeed need) { return new RequestOrder(need.requester(), need.id()); }
        @Override public int compareTo(RequestOrder other) {
            return Comparator.comparing((RequestOrder value) -> value.requester().world().value())
                    .thenComparingInt(value -> value.requester().kind().wireTag()).thenComparing(value -> value.requester().subject()).thenComparing(RequestOrder::id).compare(this, other);
        }
    }
    public record Need(CargoDeliveryNeed value, UnitNavigationProfile profile) { public Key key() { return new Key(RequestKey.of(value), profile); } }
    public record Key(RequestKey request, UnitNavigationProfile profile) implements Comparable<Key> {
        @Override public int compareTo(Key other) {
            int order = new RequestOrder(request.requester(), request.id()).compareTo(new RequestOrder(other.request.requester(), other.request.id()));
            if (order == 0) order = request.obligation().toString().compareTo(other.request.obligation().toString());
            return order != 0 ? order : profile.toString().compareTo(other.profile.toString());
        }
    }
    public record PreparedJob(LogisticsJob job, FrontierWorldState geometry, Set<PedestrianGeometryRevision.Region> regions) { }
    public record Step(Optional<PreparedJob> job, boolean waitingForWorker) {
        public static final Step WAITING_FOR_WORKER = new Step(Optional.empty(), true);
        public Step(Optional<PreparedJob> job) { this(job, false); }
    }
    public static int comparePickupEffort(long leftDistance, int leftQuantity, long rightDistance, int rightQuantity) {
        return SettlementStaffingReview.comparePickupEffort(leftDistance, leftQuantity, rightDistance, rightQuantity);
    }
    /** The consumer can collect finite finished output directly. A separate
     * producer collection into storage is an alternative, not a prerequisite. */
    public static List<ResourceStorageSelection.Source> supplySources(Input input, String item) {
        return OwnedStockAvailability.withdrawable(input.geometry().bootstrap(), input.owner().owner().subject(),
                input.stock().resources(), input.sources().values().stream().map(ResourceStockGenesis.Source::container).toList(), item, true);
    }
    /** Local stores kept for this tool above every warehouse, such as the hoes at the farm. Empty leaves the ordinary choice. */
    static Set<SubjectId> toolYards(Input input, CargoDeliveryNeed.Payload payload, String kind) {
        if (!(payload instanceof CargoDeliveryNeed.Equipment) || input.geometry().bootstrap().ruleset().labour().commonWork().isEmpty()) return Set.of();
        var stores = input.sources().values().stream().map(ResourceStockGenesis.Source::container)
                .filter(store -> ResourceStorageSelection.permits(store, input.owner().owner().subject(), kind, Set.of(ResourceStorageRole.WAREHOUSE))).toList();
        int highest = stores.stream().mapToInt(store -> store.storage().orElseThrow().priority()).max().orElse(0);
        return stores.stream().filter(store -> store.storage().orElseThrow().priority() == highest && input.buffers().contains(store.id()))
                .map(ContainerRecord::id).collect(java.util.stream.Collectors.toUnmodifiableSet());
    }
    public record Endpoint(ShipmentEndpoint value, List<SurfaceAnchor> contacts,
                            List<PedestrianContactComponents.Component> groups) {
        public Endpoint { contacts = List.copyOf(contacts); }
    }
    public record ContactRange(Endpoint source, Endpoint receiving, boolean grouped) {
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
    public record Transfer(ShipmentEndpoint pickup, PedestrianContactComponents.Component pickupContacts, ShipmentEndpoint receiving,
            Optional<FungibleResourceCustodySupport.LotSelection> portion, long limit, int available, int excluded) { }
    public record CatalogProgress(int source, int sourceCount, int receiver, int receiverCount,
            int contact, int contactCount, int pairSource, int pairReceiver) { }
    public record Observation(String phase, int sources, int receivers, Optional<PedestrianRouteCandidates.Progress> transfer,
            Optional<PedestrianRouteCandidates.Progress> approach, long choices, int ranges, long catalogRebuilds, long catalogReviews, CatalogProgress catalog) { }
    public static class Preparation {
        public final Need selected;
        public volatile Observation observation = new Observation("PREPARING_ENDPOINTS", 0, 0, Optional.empty(), Optional.empty(), 0, 0, 0, 0, new CatalogProgress(0, 0, 0, 0, 0, 0, 0, 0));
        public volatile Input latest;
        public long plannedAtTick;
        public int deadlineRejectedDetours, effortRejectedDetours;
        public long directTicks, selectedPickupTicks;
        // Scalar observations travel with the chosen job, never the last rejected candidate.
        public int availableAtPickup, excludedAtPickup, offeredQuantity, acceptedQuantity;
        public long permittedAtPickup;
        public boolean capacityApplies;
        public SubjectId pickupAccount, courierJob;
        Input input;
        CargoDeliveryNeed currentNeed;
        public FrontierWorldState geometry;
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
        public boolean exhausted, catalogRefresh, consumerTurn, initialCatalogComplete;
        boolean compactedCatalog, allContacts, primaryCatalog;
        String portionPhase = "PREPARING_ENDPOINTS";
        PedestrianTransferSelection<Transfer, Worker> selection;
        public Preparation(Input input, Need selected) {
            this.input = input; latest = input; geometry = input.geometry(); this.selected = selected;
            primaryCatalog = selected.value().route() instanceof CargoDeliveryNeed.Supply supply
                    && supply.receiving() instanceof ShipmentEndpoint.ProductionPort;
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
                occupiedSlots = DeliveryWorkSelection.occupiedSlots(equipmentPublications);
            }
            return occupiedSlots;
        }
        /** Optimistic stacking bound for detached advice; execution validates the full capacity proof. */
        private int receivingRoom(ShipmentEndpoint endpoint, String kind) {
            if (!(endpoint instanceof ShipmentEndpoint.Storage || endpoint instanceof ShipmentEndpoint.Depot)) return Integer.MAX_VALUE;
            return receivingRoom.computeIfAbsent(endpoint, target -> coldReceivingRoom(target, kind).orElse(Integer.MAX_VALUE));
        }
        private OptionalInt coldReceivingRoom(ShipmentEndpoint endpoint, String kind) {
            return coldRoom(input, occupiedSlots(), endpoint, kind);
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
            var yards = source ? Set.<SubjectId>of() : toolYards(input, need.payload(), kind);
            return input.sources().values().stream().filter(value -> yards.isEmpty() || yards.contains(value.container().id())).filter(value -> source ? ResourceStorageSelection.permitsWithdrawal(value.container(), input.owner().owner().subject(), roles)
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
        public Optional<Step> advance() {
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
            currentNeed = input.needs().stream().flatMap(value -> value.remainingAfter(input.owner().deliveries(), input.stock().allocations()).stream())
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
                var offered = offered(input, pickup, material.kind(), limit).orElse(null);
                if (offered == null) return Optional.empty();
                excluded = offered.excluded();
                available = offered.available();
                portion = Optional.of(offered.portion());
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
            var passages = new ArrayList<>(OnwardApproach.passages(geometry, pickup));
            passages.addAll(OnwardApproach.passages(geometry, receiver));
            var knowledge = OnwardApproach.knowledge(geometry, passages, selected.profile());
            SurfaceAnchor nearest = null;
            long best = Long.MAX_VALUE;
            for (var target : targets) {
                long distance = from.manhattanDistance(target);
                if (distance >= best) continue;
                var read = PedestrianRoutePlanning.peek(OnwardApproach.request(input.owner().owner().subject(), knowledge, from, target));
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
            var job = LogisticsJob.propose(input.owner().owner(), worker.authority(), worker.body().location(), input.stock(),
                    selected.value(), currentNeed, transfer.pickup(), transfer.receiving(), pickup, destination, transfer.portion(),
                    trip -> extraPickup(transfer, trip, (CargoDeliveryNeed.Material) currentNeed.payload(), pickup, confirmedRoute, worker));
            if (job.cargo() instanceof LogisticsJob.Materials materials) {
                pickupAccount = transfer.portion().orElseThrow().accountId(); courierJob = job.id();
                capacityApplies = !(transfer.receiving() instanceof ShipmentEndpoint.ProductionPort);
                availableAtPickup = transfer.available(); excludedAtPickup = transfer.excluded();
                permittedAtPickup = transfer.limit();
                offeredQuantity = materials.trip().place().portion().quantity();
            }
            return job;
        }
    }
    /** The largest unpromised holding at one pickup, cut to the wanted quantity. */
    record Offered(FungibleResourceCustodySupport.LotSelection portion, int available, int excluded) { }
    static Optional<Offered> offered(Input input, ShipmentEndpoint pickup, String kind, int limit) {
        var home = input.owner().owner().subject(); var resources = input.stock().resources();
        Offered best = null;
        for (var account : FungibleResourceCustodySupport.accountsAt(resources, pickup.custody())) {
            var omitted = input.owner().unavailablePickupLots(account);
            int available = FungibleResourceCustodySupport.unclaimedQuantity(resources, account.id(), home, kind, omitted);
            if (available <= 0 || best != null && available <= best.available()) continue;
            var portion = FungibleResourceCustodySupport.selectAtAccount(resources, account.id(), home, kind, Math.min(limit, available), omitted);
            if (portion.isPresent()) best = new Offered(portion.orElseThrow(), available, omitted.size());
        }
        return Optional.ofNullable(best);
    }
    static Map<SubjectId, Set<Integer>> occupiedSlots(Collection<ExactEquipmentState> equipment) {
        var slots = new HashMap<SubjectId, Set<Integer>>();
        for (var item : equipment)
            if (!item.retired() && item.lastItem().custody() instanceof InventoryCustody.ContainerSlot slot)
                slots.computeIfAbsent(slot.containerId(), ignored -> new HashSet<>()).add(slot.slot());
        return slots;
    }
    static OptionalInt coldRoom(Input input, Map<SubjectId, Set<Integer>> occupied, ShipmentEndpoint endpoint, String kind) {
        var source = input.stock().sources().containers().get(endpoint.containerId());
        var installed = input.sources().get(endpoint.containerId());
        if (source == null || !source.permitsCold() || installed == null) return OptionalInt.empty();
        var publisher = new CanonicalOwnerId(source.owner().world(), CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, source.owner().subject());
        var capacity = new ColdContainerCapacity(publisher, source, installed.container().compartmentLayout(),
                occupied.getOrDefault(endpoint.containerId(), Set.of()));
        return OptionalInt.of(capacity.remaining(input.stock().resources(), container(endpoint), kind));
    }
    public static boolean eligibleWorker(Input input, UnitNavigationProfile profile, Worker worker) {
        return worker.available() && worker.body().location().navigationProfile().equals(profile)
                && !input.owner().jobs().containsKey(worker.body().actorId())
                && ActorConsumables.freePocket(input.stock().resources(), worker.body().actorId()).isPresent();
    }

    static boolean supported(KnownPedestrianRouteKnowledge knowledge, SurfaceAnchor point) { return knowledge.surfacesAt(point.x(), point.z()).contains(point) && knowledge.clearStation(point); }
    private static ResourceCustody.Container container(ShipmentEndpoint endpoint) {
        if (!(endpoint.custody() instanceof ResourceCustody.Container custody)) throw new IllegalArgumentException("pedestrian delivery requires a declared container endpoint");
        return custody;
    }
    public static boolean sourceCurrent(LogisticsJob job, ResourceStockState stock) {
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
    public static Optional<LogisticsJob> forCurrentNeed(CargoDeliveryNeed planned, CargoDeliveryNeed current, LogisticsJob offered) {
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
}
