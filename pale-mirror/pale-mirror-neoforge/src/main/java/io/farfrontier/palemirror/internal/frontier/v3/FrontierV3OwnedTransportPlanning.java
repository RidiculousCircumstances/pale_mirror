package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.group.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Retained common route preparation for the actual surviving roster. */
final class FrontierV3OwnedTransportPlanning {
    private record Step(Optional<UnitGroup.Journey> journey) { }
    private static final class Task {
        final TransportJob job; final Map<SubjectId, TransportReview.Member> members; final Map<SubjectId, SurfaceAnchor> origins;
        final PedestrianPreparationWaitIndex.Key key;
        volatile FrontierWorldState geometry, latest;
        KnownPedestrianRouteKnowledge knowledge;
        CompletableFuture<PedestrianRoutePlanning.Prepared<Optional<Step>>> future;
        boolean waiting, blocked;
        Task(TransportJob job, Map<SubjectId, TransportReview.Member> members, FrontierWorldState geometry) {
            this.job = job; this.members = Map.copyOf(members); this.geometry = geometry; latest = geometry;
            origins = origins(members);
            key = new PedestrianPreparationWaitIndex.Key(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, job.controller().subject()),
                    new CommandId("executor:transport-route/" + job.id().value().replace(':', '/') + "/" + job.phase().tag() + "/" + job.group().revision()));
        }
        Optional<Step> advance() {
            if (!KnownPedestrianRouteKnowledge.sameGeometryInputs(geometry, latest)) { geometry = latest; knowledge = null; }
            if (knowledge == null) {
                var passages = new ArrayList<KnownPedestrianRouteKnowledge.SettlementPassage>();
                job.allCargo().forEach(permit -> {
                    passages.addAll(ShipmentEndpointComposition.passages(geometry, permit.pickup()));
                    if (permit.receipt() instanceof ResourceCargoPermit.Stored stored) passages.addAll(ShipmentEndpointComposition.passages(geometry, stored.endpoint()));
                });
                knowledge = KnownPedestrianRouteKnowledge.forJourney(geometry, passages).forProfile(UnitNavigationProfile.enclosing(members.values().stream()
                        .filter(value -> value.authority().alive()).map(value -> value.body().body().location().navigationProfile()).toList()));
            }
            var destination = TransportReview.target(job); var living = job.group().members().stream().filter(member -> members.get(member.actorId()).authority().alive()).toList();
            var departure = living.stream().filter(member -> knowledge.clearStation(origins.get(member.actorId())))
                    .max(Comparator.comparingLong((UnitGroup.Member member) -> distance(origins.get(member.actorId()), destination)).thenComparing(UnitGroup.Member::actorId)).orElse(null);
            if (departure == null) return Optional.of(new Step(Optional.empty()));
            var order = new MovementOrder(job.id(), departure.actorId(), job.group().goalOrdinal() + 1, job.group().revision() + 1, List.of(destination),
                    TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.EXACT_STATION);
            try {
                var route = knowledge.plannedSegment(origins.get(departure.actorId()), order);
                return Optional.of(new Step(Optional.of(GroupFormation.first(living, destination, route, knowledge, geometry.bootstrap().ruleset().expedition().formationSpacing()))));
            } catch (KnownPedestrianNavigation.RouteUnavailable unavailable) {
                return unavailable.awaitable() ? Optional.empty() : Optional.of(new Step(Optional.empty()));
            }
        }
    }
    private final Runnable ready; private Task task;
    FrontierV3OwnedTransportPlanning(Runnable ready) { this.ready = ready; }
    Optional<UnitGroup.Journey> advance(FrontierV3ResidentEnvironment environment, TransportJob job, Map<SubjectId, TransportReview.Member> members) {
        var geometry = environment.geometry();
        if (task != null && (!task.job.id().equals(job.id()) || task.job.phase() != job.phase() || task.job.group().revision() != job.group().revision()
                || !task.origins.equals(origins(members)) || !task.job.cargo().equals(job.cargo()))) clear();
        if (task == null) task = new Task(job, members, geometry);
        var cursor = task;
        if (cursor.future == null) {
            if (!KnownPedestrianRouteKnowledge.sameGeometryInputs(cursor.latest, geometry)) cursor.blocked = false;
            cursor.latest = geometry;
        }
        if (cursor.blocked) return Optional.empty();
        if (cursor.waiting) { if (!FrontierV3ResidentNavigation.nativeReady(cursor.key)) return Optional.empty(); cursor.waiting = false; }
        if (cursor.future != null) {
            if (!cursor.future.isDone()) return Optional.empty(); var result = cursor.future.join(); cursor.future = null;
            if (result.observation().result().isPresent()) {
                var journey = result.observation().result().orElseThrow().journey();
                if (journey.isPresent()) { clear(); return journey; }
                FrontierV3ResidentNavigation.retainNativeReads(cursor.key, result); cursor.blocked = true; return Optional.empty();
            }
            cursor.waiting = true; FrontierV3ResidentNavigation.awaitNative(cursor.key, result, ready); return Optional.empty();
        }
        var view = PedestrianRoutePlanning.readView(); var reads = FrontierV3ResidentNavigation.nativeReads(cursor.key);
        environment.<PedestrianRoutePlanning.Prepared<Optional<Step>>>prepareOwnerSlices(cursor.key.owner(), ScheduledExecutionUrgency.ORDINARY, () -> {
            var result = PedestrianRoutePlanning.prepare(view, reads, () -> FrontierWorldState.duringUnpublishedTransition(() -> ImmutablePlanningScope.within(cursor::advance)));
            return result.observation().result().isPresent() || !result.observation().requests().isEmpty() ? Optional.of(result) : Optional.empty();
        }).ifPresent(value -> { cursor.future = value; value.whenComplete((ignored, failure) -> ready.run()); }); return Optional.empty();
    }
    boolean unavailable(TransportJob job, Map<SubjectId, TransportReview.Member> members, FrontierWorldState geometry) {
        return task != null && task.blocked && task.job.phase() == job.phase() && task.job.group().revision() == job.group().revision()
                && task.job.cargo().equals(job.cargo()) && task.origins.equals(origins(members)) && KnownPedestrianRouteKnowledge.sameGeometryInputs(task.geometry, geometry);
    }
    void clear() {
        if (task != null) { if (task.future != null) task.future.cancel(false); FrontierV3ResidentNavigation.releaseNative(task.key); task = null; }
    }
    private static Map<SubjectId, SurfaceAnchor> origins(Map<SubjectId, TransportReview.Member> members) {
        return members.entrySet().stream().collect(java.util.stream.Collectors.toUnmodifiableMap(Map.Entry::getKey, entry -> entry.getValue().body().body().location().supportingSurface()));
    }
    private static long distance(SurfaceAnchor from, SurfaceAnchor to) { return Math.abs((long) from.x() - to.x()) + Math.abs((long) from.y() - to.y()) + Math.abs((long) from.z() - to.z()); }
}
