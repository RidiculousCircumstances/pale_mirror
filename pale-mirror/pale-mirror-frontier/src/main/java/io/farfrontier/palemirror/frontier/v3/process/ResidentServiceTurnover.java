package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;

/** Activity admission for optional service-buffer turnover; no food effect or separate movement authority. */
final class ResidentServiceTurnover {
    private ResidentServiceTurnover() { }

    /** Queue admission only; destination search belongs to the actual owner plan. */
    static boolean mayPlan(FrontierWorldState state, SubjectId actorId, long atTick) {
        return eligiblePoint(state, actorId, atTick, true).isPresent()
                || eligibleSeat(state, actorId, atTick, true).isPresent();
    }

    private static Optional<ServiceBoundaryProvider.Declaration> eligiblePoint(FrontierWorldState state,
            SubjectId actorId, long atTick, boolean eligibilityOnly) {
        ResidentProfile resident = state.humanPopulation().resident(actorId);
        ActorLocation actor = state.actorLocations().get(actorId);
        if (resident == null || actor == null || actor.condition().status() != ActorLifeStatus.ALIVE
                || state.actorMovements().containsKey(actorId) || state.humanPopulation().meals().containsKey(actorId)
                || ActorExecutionCoordinator.sceneOwns(state, actorId)) return Optional.empty();
        var occupied = ServiceAccessCoordinator.turnoverPoint(state, actorId);
        if (occupied.isEmpty()) return Optional.empty();
        return mayYield(state, actorId, atTick, eligibilityOnly) ? occupied : Optional.empty();
    }

    private static boolean mayYield(FrontierWorldState state, SubjectId actorId, long atTick, boolean eligibilityOnly) {
        var resident = state.humanPopulation().resident(actorId);
        HumanAssignment assignment = HumanAssignmentProjection.compile(state).assignment(actorId);
        // A possible meal may win the actual plan; it cannot park an idle obstruction
        // merely because its clearance route has not been computed yet.
        boolean idle = eligibilityOnly
                ? !assignment.active() || !ResidentActivityPreferences.work(
                    state.humanPopulation().schedule(resident.settlementId()), atTick)
                        .outranks(ResidentActivityPreferences.Priority.IDLE)
                : ResidentActivityCoordinator.assess(state, actorId, atTick).kind() == ResidentActivityChoice.Kind.IDLE;
        if (!ResidentWorkYield.assess(state, assignment).ready()
                || !idle && !ActivityExecutionCapabilities.waitingForServiceResource(state, assignment))
            return false;
        AmbientActorLease lease = state.ambientLeases().get(actorId);
        if (lease != null && lease.status() != AmbientLeaseStatus.CLOSED && lease.status() != AmbientLeaseStatus.HOT)
            return false;
        return true;
    }

    private static Optional<io.farfrontier.palemirror.frontier.v3.model.seating.SeatPlace> eligibleSeat(FrontierWorldState state,
            SubjectId actor, long tick, boolean eligibilityOnly) {
        var location = state.actorLocations().get(actor);
        if (state.humanPopulation().resident(actor) == null || location == null || location.condition().status() != ActorLifeStatus.ALIVE
                || state.actorMovements().containsKey(actor) || state.humanPopulation().meals().containsKey(actor)
                || ActorExecutionCoordinator.sceneOwns(state, actor)) return Optional.empty();
        var seat = SeatAccessClearance.requestedAt(state, actor);
        return seat.isPresent() && mayYield(state, actor, tick, eligibilityOnly) ? seat : Optional.empty();
    }

    static Optional<ActorMovement> select(FrontierWorldState state, SubjectId actorId, long atTick) {
        var occupied = eligiblePoint(state, actorId, atTick, false);
        if (occupied.isEmpty()) return selectSeat(state, actorId, atTick);
        var actor = state.actorLocations().get(actorId);
        var point = occupied.orElseThrow();
        var clearance = ServiceClearanceRoutes.fromService(state, actorId, actor.supportingSurface(), point.identity());
        var excluded = excluded(state, actorId);
        return ServiceAreaDestinations.select(clearance, actorId, actor.supportingSurface(), excluded, surface -> true, surface -> true)
                .map(destination -> new ActorMovement(new MovementOrder(actorId, actorId, 0L,
                        Math.addExact(atTick, 1L), List.of(destination), TraversalCapability.PEDESTRIAN,
                        MovementOrder.ArrivalPolicy.EXACT_STATION), atTick,
                        new ActorMovementContext.ServiceExit(point.identity()),
                        state.actorExecutions().next(actorId, ActorActivityKind.SERVICE_EXIT, actorId)))
                .or(() -> selectSeat(state, actorId, atTick));
    }
    static java.util.Set<SurfaceAnchor> excluded(FrontierWorldState state, SubjectId actorId) {
        var excluded = new HashSet<SurfaceAnchor>();
        state.actorLocations().entrySet().stream().filter(entry -> !entry.getKey().equals(actorId))
                .filter(entry -> entry.getValue().condition().status() == ActorLifeStatus.ALIVE)
                .map(entry -> entry.getValue().supportingSurface()).forEach(excluded::add);
        state.humanPopulation().meals().values().stream().map(ResidentMeal::clearingSurface).forEach(excluded::add);
        state.actorMovements().values().stream().flatMap(value -> value.order().legalStations().stream()).forEach(excluded::add);
        return java.util.Set.copyOf(excluded);
    }
    private static Optional<ActorMovement> selectSeat(FrontierWorldState state, SubjectId actorId, long tick) {
        var seat = eligibleSeat(state, actorId, tick, false);
        if (seat.isEmpty()) return Optional.empty();
        var place = seat.orElseThrow();
        return selectSeatGoal(state, actorId, tick, place,
                state.actorExecutions().next(actorId, ActorActivityKind.SERVICE_EXIT, actorId),
                new ActorMovementContext.SeatClearance(place.home(), place.id()));
    }
    static Optional<ActorMovement> selectSeatGoal(FrontierWorldState state, SubjectId actorId, long tick,
            io.farfrontier.palemirror.frontier.v3.model.seating.SeatPlace place,
            io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId execution, ActorMovementContext context) {
        var start = state.actorLocations().get(actorId).supportingSurface();
        var clearance = ServiceClearanceRoutes.from(state, actorId, start);
        var available = ServiceAccessCoordinator.transientDestinations(state, actorId);
        // Courtesy is an exact, unoccupied sidestep inside an already admitted
        // room. Requiring the optional 3x3 idle-parking apron here can cover the
        // entire room in a crowd and prevent anyone from freeing a reserved seat.
        // The common destination predicate still rejects bodies, committed goals
        // and service throats; geometry and the provider validate the whole route.
        return KnownLocalAccess.opportunity(clearance.knowledge().geometry(), start, 32,
                surface -> !surface.equals(place.approach()) && !surface.equals(place.egress())
                        && available.test(surface) && !SeatAccessClearance.furnitureContact(state, surface)
                        && SeatAccessClearance.parkingFloor(state, place, surface), clearance::allowsLocal)
                .map(receipt -> receipt.route().getLast())
                .map(destination -> new ActorMovement(new MovementOrder(execution.activityOwnerId(), actorId, 0L, Math.addExact(tick, 1L), List.of(destination),
                        TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.EXACT_STATION), tick, context, execution));
    }

}
