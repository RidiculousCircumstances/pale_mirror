package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Disposable optional placement geometry. The shared body controller remains the only birth owner. */
final class FrontierV3AmbientPlacementPreparations {
    private static final int MAX_PENDING=32;
    private static final Map<FrontierV3ServerRuntime<?,?>,Map<SubjectId,Task>> TASKS=new IdentityHashMap<>();
    private static long sequence;
    private static final class Task {
        final FrontierWorldState snapshot;
        final AmbientActorLease lease;
        final PedestrianPreparationWaitIndex.Key key;
        AmbientPlacementPolicy.Preparation preparation;
        CompletableFuture<PedestrianRoutePlanning.Prepared<Optional<Map<SurfaceAnchor,Optional<PedestrianRouteReceipt>>>>> future;
        Map<SurfaceAnchor,Optional<PedestrianRouteReceipt>> result;
        boolean waiting;
        Task(FrontierWorldState state,AmbientActorLease lease) {
            snapshot=state;this.lease=lease;
            var actor=state.humanPopulation().resident(lease.actorId());
            key=new PedestrianPreparationWaitIndex.Key(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT,
                    actor==null?lease.actorId():actor.settlementId()),new CommandId("executor:placement-preparation-"+(++sequence)));
        }
    }
    static Optional<Map<SurfaceAnchor,Optional<PedestrianRouteReceipt>>> poll(
            FrontierV3ServerRuntime<FrontierWorldState,?> runtime,FrontierWorldState state,AmbientActorLease lease) {
        var tasks=TASKS.computeIfAbsent(runtime,ignored->new LinkedHashMap<>());
        tasks.entrySet().removeIf(entry->{
            if(entry.getValue().lease.equals(state.ambientLeases().get(entry.getKey())))return false;
            release(entry.getValue());return true;
        });
        var task=tasks.get(lease.actorId());
        if(task!=null && task.future!=null && !task.future.isDone())return Optional.empty();
        if(task!=null && task.preparation!=null && !task.preparation.current(state)) {
            release(task);tasks.remove(lease.actorId());task=null;
        }
        if(task==null) {
            if(tasks.size()>=MAX_PENDING)return Optional.empty();
            task=new Task(state,lease);tasks.put(lease.actorId(),task);
        }
        if(task.result!=null)return Optional.of(task.result);
        if(task.waiting) {
            if(!FrontierV3PedestrianPlanning.nativeReady(task.key))return Optional.empty();
            task.waiting=false;
        }
        if(task.future!=null) {
            var step=task.future.join();task.future=null;
            if(step.observation().result().isPresent()) {
                task.result=step.observation().result().orElseThrow();FrontierV3PedestrianPlanning.releaseNative(task.key);
                return Optional.of(task.result);
            }
            var current=task;
            step=step.readdress(prior->current.preparation.currentRequest(state,prior));
            task.waiting=true;
            FrontierV3PedestrianPlanning.awaitNative(task.key,step,runtime::signalCalculationReady);
            return Optional.empty();
        }
        var current=task;var view=PedestrianRoutePlanning.readView();var reads=FrontierV3PedestrianPlanning.nativeReads(task.key);
        runtime.prepareOwnerSlices(task.key.owner(),io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionUrgency.ORDINARY,()->{
            if(current.preparation==null)current.preparation=new AmbientPlacementPolicy.Preparation(current.snapshot,current.lease);
            var step=PedestrianRoutePlanning.prepare(view,reads,()->{
                try{return current.preparation.advance();}
                catch(KnownPedestrianNavigation.RouteUnavailable wait) {
                    if(wait.status()!=PedestrianRouteResult.Status.PLANNING && wait.status()!=PedestrianRouteResult.Status.UNKNOWN_GEOMETRY)throw wait;
                    return Optional.<Map<SurfaceAnchor,Optional<PedestrianRouteReceipt>>>empty();
                }
            });
            return step.observation().result().isPresent() || !step.observation().requests().isEmpty()?Optional.of(step):Optional.empty();
        }).ifPresent(future->current.future=future);
        return Optional.empty();
    }
    static FrontierV3BodyPlacement.Permission permission(FrontierWorldState state,AmbientActorLease lease,BodyPosition body,
            SurfaceAnchor surface,Map<SurfaceAnchor,Optional<PedestrianRouteReceipt>> proofs) {
        if(proofs==null)return permission(state,lease,body,surface);
        var proof=proofs.get(surface);
        if(proof==null)return FrontierV3BodyPlacement.Permission.exact(false);
        AmbientPlacementPolicy.requireSelected(state,lease,surface,proof);
        return proof.map(route->FrontierV3BodyPlacement.Permission.connected(route.route()))
                .orElseGet(()->FrontierV3BodyPlacement.Permission.exact(surface.equals(body.supportingSurface())));
    }
    static FrontierV3BodyPlacement.Permission permission(FrontierWorldState state, AmbientActorLease lease,
            BodyPosition canonicalBody, io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor surface) {
        if (lease == null || lease.status() != AmbientLeaseStatus.PREPARED || !canonicalBody.equals(lease.handoffBody()))
            return FrontierV3BodyPlacement.Permission.exact(surface.equals(canonicalBody.supportingSurface()));
        try {
            return AmbientPlacementPolicy.selectedRoute(state, lease, surface)
                    .map(route -> FrontierV3BodyPlacement.Permission.connected(route.route()))
                    .orElseGet(() -> FrontierV3BodyPlacement.Permission.exact(surface.equals(canonicalBody.supportingSurface())));
        } catch (io.farfrontier.palemirror.frontier.v3.model.navigation.KnownPedestrianNavigation.RouteUnavailable unavailable) {
            if (unavailable.status() == io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.NO_PATH)
                return FrontierV3BodyPlacement.Permission.exact(false);
            throw unavailable;
        }
    }
    static void forget(FrontierV3ServerRuntime<?,?> runtime){var tasks=TASKS.remove(runtime);if(tasks!=null)tasks.values().forEach(FrontierV3AmbientPlacementPreparations::release);}
    private static void release(Task task){if(task.future!=null)task.future.cancel(false);FrontierV3PedestrianPlanning.releaseNative(task.key);}
    private FrontierV3AmbientPlacementPreparations() { }
}
