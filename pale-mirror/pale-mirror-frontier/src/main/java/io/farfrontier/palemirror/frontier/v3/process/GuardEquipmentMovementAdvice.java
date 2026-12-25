package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import java.util.*;

/** The movement owner already advances an equipment/clearance goal. Guard
 * bookkeeping neither replans that goal nor retains a body projection from preparation. */
final class GuardEquipmentMovementAdvice {
    private enum Kind { UNSUPPORTED, DELEGATED, WITHDRAWN, INTERRUPT }
    static Optional<ScheduledAdvisory<FrontierWorldState>> capture(FrontierWorldState snapshot,ScheduledAction action,SimInstant at) {
        var duty=snapshot.strategicPlans().guards().get(action.subject());if(duty==null)return Optional.empty();
        var movement=snapshot.actorMovements().get(duty.execution().actorId());if(movement==null)return Optional.empty();
        var kind=kind(snapshot,duty,movement);if(kind==Kind.UNSUPPORTED)return Optional.empty();
        if(!action.equals(GuardContinuation.progress(duty.id(),action.dueAt().ticks())) || at.compareTo(action.dueAt())<0 || at.ticks()<movement.issuedAtTick())
            throw new IllegalArgumentException("foreign or future delegated guard progress");
        var bootstrap=snapshot.bootstrap();
        return Optional.of(ScheduledAdvisory.owned(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT,duty.home()),
                ScheduledAdviceService.ORDINARY,GuardContinuation.urgency(snapshot,duty),()->new ScheduledAdvisory.Completion<FrontierWorldState>() {
                    private String rejection="NONE";
                    @Override public String rejectionReason(){return rejection;}
                    @Override public Optional<ScheduledPreparation> revalidate(FrontierWorldState state,SimInstant now) {
                        if(now.compareTo(at)<0 || state.bootstrap()!=bootstrap || !duty.equals(state.strategicPlans().guards().get(duty.id()))
                                || !movement.equals(state.actorMovements().get(duty.execution().actorId())) || kind(state,duty,movement)!=kind) {
                            rejection="GUARD_DELEGATION_INPUTS";return Optional.empty();
                        }
                        rejection="NONE";
                        return Optional.of(new ScheduledPreparation.Ready(()->{
                            var cancel=new ProposedEvent(duty.id(),new ScheduleEffect.Cancelled(action.id()));
                            if(kind==Kind.DELEGATED)return List.of(cancel);
                            if(kind==Kind.INTERRUPT) {
                                var checkpoint=ActorMovementInterruptionPlanner.ownerTransitionEvents(state,duty.execution(),now.ticks());
                                if(checkpoint.isEmpty())return List.of(new ProposedEvent(duty.id(),new ScheduleEffect.Rescheduled(action.id(),
                                        GuardContinuation.progress(duty.id(),now.ticks()+state.bootstrap().ruleset().cadence().resourceHarvestRetryInterval()))));
                                var events=new ArrayList<>(checkpoint.orElseThrow());events.add(cancel);events.add(GuardContinuation.wake(duty.id(),now.ticks()));
                                return List.copyOf(events);
                            }
                            // Retirement projects the exact retained movement against
                            // the CURRENT body/time. No old body or arrival is published.
                            return List.of(new ProposedEvent(duty.id(),new GuardDutyEvent.Changed(duty.id(),duty.revision(),GuardDutyEvent.Change.GOAL_WITHDRAWN,Optional.empty())),
                                    new ProposedEvent(duty.execution().actorId(),new ScheduleEffect.Cancelled(ActorMovementProcess.progress(movement,movement.issuedAtTick()+1).id())),
                                    cancel,GuardContinuation.wake(duty.id(),now.ticks()));
                        }));
                    }
                }));
    }
    private static Kind kind(FrontierWorldState state,GuardDuty duty,ActorMovement movement) {
        var actor=duty.execution().actorId();
        if(!movement.executionId().equals(duty.execution()) || state.actorLocations().get(actor).condition().status()!=ActorLifeStatus.ALIVE
                || !state.actorExecutions().actors().get(actor).current().equals(Optional.of(duty.execution()))
                || state.combat().maneuverOpen(duty.id()) || state.combat().pending().containsKey(duty.id())
                || state.combat().ranged().unsettled(duty.id()) || GuardAuthority.equipmentPending(state,duty))return Kind.UNSUPPORTED;
        if(movement.context() instanceof ActorMovementContext.GuardEquipment) {
            if(!GuardEquipment.carried(state,duty) && GuardStaffingRelease.requested(state,duty))return Kind.INTERRUPT;
            return GuardAuthority.goalAvailable(state,duty)?Kind.DELEGATED:Kind.WITHDRAWN;
        }
        return movement.context() instanceof ActorMovementContext.ResourceAccessExit?Kind.DELEGATED:Kind.UNSUPPORTED;
    }
    private GuardEquipmentMovementAdvice() { }
}
