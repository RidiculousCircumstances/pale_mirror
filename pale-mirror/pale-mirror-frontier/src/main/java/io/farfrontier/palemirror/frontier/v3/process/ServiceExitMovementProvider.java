package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.ProposedEvent;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.List;

/** Optional post-service journey policy, not part of the general movement algorithm. */
public final class ServiceExitMovementProvider implements ActorMovementProvider {
    private record Goal(ServiceBoundaryProvider.Declaration point,java.util.Set<SurfaceAnchor> unavailable) {
        static Goal capture(FrontierWorldState state,ActorMovement movement,Exit exit) {
            var claimed=ServiceDestinationClaims.forImmediateExit(state,movement.order().actorId(),exit.depotId());
            // Only the declared candidates matter. Do not materialize the lazy
            // world-wide spatial exclusion set or depend on distant actors.
            var unavailable=movement.coldTravel().isPresent()?java.util.Set.<SurfaceAnchor>of()
                    :movement.order().legalStations().stream().filter(claimed::contains).collect(java.util.stream.Collectors.toUnmodifiableSet());
            return new Goal(ServiceBoundaryComposition.declaration(state,exit.depotId()),unavailable);
        }
    }
    private record Exit(ServicePointId point, boolean retainsCaller) {
        io.farfrontier.palemirror.frontier.v3.api.SubjectId settlementId() { return point.settlementId(); }
        io.farfrontier.palemirror.frontier.v3.api.SubjectId depotId() { return point.containerId(); }
    }
    private static Exit exit(ActorMovement movement) {
        return switch (movement.context()) {
            case ActorMovementContext.ServiceExit e -> new Exit(e.point(), false);
            case ActorMovementContext.ResourceAccessExit e -> new Exit(e.point(), true);
            default -> throw new IllegalArgumentException("foreign service-clearance context");
        };
    }
    @Override public ActorMovementContext.Provider key() { return ActorMovementContext.Provider.SERVICE_EXIT; }
    @Override public AdviceRouteProof adviceRouteProof() { return AdviceRouteProof.SELECTED_COLD_ROUTE; }
    @Override public java.util.Optional<ScheduledAdvisory<FrontierWorldState>> advice(FrontierWorldState state,ActorMovement movement,
            ScheduledAction action,io.farfrontier.palemirror.frontier.v3.api.SimInstant at) {
        validate(state,movement);
        var exit=exit(movement);
        // This producer owns clearance at its declared service point. Retaining
        // the caller execution does not transfer the caller's other work here.
        var owner=new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT,exit.settlementId());
        return java.util.Optional.of(ActorMovementAdvice.owned(owner,ScheduledAdviceService.ORDINARY,ScheduledExecutionUrgency.ORDINARY,state,movement,action,at,()->{
            var goal=Goal.capture(state,movement,exit);
            return current->goal.equals(Goal.capture(current,movement,exit));
        }));
    }
    @Override public void validate(FrontierWorldState state, ActorMovement movement) {
        var exit = exit(movement);
        if (movement.order().capability() != TraversalCapability.PEDESTRIAN)
            throw new IllegalArgumentException("service exit lacks its exact movement declaration");
        if (exit.retainsCaller()) {
            var retained = (ActorMovementContext.ResourceAccessExit) movement.context();
            state.actorExecutions().requireCurrent(movement.executionId());
            if (!movement.executionId().activityOwnerId().equals(retained.executionOwnerId())
                    || !movement.order().ownerId().equals(retained.executionOwnerId()))
                throw new IllegalArgumentException("resource clearance cannot replace its declared caller authority");
        } else if (movement.executionId().activityKind() != ActorActivityKind.SERVICE_EXIT
                || !movement.order().ownerId().equals(movement.order().actorId()))
            throw new IllegalArgumentException("standalone service exit has a foreign activity authority");
        ResidentProfile resident = state.humanPopulation().resident(movement.order().actorId());
        ServiceBoundaryComposition.require(state, exit.point());
        if (resident == null)
            throw new IllegalArgumentException("service exit does not match its declared resident and depot");
    }
    @Override public FrontierWorldState start(FrontierWorldState state, ActorMovement movement, FrontierWorldStateUpdate update) {
        validate(state, movement);
        if (exit(movement).retainsCaller()) return state.withChanges(update);
        return ActorExecutionComposition.LIFECYCLE.prepareBegin(state, movement.executionId(), movement.issuedAtTick()).commit(state, update);
    }
    @Override public KnownPedestrianRouteKnowledge placementKnowledge(FrontierWorldState state, ActorMovement movement) {
        validate(state, movement);
        var exit = exit(movement);
        return ServiceBoundaryComposition.knowledge(state, exit.point()).forActor(state, movement.order().actorId());
    }
    @Override public List<SurfaceAnchor> route(FrontierWorldState state, ActorMovement movement, SurfaceAnchor start) {
        validate(state, movement);
        var exit = exit(movement);
        return KnownServiceExitNavigation.plannedPathFrom(state, exit.settlementId(), exit.depotId(), movement.order(), start);
    }
    @Override public KnownPedestrianRouteKnowledge routeKnowledge(FrontierWorldState state,ActorMovement movement,SurfaceAnchor start) {
        validate(state,movement);
        return ServiceClearanceRoutes.fromService(state,movement.order().actorId(),start,exit(movement).point()).knowledge();
    }
    @Override public List<SurfaceAnchor> coldSegment(FrontierWorldState state, ActorMovement movement, List<SurfaceAnchor> route) {
        validate(state, movement);
        return route;
    }
    @Override public void requireRoute(FrontierWorldState state, ActorMovement movement, List<SurfaceAnchor> route) {
        validate(state, movement);
        var exit = exit(movement);
        ServiceBoundaryComposition.knowledge(state, exit.point()).forActor(state, movement.order().actorId()).requireRoute(route);
        // Discovery and execution must use the same current outgoing permission;
        // a physically clear route may still re-enter the released service throat.
        ServiceClearanceRoutes.requireSelectedClearancePath(state,movement.order().actorId(),exit.point(),route);
        if (!movement.order().arrivedAt(route.getLast())
                && !(ServiceAccessCoordinator.boundary(state, exit.depotId()).occupied(route.getFirst().standingBody())
                    && ServiceAccessCoordinator.boundary(state, exit.depotId()).cleared(route.getLast().standingBody())))
            throw new IllegalArgumentException("service exit leg does not clear its boundary or reach its goal");
    }
    @Override public ActorExecutionState arrivalAuthority(FrontierWorldState state, ActorMovement movement) {
        validate(state, movement);
        if (exit(movement).retainsCaller()) return state.actorExecutions();
        return state.actorExecutions().finish(movement.executionId());
    }
    @Override public java.util.Optional<BodyPosition> interruptionCheckpoint(FrontierWorldState state, ActorMovement movement, long atTick) {
        validate(state, movement);
        var exit = exit(movement);
        var current = ActorMovementProcess.bodyAt(state, movement.order().actorId(), atTick);
        return ServiceAccessCoordinator.boundary(state, exit.depotId()).cleared(current) ? java.util.Optional.of(current) : java.util.Optional.empty();
    }
    @Override public ActorExecutionState interruptionAuthority(FrontierWorldState state, ActorMovement movement) {
        return arrivalAuthority(state, movement);
    }
    @Override public boolean permitsReplacement(ResidentActivityChoice.Kind next) {
        return next == ResidentActivityChoice.Kind.WORK || next == ResidentActivityChoice.Kind.EAT;
    }
    @Override public List<ProposedEvent> arrived(FrontierWorldState state, ActorMovement movement, long atTick) {
        return List.of(ResidentActivityProcess.wakeAfterActivity(movement.order().actorId(), atTick));
    }
    @Override public List<ProposedEvent> interrupted(FrontierWorldState state, ActorMovement movement, long atTick) { return List.of(); }
}
