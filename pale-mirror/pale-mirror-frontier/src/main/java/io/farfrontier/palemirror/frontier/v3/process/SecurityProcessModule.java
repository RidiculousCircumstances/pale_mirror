package io.farfrontier.palemirror.frontier.v3.process;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.security.*;
import java.util.*;
/** Confirmed native perception/attack ingress; guard missions consume its current contacts. */
final class SecurityProcessModule implements FrontierWorldProcessModule {
    private static final Set<String> INGRESS=Set.of(SecurityEvent.Incident.TYPE,SecurityEvent.Seen.TYPE,SecurityEvent.ContactEnded.TYPE);
    static final Set<String> TYPES=java.util.stream.Stream.concat(INGRESS.stream(),java.util.stream.Stream.of(SecurityResponsesAllocated.TYPE)).collect(java.util.stream.Collectors.toUnmodifiableSet());
    static final DeterministicProcessDescriptor DESCRIPTOR=new DeterministicProcessDescriptor("security",INGRESS,Set.of(SecurityReview.KIND),TYPES,
            java.util.stream.Stream.concat(TYPES.stream(),java.util.stream.Stream.of(io.farfrontier.palemirror.frontier.v3.model.combat.EvasionEvent.Threatened.TYPE,"kernel.reconsideration_requested",
                    "frontier.actor_movement_interrupted","kernel.schedule_cancelled","kernel.schedule_rescheduled")).collect(java.util.stream.Collectors.toUnmodifiableSet()),TYPES);
    private static SubjectId subject(SecurityEvent event){return switch(event){
        case SecurityEvent.Incident v->v.home();case SecurityEvent.Seen v->v.contact().home();case SecurityEvent.ContactEnded v->v.home();};}
    public CommandPlan planCommand(FrontierWorldState state,FrontierCommand command){
        if(!(command.payload() instanceof SecurityEvent event))throw new IllegalArgumentException("undeclared security ingress");
        var events=new ArrayList<ProposedEvent>();var owner=subject(event);
        try { SecurityTransitions.apply(state,owner,event,command.submittedAt().ticks()); }
        catch(IllegalArgumentException invalid){return FrontierWorldCommandPlanner.rejected(invalid.getMessage());}
        events.add(new ProposedEvent(owner,event));
        if(event instanceof SecurityEvent.Incident incident){
            events.add(SecurityReview.wake(incident.home(),command.submittedAt().ticks()));
            var actor=incident.victim().actorId();
            boolean armedGuard=GuardEquipment.in(state,incident.home()).stream().anyMatch(g->g.execution().actorId().equals(actor) && SecurityDispatch.eligible(state,g));
            if(!armedGuard && state.actorLocations().get(actor).condition().status()==ActorLifeStatus.ALIVE){
                events.add(new ProposedEvent(actor,new EvasionEvent.Threatened(incident.home(),incident.victim(),incident.attacker(),new SurfaceAnchor(incident.victimPosition()),incident.visibleAttackerPosition().map(SurfaceAnchor::new))));
                events.add(EvasionProcess.wake(actor,command.submittedAt().ticks()));
            }
        }
        if(event instanceof SecurityEvent.Seen seen)events.add(SecurityReview.wake(seen.contact().home(),command.submittedAt().ticks()));
        if(event instanceof SecurityEvent.ContactEnded ended)events.add(SecurityReview.wake(ended.home(),command.submittedAt().ticks()));
        // A new hit also changes current threat knowledge. An unchanged response
        // allocation must not leave its existing guard asleep until another sensor pass.
        {
            var key=switch(event) {
                case SecurityEvent.Incident incident -> new SecurityState.ContactKey(incident.home(),incident.attacker());
                case SecurityEvent.Seen seen -> new SecurityState.ContactKey(seen.contact().home(),seen.contact().target());
                case SecurityEvent.ContactEnded ended -> new SecurityState.ContactKey(ended.home(),ended.target());
            };
            for(var response:state.security().responses().values())if(response.contact().equals(key))
                events.add(GuardContinuation.wake(response.duty(),command.submittedAt().ticks()));
        }
        return new CommandPlan.Accepted(List.copyOf(events));
    }
    static List<ProposedEvent> review(FrontierWorldState state,ScheduledAction action,long tick) {
        var allocation = SecurityAllocation.prepare(SecurityAllocation.inputs(state, action.subject(), tick), tick);
        return selectedReview(action, allocation, tick);
    }
    static List<ProposedEvent> selectedReview(ScheduledAction action, SecurityAllocation allocation, long tick) {
        var home = action.subject();
        if (!home.equals(allocation.inputs().home()) || !allocation.timeValid(tick))
            throw new IllegalArgumentException("foreign or expired security review");
        var assigned = allocation.responsesAt(tick);
        var previous = allocation.inputs().knowledge().responses();
        var events = new ArrayList<ProposedEvent>();
        if (!previous.equals(assigned) || allocation.expiredAt(tick))
            events.add(new ProposedEvent(home, new SecurityResponsesAllocated(home, allocation, tick)));
        var wake = new TreeSet<SubjectId>(); wake.addAll(previous.keySet()); wake.addAll(assigned.keySet());
        for (var id : wake) if (!Objects.equals(previous.get(id), assigned.get(id))) events.add(GuardContinuation.wake(id, tick));
        events.add(new ProposedEvent(home, allocation.activeAt(tick)
                ? new ScheduleEffect.Rescheduled(action.id(), SecurityReview.at(home, Math.addExact(tick, allocation.inputs().rules().contactRefreshTicks())))
                : new ScheduleEffect.Cancelled(action.id())));
        return List.copyOf(events);
    }
    public FrontierWorldState reduce(FrontierWorldState state,FrontierEvent event){
        if(event.payload() instanceof SecurityResponsesAllocated allocation)return allocation.apply(state,event.subject(),event.instant().ticks());
        return SecurityTransitions.apply(state,event.subject(),(SecurityEvent)event.payload(),event.instant().ticks());
    }
}
