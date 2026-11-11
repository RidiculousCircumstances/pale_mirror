package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import java.util.*;

/** Equipment source/receiver selection only. Native transfer and staffing still
 * have their own publication boundaries; no frozen successor is published. */
final class GuardEquipmentSelectionAdvice {
    private enum Branch { SOURCE, RETURN, NONE }
    private record Control(BodyPosition body,ActorLifeStatus life,ActorKind kind,
            io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile profile,
            ActorExecution execution,Optional<AmbientActorLease> ambient,Optional<FencedRecoveryBinding> physical,
            Optional<ExactItemStack> weapon) {
        static Control capture(FrontierWorldState state,GuardDuty duty) {
            var actor=duty.execution().actorId();var location=state.actorLocations().get(actor);
            return new Control(location.body(),location.condition().status(),location.kind(),location.navigationProfile(),
                    state.actorExecutions().actors().get(actor),Optional.ofNullable(state.ambientLeases().get(actor)),
                    Optional.ofNullable(state.fencedRecovery().current().get(ActorBodyId.recoveryBindingId(actor))),
                    Optional.ofNullable(state.inventory().items().get(duty.weapon())));
        }
    }
    static Optional<ScheduledAdvisory<FrontierWorldState>> capture(FrontierWorldState snapshot,ScheduledAction action,SimInstant at) {
        var duty=snapshot.strategicPlans().guards().get(action.subject());
        if(duty==null || !(duty.phase()==GuardDuty.Phase.EQUIPPING || duty.phase()==GuardDuty.Phase.RETURNING))return Optional.empty();
        var branch=branch(snapshot,duty);
        if(branch==Branch.NONE)return Optional.empty();
        if(!action.equals(GuardContinuation.progress(duty.id(),action.dueAt().ticks())) || at.compareTo(action.dueAt())<0)
            throw new IllegalArgumentException("foreign or future guard equipment selection");
        class Preparation {
            Control captured;
            WorkEquipmentSelection.Search source;
            WorkEquipmentStorage.Search destination;
            boolean advance() {
                if(captured==null) {
                    captured=Control.capture(snapshot,duty);
                    var actor=snapshot.actorLocations().get(duty.execution().actorId());
                    if(branch==Branch.SOURCE)source=WorkEquipmentSelection.search(snapshot,duty.home(),actor.supportingSurface(),
                            actor.navigationProfile(),GuardEquipment.requirements(duty.method()),unavailable(snapshot,duty));
                    else destination=WorkEquipmentStorage.search(snapshot,snapshot.inventory().items().get(duty.weapon()),actor.supportingSurface(),actor.navigationProfile());
                }
                return source!=null?source.advance(8):destination.advance(8);
            }
            boolean waiting(){return source!=null?source.waiting():destination.waiting();}
            Set<SubjectId> wakeKeys() {
                var keys=new HashSet<>(List.of(duty.id(),duty.home(),duty.execution().actorId(),duty.weapon(),duty.source().containerId()));
                keys.addAll(source!=null?source.wakeKeys():destination.wakeKeys());return Set.copyOf(keys);
            }
            Optional<GuardDutyEvent.Selection> choice() {
                return source!=null?source.selection().map(value->new GuardDutyEvent.Selection(value.item().id(),value.source()))
                        :destination.selection().map(endpoint->new GuardDutyEvent.Selection(duty.weapon(),endpoint));
            }
        }
        var calculation=new Preparation();
        return Optional.of(ScheduledAdvisory.sliced(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT,duty.home()),()->{
            if(!calculation.advance())return Optional.empty();
            boolean waiting=calculation.waiting();var wakeKeys=calculation.wakeKeys();var choice=calculation.choice();
            var sourceProof=calculation.source==null?null:calculation.source.proof();
            var current=proof(snapshot.bootstrap(),duty,branch,calculation.captured,sourceProof!=null
                    ?state->sourceProof.test(state,unavailable(state,duty)):calculation.destination.proof());
            long retry=snapshot.bootstrap().ruleset().cadence().resourceHarvestRetryInterval();
            return Optional.of(new ScheduledAdvisory.Completion<FrontierWorldState>() {
                private String rejection="NONE";
                @Override public String rejectionReason(){return rejection;}
                @Override public Optional<ScheduledWait<FrontierWorldState>> hold(FrontierWorldState state,SimInstant now) {
                    if(!waiting || now.compareTo(at)<0 || !current.test(state))return Optional.empty();
                    return Optional.of(ScheduledWait.passive(new ScheduledHold<>(action,wakeKeys,current)));
                }
                @Override public Optional<ScheduledPreparation> revalidate(FrontierWorldState state,SimInstant now) {
                    if(now.compareTo(at)<0 || !current.test(state)){rejection="GUARD_EQUIPMENT_INPUTS";return Optional.empty();}
                    if(waiting){rejection="GUARD_EQUIPMENT_ROUTE_WAIT";return Optional.empty();}
                    rejection="NONE";
                    return Optional.of(new ScheduledPreparation.Ready(()->events(action,duty,branch,choice,retry,now.ticks())));
                }
            });
        }));
    }
    private static java.util.function.Predicate<FrontierWorldState> proof(FrontierBootstrap bootstrap,GuardDuty duty,Branch branch,
            Control captured,java.util.function.Predicate<FrontierWorldState> choice) {
        return state->state.bootstrap()==bootstrap && duty.equals(state.strategicPlans().guards().get(duty.id()))
                && captured.equals(Control.capture(state,duty)) && branch(state,duty)==branch && choice.test(state);
    }
    private static List<ProposedEvent> events(ScheduledAction action,GuardDuty duty,Branch branch,
            Optional<GuardDutyEvent.Selection> selected,long retry,long tick) {
        if(selected.isEmpty())return List.of(new ProposedEvent(duty.id(),new ScheduleEffect.Rescheduled(action.id(),GuardContinuation.progress(duty.id(),tick+retry))));
        return List.of(new ProposedEvent(duty.id(),new GuardDutyEvent.Changed(duty.id(),duty.revision(),
                branch==Branch.SOURCE?GuardDutyEvent.Change.RESELECTED:GuardDutyEvent.Change.RETURN_SELECTED,selected)),GuardContinuation.wake(duty.id(),tick));
    }
    private static Set<SubjectId> unavailable(FrontierWorldState state,GuardDuty duty) {
        var result=new HashSet<>(WorkEquipmentClaimComposition.reserved(state));result.remove(duty.weapon());return result;
    }
    /** Exact prefix precedence from the equipment branch, including pending
     * native effects. In particular, a release cannot reselect an unheld sword. */
    private static Branch branch(FrontierWorldState state,GuardDuty duty) {
        var actor=duty.execution().actorId();var location=state.actorLocations().get(actor);
        if(state.combat().maneuverOpen(duty.id()) || state.combat().pending().containsKey(duty.id())
                || state.combat().ranged().unsettled(duty.id()) || GuardAuthority.equipmentPending(state,duty)
                || location.condition().status()!=ActorLifeStatus.ALIVE
                || !state.actorExecutions().actors().get(actor).current().equals(Optional.of(duty.execution()))
                || state.actorMovements().containsKey(actor))return Branch.NONE;
        boolean carried=GuardEquipment.carried(state,duty),release=GuardStaffingRelease.requested(state,duty);
        if(!carried && (duty.phase()==GuardDuty.Phase.RETURNING || release))return Branch.NONE;
        if(duty.phase()!=GuardDuty.Phase.RETURNING && GuardEquipment.held(state,duty) && !release)return Branch.NONE;
        if(carried && (duty.phase()!=GuardDuty.Phase.RETURNING
                || !WorkEquipmentStorage.available(state,state.inventory().items().get(duty.weapon()),duty.source())))return Branch.RETURN;
        return !carried && (duty.phase()!=GuardDuty.Phase.EQUIPPING || !GuardAuthority.sourceAvailable(state,duty))?Branch.SOURCE:Branch.NONE;
    }
    private GuardEquipmentSelectionAdvice() { }
}
