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
            Map<SubjectId, Map<SubjectId, Integer>> unavailable, Optional<ActorResourceLoadTarget> refill) {
        Input(FrontierWorldState geometry, SubjectId home, ActorExecutionId execution, long goalOrdinal, long goalRevision, SubjectId account, String itemKind,
                ActorActuationFacts body, PersistentResourceStock.Indexed read, Map<SubjectId, ResourceStockGenesis.Source> sources,
                java.util.function.Function<FrontierWorldState, KnownPedestrianRouteKnowledge> knowledge, int loadSize, int minimumLoad,
                Set<SurfaceAnchor> excludedStations, List<SurfaceAnchor> onward, Optional<ActorItemSlot.AttachedStorage> attached,
                Map<SubjectId, Map<SubjectId, Integer>> unavailable) {
            this(geometry, home, execution, goalOrdinal, goalRevision, account, itemKind, body, read, sources, knowledge, loadSize, minimumLoad,
                    excludedStations, onward, attached, unavailable, Optional.empty());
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
            Objects.requireNonNull(attached); Objects.requireNonNull(refill); excludedStations = Set.copyOf(excludedStations); onward = List.copyOf(onward);
            var immutable = new HashMap<SubjectId, Map<SubjectId, Integer>>(); unavailable.forEach((id, lots) -> immutable.put(id, Map.copyOf(lots))); unavailable = Map.copyOf(immutable);
            if (minimumLoad < 1 || minimumLoad > loadSize) throw new IllegalArgumentException("supply minimum exceeds its declared load");
            if (refill.filter(target -> !target.actor().equals(body.actorId()) || !target.account().equals(account) || !target.item().equals(itemKind)
                    || !Optional.of(target.slot()).filter(ActorItemSlot.AttachedStorage.class::isInstance).map(ActorItemSlot.AttachedStorage.class::cast).equals(attached)).isPresent())
                throw new IllegalArgumentException("supply refill lost its declared recipient or compartment");
        }
        ResourceStockState stock() { return read.state(); }
        int available(SubjectId source) { return FungibleResourceCustodySupport.unclaimedQuantity(stock().resources(), source, home, itemKind, unavailable.getOrDefault(source, Map.of())); }
        Optional<ActorItemSlot> destinationSlot() {
            var resources = stock().resources();
            if (attached.isPresent()) {
                var asset = stock().mobile().get(attached.orElseThrow().containerId());
                if (asset == null || !asset.actorId().equals(body.actorId())) return Optional.empty();
                long occupied = FungibleResourceCustodySupport.accountsAtContainer(resources, attached.orElseThrow().containerId()).stream()
                        .mapToLong(value -> Math.ceilDiv(value.lotQuantities().values().stream().mapToInt(Integer::intValue).sum(), 64)).sum();
                if (!resources.accounts().containsKey(account) && occupied >= asset.stackSlots()) return Optional.empty();
            }
            if (refill.isPresent()) return refill.filter(target -> target.admits(resources, home, loadSize)).map(ActorResourceLoadTarget::slot);
            if (resources.accounts().containsKey(account) || attached.isEmpty() && !ActorCarriedResources.canAddAccount(resources, body.actorId(), account)) return Optional.empty();
            return attached.<ActorItemSlot>map(value -> value).or(() -> ActorConsumables.freePocket(resources, body.actorId()).map(value -> value));
        }

    }
    record Selection(ActorContainerItemOrder order, ShipmentEndpoint endpoint, long onwardEdges) { }
    record Result(Optional<Selection> selected, String gate, boolean complete) { }
    static PedestrianPreparationWaitIndex.Key waitKey(WorldId world, SubjectId home, ActorExecutionId execution, long goalOrdinal, long goalRevision) {
        var identity = world.value() + "\0" + execution.actorId().value() + "\0" + execution.activityKind().name() + "\0" + execution.activityOwnerId().value()
                + "\0" + execution.generation() + "\0" + goalOrdinal + "\0" + goalRevision;
        return new PedestrianPreparationWaitIndex.Key(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, home),
                new CommandId("executor:carried-supply/" + UUID.nameUUIDFromBytes(identity.getBytes(java.nio.charset.StandardCharsets.UTF_8))));
    }
    static boolean withdrawable(ContainerRecord container, SubjectId home, ResourceCustody custody) {
        // Production, unscoped and personal containers are valid stock entries,
        // but do not have an ordinary warehouse endpoint to dereference.
        return ResourceStorageSelection.permitsWithdrawal(container, home, Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER))
                && container.storage().orElseThrow().endpoint().custody().equals(custody);
    }
    private static final class Planning {
        final Input input;
        final PedestrianPreparationWaitIndex.Key key;
        PriorityQueue<CustodyAccount> accounts;
        Iterator<PersistentResourceStock.SupplyAccount> initializing;
        CustodyAccount currentAccount;
        Optional<ActorItemSlot> pocket;
        KnownPedestrianRouteKnowledge knowledge;
        volatile FrontierWorldState geometry, latestGeometry;
        int contact;
        List<SurfaceAnchor> contacts;
        PedestrianRouteCandidates<SurfaceAnchor> alternatives;
        SurfaceAnchor chosenContact;
        FungibleResourceCustodySupport.LotSelection load;
        ResourceStockGenesis.Source source;
        CompletableFuture<PedestrianRoutePlanning.Prepared<Optional<Result>>> future;
        boolean waiting;
        Planning(Input input) {
            this.input = input; geometry = input.geometry(); latestGeometry = geometry;
            key = waitKey(input.body().world(), input.home(), input.execution(), input.goalOrdinal(), input.goalRevision());
        }
        private void initialize() {
            var resources = input.stock().resources();
            pocket = input.destinationSlot();
            initializing = input.read().supply().accounts().values().iterator();
            accounts = new PriorityQueue<>(Comparator
                    .comparingInt((CustodyAccount value) -> -input.sources().get(((ResourceCustody.Container)value.custody()).containerId()).container().storage().orElseThrow().priority())
                    .thenComparingLong(value -> input.sources().get(((ResourceCustody.Container)value.custody()).containerId()).container().storage().orElseThrow().endpoint().station()
                            .manhattanDistance(input.body().location().supportingSurface()))
                    .thenComparing(value -> ((ResourceCustody.Container)value.custody()).containerId()).thenComparing(CustodyAccount::id));
        }
        Optional<Result> advance() {
            var latest = latestGeometry;
            if (!KnownPedestrianRouteKnowledge.sameGeometryInputs(geometry, latest)) { geometry = latest; knowledge = null; }
            var resources = input.stock().resources();
            if (accounts == null) { initialize(); return Optional.empty(); }
            if (pocket.isEmpty())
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
                        && withdrawable(declared.container(), input.home(), candidate.custody())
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
                            || !withdrawable(source.container(), input.home(), custody)) {
                        currentAccount = null; continue;
                    }
                    int count = Math.min(input.loadSize(), input.available(candidate.id()));
                    if (count < input.minimumLoad()) { currentAccount = null; continue; }
                    load = FungibleResourceCustodySupport.selectAtAccount(resources, candidate.id(), input.home(), input.itemKind(), count, input.unavailable().getOrDefault(candidate.id(), Map.of())).orElse(null);
                    if (load == null || !FungibleResourceCustodySupport.canUseUnclaimed(resources, load)) { load = null; currentAccount = null; continue; }
                    contacts = StorageInteractionStations.potential(source.surface().position(), source.container().storage().orElseThrow().endpoint().station());
                    contact = 0; alternatives = new PedestrianRouteCandidates<>(contacts.size(), 8); chosenContact = null;
                }
                if (knowledge == null) knowledge = input.knowledge().apply(geometry);
                // Validate only a considered contact. A usable declared station
                // need not wait for geometry of the whole reach envelope.
                while (true) {
                    if (chosenContact == null) {
                        var choice = alternatives.advance(index -> {
                            contact = Math.toIntExact(index); var point = contacts.get(contact);
                            if (input.excludedStations().contains(point)
                                    || !knowledge.surfacesAt(point.x(), point.z()).contains(point) || !knowledge.clearStation(point))
                                return Optional.empty();
                            return Optional.of(new PedestrianRouteCandidates.Choice<>(point,
                                    knowledge.routeRequest(input.body().location().supportingSurface(), point, PedestrianRouteExtent.COMPLETE)));
                        }, budget);
                        if (choice.isEmpty()) return Optional.empty();
                        if (choice.orElseThrow().isEmpty()) break;
                        chosenContact = choice.orElseThrow().orElseThrow().value();
                    }
                    var point = chosenContact; long onwardEdges = 0;
                    try {
                        // Retain the selected approach while its separate delivery legs prepare.
                        var previous = point;
                        for (var destination : input.onward()) { onwardEdges = Math.addExact(onwardEdges, knowledge.plannedItinerary(previous, destination).edges()); previous = destination; }
                    } catch (KnownPedestrianNavigation.RouteUnavailable unavailable) {
                        if (unavailable.awaitable()) throw unavailable;
                        chosenContact = null; continue;
                    }
                    var endpoint = source.container().storage().orElseThrow().endpoint().withStation(point);
                    var order = new ActorContainerItemOrder(input.execution().activityOwnerId(), input.execution().actorId(), ActorContainerItemOrder.Direction.TAKE,
                            new ActorContainerItemOrder.Portion.Fungible(load.accountId(), currentAccount.custody(), input.account(),
                                    input.attached().<ResourceCustody>map(value -> new ResourceCustody.Container(value.containerId())).orElseGet(() -> new ResourceCustody.Actor(input.body().actorId())),
                                    Optional.empty(), input.itemKind(), load.lotQuantities()),
                            new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(endpoint.containerId()), point, pocket.orElseThrow(),
                            input.goalOrdinal(), input.goalRevision());
                    return Optional.of(new Result(Optional.of(new Selection(order, endpoint, onwardEdges)), "SELECTING_STOCK_SOURCE", true));
                }
                load = null; currentAccount = null;
            }
            return Optional.of(new Result(Optional.empty(), "NO_REACHABLE_STOCK_SOURCE", true));
        }
    }
    private final Runnable ready;
    private Planning task;
    private Input negative;
    private long retryAfter;
    FrontierV3OwnedSupplyPlanning(Runnable ready) { this.ready = ready; }
    Map<String, Object> diagnostic() {
        var selected = task;
        return selected == null ? Map.of("active", false) : Map.of("active", true, "waiting", selected.waiting,
                "futurePending", selected.future != null && !selected.future.isDone(),
                "futureState", selected.future == null ? "ABSENT" : selected.future.isDone() ? "COMPLETED" : "RUNNING",
                "contact", selected.contact, "contacts", selected.contacts == null ? -1 : selected.contacts.size(),
                "pendingContacts", selected.alternatives == null ? 0 : selected.alternatives.pendingCount(),
                "route", FrontierV3ResidentNavigation.diagnostic(selected.key));
    }
    Result advance(FrontierV3ResidentEnvironment environment, Input input, long tick) {
        if (task != null && (!sameIntent(task.input, input) || releasedAllowance(task.input, input))) clear();
        if (negative != null && sameIntent(negative, input) && negative.unavailable().equals(input.unavailable()) && negative.read().supply().equals(input.read().supply())
                && negative.sources().equals(input.sources()) && KnownPedestrianRouteKnowledge.sameGeometryInputs(negative.geometry(), input.geometry())
                && tick < retryAfter) return new Result(Optional.empty(), "WAITING_STOCK_SOURCE_CHANGE", true);
        if (task == null) task = new Planning(input);
        var selected = task;
        // The worker adopts immutable geometry at its next slice. Native
        // observations rebase route dependencies, not the account/contact cursor.
        if (selected.future == null) selected.latestGeometry = environment.geometry();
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
        environment.<PedestrianRoutePlanning.Prepared<Optional<Result>>>prepareOwnerSlices(selected.key.owner(), ScheduledExecutionUrgency.ORDINARY, () -> {
            var step = PedestrianRoutePlanning.forLocalActivityPreparation(() ->
                    PedestrianRoutePlanning.prepare(view, reads, () -> prepareSelection(selected::advance)));
            return step.observation().result().isPresent() || !step.observation().requests().isEmpty() ? Optional.of(step) : Optional.empty();
        }).ifPresent(future -> { selected.future = future; future.whenComplete((ignored, error) -> ready.run()); });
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
        if (source == null || !source.equals(captured.sources().get(id)) || source.surface().status() != ContainerSurfaceStatus.ACTIVE) return false;
        var portion = (ActorContainerItemOrder.Portion.Fungible) selection.order().portion();
        var account = current.stock().resources().accounts().get(portion.sourceAccountId());
        return account != null && account.custody().equals(portion.sourceCustody()) && !current.read().supply().busy().contains(account.id())
                && FungibleResourceCustodySupport.canUseUnclaimed(current.stock().resources(), new FungibleResourceCustodySupport.LotSelection(account.id(), portion.lotQuantities()), current.unavailable().getOrDefault(account.id(), Map.of()))
                && current.destinationSlot().filter(selection.order().actorSlot()::equals).isPresent()
                && (current.refill().isEmpty() || current.refill().orElseThrow().admits(current.stock().resources(), current.home(), portion.quantity()));
    }

    private static boolean sameIntent(Input a, Input b) {
        return a.home().equals(b.home()) && a.execution().equals(b.execution()) && a.goalOrdinal() == b.goalOrdinal() && a.goalRevision() == b.goalRevision() && a.account().equals(b.account())
                && a.geometry().bootstrap() == b.geometry().bootstrap() && a.itemKind().equals(b.itemKind()) && a.body().equals(b.body())
                && a.read().actors().getOrDefault(a.body().actorId(),List.of()).equals(b.read().actors().getOrDefault(b.body().actorId(),List.of()))
                && a.attached().equals(b.attached()) && a.refill().equals(b.refill()) && a.onward().equals(b.onward()) && a.loadSize() == b.loadSize() && a.minimumLoad() == b.minimumLoad() && a.excludedStations().equals(b.excludedStations());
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
