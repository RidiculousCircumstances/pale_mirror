package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import java.util.*;

/** Shared post-interaction spatial clearance, independent of nutrition, recipes and mission policy. */
public final class ResourceAccessClearance {
    private ResourceAccessClearance() { }
    public static Optional<ActorMovement> select(FrontierWorldState state, SubjectId pointId,
                                               ActorExecutionId execution, long tick) {
        return choose(state,pointId,execution).map(goal->goal.movement(tick));
    }
    private record Goal(ServicePointId point,ActorExecutionId execution,List<SurfaceAnchor> stations) {
        Goal { stations=List.copyOf(stations); }
        ActorMovement movement(long tick) {
            var order=new MovementOrder(execution.activityOwnerId(),execution.actorId(),0,tick+1,stations,
                    TraversalCapability.PEDESTRIAN,MovementOrder.ArrivalPolicy.ANY_DECLARED_STATION);
            return new ActorMovement(order,tick,new ActorMovementContext.ResourceAccessExit(point,execution.activityOwnerId()),execution);
        }
    }
    private static Optional<Goal> choose(FrontierWorldState state,SubjectId pointId,ActorExecutionId execution) {
        state.actorExecutions().requireCurrent(execution);
        var body = state.actorLocations().get(execution.actorId());
        if (body == null || body.condition().status() != ActorLifeStatus.ALIVE
                || state.actorMovements().containsKey(execution.actorId()) || state.humanPopulation().meals().containsKey(execution.actorId()))
            throw new IllegalArgumentException("resource clearance lacks its current exclusive caller body");
        var point = ServiceBoundaryComposition.declaration(state, pointId);
        if (point.boundary().cleared(body.body())) return Optional.empty();
        // A confirmed resource effect needs an owned clearance goal, not a new search
        // at the confirmation boundary. The movement producer/nav owner selects the reachable
        // leg later; blocked/unfinished planning cannot undo the resource receipt.
        var supported = KnownServiceExitNavigation.supportedExitStations(state, point.settlementId(), pointId, execution.actorId(), body.supportingSurface());
        if (supported.isEmpty()) throw new IllegalStateException("declared service point has no supported clearance region: " + pointId);
        return Optional.of(new Goal(point.identity(),execution,supported.subList(0,Math.min(supported.size(),MovementOrder.MAX_LEGAL_STATIONS))));
    }
    /** Immutable worker result. Goal choice has no issue/departure clock and no
     * authority to transfer an item. The owner checks current before publication. */
    public static final class Prepared {
        private final FrontierBootstrap bootstrap;
        private final ActorExecutionId execution;
        private final BodyPosition body;
        private final UnitNavigationProfile profile;
        private final ServiceBoundaryProvider.Declaration point;
        private final Set<PedestrianGeometryRevision.Region> footprint;
        private final Optional<PedestrianGeometryRevision> geometry;
        private final Optional<Goal> goal;
        private Prepared(FrontierWorldState state,SubjectId pointId,ActorExecutionId execution) {
            goal=choose(state,pointId,execution);bootstrap=state.bootstrap();this.execution=execution;
            var actor=state.actorLocations().get(execution.actorId());body=actor.body();profile=actor.navigationProfile();
            point=ServiceBoundaryComposition.declaration(state,pointId);
            var regions=new HashSet<PedestrianGeometryRevision.Region>();
            if(goal.isPresent()) {
                var surfaces=new HashSet<>(point.boundary().occupiedSurfaces());surfaces.add(actor.supportingSurface());
                for(var surface:surfaces)for(int x=(surface.x()-4)>>4;x<=(surface.x()+4)>>4;x++)for(int z=(surface.z()-4)>>4;z<=(surface.z()+4)>>4;z++)
                    regions.add(new PedestrianGeometryRevision.Region(x,z));
            }
            footprint=Set.copyOf(regions);
            geometry=goal.isEmpty()?Optional.empty():Optional.of(knowledge(state).geometry().regionalRevision().orElseThrow().restrictedTo(footprint));
        }
        private KnownPedestrianRouteKnowledge knowledge(FrontierWorldState state) {
            return ServiceBoundaryComposition.knowledge(state,point.identity()).forProfile(profile);
        }
        public boolean current(FrontierWorldState state) {
            if(state.bootstrap()!=bootstrap)return false;
            try {
                state.actorExecutions().requireCurrent(execution);
                var actor=state.actorLocations().get(execution.actorId());
                if(actor==null || actor.condition().status()!=ActorLifeStatus.ALIVE || !body.equals(actor.body()) || !profile.equals(actor.navigationProfile())
                        || state.actorMovements().containsKey(execution.actorId()) || state.humanPopulation().meals().containsKey(execution.actorId())
                        || !point.equals(ServiceBoundaryComposition.declaration(state,point.pointId())))return false;
                return geometry.isEmpty() || geometry.orElseThrow().equals(knowledge(state).geometry().regionalRevision().orElseThrow().restrictedTo(footprint));
            }catch(IllegalArgumentException stale){return false;}
        }
        /** Current-clock construction after the enclosing owner proof accepted. */
        public Optional<ActorMovement> movement(long tick){return goal.map(value->value.movement(tick));}
    }
    public static Prepared prepare(FrontierWorldState state,SubjectId pointId,ActorExecutionId execution) {
        return new Prepared(state,pointId,execution);
    }
}
