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
            Map<SubjectId,ResourceStockGenesis.Source> sources, java.util.function.Supplier<KnownPedestrianRouteKnowledge> knowledge, int loadSize, int minimumLoad, Set<SurfaceAnchor> excludedStations, Optional<SurfaceAnchor> delivery) {
        Input { excludedStations = Set.copyOf(excludedStations); Objects.requireNonNull(delivery); if (minimumLoad < 1 || minimumLoad > loadSize) throw new IllegalArgumentException("supply minimum exceeds its declared load"); }
        ResourceStockState stock() { return read.state(); }
    }
    record Selection(ActorContainerItemOrder order, ShipmentEndpoint endpoint) { }
    record Result(Optional<Selection> selected, String gate) { }
    static PedestrianPreparationWaitIndex.Key waitKey(WorldId world, SubjectId home, ActorExecutionId execution, long goalOrdinal, long goalRevision) {
        var identity = world.value() + "\0" + execution.actorId().value() + "\0" + execution.activityKind().name() + "\0" + execution.activityOwnerId().value()
                + "\0" + execution.generation() + "\0" + goalOrdinal + "\0" + goalRevision;
        return new PedestrianPreparationWaitIndex.Key(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, home),
                new CommandId("executor:carried-supply/" + UUID.nameUUIDFromBytes(identity.getBytes(java.nio.charset.StandardCharsets.UTF_8))));
    }
    private static final class Planning {
        final Input input;
        final PedestrianPreparationWaitIndex.Key key;
        PriorityQueue<CustodyAccount> accounts;
        Iterator<PersistentResourceStock.SupplyAccount> initializing;
        CustodyAccount currentAccount;
        Optional<ActorItemSlot.Pocket> pocket;
        KnownPedestrianRouteKnowledge knowledge;
        int surface, contact;
        List<SurfaceAnchor> potential = List.of(), contacts;
        final List<SurfaceAnchor> supported = new ArrayList<>();
        FungibleResourceCustodySupport.LotSelection load;
        ResourceStockGenesis.Source source;
        CompletableFuture<PedestrianRoutePlanning.Prepared<Optional<Result>>> future;
        boolean waiting;
        Planning(Input input) {
            this.input = input;
            key = waitKey(input.body().world(), input.home(), input.execution(), input.goalOrdinal(), input.goalRevision());
        }
        private void initialize() {
            var resources = input.stock().resources();
            pocket = ActorConsumables.freePocket(resources, input.body().actorId());
            initializing = input.read().supply().accounts().values().iterator();
            accounts = new PriorityQueue<>(Comparator
                    .comparingInt((CustodyAccount value) -> -input.sources().get(((ResourceCustody.Container)value.custody()).containerId()).container().storage().orElseThrow().priority())
                    .thenComparingLong(value -> input.sources().get(((ResourceCustody.Container)value.custody()).containerId()).container().storage().orElseThrow().endpoint().station()
                            .manhattanDistance(input.body().location().supportingSurface()))
                    .thenComparing(value -> ((ResourceCustody.Container)value.custody()).containerId()).thenComparing(CustodyAccount::id));
        }
        Optional<Result> advance() {
            var resources = input.stock().resources();
            if (accounts == null) { initialize(); return Optional.empty(); }
            if (pocket.isEmpty() || !ActorCarriedResources.canAddAccount(resources, input.body().actorId(), input.account()))
                return Optional.of(new Result(Optional.empty(), "NO_STOCK_POCKET"));
            if (knowledge == null) {
                knowledge = input.knowledge().get();
                return Optional.empty();
            }
            var budget = PreparationSliceBudget.bounded(128);
            while (initializing != null && initializing.hasNext()) {
                if (!budget.tryAcquire()) return Optional.empty();
                var candidate = initializing.next().account();
                var declared = input.sources().get(((ResourceCustody.Container)candidate.custody()).containerId());
                if (declared != null && ResourceStorageSelection.permitsWithdrawal(declared.container(), input.home(), Set.of(ResourceStorageRole.WAREHOUSE,ResourceStorageRole.LOCAL_BUFFER))) accounts.add(candidate);
            }
            initializing = null;
            while (currentAccount != null || !accounts.isEmpty()) {
                if (load == null) {
                    if (!budget.tryAcquire()) return Optional.empty();
                    var candidate = accounts.remove(); currentAccount = candidate; var custody = (ResourceCustody.Container)candidate.custody();
                    source = input.sources().get(custody.containerId());
                    if (input.read().supply().busy().contains(candidate.id())
                            || source.surface().status() != ContainerSurfaceStatus.ACTIVE
                            || !source.container().storage().orElseThrow().endpoint().custody().equals(custody)
                            || !ResourceStorageSelection.permitsWithdrawal(source.container(), input.home(), Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER))) {
                        currentAccount = null; continue;
                    }
                    int count = Math.min(input.loadSize(), resources.unclaimedQuantity(candidate.id(), input.home(), input.itemKind()));
                    if (count < input.minimumLoad()) { currentAccount = null; continue; }
                    load = FungibleResourceCustodySupport.selectAtAccount(resources, candidate.id(), input.home(), input.itemKind(), count).orElse(null);
                    if (load == null || !FungibleResourceCustodySupport.canUseUnclaimed(resources, load)) { load = null; currentAccount = null; continue; }
                    potential = StorageInteractionStations.potential(source.surface().position()); surface = 0; contact = 0; contacts = null; supported.clear();
                }
                while (surface < potential.size()) {
                    if (!budget.tryAcquire()) return Optional.empty();
                    var point = potential.get(surface);
                    // Pending native geometry leaves this exact candidate in place.
                    if (knowledge.surfacesAt(point.x(), point.z()).contains(point) && knowledge.clearStation(point)) supported.add(point);
                    surface++;
                }
                if (contacts == null) contacts = supported.stream().sorted(Comparator
                        .comparingLong((SurfaceAnchor point) -> point.manhattanDistance(input.body().location().supportingSurface()))
                        .thenComparingInt(SurfaceAnchor::x).thenComparingInt(SurfaceAnchor::y).thenComparingInt(SurfaceAnchor::z)).toList();
                while (contact < contacts.size()) {
                    if (!budget.tryAcquire()) return Optional.empty();
                    var point = contacts.get(contact);
                    if (input.excludedStations().contains(point)) { contact++; continue; }
                    try {
                        knowledge.plannedBetween(input.body().location().supportingSurface(), point);
                        input.delivery().ifPresent(destination -> knowledge.plannedBetween(point, destination));
                    }
                    catch (KnownPedestrianNavigation.RouteUnavailable unavailable) {
                        if (unavailable.status() != PedestrianRouteResult.Status.NO_PATH) throw unavailable;
                        contact++; continue;
                    }
                    var endpoint = source.container().storage().orElseThrow().endpoint().withStation(point);
                    var order = new ActorContainerItemOrder(input.execution().activityOwnerId(), input.execution().actorId(), ActorContainerItemOrder.Direction.TAKE,
                            new ActorContainerItemOrder.Portion.Fungible(load.accountId(), currentAccount.custody(), input.account(),
                                    new ResourceCustody.Actor(input.body().actorId()), Optional.empty(), input.itemKind(), load.lotQuantities()),
                            new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(endpoint.containerId()), point, pocket.orElseThrow(),
                            input.goalOrdinal(), input.goalRevision());
                    return Optional.of(new Result(Optional.of(new Selection(order, endpoint)), "SELECTING_STOCK_SOURCE"));
                }
                load = null; currentAccount = null;
            }
            return Optional.of(new Result(Optional.empty(), "NO_REACHABLE_STOCK_SOURCE"));
        }
    }
    private final Runnable ready;
    private Planning task;
    private Input negative;
    private long retryAfter;
    FrontierV3OwnedSupplyPlanning(Runnable ready) { this.ready = ready; }
    Result advance(FrontierV3ResidentEnvironment environment, Input input, long tick) {
        if (task != null && !matches(task.input, input)) clear();
        if (negative != null && matches(negative, input) && tick < retryAfter) return new Result(Optional.empty(), "WAITING_STOCK_SOURCE_CHANGE");
        if (task == null) task = new Planning(input);
        var selected = task;
        if (selected.waiting && !FrontierV3ResidentNavigation.nativeReady(selected.key)) return new Result(Optional.empty(), "WAITING_STOCK_ROUTE");
        selected.waiting = false;
        if (selected.future != null) {
            if (!selected.future.isDone()) return new Result(Optional.empty(), "PREPARING_STOCK_SOURCE");
            var step = selected.future.join(); selected.future = null;
            if (step.observation().result().isEmpty()) {
                selected.waiting = true; FrontierV3ResidentNavigation.awaitNative(selected.key, step, ready);
                return new Result(Optional.empty(), "WAITING_STOCK_ROUTE");
            }
            var result = step.observation().result().orElseThrow(); clear();
            if (result.selected().isEmpty()) { negative = input; retryAfter = Math.addExact(tick, 40); }
            return result;
        }
        var view = PedestrianRoutePlanning.readView(); var reads = FrontierV3ResidentNavigation.nativeReads(selected.key);
        environment.<PedestrianRoutePlanning.Prepared<Optional<Result>>>prepareOwnerSlices(selected.key.owner(), ScheduledExecutionUrgency.ORDINARY, () -> {
            var step = PedestrianRoutePlanning.prepare(view, reads, () -> {
                try { return FrontierWorldState.duringUnpublishedTransition(() -> ImmutablePlanningScope.within(selected::advance)); }
                catch (KnownPedestrianNavigation.RouteUnavailable waiting) {
                    if (waiting.status() == PedestrianRouteResult.Status.NO_PATH) throw waiting;
                    return Optional.<Result>empty();
                }
            });
            return step.observation().result().isPresent() || !step.observation().requests().isEmpty() ? Optional.of(step) : Optional.empty();
        }).ifPresent(future -> { selected.future = future; future.whenComplete((ignored, error) -> ready.run()); });
        return new Result(Optional.empty(), "PREPARING_STOCK_SOURCE");
    }
    private static boolean matches(Input a, Input b) {
        return a.home().equals(b.home()) && a.execution().equals(b.execution()) && a.goalOrdinal() == b.goalOrdinal() && a.goalRevision() == b.goalRevision() && a.account().equals(b.account())
                && a.itemKind().equals(b.itemKind()) && a.body().equals(b.body()) && a.read().supply().equals(b.read().supply())
                && a.read().actors().getOrDefault(a.body().actorId(),List.of()).equals(b.read().actors().getOrDefault(b.body().actorId(),List.of()))
                && a.delivery().equals(b.delivery()) && a.sources().equals(b.sources()) && a.loadSize() == b.loadSize() && a.minimumLoad() == b.minimumLoad() && a.excludedStations().equals(b.excludedStations())
                && KnownPedestrianRouteKnowledge.sameGeometryInputs(a.geometry(), b.geometry());
    }
    void clear() {
        if (task != null) { if (task.future != null) task.future.cancel(false); FrontierV3ResidentNavigation.releaseNative(task.key); task = null; }
    }
}
