package io.farfrontier.palemirror.frontier.v3.process;
import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import java.util.*;
/** Addressed safety continuation. No global population polling or native position writer. */
public final class EvasionProcess {
    public static final String REVIEW="frontier.evasion.review";
    public static ScheduledAction at(SubjectId actor,long tick){return new ScheduledAction(new ScheduleId("schedule:safety-"+actor.value().replace(':','-')),new SimInstant(tick),1,actor,REVIEW,1);}
    public static ProposedEvent wake(SubjectId actor,long tick){return new ProposedEvent(actor,new ScheduleEffect.ReconsiderationRequested(at(actor,tick+1)));}
    public static List<ProposedEvent> review(FrontierWorldState state,ScheduledAction action,long tick){
        var prefix=prefix(state,action,tick);
        if(prefix.request().isEmpty())return prefix.events();
        state=prefix.following();
        var actor=action.subject();var value=prefix.request().orElseThrow().episode();
        var origin=prefix.request().orElseThrow().origin();var rules=state.bootstrap().ruleset().evasion();
        var knowledge=KnownPedestrianRouteKnowledge.forPublicJourney(state,value.scope(),List.of()).forActor(state,actor);
        var safetyState=state;
        var candidates=PedestrianInteractionStations.within(knowledge.geometry(),origin,rules.searchRadius(),Set.of()).stream()
                .filter(knowledge::clearStation).filter(p->!FacilityPedestrianContacts.of(safetyState.bootstrap()).noParking().contains(p.support()) && ServiceBoundaryComposition.turnoverPoint(safetyState,p).isEmpty()).toList();
        var protection=GuardEquipment.in(state,value.scope()).stream().filter(g->io.farfrontier.palemirror.frontier.v3.model.security.SecurityDispatch.eligible(safetyState,g))
                .map(g->safetyState.actorLocations().get(g.execution().actorId()).supportingSurface()).toList();
        var ranked=EvasionDestinations.rank(origin,value.threatPosition(),candidates,protection,rules);int requests=0;
        for(var point:ranked){
            try{
                var route=knowledge.plannedBetween(origin,point);var threat=value.threatPosition();
                if(threat.isPresent() && route.stream().anyMatch(p->EvasionDestinations.distance(p,threat.orElseThrow())+1<EvasionDestinations.distance(origin,threat.orElseThrow())))continue;
            }
            catch(KnownPedestrianNavigation.RouteUnavailable waiting){if(waiting.status()!=PedestrianRouteResult.Status.NO_PATH && ++requests>=rules.routeRequests())break;continue;}
            return selected(prefix,action,tick,point);
        }
        return waitingForDestination(prefix,action,tick);
    }
    static List<ProposedEvent> waitingForDestination(ReviewPrefix prefix,ScheduledAction action,long tick) {
        if(prefix.request().isEmpty())throw new IllegalArgumentException("a retired safety purpose cannot await a destination");
        var events=new ArrayList<>(prefix.events());
        events.addAll(later(action,tick+prefix.following().bootstrap().ruleset().evasion().reviewTicks()));
        return List.copyOf(events);
    }
    /** Counterfactual owner checkpoint only. These events are never carried from
     * an old worker snapshot into a new canonical predecessor. */
    record ReviewPrefix(FrontierWorldState following,List<ProposedEvent> events,Optional<TargetRequest> request) {
        ReviewPrefix { events=List.copyOf(events);Objects.requireNonNull(request); }
    }
    record TargetRequest(Evasion episode,SurfaceAnchor origin) { }
    private static ReviewPrefix done(FrontierWorldState state,List<ProposedEvent> events) {
        return new ReviewPrefix(state,events,Optional.empty());
    }
    static ReviewPrefix prefix(FrontierWorldState state,ScheduledAction action,long tick) {
        var actor=action.subject();var value=state.combat().evasions().get(actor);var events=new ArrayList<ProposedEvent>();
        if(value==null)return done(state,List.of(new ProposedEvent(actor,new ScheduleEffect.Cancelled(action.id()))));
        var rules=state.bootstrap().ruleset().evasion();
        if(tick>=value.quietUntil() || state.actorLocations().get(actor).condition().status()!=ActorLifeStatus.ALIVE){
            if(value.execution().isPresent()){
                var checkpoint=ActorMovementProcess.ownerTransitionCheckpoint(state,value.execution().orElseThrow(),tick);
                if(checkpoint instanceof ActivityInterruptionPlanner.Waiting)return done(state,later(action,tick+rules.reviewTicks()));
                var ready=((ActivityInterruptionPlanner.Ready)checkpoint).validate(state,actor);events.addAll(ready.events());state=ready.following();
            }
            events.add(new ProposedEvent(actor,new EvasionEvent.Ended(actor,value.id(),value.revision())));
            events.add(new ProposedEvent(actor,new ScheduleEffect.Cancelled(action.id())));events.add(ResidentActivityProcess.wakeAfterActivity(actor,tick));return done(state,events);
        }
        if(value.execution().isEmpty()){
            // A requested purpose asks its family to yield; readiness alone does not release physical scene custody.
            if(ActorExecutionCoordinator.sceneOwns(state,actor))return done(state,later(action,tick+rules.reviewTicks()));
            var retained=state.actorExecutions().actors().get(actor);
            if(retained!=null && retained.current().isPresent()){
                var current=retained.current().orElseThrow();var checkpoint=ActorMovementProcess.ownerTransitionCheckpoint(state,current,tick);
                if(checkpoint instanceof ActivityInterruptionPlanner.Waiting)return done(state,later(action,tick+rules.reviewTicks()));
                var ready=((ActivityInterruptionPlanner.Ready)checkpoint).validate(state,actor);state=ready.following();events.addAll(ready.events());
                var owner=ActorExecutionComposition.CAPABILITIES.require(current.activityKind());
                if(owner.interruption()==ActorActivityCapability.Interruption.TERMINAL_ONLY || !owner.checkpoint(state,current).ready()
                        || ActorInventoryInteractionFences.pendingOwner(state,actor).isPresent() || retained.continuations().size()>=ActorExecution.MAX_CONTINUATIONS)
                    return done(state,later(action,tick+rules.reviewTicks()));
            }
            var execution=state.actorExecutions().next(actor,ActorActivityKind.SAFETY,value.id());var started=new EvasionEvent.Started(actor,value.id(),execution);
            state=EvasionTransitions.apply(state,actor,started,tick);events.add(new ProposedEvent(actor,started));value=state.combat().evasions().get(actor);
        }
        var movement=state.actorMovements().get(actor);
        // A physically held actor may have walked far beyond its last canonical
        // checkpoint. Its own dated harm/perception supplies the decision origin;
        // neither this choice nor a selected goal changes the authoritative body.
        var origin=ActorBodyAuthority.retainsPhysicalCustody(state,actor)?value.incidentPosition()
                :ActorMovementProcess.bodyAt(state,actor,tick).supportingSurface();
        if(movement!=null){
            // Keep a useful leg. Only new close danger at its retained destination warrants retargeting.
            var retainedStation=value.station().orElseThrow();
            if(value.threatPosition().filter(p->EvasionDestinations.distance(p,retainedStation)<rules.dangerRadius()).isEmpty()){
                events.addAll(later(action,tick+rules.reviewTicks()));return done(state,events);
            }
            var checkpoint=ActorMovementProcess.ownerTransitionCheckpoint(state,value.execution().orElseThrow(),tick);
            if(checkpoint instanceof ActivityInterruptionPlanner.Waiting){events.addAll(later(action,tick+rules.reviewTicks()));return done(state,events);}
            var ready=((ActivityInterruptionPlanner.Ready)checkpoint).validate(state,actor);state=ready.following();events.addAll(ready.events());
        }
        if(value.threatPosition().filter(p->EvasionDestinations.distance(origin,p)>=rules.safeRadius()).isPresent()){
            events.addAll(later(action,Math.min(value.quietUntil(),tick+rules.reviewTicks())));return done(state,events);
        }
        return new ReviewPrefix(state,events,Optional.of(new TargetRequest(value,origin)));
    }
    static List<ProposedEvent> selected(ReviewPrefix prefix,ScheduledAction action,long tick,SurfaceAnchor point) {
        var state=prefix.following();var value=prefix.request().orElseThrow().episode();var actor=action.subject();
        var events=new ArrayList<>(prefix.events());
        var selected=new EvasionEvent.Destination(value.execution().orElseThrow(),value.revision(),point);
        state=EvasionTransitions.apply(state,actor,selected,tick);events.add(new ProposedEvent(actor,selected));
        value=state.combat().evasions().get(actor);
        var movement=new ActorMovement(value.order(),tick,new ActorMovementContext.EvasionLeg(value.id(),value.revision()),value.execution().orElseThrow());
        events.addAll(ActorMovementProcess.planStart(movement));
        events.addAll(later(action,tick+state.bootstrap().ruleset().evasion().reviewTicks()));
        return List.copyOf(events);
    }
    private static List<ProposedEvent> later(ScheduledAction action,long tick){return List.of(new ProposedEvent(action.subject(),new ScheduleEffect.Rescheduled(action.id(),at(action.subject(),tick))));}
    private EvasionProcess(){}
}
