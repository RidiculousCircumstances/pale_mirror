package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import java.util.*;
import java.util.function.Predicate;

/** Common COLD mechanics; the registered movement provider declares its owner
 * and exact goal proof. Publication does not discover another route. */
final class ActorMovementAdvice {
    private ActorMovementAdvice() { }
    private record Body(BodyPosition position, ActorLifeStatus life, ActorKind kind, UnitNavigationProfile profile) { }
    private record Inputs(FrontierBootstrap bootstrap, ActorMovement movement, Body body, ActorExecution execution,
            Optional<AmbientActorLease> lease, boolean cold, Optional<ServiceAccessDemand.Identity> access,
            Optional<ServiceAccessCoordinator.AvailabilityInputs> accessInputs, Set<ServiceAccessBoundary> departures,
            PedestrianGeometryRevision geometry, int barrier, OptionalLong pace) {
        static Inputs capture(FrontierWorldState state, ActorMovement movement, Set<PedestrianGeometryRevision.Region> regions,
                boolean choosingClock) {
            var actor = movement.executionId().actorId(); var location = state.actorLocations().get(actor);
            var provider = ActorMovementProviders.require(movement); provider.validate(state, movement);
            var access = provider.serviceApproach(state, movement);
            var knowledge = provider.placementKnowledge(state, movement);
            return new Inputs(state.bootstrap(), state.actorMovements().get(actor),
                    new Body(location.body(), location.condition().status(), location.kind(), location.navigationProfile()), state.actorExecutions().actors().get(actor),
                    Optional.ofNullable(state.ambientLeases().get(actor)), ActorExecutionCoordinator.coldAvailable(state, actor), access,
                    access.map(id -> ServiceAccessCoordinator.availabilityInputs(state, id)),
                    ServiceDepartureSegments.boundaries(state, location.supportingSurface()),
                    knowledge.geometry().regionalRevision().orElseThrow().restrictedTo(regions),
                    movement.coldTravel().map(travel -> ActorMovementProjection.firstKnownBarrier(state, travel)).orElse(-1),
                    choosingClock ? OptionalLong.of(provider.ticksPerEdge(state, movement)) : OptionalLong.empty());
        }
    }
    static ScheduledAdvisory<FrontierWorldState> owned(ScheduledExecutionOwner owner,ScheduledAdviceService service,ScheduledExecutionUrgency urgency, FrontierWorldState snapshot,
            ActorMovement movement, ScheduledAction action, SimInstant at, java.util.function.Supplier<Predicate<FrontierWorldState>> goalProof) {
        if (!action.subject().equals(movement.executionId().actorId()) || at.compareTo(action.dueAt()) < 0)
            throw new IllegalArgumentException("movement preparation lost its actor or execution clock");
        return ScheduledAdvisory.owned(owner,service,urgency, () -> {
            var retainsGoal=Objects.requireNonNull(goalProof.get());
            var observed = PedestrianRoutePlanning.observe(() -> ActorMovementProcess.choose(snapshot, action, at.ticks()));
            var decision = observed.result();
            var regions = new HashSet<PedestrianGeometryRevision.Region>();
            var position = snapshot.actorLocations().get(action.subject()).body();
            for (int dx : new int[] { -2, 0, 2 }) for (int dz : new int[] { -2, 0, 2 })
                regions.add(new PedestrianGeometryRevision.Region((position.x() + dx) >> 4, (position.z() + dz) >> 4));
            movement.coldTravel().ifPresent(travel -> travel.route().forEach(point -> regions.add(PedestrianGeometryRevision.Region.at(point.support()))));
            boolean choosingClock = decision instanceof ActorMovementProcess.AdvanceDecision advance && advance.route().isPresent();
            if (choosingClock) ((ActorMovementProcess.AdvanceDecision) decision).route().orElseThrow().route()
                    .forEach(point -> regions.add(PedestrianGeometryRevision.Region.at(point.support())));
            var footprint = Set.copyOf(regions); var captured = Inputs.capture(snapshot, movement, footprint, choosingClock);
            var reads = observed.reads().completedReads();
            boolean pendingRoute = !observed.requests().isEmpty() && decision instanceof ActorMovementProcess.WaitDecision waiting && waiting.arrival().isEmpty();
            return new ScheduledAdvisory.Completion<>() {
                private String rejection = "NONE";
                @Override public String rejectionReason() { return rejection; }
                private boolean current(FrontierWorldState state,long tick) {
                    if (!movement.equals(state.actorMovements().get(action.subject()))) return false;
                    try {
                        if (!retainsGoal.test(state) || !captured.equals(Inputs.capture(state, movement, footprint, choosingClock))) return false;
                        var provider=ActorMovementProviders.require(movement);
                        if(provider.adviceRouteProof()==ActorMovementProvider.AdviceRouteProof.SELECTED_COLD_ROUTE
                                && decision instanceof ActorMovementProcess.AdvanceDecision advance && advance.route().isPresent()) {
                            provider.requireColdRoute(state,movement,advance.route().orElseThrow().route(),tick);
                            return true;
                        }
                        var lenses=new HashMap<SurfaceAnchor,KnownPedestrianRouteKnowledge>();
                        for (var read : reads) {
                            var query = read.query();
                            var knowledge=lenses.computeIfAbsent(query.start(),start->provider.routeKnowledge(state,movement,start));
                            if (!read.matches(knowledge.routeRequest(query.start(), query.target(), query.extent()))) return false;
                        }
                        return true;
                    } catch (IllegalArgumentException stale) { return false; }
                }
                @Override public Optional<ScheduledWait<FrontierWorldState>> hold(FrontierWorldState state, SimInstant now) {
                    if (!pendingRoute || now.compareTo(at) < 0 || !current(state,now.ticks())) return Optional.empty();
                    var keys = new HashSet<>(List.of(action.subject(), movement.order().ownerId(), owner.subject()));
                    captured.access().map(ServiceAccessDemand.Identity::pointId).ifPresent(keys::add);
                    long checkedAt=now.ticks();
                    return Optional.of(ScheduledWait.passive(ScheduledHold.untimed(action, keys,later->current(later,checkedAt))));
                }
                @Override public Optional<ScheduledPreparation> revalidate(FrontierWorldState state, SimInstant now) {
                    if (now.compareTo(at) < 0 || !decision.validAt(now.ticks())) { rejection = "MOVEMENT_CLOCK"; return Optional.empty(); }
                    if (!current(state,now.ticks())) { rejection = "MOVEMENT_INPUTS"; return Optional.empty(); }
                    if (pendingRoute) { rejection = "MOVEMENT_ROUTE_WAIT"; return Optional.empty(); }
                    rejection = "NONE";
                    return Optional.of(new ScheduledPreparation.Ready(() -> decision.events(state, action, now.ticks())));
                }
            };
        });
    }
}
