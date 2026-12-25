package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace;
import java.util.concurrent.CompletableFuture;

/** Shared receiving advice for an exact item already carried by its declared
 * borrower. No knowledge of the borrower's work family or original destination. */
final class FrontierV3OwnedEquipmentReceiving {
    /** Space is only one receiving dependency. A rejected approach must also
     * re-enter the shared contact selection, retaining the same item and loan. */
    static boolean needsReselection(Optional<Boolean> capacity, Optional<PedestrianRouteResult.Status> movement) {
        return capacity.equals(Optional.of(false)) || movement.filter(status -> status == PedestrianRouteResult.Status.NO_PATH
                || status == PedestrianRouteResult.Status.SAFETY_LIMIT || status == PedestrianRouteResult.Status.FORECAST_EXHAUSTED).isPresent();
    }
    record Input(FrontierWorldState geometry, ResidentAuthorityState.Grant grant, ResidentProfile profile, ActorActuationFacts actor,
            ExactEquipmentState item, List<ResourceStockGenesis.Source> stores, Set<SubjectId> excluded, Set<SurfaceAnchor> excludedContacts) {
        Input(FrontierWorldState geometry, ResidentAuthorityState.Grant grant, ResidentProfile profile, ActorActuationFacts actor,
                ExactEquipmentState item, List<ResourceStockGenesis.Source> stores, Set<SubjectId> excluded) {
            this(geometry, grant, profile, actor, item, stores, excluded, Set.of());
        }
    }
    private static final class Planning {
        final Input input; final PedestrianPreparationWaitIndex.Key key;
        volatile FrontierWorldState geometry, latest;
        KnownPedestrianRouteKnowledge knowledge;
        PedestrianAlternativeRoutes<ResourceStockGenesis.Source> approaches;
        boolean waiting;
        volatile PedestrianRouteCandidates.Progress progress = new PedestrianRouteCandidates.Progress(0, 0, 0, 0, "PREPARING", "");
        CompletableFuture<PedestrianRoutePlanning.Prepared<Optional<ShipmentEndpoint>>> future;
        Planning(Input input) {
            this.input = input; geometry = input.geometry(); latest = geometry;
            key = new PedestrianPreparationWaitIndex.Key(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, input.profile().settlementId()),
                    new io.farfrontier.palemirror.frontier.v3.api.CommandId("executor:exact-receiving/" + input.grant().execution().activityOwnerId().value().replace(':', '/') + "/" + input.item().owner().subject().value().replace(':', '/')));
        }
        Optional<ShipmentEndpoint> advance() {
            if (!KnownPedestrianRouteKnowledge.sameGeometryInputs(geometry, latest)) {
                geometry = latest; knowledge = null;
                if (approaches != null) approaches.refreshDescriptions();
            }
            if (knowledge == null) {
                var passages = new ArrayList<>(PedestrianLocalDeparture.interiorPassages(geometry, input.grant().controller().subject(), input.actor().location().supportingSurface()));
                input.stores().forEach(value -> passages.addAll(ShipmentEndpointComposition.passages(geometry, value.container().storage().orElseThrow().endpoint())));
                knowledge = PedestrianLocalDeparture.forOwnedResident(geometry, input.profile(), input.actor(), passages);
            }
            if (approaches == null) approaches = PedestrianAlternativeRoutes.sharedSearch(input.stores().stream()
                    .filter(selected -> !input.excluded().contains(selected.container().id()) && ResourceStorageSelection.permits(selected.container(),
                            input.item().item().economicOwnerId(), input.item().item().itemKind(), Set.of(ResourceStorageRole.WAREHOUSE))).toList(),
                    selected -> StorageInteractionStations.potential(selected.surface().position(), selected.container().storage().orElseThrow().endpoint().station()), 8);
            var chosen = approaches.advance(knowledge::routeToAnyRequest, input.actor().location().supportingSurface(),
                    point -> !input.excludedContacts().contains(point) && knowledge.surfacesAt(point.x(), point.z()).contains(point) && knowledge.clearStation(point),
                    PreparationSliceBudget.bounded(128));
            progress = approaches.progress();
            return chosen.flatMap(value -> value).map(value -> value.value().container().storage().orElseThrow()
                    .endpoint().withStation(value.route().destination().orElseThrow()));
        }
    }
    private final Runnable ready; private Planning task; private long retryAfter;
    private final Map<FrontierV3RejectedApproach.Contact, FrontierV3RejectedApproach> refused = new HashMap<>();
    void rejectContact(ActivityRouteRefusal refusal, FrontierWorldState geometry, long tick) {
        var key = new FrontierV3RejectedApproach.Contact(refusal.grant().execution().actorId(), refusal.origin(), refusal.order().legalStations().getFirst());
        if (refused.containsKey(key)) return;
        refused.put(key, new FrontierV3RejectedApproach(geometry, KnownPedestrianRouteKnowledge.geometryFootprint(List.of(key.origin(), key.station()), 3),
                SettlementDailySchedule.from(geometry.bootstrap().ruleset().residentLife()).nextWindowBoundaryAfter(tick)));
        clear(); retryAfter = tick;
    }
    FrontierV3OwnedEquipmentReceiving(Runnable ready) { this.ready = ready; }
    /** Capacity is read from current physical/exact/fungible owners before
     * searching. A full or unknown source is not a usable replacement visit. */
    Optional<ShipmentEndpoint> advanceAvailable(net.minecraft.server.level.ServerLevel level, FrontierV3ResidentEnvironment environment,
            FrontierV3SecurityOwners.Bindings bindings, FrontierV3SecurityOwners.ResourceHandle resources,
            ResidentAuthorityState.Grant grant, ResidentProfile profile, ActorActuationFacts actor, ExactEquipmentState item, boolean hot, long tick) {
        return advanceAvailable(level, environment, bindings, resources, grant, profile, actor, item, hot, Set.of(), tick);
    }
    Optional<ShipmentEndpoint> advanceAvailable(net.minecraft.server.level.ServerLevel level, FrontierV3ResidentEnvironment environment,
            FrontierV3SecurityOwners.Bindings bindings, FrontierV3SecurityOwners.ResourceHandle resources,
            ResidentAuthorityState.Grant grant, ResidentProfile profile, ActorActuationFacts actor, ExactEquipmentState item, boolean hot,
            Set<SubjectId> excluded, long tick) {
        int permitted = 0, unknown = 0;
        var stores = new ArrayList<ResourceStockGenesis.Source>(); var full = new HashSet<io.farfrontier.palemirror.frontier.v3.api.SubjectId>();
        for (var store : resources.sources.values()) {
            if (store.container().storage().isEmpty() || !ResourceStorageSelection.permits(store.container(), item.item().economicOwnerId(),
                    item.item().itemKind(), Set.of(ResourceStorageRole.WAREHOUSE))) continue;
            permitted++;
            var available = FrontierV3OwnedEquipmentTransactions.receiverAvailable(level, bindings, resources, item, store.container().storage().orElseThrow().endpoint(), hot);
            if (available.equals(Optional.of(true))) stores.add(store);
            else if (available.equals(Optional.of(false))) full.add(store.container().id());
            else unknown++;
        }
        stores.sort(Comparator.comparingLong(value -> value.container().storage().orElseThrow().endpoint().station().manhattanDistance(actor.location().supportingSurface())));
        var unavailable = new HashSet<>(full); unavailable.addAll(excluded);
        refused.entrySet().removeIf(entry -> !entry.getKey().origin().equals(actor.location().supportingSurface()) || entry.getValue().expired(environment.geometry(), tick));
        var excludedContacts = refused.keySet().stream().map(FrontierV3RejectedApproach.Contact::station).collect(java.util.stream.Collectors.toUnmodifiableSet());
        var selected = advance(environment, new Input(environment.geometry(), grant, profile, actor, item, List.copyOf(stores), Set.copyOf(unavailable), excludedContacts), tick);
        var scope = FrontierV3ActivityTrace.scope(level, grant.controller().subject());
        if (ActivityTrace.enabled(scope)) {
            var facts = new TreeMap<String, Object>();
            facts.put("permitted", permitted); facts.put("positive", stores.size()); facts.put("full", full.size()); facts.put("unknown", unknown);
            facts.put("refusedContacts", refused.size()); facts.put("nextReviewTick", retryAfter);
            facts.put("futurePending", task != null && task.future != null); facts.put("waiting", task != null && task.waiting);
            if (task != null) facts.put("progress", task.progress);
            selected.ifPresent(endpoint -> facts.put("selected", endpoint.containerId().value()));
            ActivityTrace.record(scope, grant.execution(), "equipment-receiving", ActivityTrace.Kind.DECISION,
                    selected.isPresent() ? "SELECTED" : task == null ? "RETRY" : "PREPARING", "ALTERNATE_CAPACITY", item.owner().subject().value(),
                    tick, item.revision(), hot ? "HOT" : "COLD", facts);
        }
        return selected;
    }
    Optional<ShipmentEndpoint> advance(FrontierV3ResidentEnvironment environment, Input input, long tick) {
        if (task != null && (!task.input.grant().equals(input.grant()) || !task.input.item().owner().equals(input.item().owner())
                || !task.input.excluded().equals(input.excluded()) || !task.input.excludedContacts().equals(input.excludedContacts())
                || !task.input.actor().location().equals(input.actor().location()) || !task.input.stores().equals(input.stores()))) clear();
        if (task == null) { if (tick < retryAfter) return Optional.empty(); task = new Planning(input); } var cursor = task; cursor.latest = input.geometry();
        if (cursor.waiting && !FrontierV3ResidentNavigation.nativeReady(cursor.key) && KnownPedestrianRouteKnowledge.sameGeometryInputs(cursor.geometry, cursor.latest)) return Optional.empty();
        cursor.waiting = false;
        if (cursor.future != null) {
            if (!cursor.future.isDone()) return Optional.empty(); var result = cursor.future.join(); cursor.future = null;
            if (result.observation().result().isPresent()) { var selected = result.observation().result(); clear(); return selected; }
            if (result.hasDependencyChanges()) { cursor.waiting = FrontierV3ResidentNavigation.awaitNative(cursor.key, result, ready); }
            return Optional.empty();
        }
        if (cursor.approaches != null && cursor.approaches.exhausted()) {
            clear(); retryAfter = tick + Math.max(1, input.geometry().bootstrap().ruleset().cadence().resourceHarvestRetryInterval()); return Optional.empty();
        }
        var view = PedestrianRoutePlanning.readView(); var reads = FrontierV3ResidentNavigation.nativeReads(cursor.key);
        environment.<PedestrianRoutePlanning.Prepared<Optional<ShipmentEndpoint>>>prepareAssignedSlices(cursor.key.owner(), cursor.key.command(), ScheduledExecutionUrgency.ORDINARY,
                () -> FrontierV3ResidentNavigation.captureStep(view, reads, cursor::advance)).ifPresent(future -> { cursor.future = future; future.whenComplete((ignored, failure) -> ready.run()); });
        return Optional.empty();
    }
    void clear() { var old = task; task = null; if (old != null) { if (old.future != null) old.future.cancel(false); FrontierV3ResidentNavigation.releaseNative(old.key); } }
}
