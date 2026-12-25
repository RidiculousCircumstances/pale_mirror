package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Source discovery precedes patrol, just as in the synchronous guard owner.
 * An empty source choice continues patrol; route waiting is not empty stock. */
final class GuardAmmunitionSelectionAdvice {
    static Optional<ScheduledAdvisory<FrontierWorldState>> capture(FrontierWorldState snapshot,ScheduledAction action,SimInstant at) {
        var duty=snapshot.strategicPlans().guards().get(action.subject());
        if(duty==null || !admitted(snapshot,duty))return Optional.empty();
        var owner=CombatComposition.CAPABILITIES.require(duty.execution()).executionOwner(snapshot,duty.execution());
        var urgency=GuardContinuation.urgency(snapshot,duty);
        class Preparation {
            GuardAmmunition.Search search;
            ScheduledAdvisory<FrontierWorldState> patrol;
        }
        var preparation=new Preparation();
        return Optional.of(ScheduledAdvisory.sliced(owner,ScheduledAdviceService.RESPONSIVE,urgency,()->{
            if(preparation.search==null)preparation.search=new GuardAmmunition.Search(snapshot,duty);
            if(!preparation.search.advance(8))return Optional.empty();
            var stock=preparation.search.proof();
            java.util.function.Predicate<FrontierWorldState> current=state->duty.equals(state.strategicPlans().guards().get(duty.id()))
                    && admitted(state,duty) && GuardContinuation.urgency(state,duty)==urgency && stock.test(state);
            var selected=preparation.search.selection();boolean waiting=preparation.search.waiting();
            if(!waiting && selected.isEmpty()) {
                if(preparation.patrol==null)preparation.patrol=GuardProgressAdvice.patrolAdvice(snapshot,action,at,duty,current);
                return preparation.patrol.advance();
            }
            var keys=new HashSet<>(preparation.search.wakeKeys());keys.add(duty.id());keys.add(duty.weapon());var wakeKeys=Set.copyOf(keys);
            return Optional.of(new ScheduledAdvisory.Completion<FrontierWorldState>() {
                @Override public Optional<ScheduledWait<FrontierWorldState>> hold(FrontierWorldState state,SimInstant now) {
                    return waiting && now.compareTo(at)>=0 && current.test(state)
                            ?Optional.of(ScheduledWait.passive(ScheduledHold.untimed(action,wakeKeys,current))):Optional.empty();
                }
                @Override public Optional<ScheduledPreparation> revalidate(FrontierWorldState state,SimInstant now) {
                    if(waiting || now.compareTo(at)<0 || !current.test(state))return Optional.empty();
                    return Optional.of(new ScheduledPreparation.Ready(()->List.of(new ProposedEvent(duty.id(),selected.orElseThrow()),GuardContinuation.wake(duty.id(),now.ticks()))));
                }
                @Override public String rejectionReason(){return waiting?"GUARD_AMMUNITION_ROUTE_WAIT":"GUARD_AMMUNITION_INPUTS";}
            });
        }));
    }
    private static boolean admitted(FrontierWorldState state,GuardDuty duty) {
        var actor=duty.execution().actorId();
        return !state.combat().maneuverOpen(duty.id()) && !state.combat().pending().containsKey(duty.id())
                && !GuardAuthority.equipmentPending(state,duty) && !state.actorMovements().containsKey(actor)
                && state.actorLocations().get(actor).condition().status()==ActorLifeStatus.ALIVE
                && state.actorExecutions().actors().get(actor).current().equals(Optional.of(duty.execution()))
                && GuardAmmunition.needsSupply(state,duty) && !GuardStaffingRelease.requested(state,duty);
    }
    private GuardAmmunitionSelectionAdvice() { }
}
