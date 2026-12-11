package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingSpatialPlan;
import io.farfrontier.palemirror.frontier.v3.model.combat.EvasionDestinations;
import io.farfrontier.palemirror.frontier.v3.model.combat.EvasionCandidateCursor;
import io.farfrontier.palemirror.frontier.v3.model.combat.EvasionRouteGeometry;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.routine.*;
import io.farfrontier.palemirror.frontier.v3.model.seating.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Retained bounded destination cursor. Route waits preserve the exact candidate and urgency. */
final class FrontierV3OwnedBehaviourPlanning {
    record Input(FrontierWorldState geometry, CanonicalOwnerId owner, ResidentAuthorityState authority, ActorActuationFacts facts,
            ResidentBehaviourState.Purpose purpose, ResidentRoutine.Kind routine, Optional<ResidentBehaviourState.Threat> threat,
            Set<SeatPlace.Id> reserved, List<SurfaceAnchor> protection,Optional<SurfaceAnchor> preferred) {
        Input { reserved = Set.copyOf(reserved); protection = List.copyOf(protection);Objects.requireNonNull(preferred); }
    }
    record Selection(Optional<ResidentRoutine.Kind> routine, SurfaceAnchor target, Optional<SeatPlace> seat, PedestrianPathProof routeHint, boolean reusedCompletedRead) { }
    private record Step(Optional<Selection> selected) { }
    private static final class Planning {
        final Input basis; final PedestrianPreparationWaitIndex.Key key;
        volatile FrontierWorldState geometry, latest;
        KnownPedestrianRouteKnowledge knowledge;
        SeatPlace routeSeat;
        List<SurfaceAnchor> candidates; Map<SurfaceAnchor, SeatPlace> seats = Map.of();
        final EvasionCandidateCursor safetyColumns;
        final WorldBounds safetyArea;
        List<SurfaceAnchor> enumerated = new ArrayList<>(); int candidate;
        volatile Map<String, Object> observation = Map.of("stage", "STARTING");
        boolean waiting, refusedOrigin;
        PedestrianRouteCandidates<SurfaceAnchor> routeChoices;
        String lastRouteStatus = "", lastRouteReason = ""; boolean lastRouteAwaitable; int geometryResets;
        CompletableFuture<PedestrianRoutePlanning.Prepared<Optional<Step>>> future;
        Planning(Input input) {
            basis = input; geometry = input.geometry(); latest = geometry;
            key = new PedestrianPreparationWaitIndex.Key(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, input.owner().subject()),
                    new CommandId("executor:personal-destination/" + input.authority().owner().subject().value().replace(':', '/') + "/" + input.purpose().wireTag()));
            safetyArea = input.purpose() == ResidentBehaviourState.Purpose.SAFETY ? safetyArea(input) : null;
            safetyColumns = input.purpose() == ResidentBehaviourState.Purpose.SAFETY ? new EvasionCandidateCursor(input.facts().location().supportingSurface(),
                    input.threat().flatMap(ResidentBehaviourState.Threat::visibleTarget), geometry.bootstrap().ruleset().evasion().searchRadius()) : null;
        }
        Optional<Step> advance() {
            var origin = basis.facts().location().supportingSurface(); var home = basis.owner().subject();
            boolean safety = basis.purpose() == ResidentBehaviourState.Purpose.SAFETY;
            if (!safety && basis.routine() != ResidentRoutine.Kind.STROLL && basis.routine() != ResidentRoutine.Kind.SIT)
                return Optional.of(new Step(Optional.of(new Selection(Optional.of(basis.routine()), origin, Optional.empty(), PedestrianPathProof.from(List.of(origin)), false))));
            var budget = PreparationSliceBudget.bounded(8);
            try {
                if (!samePlanningGeometry(geometry, latest, safetyArea)) {
                    // Consume an already completed exact read before replacing its advisory basis.
                    // Without that read, acquire new work only against the newer geometry.
                    var completed = completedCandidate(origin, safety); if (completed.isPresent()) return completed;
                    geometry = latest; knowledge = null; routeSeat = null; geometryResets++;
                }
                if (knowledge == null) knowledge = PedestrianLocalDeparture.forOwnedResident(geometry, basis.authority().profile().orElseThrow(), basis.facts(),
                        PedestrianLocalDeparture.interiorPassages(geometry, home, origin));
                if(!safety&&basis.preferred().isPresent()){
                    var target=basis.preferred().orElseThrow();
                    // Loading a chunk is not a captured navigation observation.
                    // Resolve this destination's missing contact through the same
                    // addressed geometry-read continuation as an ordinary route.
                    if (!knowledge.geometry().clearanceKnown(target))
                        KnownPedestrianNavigation.approach(knowledge.routeRequest(target, target, PedestrianRouteExtent.COMPLETE));
                    if(!permitted(target)){refusedOrigin=true;return Optional.of(new Step(Optional.empty()));}
                    var result=KnownPedestrianNavigation.approach(knowledge.routeToAnyRequest(origin,List.of(target),PedestrianRouteExtent.ACTIVITY_SEGMENT));
                    return selection(target,result.route(),false,false);
                }
                if (candidates == null) {
                    if (safety) {
                        int radius = geometry.bootstrap().ruleset().evasion().searchRadius();
                        while (!safetyColumns.exhausted() && budget.tryAcquire()) enumerated.addAll(safetyColumns.next(column -> knowledge.surfacesAt(column.x(), column.z())));
                        // Try this portion now. A usable exit must not wait for a complete terrain sweep.
                        candidates = EvasionDestinations.rank(origin, basis.threat().flatMap(ResidentBehaviourState.Threat::visibleTarget),
                                enumerated.stream().filter(point -> EvasionDestinations.distance(origin, point) <= radius).filter(this::permitted).toList(),
                                basis.protection(), geometry.bootstrap().ruleset().evasion());
                        enumerated.clear(); candidate = 0;
                    } else if (basis.routine() == ResidentRoutine.Kind.SIT) {
                        var found = new LinkedHashMap<SurfaceAnchor, SeatPlace>();
                        ResidentRoutines.authoredSeats(geometry.bootstrap(), home).stream().filter(place -> !basis.reserved().contains(place.id()))
                                .filter(place -> EvasionDestinations.distance(origin, place.approach()) <= geometry.bootstrap().ruleset().residentLife().routines().strollRadius())
                                .sorted(Comparator.comparingDouble(place -> EvasionDestinations.distance(origin, place.approach())))
                                .limit(8).forEach(place -> found.putIfAbsent(place.approach(), place));
                        seats = Map.copyOf(found); candidates = List.copyOf(found.keySet());
                    } else {
                        var found = new LinkedHashSet<SurfaceAnchor>();
                        geometry.bootstrap().settlements().stream().filter(value -> value.id().equals(home)).findFirst().orElseThrow().structures()
                                .forEach(building -> BuildingSpatialPlan.of(building).publicEntrances().forEach(entry -> found.addAll(entry.exteriorApproach())));
                        int radius = geometry.bootstrap().ruleset().residentLife().routines().strollRadius();
                        for (int distance = 2; distance <= Math.min(radius, 8); distance += 2) for (var facing : FacilityFacing.values())
                            found.addAll(knowledge.surfacesAt(origin.x() + facing.x() * distance, origin.z() + facing.z() * distance));
                        candidates = found.stream().filter(point -> EvasionDestinations.distance(origin, point) >= 3 && EvasionDestinations.distance(origin, point) <= radius)
                                .sorted(Comparator.comparingDouble((SurfaceAnchor point) -> EvasionDestinations.distance(origin, point)).thenComparingInt(SurfaceAnchor::x).thenComparingInt(SurfaceAnchor::z))
                                .limit(16).toList();
                    }
                }
                if (safety) return escapeRoute(origin, budget);
                if (routeChoices == null) routeChoices = new PedestrianRouteCandidates<>(candidates.size(), 4);
                var selected = routeChoices.advance(index -> {
                    candidate = Math.toIntExact(index); var point = candidates.get(candidate);
                    var place = seats.get(point);
                    if (place != null && !place.equals(routeSeat)) {
                        knowledge = PedestrianLocalDeparture.forOwnedResident(geometry, basis.authority().profile().orElseThrow(), basis.facts(), SeatContacts.passages(geometry, place));
                        routeSeat = place;
                    }
                    if (!permitted(point)) return Optional.empty();
                    return Optional.of(new PedestrianRouteCandidates.Choice<>(point,
                            knowledge.routeRequest(origin, point, PedestrianRouteExtent.COMPLETE)));
                }, budget);
                routeChoices.lastResult().ifPresent(value -> { lastRouteStatus = value.status().name(); lastRouteReason = value.reason(); lastRouteAwaitable = value.awaitable(); });
                if (selected.isEmpty()) return Optional.empty();
                if (selected.orElseThrow().isEmpty()) {
                    candidate = candidates.size();
                    return stationaryRest();
                }
                var choice = selected.orElseThrow().orElseThrow();
                return selection(choice.value(), choice.route().route(), false, false);
            } catch (KnownPedestrianNavigation.RouteUnavailable unavailable) {
                routeUnavailable(unavailable);
                if (unavailable.awaitable()) return Optional.empty();
                refusedOrigin = true; candidates = List.of();
                return basis.purpose() == ResidentBehaviourState.Purpose.LEISURE ? stationaryRest() : Optional.of(new Step(Optional.empty()));
            } finally {
                observation = Map.ofEntries(Map.entry("stage", candidates == null ? "ENUMERATING" : "CHECKING_ROUTES"),
                        Map.entry("columnsVisited", safetyColumns == null ? 0 : safetyColumns.visited()), Map.entry("columnsTotal", safetyColumns == null ? 0 : safetyColumns.total()),
                        Map.entry("candidate", candidate), Map.entry("candidates", candidates == null ? 0 : candidates.size()),
                        Map.entry("routeStatus", lastRouteStatus), Map.entry("routeReason", lastRouteReason), Map.entry("routeAwaitable", lastRouteAwaitable),
                        Map.entry("geometryResets", geometryResets));
            }
        }
        private Optional<Step> escapeRoute(SurfaceAnchor origin, PreparationSliceBudget budget) {
            while (!candidates.isEmpty() && budget.tryAcquire()) {
                try {
                    // Interchangeable exits share the same search over the
                    // current exposure and terrain around this resident.
                    var route = KnownPedestrianNavigation.plannedToAny(escapeRequest(origin));
                    lastRouteStatus = PedestrianRouteResult.Status.FOUND.name();
                    lastRouteReason = "ESCAPE_TARGET_SET";
                    lastRouteAwaitable = false;
                    var exit = route.getLast();
                    if (permitted(exit) && permittedEscapeRoute(origin, route))
                        return selection(exit, route, true, false);
                    candidates = candidates.stream().filter(point -> !point.equals(exit)).toList();
                } catch (KnownPedestrianNavigation.RouteUnavailable unavailable) {
                    routeUnavailable(unavailable);
                    if (unavailable.awaitable()) return Optional.empty();
                    candidates = List.of();
                }
                candidate++;
                PedestrianRoutePlanning.retireCompletedReadPhase();
            }
            if (!candidates.isEmpty()) return Optional.empty();
            if (!safetyColumns.exhausted()) {
                candidates = null;
                candidate = 0;
            }
            return Optional.of(new Step(Optional.empty()));
        }
        private Optional<Step> completedCandidate(SurfaceAnchor origin, boolean safety) {
            if (safety) return completedEscape(origin);
            if (knowledge == null || candidates == null || candidate >= candidates.size()) return Optional.empty();
            var point = candidates.get(candidate);
            try {
                var request = knowledge.routeRequest(origin, point, PedestrianRouteExtent.COMPLETE);
                var read = PedestrianRoutePlanning.peek(request.geometry(), origin, point, request.extent());
                if (read.isEmpty() || read.orElseThrow().awaitable()) return Optional.empty();
                if (permitted(point)) {
                    var route = knowledge.plannedBetween(origin, point);
                    return selection(point, route, false, true);
                }
            } catch (KnownPedestrianNavigation.RouteUnavailable unavailable) {
                routeUnavailable(unavailable); if (unavailable.awaitable()) return Optional.empty();
            }
            // A completed refusal retires this candidate. The next one starts after rebase.
            candidate++; PedestrianRoutePlanning.retireCompletedReadPhase(); return Optional.empty();
        }
        private Optional<Step> completedEscape(SurfaceAnchor origin) {
            if (knowledge == null || candidates == null || candidates.isEmpty()) return Optional.empty();
            var request = escapeRequest(origin);
            var completed = PedestrianRoutePlanning.peek(request).filter(value -> value.status() == PedestrianRouteResult.Status.FOUND);
            if (completed.isEmpty()) return Optional.empty();
            var route = completed.orElseThrow().route();
            var exit = route.getLast();
            return permitted(exit) && permittedEscapeRoute(origin, route) ? selection(exit, route, true, true) : Optional.empty();
        }
        private boolean permittedEscapeRoute(SurfaceAnchor origin, List<SurfaceAnchor> route) {
            return basis.threat().flatMap(ResidentBehaviourState.Threat::visibleTarget).filter(threat -> route.stream()
                    .anyMatch(step -> !EvasionDestinations.avoidsAttacker(origin, step, threat))).isEmpty();
        }
        private PedestrianRouteRequest escapeRequest(SurfaceAnchor origin) {
            var request = knowledge.routeToAnyRequest(origin, candidates);
            return basis.threat().flatMap(ResidentBehaviourState.Threat::visibleTarget)
                    .map(attacker -> EvasionRouteGeometry.apply(request, attacker, safetyArea)).orElse(request);
        }
        private Optional<Step> selection(SurfaceAnchor point, List<SurfaceAnchor> route, boolean safety, boolean reused) {
            return Optional.of(new Step(Optional.of(new Selection(safety ? Optional.empty() : Optional.of(basis.routine()), point,
                    Optional.ofNullable(seats.get(point)), PedestrianPathProof.from(route), reused))));
        }
        private void routeUnavailable(KnownPedestrianNavigation.RouteUnavailable unavailable) {
            lastRouteStatus = unavailable.status().name(); lastRouteReason = unavailable.getMessage(); lastRouteAwaitable = unavailable.awaitable();
        }
        private Optional<Step> stationaryRest() {
            return Optional.of(new Step(Optional.of(new Selection(Optional.of(ResidentRoutine.Kind.LOOK_AROUND),
                    basis.facts().location().supportingSurface(), Optional.empty(), PedestrianPathProof.from(List.of(basis.facts().location().supportingSurface())), false))));
        }
        boolean permitted(SurfaceAnchor point) {
            // A declared seat approach is a semantic destination. The generic
            // no-parking policy excludes interiors precisely to keep them free
            // for such admitted uses; it must not prohibit the seat itself.
            var place = seats.get(point);
            if (place != null) return knowledge.geometry().bounds().contains(point.support())
                    && knowledge.clearStation(place.approach()) && knowledge.clearStation(place.egress());
            return knowledge.geometry().bounds().contains(point.support()) && knowledge.clearStation(point)
                    && PedestrianLocalDeparture.publicPosition(geometry, point)
                    && !FacilityPedestrianContacts.of(geometry.bootstrap()).noParking().contains(point.support());
        }
        boolean exhausted() {
            if (refusedOrigin) return true;
            if (basis.purpose() == ResidentBehaviourState.Purpose.SAFETY)
                return candidates != null && candidates.isEmpty() && safetyColumns.exhausted();
            return candidates != null && candidate >= candidates.size();
        }
    }
    private final Runnable ready;
    private Planning task;
    private Input negative;
    private long retryAfter;
    FrontierV3OwnedBehaviourPlanning(Runnable ready) { this.ready = ready; }
    Optional<Selection> advance(FrontierV3ResidentEnvironment environment, Input input, long tick) {
        if (task != null && !matches(task.basis, input)) clear();
        if (negative != null && matches(negative, input) && samePlanningGeometry(negative.geometry(), input.geometry(),
                input.purpose() == ResidentBehaviourState.Purpose.SAFETY ? safetyArea(input) : null) && tick < retryAfter) return Optional.empty();
        if (task == null) task = new Planning(input); var current = task;
        if (current.future == null) current.latest = input.geometry();
        if (current.waiting && !FrontierV3ResidentNavigation.nativeReady(current.key) && samePlanningGeometry(current.geometry, current.latest, current.safetyArea)) return Optional.empty();
        current.waiting = false;
        if (current.future != null) {
            if (!current.future.isDone()) return Optional.empty(); var step = current.future.join(); current.future = null;
            if (step.observation().result().isPresent()) {
                var result = step.observation().result().orElseThrow().selected();
                if (result.isPresent()) {
                    clear();
                    return result.filter(value -> acceptableCurrentEscape(input, value));
                }
                FrontierV3ResidentNavigation.retainNativeReads(current.key, step);
                if (current.exhausted()) { clear(); negative = input; retryAfter = tick + input.geometry().bootstrap().ruleset().evasion().reviewTicks(); return Optional.empty(); }
                // Continue the yielded calculation immediately. Only missing native evidence waits for an external wake.
            } else {
                current.waiting = FrontierV3ResidentNavigation.awaitNative(current.key, step, ready); return Optional.empty();
            }
        }
        var view = PedestrianRoutePlanning.readView(); var reads = FrontierV3ResidentNavigation.nativeReads(current.key);
        var urgency = input.purpose() == ResidentBehaviourState.Purpose.SAFETY ? ScheduledExecutionUrgency.COMBAT : ScheduledExecutionUrgency.BACKGROUND;
        environment.<PedestrianRoutePlanning.Prepared<Optional<Step>>>prepareAssignedSlices(current.key.owner(),current.key.command(), urgency, () -> {
            var service = input.purpose() == ResidentBehaviourState.Purpose.SAFETY ? PedestrianPlanningService.IMMEDIATE_REACTION : PedestrianPlanningService.ORDINARY;
            var result = PedestrianRoutePlanning.withService(service, () -> PedestrianRoutePlanning.prepare(view, reads,
                    () -> FrontierWorldState.duringUnpublishedTransition(() -> ImmutablePlanningScope.within(current::advance))));
            return PedestrianRoutePlanning.completedStep(result);
        }).ifPresent(future -> { current.future = future; future.whenComplete((ignored, error) -> ready.run()); });
        return Optional.empty();
    }
    Map<String, Object> diagnostic() {
        var current = task; if (current == null) return Map.of("stage", negative == null ? "IDLE" : "NO_DESTINATION");
        var values = new HashMap<String, Object>(current.observation); values.put("waitingNative", current.waiting);
        values.put("computing", current.future != null && !current.future.isDone()); return Map.copyOf(values);
    }
    private static WorldBounds safetyArea(Input input) {
        var origin = input.facts().location().supportingSurface();
        int radius = input.geometry().bootstrap().ruleset().evasion().searchRadius()
                + input.facts().location().navigationProfile().footprintRadius() + 3;
        return new WorldBounds(origin.x() - radius, origin.z() - radius, 2 * radius + 1, 2 * radius + 1);
    }
    private static boolean samePlanningGeometry(FrontierWorldState old, FrontierWorldState current, WorldBounds area) {
        return area == null ? KnownPedestrianRouteKnowledge.sameGeometryInputs(old, current)
                : KnownPedestrianRouteKnowledge.sameGeometryInputs(old, current, area);
    }
    private static boolean acceptableCurrentEscape(Input input, Selection selection) {
        if (input.purpose() != ResidentBehaviourState.Purpose.SAFETY) return true;
        var attacker = input.threat().flatMap(ResidentBehaviourState.Threat::visibleTarget);
        if (attacker.isEmpty()) return true;
        var threat = attacker.orElseThrow();
        var route = selection.routeHint().surfaces();
        var origin = input.facts().location().supportingSurface();
        double initial = EvasionDestinations.distance(origin, threat);
        return EvasionDestinations.distance(selection.target(), threat) > initial + 1
                && route.stream().limit(FrontierV3RouteNavigation.MAX_LEG_SUPPORTS)
                        .allMatch(step -> EvasionDestinations.avoidsAttacker(origin, step, threat));
    }
    private static boolean matches(Input left, Input right) {
        return left.owner().equals(right.owner()) && left.authority().generation() == right.authority().generation()
                && left.authority().current().equals(right.authority().current()) && left.facts().location().supportingSurface().equals(right.facts().location().supportingSurface())
                && left.facts().location().departurePose().equals(right.facts().location().departurePose()) && left.facts().location().navigationProfile().equals(right.facts().location().navigationProfile())
                && left.purpose() == right.purpose() && left.routine() == right.routine() && left.preferred().equals(right.preferred())
                && sameThreat(left, right) && left.reserved().equals(right.reserved())
                && left.geometry().bootstrap() == right.geometry().bootstrap();
    }
    private static boolean sameThreat(Input left, Input right) {
        if (left.purpose() == ResidentBehaviourState.Purpose.SAFETY)
            return left.threat().map(ResidentBehaviourState.Threat::target).equals(right.threat().map(ResidentBehaviourState.Threat::target));
        return left.threat().equals(right.threat());
    }
    void clear() { var old = task; task = null; if (old != null) { if (old.future != null) old.future.cancel(false); FrontierV3ResidentNavigation.releaseNative(old.key); } }
}
