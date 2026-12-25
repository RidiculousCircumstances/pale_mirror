package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentResourceStock;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Disposable source/route cursor over the actual resource owner's immutable
 * stock. Waiting routes use the same preparation wait index as patrols. */
final class FrontierV3OwnedSupplyPlanning {
    record Input(FrontierWorldState geometry, SubjectId home, ActorExecutionId execution, long goalOrdinal, long goalRevision, SubjectId account, String itemKind, ActorActuationFacts body, PersistentResourceStock.Indexed read,
            Map<SubjectId,ResourceStockGenesis.Source> sources, java.util.function.Function<FrontierWorldState, KnownPedestrianRouteKnowledge> knowledge,
            int loadSize, int minimumLoad, Set<SurfaceAnchor> excludedStations, List<SurfaceAnchor> onward, Optional<ActorItemSlot.AttachedStorage> attached,
            Map<SubjectId, Map<SubjectId, Integer>> unavailable, boolean productionOutput, boolean refillExisting, Optional<ResidentProfile> departureProfile) {
        Input(FrontierWorldState geometry, SubjectId home, ActorExecutionId execution, long goalOrdinal, long goalRevision, SubjectId account, String itemKind,
                ActorActuationFacts body, PersistentResourceStock.Indexed read, Map<SubjectId, ResourceStockGenesis.Source> sources,
                java.util.function.Function<FrontierWorldState, KnownPedestrianRouteKnowledge> knowledge, int loadSize, int minimumLoad,
                Set<SurfaceAnchor> excludedStations, List<SurfaceAnchor> onward, Optional<ActorItemSlot.AttachedStorage> attached,
                Map<SubjectId, Map<SubjectId, Integer>> unavailable, boolean productionOutput, boolean refillExisting) {
            this(geometry, home, execution, goalOrdinal, goalRevision, account, itemKind, body, read, sources, knowledge,
                    loadSize, minimumLoad, excludedStations, onward, attached, unavailable, productionOutput, refillExisting, Optional.empty());
        }
        Input(FrontierWorldState geometry, SubjectId home, ActorExecutionId execution, long goalOrdinal, long goalRevision, SubjectId account, String itemKind,
                ActorActuationFacts body, PersistentResourceStock.Indexed read, Map<SubjectId, ResourceStockGenesis.Source> sources,
                java.util.function.Function<FrontierWorldState, KnownPedestrianRouteKnowledge> knowledge, int loadSize, int minimumLoad,
                Set<SurfaceAnchor> excludedStations, List<SurfaceAnchor> onward, Optional<ActorItemSlot.AttachedStorage> attached,
                Map<SubjectId, Map<SubjectId, Integer>> unavailable, boolean productionOutput) {
            this(geometry, home, execution, goalOrdinal, goalRevision, account, itemKind, body, read, sources, knowledge,
                    loadSize, minimumLoad, excludedStations, onward, attached, unavailable, productionOutput, false);
        }
        Input(FrontierWorldState geometry, SubjectId home, ActorExecutionId execution, long goalOrdinal, long goalRevision, SubjectId account, String itemKind,
                ActorActuationFacts body, PersistentResourceStock.Indexed read, Map<SubjectId, ResourceStockGenesis.Source> sources,
                java.util.function.Function<FrontierWorldState, KnownPedestrianRouteKnowledge> knowledge, int loadSize, int minimumLoad,
                Set<SurfaceAnchor> excludedStations, List<SurfaceAnchor> onward, Optional<ActorItemSlot.AttachedStorage> attached,
                Map<SubjectId, Map<SubjectId, Integer>> unavailable) {
            this(geometry, home, execution, goalOrdinal, goalRevision, account, itemKind, body, read, sources, knowledge,
                    loadSize, minimumLoad, excludedStations, onward, attached, unavailable, false);
        }
        Input(FrontierWorldState geometry, SubjectId home, ActorExecutionId execution, long goalOrdinal, long goalRevision, SubjectId account, String itemKind,
                ActorActuationFacts body, PersistentResourceStock.Indexed read, Map<SubjectId, ResourceStockGenesis.Source> sources,
                java.util.function.Function<FrontierWorldState, KnownPedestrianRouteKnowledge> knowledge, int loadSize, int minimumLoad,
                Set<SurfaceAnchor> excludedStations, List<SurfaceAnchor> onward, Optional<ActorItemSlot.AttachedStorage> attached) {
            this(geometry, home, execution, goalOrdinal, goalRevision, account, itemKind, body, read, sources, knowledge, loadSize, minimumLoad, excludedStations, onward, attached, Map.of());
        }
        Input(FrontierWorldState geometry, SubjectId home, ActorExecutionId execution, long goalOrdinal, long goalRevision, SubjectId account, String itemKind,
                ActorActuationFacts body, PersistentResourceStock.Indexed read, Map<SubjectId, ResourceStockGenesis.Source> sources,
                java.util.function.Function<FrontierWorldState, KnownPedestrianRouteKnowledge> knowledge, int loadSize, int minimumLoad,
                Set<SurfaceAnchor> excludedStations, Optional<SurfaceAnchor> delivery, Optional<ActorItemSlot.AttachedStorage> attached) {
            this(geometry, home, execution, goalOrdinal, goalRevision, account, itemKind, body, read, sources, knowledge, loadSize, minimumLoad, excludedStations, delivery.stream().toList(), attached);
        }
        Input(FrontierWorldState geometry, SubjectId home, ActorExecutionId execution, long goalOrdinal, long goalRevision, SubjectId account, String itemKind,
                ActorActuationFacts body, PersistentResourceStock.Indexed read, Map<SubjectId, ResourceStockGenesis.Source> sources,
                java.util.function.Function<FrontierWorldState, KnownPedestrianRouteKnowledge> knowledge, int loadSize, int minimumLoad,
                Set<SurfaceAnchor> excludedStations, Optional<SurfaceAnchor> delivery) {
            this(geometry, home, execution, goalOrdinal, goalRevision, account, itemKind, body, read, sources, knowledge, loadSize, minimumLoad, excludedStations, delivery, Optional.empty());
        }
        Input {
            Objects.requireNonNull(departureProfile); Objects.requireNonNull(attached); excludedStations = Set.copyOf(excludedStations); onward = List.copyOf(onward);
            var immutable = new HashMap<SubjectId, Map<SubjectId, Integer>>(); unavailable.forEach((id, lots) -> immutable.put(id, Map.copyOf(lots))); unavailable = Map.copyOf(immutable);
            if (refillExisting && attached.isPresent()) throw new IllegalArgumentException("shared attached loads do not request personal refilling");
            if (minimumLoad < 1 || minimumLoad > loadSize) throw new IllegalArgumentException("supply minimum exceeds its declared load");
        }
        ResourceStockState stock() { return read.state(); }
        Optional<ResourceConsumptionCommitment> consumption() { return ResourceConsumptionPlanning.accepted(stock(), execution.activityOwnerId()); }
        int available(SubjectId source) {
            return consumption().map(value -> ResourceConsumptionPlanning.quantity(stock().resources(), value.use(), source, itemKind, unavailable.getOrDefault(source, Map.of())))
                    .orElseGet(() -> FungibleResourceCustodySupport.unclaimedQuantity(stock().resources(), source, home, itemKind, unavailable.getOrDefault(source, Map.of())));
        }
        Optional<FungibleResourceCustodySupport.LotSelection> select(SubjectId source, int quantity) {
            return consumption().isPresent() ? ResourceConsumptionPlanning.select(stock().resources(), consumption().orElseThrow().use(), source, itemKind, quantity, unavailable.getOrDefault(source, Map.of()))
                    : FungibleResourceCustodySupport.selectAtAccount(stock().resources(), source, home, itemKind, quantity, unavailable.getOrDefault(source, Map.of()));
        }
        boolean usable(FungibleResourceCustodySupport.LotSelection selection) {
            return consumption().isPresent() ? ResourceConsumptionPlanning.select(stock().resources(), consumption().orElseThrow().use(), selection.accountId(), itemKind, selection.quantity(),
                unavailable.getOrDefault(selection.accountId(), Map.of()))
                    .filter(selection::equals).isPresent() : FungibleResourceCustodySupport.canUseUnclaimed(stock().resources(), selection, unavailable.getOrDefault(selection.accountId(), Map.of()));
        }
    }
    record ContactEvidence(FrontierWorldState geometry, SurfaceAnchor origin, UnitNavigationProfile profile,
            List<SurfaceAnchor> candidates, PedestrianRouteResult route, Optional<PedestrianRouteResult> multiTarget) {
        ContactEvidence { candidates = List.copyOf(candidates); Objects.requireNonNull(multiTarget); }
        boolean current(Input input, SurfaceAnchor target) {
            if (!origin.equals(input.body().location().supportingSurface()) || !profile.equals(input.body().location().navigationProfile())
                    || !candidates.contains(target) || route.destination().filter(target::equals).isEmpty()
                    || route.route().isEmpty() || !route.route().getFirst().equals(origin)) return false;
            var points = new ArrayList<>(route.route()); points.add(target);
            return KnownPedestrianRouteKnowledge.sameGeometryInputs(geometry, input.geometry(),
                    KnownPedestrianRouteKnowledge.geometryFootprint(points, profile.footprintRadius() + 3));
        }
        Map<String, Object> facts() {
            var facts = new HashMap<String, Object>(Map.of("geometryRevision", geometry.navigationGeometry().revision(), "origin", origin.toString(), "profile", profile.toString(),
                    "candidates", candidates.stream().map(SurfaceAnchor::toString).toList(), "status", route.status().name(), "reason", route.reason(),
                    "destination", route.destination().orElseThrow().toString(), "segmentEnd", route.route().getLast().toString(), "segmentSurfaces", route.route().size()));
            multiTarget.ifPresent(value -> {
                facts.put("multiStatus", value.status().name()); facts.put("multiReason", value.reason());
                facts.put("multiSegmentEnd", value.route().getLast().toString()); facts.put("multiSegmentSurfaces", value.route().size());
                facts.put("confirmationExtent", "COLD_CONNECTION");
            });
            return Map.copyOf(facts);
        }
    }
    record Selection(ActorContainerItemOrder order, ShipmentEndpoint endpoint, long onwardEdges, ContactEvidence evidence) { }
    record Result(Optional<Selection> selected, String gate, boolean complete) { }
    static PedestrianPreparationWaitIndex.Key waitKey(WorldId world, SubjectId home, ActorExecutionId execution, long goalOrdinal, long goalRevision) {
        var identity = world.value() + "\0" + execution.actorId().value() + "\0" + execution.activityKind().name() + "\0" + execution.activityOwnerId().value()
                + "\0" + execution.generation() + "\0" + goalOrdinal + "\0" + goalRevision;
        return new PedestrianPreparationWaitIndex.Key(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, home),
                new CommandId("executor:carried-supply/" + execution.activityKind().name().toLowerCase(Locale.ROOT) + "/" + UUID.nameUUIDFromBytes(identity.getBytes(java.nio.charset.StandardCharsets.UTF_8))));
    }
    private static final class Planning {
        final Input input;
        final PedestrianPreparationWaitIndex.Key key;
        final boolean searchContactSet;
        PriorityQueue<CustodyAccount> accounts;
        Iterator<PersistentResourceStock.SupplyAccount> initializing;
        CustodyAccount currentAccount;
        Optional<ActorItemSlot> pocket;
        KnownPedestrianRouteKnowledge knowledge;
        volatile FrontierWorldState geometry, latestGeometry;
        int contact;
        List<SurfaceAnchor> contacts;
        PedestrianRouteCandidates<SurfaceAnchor> alternatives;
        final List<SurfaceAnchor> eligibleContacts = new ArrayList<>();
        Set<PedestrianGeometryRevision.Region> contactRegions = Set.of();
        Object contactRevision;
        PedestrianRouteRequest contactSetRequest;
        PedestrianRouteRequest confirmationRequest;
        PedestrianRouteResult multiTargetResult;
        SurfaceAnchor chosenContact;
        ContactEvidence chosenEvidence;
        FungibleResourceCustodySupport.LotSelection load;
        ResourceStockGenesis.Source source;
        CompletableFuture<PedestrianRoutePlanning.Prepared<Optional<Result>>> future;
        boolean waiting;
        Planning(Input input, boolean searchContactSet) {
            this.input = input;
            this.searchContactSet = searchContactSet && input.onward().isEmpty();
            geometry = input.geometry(); latestGeometry = geometry;
            key = waitKey(input.body().world(), input.home(), input.execution(), input.goalOrdinal(), input.goalRevision());
        }
        private void initialize() {
            var resources = input.stock().resources();
            pocket = resources.accounts().containsKey(input.account())
                    ? ActorCarriedResources.refillSlot(resources, input.body().actorId(), input.account(), input.itemKind())
                    : input.attached().<ActorItemSlot>map(value -> value).or(() -> ActorConsumables.freePocket(resources, input.body().actorId()).map(value -> value));
            if (input.attached().isPresent()) {
                var declaration = input.stock().mobile().get(input.attached().orElseThrow().containerId());
                if (declaration == null || !declaration.actorId().equals(input.body().actorId())) pocket = Optional.empty();
            }
            initializing = input.read().supply().accounts().values().iterator();
            accounts = new PriorityQueue<>(Comparator
                    .comparingInt((CustodyAccount value) -> -input.sources().get(((ResourceCustody.Container)value.custody()).containerId()).container().storage().map(ResourceStoragePolicy::priority).orElse(0))
                    .thenComparingLong(value -> endpoint(value).station()
                            .manhattanDistance(input.body().location().supportingSurface()))
                    .thenComparing(value -> ((ResourceCustody.Container)value.custody()).containerId()).thenComparing(CustodyAccount::id));
        }
        private ShipmentEndpoint endpoint(CustodyAccount account) {
            var custody = (ResourceCustody.Container) account.custody();
            return ShipmentEndpointComposition.withdrawal(geometry.bootstrap(), input.sources().get(custody.containerId()).container(),
                    input.home(), custody, input.productionOutput()).orElseThrow();
        }
        private boolean withdrawable(ResourceStockGenesis.Source source, ResourceCustody custody) {
            return ShipmentEndpointComposition.withdrawal(geometry.bootstrap(), source.container(), input.home(), custody, input.productionOutput()).isPresent();
        }
        Optional<Result> advance() {
            var latest = latestGeometry;
            if (!KnownPedestrianRouteKnowledge.sameGeometryInputs(geometry, latest)) {
                geometry = latest; knowledge = null;
                if (alternatives != null) alternatives.refreshDescriptions();
                contactSetRequest = null; confirmationRequest = null; multiTargetResult = null;
                chosenContact = null;
                chosenEvidence = null;
            }
            var resources = input.stock().resources();
            if (accounts == null) { initialize(); return Optional.empty(); }
            if (pocket.isEmpty() || !input.refillExisting() && resources.accounts().containsKey(input.account())
                    || input.attached().isEmpty() && !ActorCarriedResources.canAddAccount(resources, input.body().actorId(), input.account())
                        && ActorCarriedResources.refillSlot(resources, input.body().actorId(), input.account(), input.itemKind()).isEmpty())
                return Optional.of(new Result(Optional.empty(), "NO_STOCK_POCKET", true));
            var budget = PreparationSliceBudget.bounded(128);
            while (initializing != null && initializing.hasNext()) {
                if (!budget.tryAcquire()) return Optional.empty();
                var candidate = initializing.next().account();
                var declared = input.sources().get(((ResourceCustody.Container)candidate.custody()).containerId());
                // Quantity and custody are known before any geometry is needed.
                // Do not build a journey for empty, claimed or unavailable stores.
                if (declared != null && !input.read().supply().busy().contains(candidate.id())
                        && declared.surface().status() == ContainerSurfaceStatus.ACTIVE
                        && withdrawable(declared, candidate.custody())
                        && input.available(candidate.id()) >= input.minimumLoad()) accounts.add(candidate);
            }
            initializing = null;
            while (currentAccount != null || !accounts.isEmpty()) {
                if (load == null) {
                    if (!budget.tryAcquire()) return Optional.empty();
                    var candidate = accounts.remove(); currentAccount = candidate; var custody = (ResourceCustody.Container)candidate.custody();
                    source = input.sources().get(custody.containerId());
                    if (input.read().supply().busy().contains(candidate.id())
                            || source.surface().status() != ContainerSurfaceStatus.ACTIVE
                            || !withdrawable(source, custody)) {
                        currentAccount = null; continue;
                    }
                    var held = resources.accounts().get(input.account());
                    int room = input.attached().isPresent() ? input.loadSize() : ActorCarriedResources.MAX_STACK_ITEMS
                            - (held == null ? 0 : held.lotQuantities().values().stream().mapToInt(Integer::intValue).sum());
                    int count = Math.min(room, Math.min(input.loadSize(), input.available(candidate.id())));
                    if (count < input.minimumLoad()) { currentAccount = null; continue; }
                    load = input.select(candidate.id(), count).orElse(null);
                    if (load == null || !input.usable(load)) { load = null; currentAccount = null; continue; }
                    var origin = endpoint(candidate);
                    contacts = origin instanceof ShipmentEndpoint.ProductionPort station
                            ? ProductionInteractionStations.potential(station.spec(), input.body().location().navigationProfile())
                            : StorageInteractionStations.potential(source.surface().position(), origin.station());
                    contact = 0;
                    alternatives = searchContactSet ? null : new PedestrianRouteCandidates<>(contacts.size(), 8);
                    chosenContact = null;
                    chosenEvidence = null;
                    eligibleContacts.clear();
                    contactSetRequest = null; confirmationRequest = null; multiTargetResult = null;
                    contactRevision = null;
                    if (searchContactSet) contactRegions = contacts.stream().map(SurfaceAnchor::support)
                            .map(PedestrianGeometryRevision.Region::at).collect(java.util.stream.Collectors.toUnmodifiableSet());
                }
                if (knowledge == null) knowledge = input.knowledge().apply(geometry);
                // Validate only a considered contact. A usable declared station
                // need not wait for geometry of the whole reach envelope.
                while (true) {
                    if (chosenContact == null) {
                        var choice = searchContactSet ? chooseContactSet(budget) : alternatives.advance(index -> {
                            contact = Math.toIntExact(index);
                            var point = contacts.get(contact);
                            if (!eligible(point)) return Optional.empty();
                            return Optional.of(new PedestrianRouteCandidates.Choice<>(point,
                                    knowledge.localPlaceRequest(input.home(), input.body().location().supportingSurface(), List.of(point), PedestrianRouteExtent.ACTIVITY_SEGMENT)));
                        }, budget).map(value -> value.map(selected -> {
                            var point = selected.value();
                            chosenEvidence = new ContactEvidence(geometry, input.body().location().supportingSurface(),
                                    input.body().location().navigationProfile(), List.of(point), selected.route(), Optional.empty());
                            return point;
                        }));
                        if (choice.isEmpty()) return Optional.empty();
                        if (choice.orElseThrow().isEmpty()) break;
                        chosenContact = choice.orElseThrow().orElseThrow();
                    }
                    var point = chosenContact; long onwardEdges = 0;
                    try {
                        // Retain the selected approach while its separate delivery legs prepare.
                        var previous = point;
                        for (var destination : input.onward()) { onwardEdges = Math.addExact(onwardEdges, knowledge.plannedItinerary(previous, destination).edges()); previous = destination; }
                    } catch (KnownPedestrianNavigation.RouteUnavailable unavailable) {
                        if (unavailable.awaitable()) throw unavailable;
                        chosenContact = null; chosenEvidence = null; continue;
                    }
                    var declaredEndpoint = endpoint(currentAccount);
                    var endpoint = declaredEndpoint instanceof ShipmentEndpoint.ProductionPort ? declaredEndpoint : declaredEndpoint.withStation(point);
                    var order = new ActorContainerItemOrder(input.execution().activityOwnerId(), input.execution().actorId(), ActorContainerItemOrder.Direction.TAKE,
                            new ActorContainerItemOrder.Portion.Fungible(load.accountId(), currentAccount.custody(), input.account(),
                                    input.attached().<ResourceCustody>map(value -> new ResourceCustody.Container(value.containerId())).orElseGet(() -> new ResourceCustody.Actor(input.body().actorId())),
                                    Optional.empty(), input.itemKind(), load.lotQuantities()),
                            endpoint.pickupPort(), point, pocket.orElseThrow(),
                            input.goalOrdinal(), input.goalRevision());
                    return Optional.of(new Result(Optional.of(new Selection(order, endpoint, onwardEdges, Objects.requireNonNull(chosenEvidence))), "SELECTING_STOCK_SOURCE", true));
                }
                load = null; currentAccount = null;
            }
            return Optional.of(new Result(Optional.empty(), "NO_REACHABLE_STOCK_SOURCE", true));
        }

        private boolean eligible(SurfaceAnchor point) {
            return !input.excludedStations().contains(point)
                    && knowledge.surfacesAt(point.x(), point.z()).contains(point) && knowledge.clearStation(point);
        }

        private Optional<Optional<SurfaceAnchor>> chooseContactSet(PreparationSliceBudget budget) {
            if (contactSetRequest == null) {
                var revision = knowledge.stationRevision(contactRegions);
                if (!Objects.equals(contactRevision, revision)) {
                    contactRevision = revision;
                    contact = 0;
                    eligibleContacts.clear();
                }
                while (contact < contacts.size()) {
                    if (!budget.tryAcquire()) return Optional.empty();
                    var point = contacts.get(contact++);
                    if (eligible(point)) eligibleContacts.add(point);
                }
                if (eligibleContacts.isEmpty()) return Optional.of(Optional.empty());
                contactSetRequest = knowledge.localPlaceRequest(input.home(), input.body().location().supportingSurface(), eligibleContacts,
                        PedestrianRouteExtent.ACTIVITY_SEGMENT);
            }
            if (confirmationRequest == null) {
                var route = PedestrianRoutePlanning.query(contactSetRequest);
                if (route.awaitable()) {
                    PedestrianRoutePlanning.await(contactSetRequest);
                    return Optional.empty();
                }
                if (route.destination().isEmpty()) {
                    PedestrianRoutePlanning.retireCompletedReadPhase();
                    return Optional.of(Optional.empty());
                }
                var reached = route.destination().orElseThrow();
                if (!contactSetRequest.targets().contains(reached)) throw new IllegalStateException("pickup route reached a foreign contact");
                if (route.status() == PedestrianRouteResult.Status.FOUND && reached.equals(input.body().location().supportingSurface())) {
                    chosenEvidence = new ContactEvidence(geometry, reached, input.body().location().navigationProfile(), contactSetRequest.targets(), route, Optional.empty());
                    return Optional.of(Optional.of(reached));
                }
                // The shared preparation may have obtained a regional prefix to
                // one representative contact. The actual meal approaches one
                // target using only this declared source and departure access.
                var worker = input.departureProfile().orElseThrow();
                var passages = new ArrayList<>(PedestrianLocalDeparture.interiorPassages(geometry, input.home(), input.body().location().supportingSurface()));
                passages.addAll(ShipmentEndpointComposition.passages(geometry, endpoint(currentAccount)));
                var exact = PedestrianLocalDeparture.forOwnedResident(geometry, worker, input.body(), passages);
                confirmationRequest = exact.localPlaceRequest(input.home(), input.body().location().supportingSurface(), List.of(reached),
                        PedestrianRouteExtent.COLD_CONNECTION);
                multiTargetResult = route;
            }
            var confirmed = PedestrianRoutePlanning.query(confirmationRequest);
            if (confirmed.awaitable()) {
                PedestrianRoutePlanning.await(confirmationRequest);
                return Optional.empty();
            }
            var reached = confirmationRequest.target();
            if (confirmed.destination().filter(reached::equals).isEmpty()) {
                eligibleContacts.remove(reached); contactSetRequest = null; confirmationRequest = null; multiTargetResult = null;
                PedestrianRoutePlanning.retireCompletedReadPhase();
                return eligibleContacts.isEmpty() ? Optional.of(Optional.empty()) : Optional.empty();
            }
            chosenEvidence = new ContactEvidence(geometry, input.body().location().supportingSurface(), input.body().location().navigationProfile(),
                    contactSetRequest.targets(), confirmed, Optional.of(multiTargetResult));
            return Optional.of(Optional.of(reached));
        }
    }
    private final Runnable ready;
    private final boolean searchContactSet;
    private Planning task;
    private Input negative;
    private long retryAfter;
    FrontierV3OwnedSupplyPlanning(Runnable ready) { this(ready, false); }
    FrontierV3OwnedSupplyPlanning(Runnable ready, boolean searchContactSet) {
        this.ready = ready;
        this.searchContactSet = searchContactSet;
    }
    Map<String, Object> diagnostic() {
        var selected = task;
        return selected == null ? Map.of("active", false) : Map.of("active", true, "waiting", selected.waiting,
                "futurePending", selected.future != null && !selected.future.isDone(),
                "futureState", selected.future == null ? "ABSENT" : selected.future.isDone() ? "COMPLETED" : "RUNNING",
                "contact", selected.contact, "contacts", selected.contacts == null ? -1 : selected.contacts.size(),
                "pendingContacts", selected.alternatives == null ? 0 : selected.alternatives.pendingCount(),
                "sharedRouteTargets", selected.contactSetRequest == null ? 0 : selected.contactSetRequest.targets().size(),
                "route", FrontierV3ResidentNavigation.diagnostic(selected.key));
    }
    Result advance(FrontierV3ResidentEnvironment environment, Input input, long tick) {
        return prepare(environment, input, tick, false);
    }
    Result advanceAssigned(FrontierV3ResidentEnvironment environment, Input input, long tick) {
        return prepare(environment, input, tick, true);
    }
    private Result prepare(FrontierV3ResidentEnvironment environment, Input input, long tick, boolean assigned) {
        if (task != null && (!sameIntent(task.input, input) || releasedAllowance(task.input, input))) clear();
        if (negative != null && sameIntent(negative, input) && negative.unavailable().equals(input.unavailable()) && negative.read().supply().equals(input.read().supply())
                && negative.sources().equals(input.sources()) && KnownPedestrianRouteKnowledge.sameGeometryInputs(negative.geometry(), input.geometry())
                && tick < retryAfter) return new Result(Optional.empty(), "WAITING_STOCK_SOURCE_CHANGE", true);
        if (task == null) task = new Planning(input, searchContactSet);
        var selected = task;
        // The worker adopts immutable geometry at its next slice. Native
        // observations rebase route dependencies, not the account/contact cursor.
        if (selected.future == null || selected.future.isDone()) selected.latestGeometry = environment.geometry();
        if (selected.waiting && !FrontierV3ResidentNavigation.nativeReady(selected.key)
                && KnownPedestrianRouteKnowledge.sameGeometryInputs(selected.geometry, selected.latestGeometry))
            return new Result(Optional.empty(), "WAITING_STOCK_ROUTE", false);
        selected.waiting = false;
        if (selected.future != null) {
            if (!selected.future.isDone()) return new Result(Optional.empty(), "PREPARING_STOCK_SOURCE", false);
            var step = selected.future.join(); selected.future = null;
            if (step.observation().result().isEmpty()) {
                selected.waiting = FrontierV3ResidentNavigation.awaitNative(selected.key, step, ready);
                return new Result(Optional.empty(), "WAITING_STOCK_ROUTE", false);
            }
            var result = step.observation().result().orElseThrow();
            if (result.selected().isPresent() && !currentSelection(input, selected.input, result.selected().orElseThrow())) {
                clear(); return new Result(Optional.empty(), "STOCK_SELECTION_CHANGED", false);
            }
            clear();
            if (result.selected().isEmpty()) { negative = selected.input; retryAfter = Math.addExact(tick, 40); }
            return result;
        }
        var view = PedestrianRoutePlanning.readView(); var reads = FrontierV3ResidentNavigation.nativeReads(selected.key);
        java.util.function.Supplier<Optional<PedestrianRoutePlanning.Prepared<Optional<Result>>>> slice = () ->
                PedestrianRoutePlanning.forLocalActivityPreparation(() ->
                        FrontierV3ResidentNavigation.captureStep(view, reads, () -> prepareSelection(selected::advance)));
        var futureSlot = assigned
                ? environment.prepareAssignedSlices(selected.key.owner(), selected.key.command(), ScheduledExecutionUrgency.ORDINARY, slice)
                : environment.prepareOwnerSlices(selected.key.owner(), ScheduledExecutionUrgency.ORDINARY, slice);
        futureSlot.ifPresent(future -> { selected.future = future; future.whenComplete((ignored, error) -> ready.run()); });
        return new Result(Optional.empty(), "PREPARING_STOCK_SOURCE", false);
    }
    /** Expected route refusals are proposal outcomes, never failed owner futures. */
    static Optional<Result> prepareSelection(java.util.function.Supplier<Optional<Result>> selection) {
        try { return FrontierWorldState.duringUnpublishedTransition(() -> ImmutablePlanningScope.within(selection)); }
        catch (KnownPedestrianNavigation.RouteUnavailable unavailable) {
            return unavailable.status() == PedestrianRouteResult.Status.NO_PATH
                    ? Optional.of(new Result(Optional.empty(), "NO_KNOWN_STOCK_ROUTE:" + unavailable.getMessage(), true)) : Optional.empty();
        }
    }
    private static boolean currentSelection(Input current, Input captured, Selection selection) {
        var id = selection.order().containerEndpoint().containerId(); var source = current.sources().get(id);
        if (source == null || !source.equals(captured.sources().get(id)) || source.surface().status() != ContainerSurfaceStatus.ACTIVE
                || !selection.evidence().current(current, selection.order().station())) return false;
        var portion = (ActorContainerItemOrder.Portion.Fungible) selection.order().portion();
        var account = current.stock().resources().accounts().get(portion.sourceAccountId());
        return (current.refillExisting() || !current.stock().resources().accounts().containsKey(current.account()))
                && account != null && ShipmentEndpointComposition.withdrawal(current.geometry().bootstrap(), source.container(), current.home(), portion.sourceCustody(), current.productionOutput()).isPresent()
                && account.custody().equals(portion.sourceCustody()) && !current.read().supply().busy().contains(account.id())
                && current.usable(new FungibleResourceCustodySupport.LotSelection(account.id(), portion.lotQuantities()))
                && (current.attached().isPresent() ? current.attached().orElseThrow().equals(selection.order().actorSlot())
                    && current.stock().mobile().get(current.attached().orElseThrow().containerId()) != null
                    && current.stock().mobile().get(current.attached().orElseThrow().containerId()).actorId().equals(current.body().actorId())
                    && !current.stock().resources().accounts().containsKey(current.account())
                    : (current.stock().resources().accounts().containsKey(current.account())
                        ? ActorCarriedResources.refillSlot(current.stock().resources(), current.body().actorId(), current.account(), current.itemKind())
                        : ActorConsumables.freePocket(current.stock().resources(), current.body().actorId()).map(value -> (ActorItemSlot) value))
                            .filter(selection.order().actorSlot()::equals).isPresent()
                        && (current.stock().resources().accounts().get(current.account()) == null
                            || current.stock().resources().accounts().get(current.account()).lotQuantities().values().stream().mapToInt(Integer::intValue).sum()
                                + portion.quantity() <= ActorCarriedResources.MAX_STACK_ITEMS));
    }
    private static boolean sameIntent(Input a, Input b) {
        return a.productionOutput() == b.productionOutput() && a.refillExisting() == b.refillExisting() && a.home().equals(b.home()) && a.execution().equals(b.execution()) && a.goalOrdinal() == b.goalOrdinal() && a.goalRevision() ==
            b.goalRevision() && a.account().equals(b.account()) && a.departureProfile().equals(b.departureProfile())
                && a.geometry().bootstrap() == b.geometry().bootstrap() && a.itemKind().equals(b.itemKind()) && a.body().equals(b.body())
                && a.read().actors().getOrDefault(a.body().actorId(),List.of()).equals(b.read().actors().getOrDefault(b.body().actorId(),List.of()))
                && a.attached().equals(b.attached()) && a.onward().equals(b.onward()) && a.loadSize() == b.loadSize() && a.minimumLoad() == b.minimumLoad() && a.excludedStations().equals(b.excludedStations());
    }
    /** A previously excluded source can become usable while another route waits.
     * New promises are checked on adoption; unrelated intent changes do not reset the cursor. */
    private static boolean releasedAllowance(Input before, Input now) {
        for (var account : before.unavailable().entrySet()) {
            if (!now.read().supply().accounts().containsKey(account.getKey())) continue;
            var next = now.unavailable().getOrDefault(account.getKey(), Map.of());
            if (account.getValue().entrySet().stream().anyMatch(lot -> next.getOrDefault(lot.getKey(), 0) < lot.getValue())) return true;
        }
        return false;
    }
    void clear() {
        if (task != null) { if (task.future != null) task.future.cancel(false); FrontierV3ResidentNavigation.releaseNative(task.key); task = null; }
    }
}
