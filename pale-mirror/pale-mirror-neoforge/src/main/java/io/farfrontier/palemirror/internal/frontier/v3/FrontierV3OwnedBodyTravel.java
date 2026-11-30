package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import net.minecraft.server.level.ServerLevel;

/** Common COLD trajectory port. The family supplies the exact goal; this owner
 * never selects a job, awards arrival or moves a native entity. */
final class FrontierV3OwnedBodyTravel {
    record Goal(ResidentAuthorityState.Grant grant, MovementOrder order, long ticksPerEdge, io.farfrontier.palemirror.frontier.v3.model.navigation.LocomotionMode locomotion, ScheduledExecutionUrgency urgency,
        FrontierWorldState geometry, Supplier<KnownPedestrianRouteKnowledge> knowledge, List<SurfaceAnchor> routeHint, Optional<TravelPace> pace,
        Optional<java.util.function.Predicate<SurfaceAnchor>> checkpoint, Optional<LocalNavigationEnvelope> localEnvelope,
        Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor> corridor) {
        Goal(ResidentAuthorityState.Grant grant, MovementOrder order, long ticksPerEdge, LocomotionMode locomotion, ScheduledExecutionUrgency urgency,
                FrontierWorldState geometry, Supplier<KnownPedestrianRouteKnowledge> knowledge) {
            this(grant, order, ticksPerEdge, locomotion, urgency, geometry, knowledge, List.of(), Optional.empty());
        }
        Goal(ResidentAuthorityState.Grant grant, MovementOrder order, long ticksPerEdge, LocomotionMode locomotion, ScheduledExecutionUrgency urgency,
                FrontierWorldState geometry, Supplier<KnownPedestrianRouteKnowledge> knowledge, List<SurfaceAnchor> routeHint) {
            this(grant, order, ticksPerEdge, locomotion, urgency, geometry, knowledge, routeHint, Optional.empty());
        }
        Goal(ResidentAuthorityState.Grant grant, MovementOrder order, long ticksPerEdge, LocomotionMode locomotion, ScheduledExecutionUrgency urgency,
                FrontierWorldState geometry, Supplier<KnownPedestrianRouteKnowledge> knowledge, List<SurfaceAnchor> routeHint, Optional<TravelPace> pace) {
            this(grant, order, ticksPerEdge, locomotion, urgency, geometry, knowledge, routeHint, pace, Optional.empty(), Optional.empty(), Optional.empty());
        }
        Goal withCheckpoint(java.util.function.Predicate<SurfaceAnchor> policy) {
            return new Goal(grant, order, ticksPerEdge, locomotion, urgency, geometry, knowledge, routeHint, pace, Optional.of(policy), localEnvelope, corridor);
        }
        Goal within(LocalNavigationEnvelope envelope) {
            return new Goal(grant, order, ticksPerEdge, locomotion, urgency, geometry, knowledge, routeHint, pace, checkpoint, Optional.of(envelope), corridor);
        }
        Goal along(io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor path) {
            return new Goal(grant, order, ticksPerEdge, locomotion, urgency, geometry, knowledge, routeHint, pace, checkpoint, localEnvelope, Optional.of(path));
        }
        Goal {
            Objects.requireNonNull(corridor);
            routeHint = List.copyOf(routeHint); Objects.requireNonNull(pace); Objects.requireNonNull(checkpoint); Objects.requireNonNull(localEnvelope);
            Objects.requireNonNull(grant); Objects.requireNonNull(order); Objects.requireNonNull(urgency); Objects.requireNonNull(locomotion); Objects.requireNonNull(geometry); Objects.requireNonNull(knowledge);
            if (!order.actorId().equals(grant.execution().actorId()) || !order.ownerId().equals(grant.execution().activityOwnerId()) || ticksPerEdge < 1)
                throw new IllegalArgumentException("body goal lacks its exact admitted activity and pace");
        }
    }
    interface Source {
        default Optional<VitalityRecovery> recovery(io.farfrontier.palemirror.frontier.v3.api.SubjectId actor) { return Optional.empty(); }
        default Optional<ActorSeatExit> seatExit(ResidentAuthorityState authority, ActorBodyOwnerState body,
                FrontierWorldState geometry, ActorColdTravel.Vacancy vacancy) { return Optional.empty(); }
        default boolean localPosePending(ResidentAuthorityState authority) { return false; }
        Optional<Goal> goal(ResidentAuthorityState authority, ActorBodyState body, FrontierWorldState geometry);
    }
    private record Route(Goal goal, List<SurfaceAnchor> path, UnitNavigationProfile profile,
            Set<PedestrianGeometryRevision.Region> regions, Optional<PedestrianRouteResult.Status> failure, String reason,
            Optional<ActorBodyOwnerEvent.ColdSettled> settling) {
        Route(Goal goal, List<SurfaceAnchor> path, UnitNavigationProfile profile) {
            this(goal, List.copyOf(path), profile, KnownPedestrianRouteKnowledge.geometryFootprint(path, profile.footprintRadius() + 3), Optional.empty(), "", Optional.empty());
        }
        Route(Goal goal, UnitNavigationProfile profile, PedestrianRouteResult.Status failure, String reason) {
            this(goal, List.of(), profile, Set.of(), Optional.of(failure), reason, Optional.empty());
        }
        Route(Goal goal, ActorBodyOwnerEvent.ColdSettled settling, UnitNavigationProfile profile) {
            this(goal, List.of(), profile, KnownPedestrianRouteKnowledge.geometryFootprint(List.of(settling.from().supportingSurface(), settling.landing()),
                    profile.footprintRadius() + 3), Optional.empty(), "", Optional.of(settling));
        }
    }
    private record Blocked(FrontierV3OwnedRouteRejection rejection, String reason) { }
    private final FrontierV3ResidentOwners.ResidentHandle resident;
    private final FrontierV3OwnedBodyConfirmation confirmation;
    private final Source source;
    private final Runnable ready;
    private final java.util.function.LongConsumer travelDue;
    private PedestrianPreparationWaitIndex.Key key;
    private CompletableFuture<PedestrianRoutePlanning.Prepared<Optional<Route>>> preparation;
    private Goal retained;
    private SurfaceAnchor preparationOrigin;
    private MovementOrder travellingGoal;
    private Blocked blocked;
    private boolean waiting;
    private boolean speculative;
    private final FrontierV3GeographicBodyLanding landing = new FrontierV3GeographicBodyLanding();
    private String gate = "IDLE";
    FrontierV3OwnedBodyTravel(FrontierV3ResidentOwners.ResidentHandle resident, FrontierV3OwnedBodyConfirmation confirmation, Source source, Runnable ready,
            java.util.function.LongConsumer travelDue) {
        this.resident = resident; this.confirmation = confirmation; this.source = source; this.ready = ready;
        this.travelDue = java.util.Objects.requireNonNull(travelDue);
    }
    String diagnostic() { return gate; }
    /** Passive retained evidence only: inspection must not retry or survey terrain. */
    Map<String, Object> routeDiagnostic() {
        var facts = new LinkedHashMap<String, Object>();
        if (blocked != null) {
            var failure = blocked.rejection();
            facts.put("status", failure.failure().name()); facts.put("reason", blocked.reason());
            facts.put("origin", failure.origin().toString()); facts.put("order", failure.order().toString());
        }
        if (key != null) facts.put("wait", FrontierV3ResidentNavigation.diagnostic(key));
        return facts;
    }
    /** True means a COLD intention owns the next transition; physical birth must wait. */
    boolean advance(ServerLevel level, FrontierV3ResidentEnvironment environment) {
        var state = confirmation.current().orElseThrow(); var authority = resident.authorityView().map(value -> value.state()).orElse(null);
        if (authority == null || confirmation.pending() || confirmation.pinned()) return true;
        var body = state.body(); var geometry = environment.geometry();
        var vacancy = FrontierV3BodyVacancy.read(level, state);
        if (state.travel().isPresent()) {
            var travel = state.travel().orElseThrow();
            if (travel.journey() instanceof GeographicJourney) return advanceGeographic(level, environment, state, authority, vacancy);
            var local = (TimedKnownRoute) travel.journey();
            if (vacancy.isEmpty() || !vacancy.orElseThrow().equals(travel.vacancy())) { clear(); gate = "WAITING_NATIVE_CUSTODY"; return true; }
            var now = level.getGameTime();
            int index = local.indexAt(now);
            int barrier = ActorMovementProjection.firstKnownBarrier(geometry, local);
            if (barrier >= 0) index = Math.min(index, Math.max(0, barrier - 1));
            var goal = source.goal(authority, body, geometry);
            boolean current = authority.permitsActuation(travel.grant().execution()) && goal.filter(value -> value.grant().equals(travel.grant())
                    && ActorMovement.sameGoalIdentity(travel.journey().order(), value.order())
                    && (travellingGoal == null || travellingGoal.equals(value.order()))).isPresent();
            // A coarse COLD visit may already project beyond a short public exit.
            // Check the reached prefix, rather than skipping that valid handoff.
            boolean checkpoint = false;
            if (current && goal.orElseThrow().checkpoint().isPresent()) {
                var policy = goal.orElseThrow().checkpoint().orElseThrow();
                for (int reached = 0; reached <= index; reached++) {
                    if (policy.test(local.route().get(reached))) {
                        index = reached; checkpoint = true; break;
                    }
                }
            }
            var position = local.route().get(index);
            boolean hot = FrontierV3SceneDemand.observe(level, body.location().withBody(position.standingBody())).active();
            if (!current || hot || barrier >= 0 || checkpoint || travel.journey().arrivedBy(now)) {
                travellingGoal = null;
                if (!current || hot || barrier >= 0 || checkpoint) clear();
                confirmation.change(command("cold-checkpoint", state.sequence()), new ActorBodyOwnerEvent.TravelCheckpointed(travel, now, index));
                gate = "CHECKPOINTING_COLD_POSITION"; return true;
            }
            // The same bounded game-time queue used by other adapters wakes
            // this exact body. Stale deadlines only trigger current-state
            // validation above; they cannot checkpoint an obsolete journey.
            var onward = goal.orElseThrow();
            var nextOrigin = local.route().getLast();
            if (onward.checkpoint().isEmpty() && !onward.order().arrivedAt(nextOrigin))
                prefetch(environment, state, onward, nextOrigin);
            travelDue.accept(travel.journey().arrivalTick());
            gate = "COLD_TRAVEL"; return true;
        }
        if (vacancy.isPresent()) {
            var contact = source.seatExit(authority, state, geometry, vacancy.orElseThrow());
            if (contact.isPresent()) {
                clear(); confirmation.change(command("cold-seat-exit", state.sequence()), new ActorBodyOwnerEvent.SeatExited(contact.orElseThrow()));
                gate = "CHECKPOINTING_LOCAL_SEAT_EXIT"; return true;
            }
            // Keep the local receipt and positive absence until the seat owner
            // acknowledges it. Preparing a new body here would erase that evidence.
            if (source.localPosePending(authority)) { gate = "WAITING_LOCAL_POSE_ACKNOWLEDGEMENT"; return true; }
        }
        var goal = source.goal(authority, body, geometry);
        if (goal.isEmpty() || vacancy.isEmpty() || !authority.permitsActuation(goal.orElseThrow().grant().execution())
                || FrontierV3SceneDemand.observe(level, body.location()).active()
                || goal.orElseThrow().order().arrivedAt(body.location().supportingSurface())) {
            clear(); blocked = null; gate = vacancy.isEmpty() ? "NO_COLD_CUSTODY" : "IDLE"; return false;
        }
        var selected = goal.orElseThrow();
        if (selected.corridor().isPresent()) {
            clear();
            var trajectory = io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelTrajectory.depart(selected.corridor().orElseThrow(),
                    level.getGameTime(), 1.0 / selected.ticksPerEdge());
            var journey = new GeographicJourney(selected.order(), trajectory, selected.grant().execution().generation(), false);
            confirmation.change(command("geographic-departure", state.sequence()),
                    new ActorBodyOwnerEvent.TravelStarted(new ActorColdTravel(selected.grant(), journey, vacancy.orElseThrow())));
            gate = "RETAINING_GEOGRAPHIC_TRAJECTORY"; return true;
        }
        if (selected.checkpoint().filter(policy -> policy.test(body.location().supportingSurface())).isPresent()) {
            // The activity must observe this adopted public position before
            // releasing ownership. Do not start the obsolete remainder again.
            clear(); blocked = null; gate = "WAITING_ACTIVITY_CLEARANCE"; return true;
        }
        if (blocked != null && blocked.rejection().matches(selected.grant(), selected.order(), body.location().supportingSurface(), geometry, Optional.of(selected.knowledge()))) {
            gate = blocked.rejection().failure() == PedestrianRouteResult.Status.NO_PATH ? "KNOWN_ROUTE_UNAVAILABLE" : "WAITING_KNOWN_GEOMETRY"; return false;
        }
        blocked = null;
        var origin = body.location().supportingSurface();
        if (retained != null && (!retained.grant().equals(selected.grant()) || !retained.order().equals(selected.order())
                || retained.urgency() != selected.urgency() || !origin.equals(preparationOrigin))) clear();
        routeKey(state);
        if (waiting) {
            if (!speculative && !FrontierV3ResidentNavigation.nativeReady(key)
                    && KnownPedestrianRouteKnowledge.sameGeometryInputs(retained.geometry(), selected.geometry())) return true;
            waiting = false;
        }
        if (preparation != null) {
            if (!preparation.isDone()) return true;
            var step = preparation.join(); preparation = null;
            if (step.observation().result().isEmpty()) {
                waiting = FrontierV3ResidentNavigation.awaitNative(key, step, ready); gate = "WAITING_KNOWN_ROUTE"; return true;
            }
            var route = step.observation().result().orElseThrow();
            var failed = route.failure().map(status -> {
                // A single-target denial can keep the search's actual regional
                // dependencies. With multiple goals, skipped contacts would
                // also need evidence before a negative may survive a rebase.
                var stations = route.goal().order().legalStations();
                var proof = status == PedestrianRouteResult.Status.NO_PATH && stations.size() == 1
                        ? step.reads().completedReads().stream().filter(read -> read.result().status() == status
                                && read.query().start().equals(origin) && read.query().targets().equals(stations)
                                && read.query().extent().equals(PedestrianRouteExtent.ACTIVITY_SEGMENT)).findFirst()
                        : Optional.<PedestrianCalculationMemory.Read>empty();
                return new FrontierV3OwnedRouteRejection(route.goal().grant(), route.goal().order(), origin, route.goal().geometry(), status, proof);
            });
            boolean currentGeometry = route.regions().isEmpty()
                    ? failed.orElseThrow().geometryCurrent(geometry, Optional.of(selected.knowledge()))
                    : KnownPedestrianRouteKnowledge.sameGeometryInputs(route.goal().geometry(), geometry, route.regions());
            if (!currentGeometry || !route.profile().equals(body.location().navigationProfile())
                    || !route.path().isEmpty() && !route.path().getFirst().equals(body.location().supportingSurface())) {
                clear(); gate = "REVALIDATING_COLD_ROUTE"; return true;
            }
            if (route.settling().isPresent()) {
                var settling = route.settling().orElseThrow();
                if (!settling.from().equals(body.location().body()) || !settling.vacancy().equals(vacancy.orElseThrow())) {
                    clear(); gate = "REVALIDATING_COLD_CONTACT"; return true;
                }
                confirmation.change(command("cold-settle", state.sequence()), settling);
                clear(); gate = "SETTLING_COLD_CONTACT"; return true;
            }
            if (route.path().isEmpty()) {
                clear(); var rejection = failed.orElseThrow(); var failure = rejection.failure();
                blocked = new Blocked(rejection, route.reason());
                if (failure == PedestrianRouteResult.Status.NO_PATH || failure == PedestrianRouteResult.Status.SAFETY_LIMIT)
                    resident.rejectedRoute(rejection);
                gate = failure == PedestrianRouteResult.Status.NO_PATH ? "KNOWN_ROUTE_UNAVAILABLE" : "WAITING_KNOWN_GEOMETRY"; return false;
            }
            var journey = new TimedKnownRoute(ActorMovement.segmentOrder(selected.order(), route.path().getLast()), route.path(), level.getGameTime(), selected.ticksPerEdge(), selected.grant().execution().generation());
            travellingGoal = selected.order();
            confirmation.change(command("cold-departure", state.sequence()), new ActorBodyOwnerEvent.TravelStarted(new ActorColdTravel(selected.grant(), journey, vacancy.orElseThrow())));
            clear(); gate = "RETAINING_COLD_TRAJECTORY"; return true;
        }
        prepare(environment, selected, body.location(), origin, vacancy);
        gate = "PREPARING_KNOWN_ROUTE"; return true;
    }
    private boolean advanceGeographic(ServerLevel level, FrontierV3ResidentEnvironment environment, ActorBodyOwnerState state,
            ResidentAuthorityState authority, Optional<ActorColdTravel.Vacancy> vacancy) {
        var travel = state.travel().orElseThrow(); var journey = (GeographicJourney) travel.journey();
        if (vacancy.isEmpty() || !vacancy.orElseThrow().equals(travel.vacancy())) { gate = "WAITING_NATIVE_CUSTODY"; return true; }
        long now = level.getGameTime();
        var goal = source.goal(authority, state.body(), environment.geometry());
        boolean current = authority.permitsActuation(travel.grant().execution()) && goal.filter(value -> value.grant().equals(travel.grant())
                && ActorMovement.sameGoalIdentity(value.order(), journey.order())).isPresent();
        var point = journey.pointAt(now);
        boolean hot = FrontierV3SceneDemand.observe(level, new BlockPosition((int) Math.floor(point.x()), (int) Math.floor(point.y()), (int) Math.floor(point.z()))).active();
        if (!journey.paused()) {
            if (!current || hot || journey.arrivedBy(now)) {
                confirmation.change(command("geographic-pause", state.sequence()), new ActorBodyOwnerEvent.GeographicPaused(travel, now));
                gate = "PAUSING_GEOGRAPHIC_POSITION"; return true;
            }
            travelDue.accept(Math.min(journey.arrivalTick(), Math.addExact(now, 20)));
            gate = "GEOGRAPHIC_COLD_TRAVEL"; return true;
        }
        var contact = landing.read(environment, state, ready);
        if (contact.isPresent()) {
            confirmation.change(command("geographic-landing", state.sequence()), new ActorBodyOwnerEvent.GeographicLanded(travel, contact.orElseThrow()));
            landing.clear(); gate = "CONFIRMING_GEOGRAPHIC_CONTACT"; return true;
        }
        travelDue.accept(Math.addExact(now, 20));
        gate = landing.diagnostic(); return true;
    }
    private void routeKey(ActorBodyOwnerState state) {
        if (key == null) key = new PedestrianPreparationWaitIndex.Key(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT,
                resident.declaration().settlementId()), command("cold-route", state.sequence()));
    }
    private void prefetch(FrontierV3ResidentEnvironment environment, ActorBodyOwnerState state, Goal selected, SurfaceAnchor origin) {
        routeKey(state);
        if (preparation != null && preparation.isDone()) {
            var step = preparation.join();
            if (step.observation().result().isEmpty()) {
                waiting = FrontierV3ResidentNavigation.awaitNative(key, step, ready);
                preparation = null;
            }
        }
        // One future departure at a time. A delivered dependency is replayed
        // with movement priority only when the actor reaches this checkpoint.
        if (preparation == null && !waiting)
            prepare(environment, selected, state.body().location(), origin, Optional.empty());
    }
    private void prepare(FrontierV3ResidentEnvironment environment, Goal selected, ActorLocation location, SurfaceAnchor origin,
            Optional<ActorColdTravel.Vacancy> vacancy) {
        retained = selected;
        preparationOrigin = origin;
        speculative = vacancy.isEmpty();
        var view = PedestrianRoutePlanning.readView(); var reads = FrontierV3ResidentNavigation.nativeReads(key);
        environment.<PedestrianRoutePlanning.Prepared<Optional<Route>>>prepareOwnerSlices(key.owner(),
                vacancy.isPresent() ? selected.urgency() : ScheduledExecutionUrgency.BACKGROUND, () -> {
            Supplier<PedestrianRoutePlanning.Prepared<Optional<Route>>> read = () -> PedestrianRoutePlanning.prepare(view, reads, () -> {
                try {
                    var knowledge = selected.knowledge().get();
                    var landing = vacancy.isPresent()
                            ? PedestrianVerticalSettlement.confirmed(location, knowledge.geometry())
                            : Optional.<SurfaceAnchor>empty();
                    if (landing.isPresent()) return Optional.of(new Route(selected, new ActorBodyOwnerEvent.ColdSettled(
                            vacancy.orElseThrow(), location.body(), landing.orElseThrow()), location.navigationProfile()));
                    var path = selected.routeHint().isEmpty() ? knowledge.plannedSegment(origin, selected.order())
                            : KnownRouteJoining.path(knowledge, origin, selected.order(), selected.routeHint(), true);
                    return Optional.of(new Route(selected, path, location.navigationProfile()));
                } catch (KnownPedestrianNavigation.RouteUnavailable unavailable) {
                    return unavailable.awaitable() ? Optional.empty()
                            : Optional.of(new Route(selected, location.navigationProfile(), unavailable.status(), unavailable.getMessage()));
                }
            });
            return PedestrianRoutePlanning.completedStep(vacancy.isPresent() ? PedestrianRoutePlanning.forMovementExecution(read) : read.get());
        }).ifPresent(future -> { preparation = future; future.whenComplete((ignored, failure) -> ready.run()); });
    }
    private CommandId command(String kind, long sequence) {
        return new CommandId(kind + ":" + io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId.entityId(resident.bodyId().world(), resident.declaration().id()) + "/" + sequence);
    }
    private void clear() {
        if (preparation != null) preparation.cancel(false);
        if (key != null) FrontierV3ResidentNavigation.releaseNative(key);
        preparation = null; retained = null; preparationOrigin = null; key = null; waiting = false; speculative = false;
    }
}
