package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** Temporary clearance of a service point by an idle actor, not a new activity or return job. */
final class FrontierV3ServicePointClearance {
    private record Target(long revision, io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId actuation,
                          List<SurfaceAnchor> surfaces) { }
    private static final Map<Mob, Target> TARGETS = new WeakHashMap<>();
    private static final Map<Mob, FrontierV3ClearanceProbe> SEARCHES = new WeakHashMap<>();
    private static final Map<Mob,Preparation> PREPARATIONS=new WeakHashMap<>();
    private static final class Preparation {
        final Object runtime;
        final FrontierWorldState state;
        final AmbientActorLease lease;
        final io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId actor;
        final SurfaceAnchor origin;
        final java.util.Set<SurfaceAnchor> rejected;
        java.util.concurrent.Future<Advice> future;
        Preparation(Object runtime,FrontierWorldState state,AmbientActorLease lease,
                io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId actor,SurfaceAnchor origin,java.util.Set<SurfaceAnchor> rejected) {
            this.runtime=runtime;this.state=state;this.lease=lease;this.actor=actor;this.origin=origin;this.rejected=rejected;
        }
    }
    private record Advice(ServiceBoundaryProvider.Declaration point,ServiceClearanceRoutes clearance,
                          java.util.Optional<SurfaceAnchor> destination,String detail) { }
    static void forget(FrontierV3ServerRuntime<?,?> runtime) {
        PREPARATIONS.entrySet().removeIf(entry->{
            if(entry.getValue().runtime!=runtime)return false;
            if(entry.getValue().future!=null)entry.getValue().future.cancel(false);
            TARGETS.remove(entry.getKey());SEARCHES.remove(entry.getKey());return true;
        });
    }
    private static void clear(Mob body) {
        FrontierV3NativePathPreparations.forget(body,FrontierV3NativePathPreparations.Purpose.SERVICE_PARKING_PROBE);
        var preparation=PREPARATIONS.remove(body);if(preparation!=null && preparation.future!=null)preparation.future.cancel(false);
        TARGETS.remove(body);SEARCHES.remove(body);
    }
    private static boolean currentGeometry(Preparation preparation,Advice advice,FrontierWorldState current) {
        if(advice.point()!=null && ServiceBoundaryComposition.operational(current,advice.point().pointId())
                .filter(advice.point()::equals).isEmpty())return false;
        if(KnownPedestrianRouteKnowledge.sameGeometryInputs(preparation.state,current))return true;
        if(advice.clearance()==null)return false;
        var before=advice.clearance().knowledge().geometry().regionalRevision();
        var after=ServiceClearanceRoutes.fromService(current,preparation.lease.actorId(),preparation.origin,advice.point().identity()).knowledge().geometry().regionalRevision();
        var regions=new java.util.HashSet<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region>();
        for(int x=Math.floorDiv(preparation.origin.x()-34,16);x<=Math.floorDiv(preparation.origin.x()+34,16);x++)
            for(int z=Math.floorDiv(preparation.origin.z()-34,16);z<=Math.floorDiv(preparation.origin.z()+34,16);z++)
                regions.add(new io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region(x,z));
        return before.isPresent() && after.isPresent() && after.orElseThrow().matches(before.orElseThrow(),regions);
    }
    private FrontierV3ServicePointClearance() { }
    static boolean pursue(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime, FrontierWorldState state, Mob body, AmbientActorLease lease,
                           FrontierV3ActorActuation actuation) {
        if (!actuation.current(body)) return false;
        // Optional parking must yield to the exact activity's safety checkpoint.
        // A guard engaging a threat is stationary between strikes, not idle.
        var execution = actuation.id().execution();
        var checkpoint = ActorExecutionComposition.CAPABILITIES.require(execution.activityKind())
                .checkpoint(state, execution);
        checkpoint.validate(state, execution);
        if (!checkpoint.ready()) {
            clear(body);
            return false;
        }
        ResidentProfile resident = state.humanPopulation().resident(lease.actorId());
        if (resident == null) return false;
        BodyPosition observed = FrontierV3BodyObservation.position(body);
        var point = ServiceBoundaryComposition.occupiedTurnoverPoint(state, observed.supportingSurface()).orElse(null);
        if (point != null && point.boundary().occupied(observed)) {
            // A parking search can be asynchronous or exhaust its candidate budget. Neither
            // owns the service turn: first leave its small supported boundary through the
            // common native navigator, then select a longer-lived waiting/parking position.
            TARGETS.remove(body); SEARCHES.remove(body);
            var result = FrontierV3ServiceClearanceNavigation.pursue(level, body, state,
                    point.settlementId(), point.pointId(), lease.actorId(), lease.actorId(),
                    0, lease.revision(), actuation);
            if (result.status() == FrontierV3GoalNavigation.Status.ARRIVED)
                FrontierV3ActorBodyController.inspectCurrent(level, runtime, body);
            return true;
        }
        Target target = TARGETS.get(body);
        if (target != null && (target.revision() != lease.revision() || !target.actuation().equals(actuation.id()))) {
            TARGETS.remove(body); SEARCHES.remove(body); target = null;
        }
        if (target==null && ServiceBoundaryComposition.turnoverWakePoints(state,observed.supportingSurface()).isEmpty()) {
            clear(body);return false;
        }
        if (target == null || target.revision() != lease.revision()
                || target.surfaces().stream().noneMatch(surface -> FrontierV3SemanticMovement.targetIsNavigable(level, body, surface))) {
            var preparation=PREPARATIONS.get(body);
            if(preparation!=null && (preparation.runtime!=runtime || !preparation.lease.equals(lease)
                    || !preparation.actor.equals(actuation.id()) || !preparation.origin.equals(observed.supportingSurface()))) {
                clear(body);preparation=null;
            }
            if(preparation==null || preparation.future==null) {
                if(PREPARATIONS.size()>=32)return true;
                var priorSearch=SEARCHES.get(body);
                var rejected=priorSearch==null?java.util.Set.<SurfaceAnchor>of():priorSearch.rejections();
                var pending=preparation==null?new Preparation(runtime,state,lease,actuation.id(),observed.supportingSurface(),rejected):preparation;
                var current=pending;
                runtime.prepareReadOnly(()->{
                    var declared=ServiceBoundaryComposition.turnoverPoint(current.state,current.origin).orElse(null);
                    if(declared==null)return new Advice(null,null,java.util.Optional.empty(),"NOT_AT_SERVICE_POINT");
                    var clearance=ServiceClearanceRoutes.fromService(current.state,current.lease.actorId(),current.origin,declared.identity());
                    try {
                        var destination=ServiceAreaDestinations.select(clearance,current.lease.actorId(),current.origin,
                                ServiceDestinationClaims.excludedFor(current.state,current.lease.actorId()),
                                surface->!current.rejected.contains(surface),surface->true);
                        return new Advice(declared,clearance,destination,"SELECTION_COMPLETE");
                    } catch(io.farfrontier.palemirror.frontier.v3.model.navigation.KnownPedestrianNavigation.RouteUnavailable unavailable) {
                        return new Advice(declared,clearance,java.util.Optional.empty(),"GEOMETRY_"+unavailable.status());
                    }
                }).ifPresent(future->{current.future=future;PREPARATIONS.put(body,current);});
                return true;
            }
            if(!preparation.future.isDone())return true;
            Advice advice;
            try { advice=preparation.future.get(); }
            catch(InterruptedException failure){Thread.currentThread().interrupt();throw new IllegalStateException("clearance preparation interrupted",failure);}
            catch(java.util.concurrent.ExecutionException failure){throw new IllegalStateException("clearance preparation failed",failure.getCause());}
            if(!currentGeometry(preparation,advice,state)) {clear(body);return true;}
            if(advice.point()==null) {clear(body);return false;}
            if(advice.destination().isEmpty()) {
                clear(body);FrontierV3GoalNavigation.stop(body,actuation);
                FrontierV3PhysicalWaitTrace.actor(body,state,lease.actorId(),"service-clearance:"+advice.detail());return true;
            }
            var station=advice.destination().orElseThrow();
            var search=SEARCHES.get(body);
            if(search==null || !search.matchesLocalGeometry(actuation.id(),observed.supportingSurface(),advice.clearance().knowledge().geometry(),FrontierV3PhysicalPathPolicy.MAX_PATH_NODES+2)) {
                FrontierV3NativePathPreparations.forget(body,FrontierV3NativePathPreparations.Purpose.SERVICE_PARKING_PROBE);
                search=new FrontierV3ClearanceProbe(actuation.id(),observed.supportingSurface(),advice.clearance().knowledge().geometry());SEARCHES.put(body,search);
            }
            search.nextTurn(level.getGameTime());
            boolean reachable=false;
            try {
                reachable=ServiceAreaDestinations.hasStandingClearance(station,ServiceDestinationClaims.excludedFor(state,lease.actorId()))
                        && FrontierV3SemanticMovement.targetIsNavigable(level,body,station)
                        && search.test(station,()->FrontierV3GoalNavigation.canReachForParking(level,body,FrontierV3GoalNavigation.Goal.station(station,
                            new FrontierV3NavigationScope.ObservedWorld(state.bootstrap().bounds())),actuation));
            } catch(FrontierV3ClearanceProbe.Pending pending) {
                var observer=new java.lang.ref.WeakReference<>(body);var owner=new java.lang.ref.WeakReference<>(runtime);var actor=lease.actorId();
                FrontierV3NativePathPreparations.whenReady(body,FrontierV3NativePathPreparations.Purpose.SERVICE_PARKING_PROBE,()->{
                    var current=observer.get();var targetRuntime=owner.get();
                    if(current!=null && targetRuntime!=null && current.level() instanceof ServerLevel currentLevel)
                        targetRuntime.decodedState().ifPresent(fresh->FrontierV3ActorProbeSchedule.wake(targetRuntime,fresh,actor,currentLevel.getGameTime()));
                });
                return true;
            }
            if(!reachable) {
                var rejected=new java.util.HashSet<>(preparation.rejected);rejected.add(station);
                if(rejected.size()>FrontierV3ClearanceProbe.MAX_RETAINED_REJECTIONS) {clear(body);return true;}
                PREPARATIONS.put(body,new Preparation(runtime,state,lease,actuation.id(),observed.supportingSurface(),java.util.Set.copyOf(rejected)));
                return true;
            }
            PREPARATIONS.remove(body);
            List<SurfaceAnchor> surfaces=List.of(station);
            target = new Target(lease.revision(), actuation.id(), surfaces);
            TARGETS.put(body, target);
        }
        MovementOrder order = new MovementOrder(lease.actorId(), lease.actorId(), 0, lease.revision(), target.surfaces(),
                TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.ANY_DECLARED_STATION);
        var result = FrontierV3GoalNavigation.pursue(level, body,
                FrontierV3GoalNavigation.Goal.routed(order, List.of(), state.bootstrap().bounds()), actuation);
        if (result.status() == FrontierV3GoalNavigation.Status.ARRIVED) {
            TARGETS.remove(body); SEARCHES.remove(body);
        } else if (FrontierV3GoalAlternatives.reconsider(result)) {
            var search = SEARCHES.get(body);
            if (search != null) target.surfaces().forEach(search::reject);
            TARGETS.remove(body);
        }
        return true;
    }
}
