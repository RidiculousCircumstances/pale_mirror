package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.model.combat.*;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import java.util.*;

/** Private CPU cursor for one maneuver intention. It owns no movement or publication. */
public final class CombatManeuverPreparation {
    public enum Disposition { PREPARED, BLOCKED, CHECKPOINT_WAIT }
    public record Result(Optional<CombatEvent.ManeuverPrepared> command, String reason, Disposition disposition) {
        public Result { Objects.requireNonNull(command); Objects.requireNonNull(reason); Objects.requireNonNull(disposition);
            if(command.isPresent() != (disposition==Disposition.PREPARED))throw new IllegalArgumentException("inconsistent maneuver preparation result"); }
    }
    public static final class Search {
        private FrontierWorldState state;
        private final CombatEvent.ManeuverRequested request;
        private CombatOrder order;
        private KnownPedestrianRouteKnowledge knowledge;
        private long tick;
        private List<MeleeManeuver.Kind> kinds = List.of();
        private PedestrianInteractionStations.Search scan;
        private List<SurfaceAnchor> candidates;
        private int kindIndex, candidateIndex;
        private Result completed;
        private final ActorMovement checkpointMovement;
        private final AmbientActorLease checkpointLease;
        private final boolean checkpointScene;
        private final long checkpointTick;
        public Search(FrontierWorldState snapshot, CombatEvent.ManeuverRequested request, long tick) {
            this(snapshot,request,tick,false);
        }
        public Search(FrontierWorldState snapshot,CombatEvent.ManeuverRequested request,long tick,boolean evasionPreview) {
            this.request=Objects.requireNonNull(request); this.tick=tick;
            var actor=request.observer().execution().actorId();
            checkpointMovement=snapshot.actorMovements().get(actor);checkpointLease=snapshot.ambientLeases().get(actor);
            checkpointScene=ActorExecutionCoordinator.sceneOwns(snapshot,actor);checkpointTick=tick;
            var ports=CombatComposition.CAPABILITIES;
            var original=CombatTransitions.requireOrder(snapshot,ports,request.observer(),tick);
            if(!original.target().equals(request.target()) || !original.engagement().contains(request.origin()))
                throw new IllegalArgumentException("maneuver preparation lost target or origin");
            var capability=ports.require(original.execution());
            var move=snapshot.actorMovements().get(original.execution().actorId());
            if(move!=null && !capability.permitsManeuverInterruption(snapshot,move,original)) {
                state=snapshot; order=original; completed=new Result(Optional.empty(),"MOVEMENT_OWNER",Disposition.BLOCKED); return;
            }
            var checkpoint=new ActorMovementInterruptionPlanner().assessForOwnerTransition(snapshot,original.execution(),tick);
            if(!(checkpoint instanceof ActivityInterruptionPlanner.Ready ready)) {
                state=snapshot; order=original; completed=new Result(Optional.empty(),"MOVEMENT_CHECKPOINT",Disposition.CHECKPOINT_WAIT); return;
            }
            state=ready.validate(snapshot,original.execution().actorId()).following();
            order=CombatTransitions.requireOrder(state,ports,request.observer(),tick).atActorObservation(request.origin());
            knowledge=capability.maneuverKnowledge(state,order.execution());
            var preferred=evasionPreview?MeleeDuelPolicy.lateral(state,order,request.facts(),tick,capability)
                    :MeleeManeuvers.preference(state,order,request.facts(),tick,capability);
            if(preferred.isEmpty()) { kinds=List.of(); completed=new Result(Optional.empty(),"NO_CURRENT_OPPORTUNITY",Disposition.BLOCKED); }
            else {
                var first=preferred.orElseThrow();
                kinds=first.lateral() && capability.maneuvers().contains(first.opposite()) ? List.of(first,first.opposite()) : List.of(first);
            }
        }
        /** The wait owns these exact checkpoint dependencies, not a global geometry revision. */
        public boolean checkpointCurrent(FrontierWorldState current,long atTick) {
            var actor=request.observer().execution().actorId();
            if(!actorGeometryCurrent(current) || !Objects.equals(checkpointMovement,current.actorMovements().get(actor))
                    || !Objects.equals(checkpointLease,current.ambientLeases().get(actor))
                    || checkpointScene!=ActorExecutionCoordinator.sceneOwns(current,actor))return false;
            return checkpointMovement==null || (checkpointTick<checkpointMovement.issuedAtTick())==(atTick<checkpointMovement.issuedAtTick())
                    && checkpointMovement.coldTravel().map(travel->(checkpointTick<travel.departedAtTick())==(atTick<travel.departedAtTick())).orElse(true);
        }
        /** Retain CPU/candidate progress across unrelated publications. Actual local changes restart the scan.
         * Query requests are still readdressed to current immutable geometry before owner acquisition. */
        public boolean geometryCurrent(FrontierWorldState current) {
            if(!actorGeometryCurrent(current))return false;
            if(KnownPedestrianRouteKnowledge.sameGeometryInputs(state,current))return true;
            if(knowledge==null || kinds.isEmpty())return false;
            var next=CombatComposition.CAPABILITIES.require(order.execution()).maneuverKnowledge(current,order.execution());
            var before=knowledge.geometry().regionalRevision();var after=next.geometry().regionalRevision();
            if(before.isEmpty() || after.isEmpty())return knowledge.geometry()==next.geometry();
            var regions=new HashSet<PedestrianGeometryRevision.Region>();
            int radius=state.bootstrap().ruleset().melee().maneuvers().distance(kinds.get(Math.min(kindIndex,kinds.size()-1)))*2+2;
            for(int x=Math.floorDiv(request.origin().x()-radius,16);x<=Math.floorDiv(request.origin().x()+radius,16);x++)
                for(int z=Math.floorDiv(request.origin().z()-radius,16);z<=Math.floorDiv(request.origin().z()+radius,16);z++)
                    regions.add(new PedestrianGeometryRevision.Region(x,z));
            return after.orElseThrow().matches(before.orElseThrow(),regions);
        }
        /** Called only on the owning CPU lane, between slices. */
        public void refresh(FrontierWorldState current,long tick) {
            if(!actorGeometryCurrent(current))throw new IllegalStateException("maneuver cursor has a different actor geometry scope");
            if(KnownPedestrianRouteKnowledge.sameGeometryInputs(state,current))return;
            if(!geometryCurrent(current))throw new IllegalStateException("maneuver cursor needs a new local geometry scan");
            knowledge=CombatComposition.CAPABILITIES.require(order.execution()).maneuverKnowledge(current,order.execution());
            state=current;this.tick=tick;
        }
        /** Terrain identity alone says nothing about this body's departure component. */
        private boolean actorGeometryCurrent(FrontierWorldState current) {
            var actor=request.observer().execution().actorId();
            var before=state.actorLocations().get(actor);var after=current.actorLocations().get(actor);
            return before!=null && after!=null && before.navigationProfile().equals(after.navigationProfile())
                    && before.departurePose().equals(after.departurePose());
        }
        public PedestrianRouteRequest currentRequest(FrontierWorldState current,PedestrianRouteRequest prior) {
            return CombatComposition.CAPABILITIES.require(order.execution()).maneuverKnowledge(current,order.execution())
                    .routeRequest(prior.start(),prior.target(),prior.extent());
        }
        /** Empty with route dependencies is an external wait; otherwise it is a CPU continuation. */
        public Optional<Result> advance(int workBudget) {
            if(workBudget<1)throw new IllegalArgumentException("empty maneuver CPU slice");
            if(completed!=null)return Optional.of(completed);
            var kind=kinds.get(kindIndex);
            if(kind==MeleeManeuver.Kind.BLOCK)
                return finish(new CombatEvent.ManeuverPrepared(request,kind,Optional.empty()));
            if(candidates==null) {
                if(scan==null)scan=new PedestrianInteractionStations.Search(knowledge.geometry(),request.origin(),
                        state.bootstrap().ruleset().melee().maneuvers().distance(kind)*2,Set.of());
                var surfaces=scan.advance(workBudget);
                if(surfaces.isEmpty())return Optional.empty();
                candidates=MeleeManeuvers.candidates(state,order,kind,surfaces.orElseThrow().stream().filter(knowledge::clearStation).toList(),
                        knowledge,tick,request.facts()).stations();
                return Optional.empty();
            }
            var slice=io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget.bounded(workBudget);
            while(candidateIndex<candidates.size() && slice.tryAcquire()) {
                var station=candidates.get(candidateIndex);
                try {
                    var route=knowledge.plannedPath(request.origin(),new MovementOrder(order.owner(),order.execution().actorId(),1,1,
                            List.of(station),TraversalCapability.PEDESTRIAN,MovementOrder.ArrivalPolicy.EXACT_STATION));
                    if(route.size()>=2 && route.size()<=state.bootstrap().ruleset().melee().maneuvers().distance(kind)+2)
                        return finish(new CombatEvent.ManeuverPrepared(request,kind,Optional.of(new PedestrianRouteReceipt(route))));
                    candidateIndex++;
                } catch(KnownPedestrianNavigation.RouteUnavailable unavailable) {
                    if(PedestrianRoutePlanning.awaitingDependency())return Optional.empty();
                    candidateIndex++;
                }
            }
            if(candidateIndex<candidates.size())return Optional.empty();
            if(++kindIndex<kinds.size()) { scan=null; candidates=null; candidateIndex=0; return Optional.empty(); }
            completed=new Result(Optional.empty(),"NO_SUPPORTED_MANEUVER_DESTINATION",Disposition.BLOCKED); return Optional.of(completed);
        }
        private Optional<Result> finish(CombatEvent.ManeuverPrepared command) {
            completed=new Result(Optional.of(command),"PREPARED",Disposition.PREPARED); return Optional.of(completed);
        }
    }
    private CombatManeuverPreparation() { }
}
