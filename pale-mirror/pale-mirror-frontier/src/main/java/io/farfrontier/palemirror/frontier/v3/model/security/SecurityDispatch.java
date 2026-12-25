package io.farfrontier.palemirror.frontier.v3.model.security;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Combines individual local defence with settlement reinforcement. Never routes or acquires a body. */
public final class SecurityDispatch {
    public static boolean eligible(FrontierWorldState state, GuardDuty duty) {
        var actor=state.actorLocations().get(duty.execution().actorId());
        var execution=state.actorExecutions().actors().get(duty.execution().actorId());
        return duty.phase()==GuardDuty.Phase.ON_DUTY && GuardEquipment.held(state,duty)
                && actor!=null && actor.condition().status()==ActorLifeStatus.ALIVE
                && execution!=null && execution.current().equals(Optional.of(duty.execution()))
                && !GuardStaffingRelease.requested(state,duty);
    }
    public record Candidate(SubjectId duty,SurfaceAnchor position,Optional<CombatTarget> missionTarget,
                            Optional<CombatEnvelope> localReaction, Optional<SecurityState.Response> awaitingMission) {
        /** Existing mission-driven callers have no independent pending-assignment grant. */
        public Candidate(SubjectId duty, SurfaceAnchor position, Optional<CombatTarget> missionTarget, Optional<CombatEnvelope> localReaction) {
            this(duty, position, missionTarget, localReaction, Optional.empty());
        }
        public Candidate {
            Objects.requireNonNull(duty);Objects.requireNonNull(position);Objects.requireNonNull(missionTarget);Objects.requireNonNull(localReaction);Objects.requireNonNull(awaitingMission);
            if(awaitingMission.filter(response -> !response.duty().equals(duty) || missionTarget.equals(Optional.of(response.contact().target()))).isPresent())
                throw new IllegalArgumentException("pending response requires its exact role before a first mission");
            if(localReaction.filter(e -> !e.kind().local()).isPresent())throw new IllegalArgumentException("local nomination is a reinforcement");
        }
    }
    /** Policy-authorized distant targets, supplied separately from individual local knowledge. */
    public record Reinforcement(SurfaceAnchor anchor,Set<CombatTarget> targets) {
        public Reinforcement {Objects.requireNonNull(anchor);targets=Set.copyOf(targets);}
    }
    public static int budget(SecurityRules rules,int available) {
        return available==0?0:Math.max(1,available*rules.responsePercent()/100);
    }
    /** Pure quota calculation shared by dispatch and its explanation; contacts are already authorized by the caller. */
    public static int budget(SecurityRules rules,List<SurfaceAnchor> positions,List<SecurityState.Contact> contacts,
            Collection<SecurityState.Response> locals,SurfaceAnchor home,long tick){
        int limit=budget(rules,Math.max(0,positions.size()-locals.size()));
        for(var contact:contacts){
            if(!contact.current(tick,rules.contactLifetime()))continue;
            var point=new SurfaceAnchor(contact.position());
            boolean atHome=SecurityCoverage.distance(home,point)<=rules.observationRadius();
            long nearby=positions.stream().filter(p->SecurityCoverage.distance(p,point)<=rules.observationRadius()
                    || atHome && SecurityCoverage.distance(p,home)<=rules.pursuitMargin()).count();
            long assigned=locals.stream().filter(r->r.contact().target().equals(contact.target())).count();
            limit=Math.max(limit,(int)Math.max(0,Math.min(nearby,rules.respondersPerThreat())-assigned));
        }
        return limit;
    }
    public static Map<SubjectId,SecurityState.Response> plan(FrontierWorldState state,SubjectId home,long tick) {
        return SecurityAllocation.prepare(SecurityAllocation.inputs(state, home, tick), tick).responsesAt(tick);
    }
    public static Map<SubjectId,SecurityState.Response> select(SecurityRules rules,SubjectId home,long tick,
            List<SecurityState.Contact> observations,List<Candidate> guards,Reinforcement reinforcement,
            Map<SubjectId,SecurityState.Response> previous) {
        var selection=new SecurityDispatchSelection(rules,home,tick,observations,guards,reinforcement,previous);
        return selection.advance(io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget.inline()).orElseThrow();
    }
    private SecurityDispatch() { }
}
