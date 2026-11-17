package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Shared receiving advice for an exact item already carried by its declared
 * borrower. No knowledge of the borrower's work family or original destination. */
final class FrontierV3OwnedEquipmentReceiving {
    record Input(FrontierWorldState geometry, ResidentAuthorityState.Grant grant, ResidentProfile profile, ActorActuationFacts actor,
            ExactEquipmentState item, List<ResourceStockGenesis.Source> stores, Set<SubjectId> excluded) { }
    private static final class Planning {
        final Input input; final PedestrianPreparationWaitIndex.Key key;
        volatile FrontierWorldState geometry, latest;
        KnownPedestrianRouteKnowledge knowledge;
        List<SurfaceAnchor> contacts; int store, contact; boolean waiting, routeDeferred;
        CompletableFuture<PedestrianRoutePlanning.Prepared<Optional<ShipmentEndpoint>>> future;
        Planning(Input input) {
            this.input = input; geometry = input.geometry(); latest = geometry;
            key = new PedestrianPreparationWaitIndex.Key(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, input.grant().controller().subject()),
                    new io.farfrontier.palemirror.frontier.v3.api.CommandId("executor:exact-receiving/" + input.grant().execution().activityOwnerId().value().replace(':', '/') + "/" + input.item().owner().subject().value().replace(':', '/')));
        }
        Optional<ShipmentEndpoint> advance() {
            routeDeferred = false; var budget = PreparationSliceBudget.bounded(128);
            while (budget.tryAcquire()) {
                var result = advanceOne(); if (result.isPresent() || routeDeferred || store >= input.stores().size()) return result;
            }
            return Optional.empty();
        }
        Optional<ShipmentEndpoint> advanceOne() {
            if (!KnownPedestrianRouteKnowledge.sameGeometryInputs(geometry, latest)) { geometry = latest; knowledge = null; }
            if (knowledge == null) {
                var passages = new ArrayList<>(PedestrianLocalDeparture.interiorPassages(geometry, input.grant().controller().subject(), input.actor().location().supportingSurface()));
                input.stores().forEach(value -> passages.addAll(ShipmentEndpointComposition.passages(geometry, value.container().storage().orElseThrow().endpoint())));
                knowledge = PedestrianLocalDeparture.forOwnedResident(geometry, input.profile(), input.actor(), passages);
            }
            if (store >= input.stores().size()) return Optional.empty();
            var selected = input.stores().get(store);
            if (input.excluded().contains(selected.container().id()) || !ResourceStorageSelection.permits(selected.container(), input.item().item().economicOwnerId(), input.item().item().itemKind(),
                    Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER))) { store++; return Optional.empty(); }
            if (contacts == null) contacts = StorageInteractionStations.potential(selected.surface().position());
            if (contact >= contacts.size()) { store++; contact = 0; contacts = null; return Optional.empty(); }
            var point = contacts.get(contact);
            if (!knowledge.surfacesAt(point.x(), point.z()).contains(point) || !knowledge.clearStation(point)) { contact++; return Optional.empty(); }
            try { knowledge.plannedBetween(input.actor().location().supportingSurface(), point); }
            catch (KnownPedestrianNavigation.RouteUnavailable pending) { if (!pending.awaitable()) contact++; else routeDeferred = true; return Optional.empty(); }
            return Optional.of(selected.container().storage().orElseThrow().endpoint().withStation(point));
        }
    }
    private final Runnable ready; private Planning task; private long retryAfter;
    FrontierV3OwnedEquipmentReceiving(Runnable ready) { this.ready = ready; }
    Optional<ShipmentEndpoint> advance(FrontierV3ResidentEnvironment environment, Input input, long tick) {
        if (task != null && (!task.input.grant().equals(input.grant()) || !task.input.item().owner().equals(input.item().owner()) || !task.input.excluded().equals(input.excluded()))) clear();
        if (task == null) { if (tick < retryAfter) return Optional.empty(); task = new Planning(input); } var cursor = task; cursor.latest = input.geometry();
        if (cursor.waiting && !FrontierV3ResidentNavigation.nativeReady(cursor.key) && KnownPedestrianRouteKnowledge.sameGeometryInputs(cursor.geometry, cursor.latest)) return Optional.empty();
        cursor.waiting = false;
        if (cursor.future != null) {
            if (!cursor.future.isDone()) return Optional.empty(); var result = cursor.future.join(); cursor.future = null;
            if (result.observation().result().isPresent()) { var selected = result.observation().result(); clear(); return selected; }
            if (!result.observation().requests().isEmpty()) { cursor.waiting = true; FrontierV3ResidentNavigation.awaitNative(cursor.key, result, ready); }
            return Optional.empty();
        }
        if (cursor.store >= cursor.input.stores().size()) {
            clear(); retryAfter = tick + Math.max(1, input.geometry().bootstrap().ruleset().cadence().resourceHarvestRetryInterval()); return Optional.empty();
        }
        var view = PedestrianRoutePlanning.readView(); var reads = FrontierV3ResidentNavigation.nativeReads(cursor.key);
        environment.<PedestrianRoutePlanning.Prepared<Optional<ShipmentEndpoint>>>prepareOwnerSlices(cursor.key.owner(), ScheduledExecutionUrgency.ORDINARY,
                () -> Optional.of(PedestrianRoutePlanning.prepare(view, reads, cursor::advance))).ifPresent(future -> { cursor.future = future; future.whenComplete((ignored, failure) -> ready.run()); });
        return Optional.empty();
    }
    void clear() { var old = task; task = null; if (old != null) { if (old.future != null) old.future.cancel(false); FrontierV3ResidentNavigation.releaseNative(old.key); } }
}
