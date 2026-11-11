package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId;
import io.farfrontier.palemirror.frontier.v3.model.security.*;
import java.util.*;

/** A full roster or absent recruitment weapons have no worker-selection dependency. Actual appointments
 * still use the explicit exact path until common preference selection is ported. */
final class GuardReviewAdvice {
    private record Appointment(SubjectId duty,ActorExecutionId execution) { }
    private record Coverage(boolean fundedLimitReached,List<ProtectedTarget> obligations,Map<SubjectId,ActorLifeStatus> lives) {
        static Coverage capture(FrontierWorldState state,SubjectId home,List<Appointment> appointments) {
            var lives=new HashMap<SubjectId,ActorLifeStatus>();
            for(var appointment:appointments)lives.put(appointment.execution().actorId(),state.actorLocations().get(appointment.execution().actorId()).condition().status());
            boolean limit=lives.values().stream().filter(value->value==ActorLifeStatus.ALIVE).count()
                    >=GuardEquipment.staffingLimit(state.bootstrap().ruleset());
            return new Coverage(limit,limit?List.of():ProtectionObligations.read(state,home),Map.copyOf(lives));
        }
        boolean full(FrontierWorldState state,SubjectId home) {
            if(fundedLimitReached)return true;
            int required=SecurityCoverage.required(state.bootstrap().ruleset().security(),state.bootstrap().ruleset().resourceHarvestColdTravelTicksPerEdge(),
                    state.bootstrap().ruleset().labour().entries().containsKey(ResidentWorkKind.GUARD),
                    new SurfaceAnchor(FrontierWorldStateSupport.settlement(state.bootstrap(),home).anchor()),obligations.stream().map(ProtectedTarget::observationAnchor).toList());
            return lives.values().stream().filter(value->value==ActorLifeStatus.ALIVE).count()>=GuardEquipment.target(state.bootstrap().ruleset(),required);
        }
    }
    private record Inputs(List<Appointment> appointments,Set<SubjectId> approved,Optional<Coverage> coverage) {
        private static List<Appointment> appointments(FrontierWorldState state,SubjectId home) {
            return GuardEquipment.in(state,home).stream().map(duty->new Appointment(duty.id(),duty.execution())).toList();
        }
        static Inputs capture(FrontierWorldState state,SubjectId home) {
            var appointments=appointments(state,home);var approved=SettlementWorkPolicy.permissions(state,home).workers(ResidentWorkKind.GUARD);
            var assigned=appointments.stream().map(value->value.execution().actorId()).collect(java.util.stream.Collectors.toSet());
            // A retained guard role owns the worker even after death, until its
            // owner retires it. No activity/food/route inquiry can appoint them again.
            return new Inputs(appointments,approved,assigned.containsAll(approved)?Optional.empty():Optional.of(Coverage.capture(state,home,appointments)));
        }
        boolean full(FrontierWorldState state,SubjectId home){return coverage.isEmpty() || coverage.orElseThrow().full(state,home);}
        boolean rosterCurrent(FrontierWorldState state,SubjectId home) {
            return approved.equals(SettlementWorkPolicy.permissions(state,home).workers(ResidentWorkKind.GUARD))
                    && appointments.equals(appointments(state,home));
        }
        boolean current(FrontierWorldState state,SubjectId home) {
            return rosterCurrent(state,home)
                    && (coverage.isEmpty() || coverage.orElseThrow().equals(Coverage.capture(state,home,appointments)));
        }
    }
    static FrontierScheduledPlanner planner() {
        return new FrontierScheduledPlanner() {
            @Override public List<ProposedEvent> plan(FrontierWorldState state,ScheduledAction action) {
                throw new IllegalArgumentException("guard review needs its execution instant");
            }
            @Override public List<ProposedEvent> plan(FrontierWorldState state,ScheduledAction action,SimInstant at) {
                return GuardWorkProcess.review(state,action,at.ticks());
            }
            @Override public Optional<ScheduledAdvisory<FrontierWorldState>> advice(FrontierWorldState snapshot,ScheduledAction action,SimInstant at) {
                if(!action.equals(GuardContinuation.review(action.subject(),action.dueAt().ticks())) || at.compareTo(action.dueAt())<0)
                    throw new IllegalArgumentException("foreign or future guard review");
                FrontierWorldStateSupport.settlement(snapshot.bootstrap(),action.subject());
                return Optional.of(ScheduledAdvisory.owned(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT,action.subject()),()->{
                    var inputs=Inputs.capture(snapshot,action.subject());boolean full=inputs.full(snapshot,action.subject());
                    var absent=full?Optional.<WorkEquipmentSelection.StoredAbsence>empty()
                            :WorkEquipmentSelection.storedAbsence(snapshot,action.subject(),GuardEquipment.RECRUITMENT_REQUIREMENTS);
                    return (current,now)->{
                        if(current.bootstrap()!=snapshot.bootstrap() || now.compareTo(at)<0)return Optional.empty();
                        if(!full && absent.isEmpty())return Optional.of(()->()->GuardWorkProcess.review(current,action,now.ticks()));
                        if(full?!inputs.current(current,action.subject())
                                :!inputs.rosterCurrent(current,action.subject())
                                || !absent.orElseThrow().current(current,action.subject(),GuardEquipment.RECRUITMENT_REQUIREMENTS))return Optional.empty();
                        return Optional.of(new ScheduledPreparation.Ready(()->{
                            var events=new ArrayList<ProposedEvent>();
                            for(var appointment:inputs.appointments())events.add(GuardContinuation.wake(appointment.duty(),now.ticks()));
                            events.add(GuardWorkProcess.nextReview(current,action,now.ticks()));return List.copyOf(events);
                        }));
                    };
                }));
            }
        };
    }
    private GuardReviewAdvice() { }
}
