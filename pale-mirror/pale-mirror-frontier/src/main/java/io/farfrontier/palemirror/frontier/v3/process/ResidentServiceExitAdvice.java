package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import java.util.*;

/** Exact resource-free service turnover. CPU progress belongs to this unfinished
 * owner turn, never to the shared optional LRU or a canonical retry deadline. */
final class ResidentServiceExitAdvice {
    private ResidentServiceExitAdvice() { }
    private record Target(SurfaceAnchor origin, ServicePointId point, PedestrianPathProof path) { }
    static Optional<ScheduledAdvisory<FrontierWorldState>> capture(FrontierWorldState snapshot,
            ScheduledAction action, SimInstant at) {
        var actor = action.subject(); var resident = snapshot.humanPopulation().resident(actor);
        var execution = snapshot.actorExecutions().actors().get(actor);
        if (resident == null || snapshot.humanPopulation().meals().containsKey(actor)
                || snapshot.actorMovements().containsKey(actor) || execution != null && execution.suspended().isPresent()
                || !ResidentMealOpportunity.foodStockAbsent(snapshot, actor)
                || ServiceAccessCoordinator.turnoverPoint(snapshot, actor).isEmpty()) return Optional.empty();
        var owner = new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT,resident.settlementId());
        return Optional.of(ScheduledAdvisory.sliced(owner, new java.util.function.Supplier<>() {
            private ServiceClearanceRoutes clearance;
            private ServicePointId point;
            private SurfaceAnchor origin;
            private Set<SurfaceAnchor> excluded;
            private PedestrianOpportunitySearch search;
            private boolean initialized;
            private ScheduledAdvisory.Completion<FrontierWorldState> completed;
            private boolean eligible(FrontierWorldState state, long now) {
                if (!ResidentMealOpportunity.foodStockAbsent(state,actor)
                        || !ResidentServiceTurnover.mayPlan(state,actor,now)
                        || !ActorExecutionComposition.LIFECYCLE.mayBegin(state,actor)) return false;
                var choice = ResidentActivityCoordinator.assessWithoutFoodStock(state,actor,now);
                return choice.kind()==ResidentActivityChoice.Kind.IDLE || ActivityExecutionCapabilities.waitingForServiceResource(
                        state,HumanAssignmentProjection.compile(state).assignment(actor));
            }
            private boolean suitable(SurfaceAnchor surface) {
                return ServiceAreaDestinations.hasStandingClearance(surface,excluded)
                        && clearance.publicDestination(surface) && !clearance.temporary(surface);
            }
            @Override public Optional<ScheduledAdvisory.Completion<FrontierWorldState>> get() {
                if (completed != null) return Optional.of(completed);
                long now = Math.max(at.ticks(),snapshot.humanPopulation().nutrition(actor).lastEvaluatedTick());
                if (!initialized) {
                    initialized=true;
                    if (!eligible(snapshot,now)) return done(Optional.empty());
                    var occupied=ServiceAccessCoordinator.turnoverPoint(snapshot,actor);
                    if (occupied.isEmpty()) return done(Optional.empty());
                    point=occupied.orElseThrow().identity();origin=snapshot.actorLocations().get(actor).supportingSurface();
                    clearance=ServiceClearanceRoutes.fromService(snapshot,actor,origin,point);
                    excluded=ResidentServiceTurnover.excluded(snapshot,actor);
                    var local=clearance.knowledge().localMovementRoutes(origin);
                    var nearby=local.keySet().stream().filter(s->!s.equals(origin)).sorted(Comparator
                            .comparingLong((SurfaceAnchor s)->s.manhattanDistance(origin))
                            .thenComparingInt(SurfaceAnchor::x).thenComparingInt(SurfaceAnchor::z)).toList();
                    for(var candidate:nearby) if(suitable(candidate)&&clearance.allows(local.get(candidate)))
                        return done(Optional.of(new Target(origin,point,PedestrianPathProof.from(local.get(candidate)))));
                    search=new PedestrianOpportunitySearch(clearance.knowledge().geometry(),origin,32,this::suitable,clearance::allows);
                }
                var slice=search.advance();
                if(slice.result().isPresent()) return done(slice.result().map(r->new Target(origin,point,PedestrianPathProof.from(r.route()))));
                return slice.status()==PedestrianOpportunitySearch.Status.CONTINUE ? Optional.empty() : done(Optional.empty());
            }
            private Optional<ScheduledAdvisory.Completion<FrontierWorldState>> done(Optional<Target> target) {
                // The completed choice retains its compact proof, not the search
                // frontier or the predicate memoization used to discover it.
                search = null; clearance = null; excluded = null; point = null; origin = null;
                completed = (current,executionAt)->{
                    if(current.bootstrap()!=snapshot.bootstrap()||executionAt.compareTo(at)<0
                            ||!resident.equals(current.humanPopulation().resident(actor)))return Optional.empty();
                    if(target.isEmpty())return Optional.of(()->()->ResidentActivityProcess.plan(current,action,executionAt.ticks()));
                    long now=Math.max(executionAt.ticks(),current.humanPopulation().nutrition(actor).lastEvaluatedTick());
                    var body=current.actorLocations().get(actor);var retained=current.actorExecutions().actors().get(actor);
                    var selected=target.orElseThrow();
                    if(body==null||current.actorMovements().containsKey(actor)||current.humanPopulation().meals().containsKey(actor)
                            ||retained!=null&&retained.suspended().isPresent()||!body.supportingSurface().equals(selected.origin())
                            ||!eligible(current,now)||!ServiceAccessCoordinator.turnoverPoint(current,actor)
                                .map(p->p.identity().equals(selected.point())).orElse(false))return Optional.empty();
                    var end=selected.path().destination();
                    if(!ServiceAreaDestinations.hasStandingClearance(end,ResidentServiceTurnover.excluded(current,actor))
                            ||!ServiceClearanceRoutes.selectedParkingExitAvailable(current,actor,selected.origin(),selected.point(),selected.path()))return Optional.empty();
                    var movement=new ActorMovement(new MovementOrder(actor,actor,0L,Math.addExact(now,1L),List.of(end),
                            TraversalCapability.PEDESTRIAN,MovementOrder.ArrivalPolicy.EXACT_STATION),now,
                            new ActorMovementContext.ServiceExit(selected.point()),current.actorExecutions().next(actor,ActorActivityKind.SERVICE_EXIT,actor));
                    var choice=ResidentActivityCoordinator.assessWithoutFoodStock(current,actor,now);
                    return Optional.of(new ScheduledPreparation.Ready(()->ResidentActivityProcess.turnoverStarted(current,action,now,movement,choice)));
                };
                return Optional.of(completed);
            }
        }));
    }
}
