package io.farfrontier.palemirror.frontier.v3.process;
import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import java.util.*;
/** Common bounded maneuver lifecycle. No appointment, attack effect or native motion writer. */
public final class CombatManeuverProcess {
    /** Read-only preview; physical unused-operation cancellation remains the adapter's separate authority. */
    public static MeleeManeuverPlanning.Assessment evasion(FrontierWorldState state,CombatEvent.ManeuverRequested request,long tick){
        var ports=CombatComposition.CAPABILITIES;var order=CombatTransitions.requireOrder(state,ports,request.observer(),tick);
        var capability=ports.require(order.execution());
        if(!order.target().equals(request.target()) || !state.bootstrap().bounds().contains(request.origin().support())
                || !order.engagement().contains(request.origin()))return refused("evasion lost its current target or origin");
        var kind=MeleeDuelPolicy.lateral(state,order,request.facts(),tick,capability);
        if(kind.isEmpty())return refused("no current evasive opportunity");
        var movement=state.actorMovements().get(order.execution().actorId());
        if(movement!=null && !capability.permitsManeuverInterruption(state,movement,order))return refused("evasion cannot replace this movement purpose");
        var assessment=new ActorMovementInterruptionPlanner().assessForOwnerTransition(state,order.execution(),tick);
        if(assessment instanceof ActivityInterruptionPlanner.Waiting)return refused("evasion awaits exact movement checkpoint");
        var following=((ActivityInterruptionPlanner.Ready)assessment).validate(state,order.execution().actorId()).following();
        order=CombatTransitions.requireOrder(following,ports,request.observer(),tick).atActorObservation(request.origin());
        return MeleeManeuverPlanning.assess(following,order,kind.orElseThrow(),request.facts(),tick);
    }
    private static MeleeManeuverPlanning.Assessment refused(String reason){return new MeleeManeuverPlanning.Assessment(Optional.empty(),reason);}
    static CommandPlan request(FrontierWorldState state,CombatEvent.ManeuverRequested request,long tick){
        var ports=CombatComposition.CAPABILITIES;var order=CombatTransitions.requireOrder(state,ports,request.observer(),tick);
        if(!order.target().equals(request.target()))return FrontierWorldCommandPlanner.rejected("maneuver target changed");
        if(!state.bootstrap().bounds().contains(request.origin().support()) || !order.engagement().contains(request.origin()))
            return FrontierWorldCommandPlanner.rejected("observed maneuver origin is outside the permitted engagement");
        var capability=ports.require(order.execution());
        var kind=MeleeManeuvers.preference(state,order,request.facts(),tick,capability);
        if(kind.isEmpty())return FrontierWorldCommandPlanner.rejected("no current maneuver opportunity");
        var currentMove=state.actorMovements().get(order.execution().actorId());
        if(currentMove!=null && !capability.permitsManeuverInterruption(state,currentMove,order))return FrontierWorldCommandPlanner.rejected("maneuver cannot replace another movement purpose");
        var assessment=new ActorMovementInterruptionPlanner().assessForOwnerTransition(state,order.execution(),tick);
        if(assessment instanceof ActivityInterruptionPlanner.Waiting)return FrontierWorldCommandPlanner.rejected("maneuver awaits exact movement checkpoint");
        var ready=((ActivityInterruptionPlanner.Ready)assessment).validate(state,order.execution().actorId());var following=ready.following();
        order=CombatTransitions.requireOrder(following,ports,request.observer(),tick).atActorObservation(request.origin());
        MeleeManeuverPlanning.Assessment destination;
        try{destination=MeleeManeuverPlanning.assess(following,order,kind.orElseThrow(),request.facts(),tick);}
        catch(KnownPedestrianNavigation.RouteUnavailable pending){return FrontierWorldCommandPlanner.rejected("maneuver route "+pending.status());}
        if(destination.candidate().isEmpty())return FrontierWorldCommandPlanner.rejected("no safe bounded maneuver destination: "+destination.detail());
        var candidate=destination.candidate().orElseThrow();
        var selected=new CombatEvent.ManeuverSelected(MeleeManeuvers.selected(following,order,request.observer(),candidate.kind(),candidate.station(),tick));
        CombatTransitions.apply(following,order.owner(),selected,tick,ports);
        var events=new ArrayList<>(ready.events());events.add(new ProposedEvent(order.owner(),selected));events.addAll(capability.wake(following,order.execution(),tick));
        return new CommandPlan.Accepted(List.copyOf(events));
    }
    /** Main-thread admission checks one bounded prepared path; it never enumerates destinations. */
    static CommandPlan prepared(FrontierWorldState state,CombatEvent.ManeuverPrepared prepared,long tick){
        var request=prepared.request();var ports=CombatComposition.CAPABILITIES;
        var order=CombatTransitions.requireOrder(state,ports,request.observer(),tick);
        if(!order.target().equals(request.target()) || !state.bootstrap().bounds().contains(request.origin().support())
                || !order.engagement().contains(request.origin()))return FrontierWorldCommandPlanner.rejected("prepared maneuver target or origin changed");
        var cap=ports.require(order.execution());var move=state.actorMovements().get(order.execution().actorId());
        if(move!=null && !cap.permitsManeuverInterruption(state,move,order))return FrontierWorldCommandPlanner.rejected("prepared maneuver cannot interrupt current activity");
        var checkpoint=new ActorMovementInterruptionPlanner().assessForOwnerTransition(state,order.execution(),tick);
        if(!(checkpoint instanceof ActivityInterruptionPlanner.Ready ready))return FrontierWorldCommandPlanner.rejected("prepared maneuver awaits owned checkpoint");
        var following=ready.validate(state,order.execution().actorId()).following();
        order=CombatTransitions.requireOrder(following,ports,request.observer(),tick).atActorObservation(request.origin());
        var preferred=MeleeManeuvers.preference(following,order,request.facts(),tick,cap);
        if(preferred.isEmpty() || prepared.kind()!=preferred.orElseThrow()
                && !(prepared.kind().lateral() && preferred.orElseThrow().lateral() && prepared.kind()==preferred.orElseThrow().opposite()))
            return FrontierWorldCommandPlanner.rejected("prepared maneuver tactic changed");
        if(prepared.kind()!=MeleeManeuver.Kind.BLOCK){
            var route=prepared.route().orElseThrow().route();
            if(route.size()>following.bootstrap().ruleset().melee().maneuvers().distance(prepared.kind())+2)
                return FrontierWorldCommandPlanner.rejected("prepared maneuver exceeds bounded detour");
            var knowledge=cap.maneuverKnowledge(following,order.execution());
            if(!knowledge.supportsPath(PedestrianPathProof.from(route))
                    || !MeleeManeuvers.candidates(following,order,prepared.kind(),List.of(prepared.station()),knowledge,tick,request.facts()).stations().contains(prepared.station()))
                return FrontierWorldCommandPlanner.rejected("prepared maneuver geometry or spatial permission changed");
        }
        var selected=new CombatEvent.ManeuverSelected(MeleeManeuvers.selected(following,order,request.observer(),prepared.kind(),prepared.station(),tick));
        CombatTransitions.apply(following,order.owner(),selected,tick,ports);
        var events=new ArrayList<>(ready.events());events.add(new ProposedEvent(order.owner(),selected));events.addAll(cap.wake(following,order.execution(),tick));
        return new CommandPlan.Accepted(List.copyOf(events));
    }
    /** Contact interrupts the same movement owner before closing its approach and preparing the weapon.
     * No arrival is fabricated, and no uncheckpointed movement/attack overlap may enter replay. */
    static CommandPlan contactStrike(FrontierWorldState state,CombatEvent.Prepared prepared,long tick){
        var strike=prepared.strike();var ports=CombatComposition.CAPABILITIES;
        var order=CombatTransitions.requireOrder(state,ports,strike.attacker(),tick);
        var rules=state.bootstrap().ruleset().melee();var maneuver=state.combat().maneuvers().get(order.owner());
        if(!CombatEngagementPlanner.contactHandoff(state.combat(),order,strike.attacker(),strike.attack(),tick,rules))
            return FrontierWorldCommandPlanner.rejected("strike cannot replace this maneuver");
        var movement=state.actorMovements().get(order.execution().actorId());
        if(movement!=null && (!movement.executionId().equals(order.execution()) || !movement.order().equals(maneuver.order())
                || !(movement.context() instanceof ActorMovementContext.CombatManeuverLeg leg)
                || !leg.owner().equals(order.owner()) || leg.attemptOrdinal()!=maneuver.attemptOrdinal()))
            return FrontierWorldCommandPlanner.rejected("contact strike lost its exact approach movement");
        var assessment=new ActorMovementInterruptionPlanner().assessForOwnerTransition(state,order.execution(),tick);
        if(assessment instanceof ActivityInterruptionPlanner.Waiting)
            return FrontierWorldCommandPlanner.rejected("contact strike awaits exact movement checkpoint");
        var ready=((ActivityInterruptionPlanner.Ready)assessment).validate(state,order.execution().actorId());
        var closed=new CombatEvent.ManeuverClosed(order.owner(),maneuver.attemptOrdinal());
        var following=CombatTransitions.apply(ready.following(),order.owner(),closed,tick,ports);
        CombatTransitions.apply(following,order.owner(),prepared,tick,ports);
        var events=new ArrayList<>(ready.events());events.add(new ProposedEvent(order.owner(),closed));
        events.add(new ProposedEvent(order.owner(),prepared));events.addAll(ports.require(order.execution()).wake(following,order.execution(),tick));
        return new CommandPlan.Accepted(List.copyOf(events));
    }
    public static List<ProposedEvent> progress(FrontierWorldState state,ScheduledAction action,ActorExecutionId execution,long tick){
        var m=requireManeuver(state,execution);
        return progressChoice(state,m,execution,tick).events(state,action,m,execution,tick);
    }
    /** The family supplies the complete owner and continuation proof. Mechanics
     * retain a finite choice, never a world successor or a past body checkpoint. */
    static ScheduledAdvisory<FrontierWorldState> advice(ScheduledExecutionOwner owner,ScheduledAdviceService service,ScheduledExecutionUrgency urgency,
            FrontierWorldState snapshot,ScheduledAction action,ActorExecutionId execution,SimInstant at,
            java.util.function.Predicate<FrontierWorldState> retainsContinuation) {
        var maneuver=requireManeuver(snapshot,execution);var bootstrap=snapshot.bootstrap();
        if(at.compareTo(action.dueAt())<0 || !retainsContinuation.test(snapshot))throw new IllegalArgumentException("foreign or future maneuver preparation");
        return ScheduledAdvisory.owned(owner,service,urgency,()->{
            var chosen=progressChoice(snapshot,maneuver,execution,at.ticks());
            return new ScheduledAdvisory.Completion<FrontierWorldState>() {
                private String rejection="NONE";
                @Override public String rejectionReason(){return rejection;}
                @Override public Optional<ScheduledPreparation> revalidate(FrontierWorldState state,SimInstant now) {
                    if(now.compareTo(at)<0 || state.bootstrap()!=bootstrap || !retainsContinuation.test(state)
                            || !maneuver.equals(state.combat().maneuvers().get(execution.activityOwnerId()))) {
                        rejection="MANEUVER_CONTINUATION";return Optional.empty();
                    }
                    if(!chosen.equals(progressChoice(state,maneuver,execution,now.ticks()))) {
                        rejection="MANEUVER_PROGRESS";return Optional.empty();
                    }
                    rejection="NONE";
                    return Optional.of(new ScheduledPreparation.Ready(()->chosen.events(state,action,maneuver,execution,now.ticks())));
                }
            };
        });
    }
    private static MeleeManeuver requireManeuver(FrontierWorldState state,ActorExecutionId execution) {
        var m=state.combat().maneuvers().get(execution.activityOwnerId());
        if(m==null || !m.actor().execution().equals(execution))throw new IllegalArgumentException("foreign maneuver continuation");
        return m;
    }
    private enum ProgressKind { RECOVER, CLOSE, WAIT_CHECKPOINT, START, WAIT }
    private record ProgressChoice(ProgressKind kind,Optional<ActorMovement> movement) {
        List<ProposedEvent> events(FrontierWorldState state,ScheduledAction action,MeleeManeuver m,ActorExecutionId execution,long tick) {
            var rules=state.bootstrap().ruleset().melee().maneuvers();
            return switch(kind) {
                case RECOVER -> later(action,Math.max(tick+1,m.closedAt()+rules.recovery(m.kind())));
                case WAIT_CHECKPOINT -> later(action,tick+state.bootstrap().ruleset().melee().sensingInterval());
                case CLOSE -> {
                    var events=new ArrayList<ProposedEvent>();
                    if(movement.isPresent())events.addAll(ActorMovementInterruptionPlanner.ownerTransitionEvents(state,execution,tick).orElseThrow());
                    events.add(new ProposedEvent(m.owner(),new CombatEvent.ManeuverClosed(m.owner(),m.attemptOrdinal())));
                    events.addAll(later(action,tick+rules.recovery(m.kind())));yield List.copyOf(events);
                }
                case START -> {
                    var move=new ActorMovement(m.order(),tick,new ActorMovementContext.CombatManeuverLeg(m.owner(),m.attemptOrdinal()),execution);
                    var events=new ArrayList<>(ActorMovementProcess.planStart(move));
                    events.addAll(later(action,m.launchedAt()+rules.travelTicks(m.kind())));yield List.copyOf(events);
                }
                case WAIT -> later(action,m.launchedAt()==0?m.selectedAt()+80:m.launchedAt()+rules.travelTicks(m.kind()));
            };
        }
    }
    private static ProgressChoice progressChoice(FrontierWorldState state,MeleeManeuver m,ActorExecutionId execution,long tick) {
        var rules=state.bootstrap().ruleset().melee().maneuvers();
        var movement=Optional.ofNullable(state.actorMovements().get(execution.actorId()));
        if(!m.open())return new ProgressChoice(ProgressKind.RECOVER,movement);
        boolean permitted=state.actorLocations().get(execution.actorId()).condition().status()==ActorLifeStatus.ALIVE
            && state.actorExecutions().actors().get(execution.actorId()).current().equals(Optional.of(execution))
            && CombatComposition.CAPABILITIES.current(state,execution,tick)
                .filter(order->m.matches(order) && MeleeManeuvers.useful(state,order,m.kind(),m.station())).isPresent()
            && ActorBodyAuthority.retainsPhysicalCustody(state,execution.actorId()) && ActorBodyAuthority.current(state,execution.actorId()).equals(m.actor().body());
        boolean expired=tick>=(m.launchedAt()==0?m.selectedAt()+80:m.launchedAt()+rules.travelTicks(m.kind()));
        if(!permitted || expired || m.kind()!=MeleeManeuver.Kind.BLOCK && m.launchedAt()>0 && m.order().arrivedAt(state.actorLocations().get(execution.actorId()).supportingSurface())){
            if(movement.isPresent()){
                if(!(movement.orElseThrow().context() instanceof ActorMovementContext.CombatManeuverLeg leg) || leg.attemptOrdinal()!=m.attemptOrdinal())
                    throw new IllegalArgumentException("maneuver lost exclusive route");
                if(!ActorMovementInterruptionPlanner.ownerTransitionReady(state,execution,tick))return new ProgressChoice(ProgressKind.WAIT_CHECKPOINT,movement);
            }
            return new ProgressChoice(ProgressKind.CLOSE,movement);
        }
        return new ProgressChoice(m.kind()!=MeleeManeuver.Kind.BLOCK && m.launchedAt()>0 && movement.isEmpty()?ProgressKind.START:ProgressKind.WAIT,movement);
    }
    private static List<ProposedEvent> later(ScheduledAction action,long tick){return List.of(new ProposedEvent(action.subject(),new ScheduleEffect.Rescheduled(action.id(),
        new ScheduledAction(action.id(),new SimInstant(tick),action.priority(),action.subject(),action.kind(),action.weight()))));}
    private CombatManeuverProcess(){}
}
