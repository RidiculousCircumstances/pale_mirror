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
    private record Step(Optional<UnitGroup.Journey> journey, Set<PedestrianGeometryRevision.Region> regions, Optional<FrontierV3GeographicTravel.Waiting> forecastWait) {
        Step(Optional<UnitGroup.Journey> journey, Set<PedestrianGeometryRevision.Region> regions) { this(journey, regions, Optional.empty()); }
        static final Step NO_ROUTE = new Step(Optional.empty(), Set.of());
    }
    private static final class Task {
        final TransportJob job; final Map<SubjectId, TransportReview.Member> members;
        final Map<SubjectId, SurfaceAnchor> origins;
        final Set<FrontierV3RejectedApproach.Contact> exclusions;
        final Set<PedestrianGeometryRevision.Region> endpoints;
        final PedestrianPreparationWaitIndex.Key key;
        volatile FrontierWorldState geometry, latest;
        KnownPedestrianRouteKnowledge knowledge;
        UnitNavigationProfile profile;
        CompletableFuture<PedestrianRoutePlanning.Prepared<Optional<Step>>> future;
        boolean waiting, blocked;
        final FrontierV3GeographicTravel geography;
        final FrontierV3GeographicTravel.Read geographicRead;
        FrontierV3GeographicTravel.Waiting forecastWait;
        volatile String gate = "ADMITTED", reason = "";
        Task(TransportJob job, Map<SubjectId, TransportReview.Member> members, FrontierWorldState geometry, FrontierV3GeographicTravel geography,
                Set<FrontierV3RejectedApproach.Contact> exclusions) {
            this.geography = geography;
            this.job = job; this.members = Map.copyOf(members); this.geometry = geometry; latest = geometry;
            origins = origins(members); this.exclusions = Set.copyOf(exclusions);
            var points = new ArrayList<>(origins.values());
            points.add(TransportReview.target(job));
            endpoints = KnownPedestrianRouteKnowledge.geometryFootprint(points, 4);
            key = new PedestrianPreparationWaitIndex.Key(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, job.controller().subject()),
                    new CommandId("executor:transport-route/" + job.id().value().replace(':', '/') + "/" + job.phase().tag() + "/" + job.group().revision()));
            geographicRead = new FrontierV3GeographicTravel.Read(key.owner());
        }
        boolean allowed(UnitGroup.Member member, SurfaceAnchor point) {
            return !exclusions.contains(new FrontierV3RejectedApproach.Contact(member.actorId(), origins.get(member.actorId()), point));
        }
        Optional<Step> advance() {
            gate = "DEPARTURE"; reason = "";
            if (!KnownPedestrianRouteKnowledge.sameGeometryInputs(geometry, latest)) { geometry = latest; knowledge = null; }
            if (knowledge == null) {
                var passages = new ArrayList<KnownPedestrianRouteKnowledge.SettlementPassage>();
                job.allCargo().forEach(permit -> {
                    passages.addAll(ShipmentEndpointComposition.passages(geometry, permit.pickup()));
                    if (permit.receipt() instanceof ResourceCargoPermit.Stored stored) passages.addAll(ShipmentEndpointComposition.passages(geometry, stored.endpoint()));
                });
                profile = UnitNavigationProfile.enclosing(members.values().stream()
                        .filter(value -> value.authority().alive()).map(value -> value.body().body().location().navigationProfile()).toList());
                knowledge = KnownPedestrianRouteKnowledge.forJourney(geometry, passages).forProfile(profile);
            }
            var destination = TransportReview.target(job); var living = job.group().members().stream().filter(member -> members.get(member.actorId()).authority().alive()).toList();
            var departure = living.stream().filter(member -> knowledge.forProfile(members.get(member.actorId()).body().body().location().navigationProfile())
                            .clearStation(origins.get(member.actorId())))
                    .max(Comparator.comparingLong((UnitGroup.Member member) -> distance(origins.get(member.actorId()), destination)).thenComparing(UnitGroup.Member::actorId)).orElse(null);
            if (departure == null) { reason = "NO_CLEAR_DEPARTURE"; return Optional.of(Step.NO_ROUTE); }
            var cargo = job.cargoAt(destination);
            var endpoint = cargo.map(permit -> permit.pickup().station().equals(destination) ? permit.pickup() : permit.receiving());
            var exterior = endpoint.map(value -> ShipmentEndpointComposition.exteriorApproach(geometry, value)).orElse(destination);
            var order = new MovementOrder(job.id(), departure.actorId(), job.group().goalOrdinal() + 1, job.group().revision() + 1, List.of(exterior),
                    TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.EXACT_STATION);
            try {
                var origin = origins.get(departure.actorId());
                if (!FrontierV3GeographicTravel.localContacts(origin, List.of(exterior)) || !knowledge.clearStation(origin)) {
                    gate = "GEOGRAPHIC_FORECAST";
                    var body = members.get(departure.actorId()).body(); var contact = body.body().location().contact();
                    var from = new io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor.Point(contact.x(), contact.feetY(), contact.z());
                    var estimate = geography.estimate(from, List.of(exterior), geographicRead);
                    gate = "STAGING_FORMATION";
                    int spacing = geometry.bootstrap().ruleset().expedition().formationSpacing();
                    var stations = endpoint.isPresent() ? GroupFormation.atStaging(living, exterior, KnownPedestrianRouteKnowledge.forFrontier(geometry), spacing,
                            member -> members.get(member.actorId()).body().body().location().navigationProfile(),
                            (member, point) -> allowed(member, point) && ServiceClearanceRoutes.publicParkingPosition(geometry,
                                    members.get(member.actorId()).body().body().location().navigationProfile(), point))
                            : GroupFormation.atDestination(living, destination, knowledge, spacing, this::allowed);
                    var journey = UnitGroup.Journey.geographic(destination, estimate.corridor(), stations);
                    var points = new ArrayList<>(stations.values()); points.addAll(origins.values());
                    gate = "READY_GEOGRAPHIC";
                    return Optional.of(new Step(Optional.of(journey), KnownPedestrianRouteKnowledge.geometryFootprint(points, profile.footprintRadius() + 3)));
                }
                gate = "LOCAL_ROUTE";
                var route = knowledge.plannedSegment(origin, order);
                if (endpoint.isPresent() && route.getLast().equals(exterior)) {
                    // The shared street leg ends outside. Only the actual cargo
                    // actor needs a path into its port. Keep the semantic route
                    // end for terminal-segment accounting; stations remain public.
                    gate = "CARRIER_TERMINAL_APPROACH";
                    var carrier = knowledge.forProfile(members.get(cargo.orElseThrow().actor()).body().body().location().navigationProfile());
                    var terminal = GroupFormation.terminalRoute(exterior, destination, carrier);
                    var combined = new ArrayList<>(route); combined.addAll(terminal.subList(1, terminal.size()));
                    gate = "STAGING_FORMATION";
                    var stations = GroupFormation.atStaging(living, exterior, KnownPedestrianRouteKnowledge.forFrontier(geometry),
                            geometry.bootstrap().ruleset().expedition().formationSpacing(),
                            member -> members.get(member.actorId()).body().body().location().navigationProfile(),
                            (member, point) -> allowed(member, point) && ServiceClearanceRoutes.publicParkingPosition(geometry,
                                    members.get(member.actorId()).body().body().location().navigationProfile(), point));
                    return Optional.of(new Step(Optional.of(new UnitGroup.Journey(destination, combined, combined.size() - 1, stations)),
                            KnownPedestrianRouteKnowledge.geometryFootprint(combined, profile.footprintRadius() + 3)));
                }
                var journey = GroupFormation.first(living, destination, route, knowledge, geometry.bootstrap().ruleset().expedition().formationSpacing(), this::allowed);
                return Optional.of(new Step(Optional.of(journey), KnownPedestrianRouteKnowledge.geometryFootprint(journey.route(), profile.footprintRadius() + 3)));
            } catch (FrontierV3GeographicTravel.Waiting wait) {
                return Optional.of(new Step(Optional.empty(), Set.of(), Optional.of(wait)));
            } catch (FrontierV3GeographicTravel.Unavailable unavailable) {
                reason = unavailable.status + ": " + unavailable.getMessage();
                return Optional.of(Step.NO_ROUTE);
            } catch (KnownPedestrianNavigation.RouteUnavailable unavailable) {
                reason = unavailable.getMessage();
                return unavailable.awaitable() ? Optional.empty() : Optional.of(Step.NO_ROUTE);
            }
        }
    }
    private final Runnable ready; private Task task;
    private final Map<FrontierV3RejectedApproach.Contact, FrontierV3RejectedApproach> rejected = new HashMap<>();
    void newMission() { clear(); rejected.clear(); }
    void reject(SubjectId actor, SurfaceAnchor origin, SurfaceAnchor station, FrontierWorldState geometry, long tick) {
        var key = new FrontierV3RejectedApproach.Contact(actor, origin, station);
        rejected.values().removeIf(value -> value.expired(geometry, tick));
        if (rejected.containsKey(key)) return;
        rejected.put(key, new FrontierV3RejectedApproach(geometry,
                KnownPedestrianRouteKnowledge.geometryFootprint(List.of(origin, station), 3),
                SettlementDailySchedule.from(geometry.bootstrap().ruleset().residentLife()).nextWindowBoundaryAfter(tick)));
        clear();
    }
    FrontierV3OwnedTransportPlanning(Runnable ready) { this.ready = ready; }
    Optional<UnitGroup.Journey> advance(FrontierV3ResidentEnvironment environment, TransportJob job, Map<SubjectId, TransportReview.Member> members, long tick) {
        var geometry = environment.geometry();
        if (rejected.values().removeIf(value -> value.expired(geometry, tick))) clear();
        if (task != null && (!task.job.id().equals(job.id()) || task.job.phase() != job.phase() || task.job.group().revision() != job.group().revision()
                || !task.origins.equals(origins(members)) || !task.job.cargo().equals(job.cargo()))) clear();
        if (task == null) task = new Task(job, members, geometry, environment.geographicTravel().orElseThrow(), rejected.keySet());
        var cursor = task;
        if (cursor.future == null) {
            if (!KnownPedestrianRouteKnowledge.sameGeometryInputs(cursor.latest, geometry)) cursor.blocked = false;
            if (cursor.waiting && !KnownPedestrianRouteKnowledge.sameGeometryInputs(cursor.geometry, geometry, cursor.endpoints))
                cursor.waiting = false;
            cursor.latest = geometry;
        }
        if (cursor.blocked) return Optional.empty();
        if (cursor.forecastWait != null) {
            if (cursor.forecastWait.dependency.filter(value -> !value.isDone()).isPresent()) return Optional.empty();
            cursor.forecastWait = null;
        }
        if (cursor.waiting) { if (!FrontierV3ResidentNavigation.nativeReady(cursor.key)) return Optional.empty(); cursor.waiting = false; }
        if (cursor.future != null) {
            if (!cursor.future.isDone()) return Optional.empty(); var result = cursor.future.join(); cursor.future = null;
            if (result.observation().result().isPresent()) {
                var step = result.observation().result().orElseThrow();
                if (step.forecastWait().isPresent()) {
                    cursor.forecastWait = step.forecastWait().orElseThrow();
                    cursor.forecastWait.dependency.ifPresent(value -> value.whenComplete((ignored, failure) -> ready.run()));
                    if (cursor.forecastWait.dependency.isEmpty()) ready.run();
                    return Optional.empty();
                }
                if (step.journey().isPresent()) {
                    if (KnownPedestrianRouteKnowledge.sameGeometryInputs(cursor.geometry, geometry, step.regions())) {
                        clear(); return step.journey();
                    }
                    cursor.latest = geometry;
                    ready.run(); return Optional.empty();
                }
                FrontierV3ResidentNavigation.retainNativeReads(cursor.key, result); cursor.blocked = true; return Optional.empty();
            }
            cursor.waiting = FrontierV3ResidentNavigation.awaitNative(cursor.key, result, ready); return Optional.empty();
        }
        var view = PedestrianRoutePlanning.readView(); var reads = FrontierV3ResidentNavigation.nativeReads(cursor.key);
        environment.<PedestrianRoutePlanning.Prepared<Optional<Step>>>prepareAssignedSlices(cursor.key.owner(), cursor.key.command(), ScheduledExecutionUrgency.ORDINARY, () -> {
            var result = PedestrianRoutePlanning.prepare(view, reads, () -> FrontierWorldState.duringUnpublishedTransition(() -> ImmutablePlanningScope.within(cursor::advance)));
            return PedestrianRoutePlanning.completedStep(result);
        }).ifPresent(value -> { cursor.future = value; value.whenComplete((ignored, failure) -> ready.run()); }); return Optional.empty();
    }
    boolean unavailable(TransportJob job, Map<SubjectId, TransportReview.Member> members, FrontierWorldState geometry) {
        return task != null && task.blocked && task.job.phase() == job.phase() && task.job.group().revision() == job.group().revision()
                && task.job.cargo().equals(job.cargo()) && task.origins.equals(origins(members)) && KnownPedestrianRouteKnowledge.sameGeometryInputs(task.geometry, geometry);
    }
    Map<String, Object> diagnostic() {
        var cursor = task;
        return cursor == null ? Map.of("status", "IDLE") : Map.of("gate", cursor.gate, "reason", cursor.reason,
                "blocked", cursor.blocked, "waitingRoute", cursor.waiting, "waitingForecast", cursor.forecastWait != null,
                "computing", cursor.future != null, "phase", cursor.job.phase().name(), "origins", cursor.origins,
                "target", TransportReview.target(cursor.job));
    }
    void clear() {
        if (task != null) { if (task.future != null) task.future.cancel(false); FrontierV3ResidentNavigation.releaseNative(task.key); task = null; }
    }
    private static Map<SubjectId, SurfaceAnchor> origins(Map<SubjectId, TransportReview.Member> members) {
        return members.entrySet().stream().collect(java.util.stream.Collectors.toUnmodifiableMap(Map.Entry::getKey, entry -> entry.getValue().body().body().location().supportingSurface()));
    }
    private static long distance(SurfaceAnchor from, SurfaceAnchor to) { return Math.abs((long) from.x() - to.x()) + Math.abs((long) from.y() - to.y()) + Math.abs((long) from.z() - to.z()); }
}
