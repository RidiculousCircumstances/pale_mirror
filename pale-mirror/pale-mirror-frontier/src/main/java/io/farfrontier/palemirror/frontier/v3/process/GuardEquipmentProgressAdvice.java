package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import java.util.*;

/** Finite equipment execution and terminal duty cleanup. Preparations
 * retain choices and local facts; every event/native request gets its current clock. */
final class GuardEquipmentProgressAdvice {
    private enum Kind { UNSUPPORTED, RETRY, CANCEL, END, RELEASE, APPROACH, EQUIPPED, COLD_ISSUED, COLD_RETURNED, NATIVE, RETURN_CLEARANCE, AMMUNITION_CANCEL, AMMUNITION_COLD }
    private record Control(ActorPreparationInputs actor,Optional<ExactItemStack> weapon,Optional<io.farfrontier.palemirror.frontier.v3.model.combat.RangedSupply> supply) {
        static Control capture(FrontierWorldState state,GuardDuty duty) {
            return new Control(ActorPreparationInputs.capture(state,duty.execution().actorId()),Optional.ofNullable(state.inventory().items().get(duty.weapon())),
                    Optional.ofNullable(state.combat().ranged().supplies().get(duty.id())));
        }
    }
    static Optional<ScheduledAdvisory<FrontierWorldState>> capture(FrontierWorldState snapshot,ScheduledAction action,SimInstant at) {
        var duty=snapshot.strategicPlans().guards().get(action.subject());
        if(duty==null)return Optional.empty();
        var kind=kind(snapshot,duty);if(kind==Kind.UNSUPPORTED)return Optional.empty();
        if(!action.equals(GuardContinuation.progress(duty.id(),action.dueAt().ticks())) || at.compareTo(action.dueAt())<0)
            throw new IllegalArgumentException("foreign or future guard equipment progress");
        return Optional.of(ScheduledAdvisory.owned(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT,duty.home()),
                ScheduledAdviceService.ORDINARY,GuardContinuation.urgency(snapshot,duty),()->{
            var captured=Control.capture(snapshot,duty);
            var clearance=clearance(snapshot,duty,kind,at.ticks());var bootstrap=snapshot.bootstrap();
            return new ScheduledAdvisory.Completion<FrontierWorldState>() {
                private String rejection="NONE";
                @Override public String rejectionReason(){return rejection;}
                private boolean current(FrontierWorldState state) {
                    return state.bootstrap()==bootstrap && duty.equals(state.strategicPlans().guards().get(duty.id()))
                            && captured.equals(Control.capture(state,duty)) && kind(state,duty)==kind
                            && clearance.filter(value->!value.current(state)).isEmpty();
                }
                @Override public Optional<ScheduledWait<FrontierWorldState>> hold(FrontierWorldState state,SimInstant now) {
                    if(kind!=Kind.RETRY || now.compareTo(at)<0 || !current(state))return Optional.empty();
                    var keys=Set.copyOf(List.of(duty.id(),duty.home(),duty.execution().actorId(),duty.source().containerId(),duty.weapon()));
                    return Optional.of(ScheduledWait.passive(ScheduledHold.untimed(action,keys,this::current)));
                }
                @Override public Optional<ScheduledPreparation> revalidate(FrontierWorldState state,SimInstant now) {
                    if(now.compareTo(at)<0 || !current(state)) {rejection="GUARD_EQUIPMENT_INPUTS";return Optional.empty();}
                    if(kind==Kind.RETRY){rejection="GUARD_EQUIPMENT_WAIT";return Optional.empty();}
                    rejection="NONE";
                    return Optional.of(new ScheduledPreparation.Ready(()->events(state,action,duty,kind,clearance,now.ticks())));
                }
            };
        }));
    }
    private static Kind kind(FrontierWorldState state,GuardDuty duty) {
        var actor=duty.execution().actorId();
        if(state.actorMovements().containsKey(actor) || state.combat().maneuverOpen(duty.id()) || state.combat().pending().containsKey(duty.id()))return Kind.UNSUPPORTED;
        if(state.combat().ranged().unsettled(duty.id()))return duty.phase()==GuardDuty.Phase.RESUPPLYING?Kind.RETRY:Kind.UNSUPPORTED;
        if(GuardAuthority.equipmentPending(state,duty))return Kind.RETRY;
        if(state.actorLocations().get(actor).condition().status()!=ActorLifeStatus.ALIVE)return Kind.END;
        if(!state.actorExecutions().actors().get(actor).current().equals(Optional.of(duty.execution())))return Kind.CANCEL;
        if(duty.phase()==GuardDuty.Phase.RESUPPLYING) {
            GuardAmmunition.require(state,duty);
            if(!GuardAmmunition.sourceAvailable(state,duty) || GuardStaffingRelease.requested(state,duty))return Kind.AMMUNITION_CANCEL;
            if(!duty.order().arrivedAt(state.actorLocations().get(actor).supportingSurface()))return Kind.APPROACH;
            return ActorExecutionCoordinator.coldAvailable(state,actor) && !ReferenceContainerCustody.hasLiveCustody(state,duty.source().containerId())
                    && ServiceAccessCoordinator.available(state,GuardAuthority.service(duty))?Kind.AMMUNITION_COLD:Kind.RETRY;
        }
        boolean carried=GuardEquipment.carried(state,duty),release=GuardStaffingRelease.requested(state,duty);
        if(!carried && duty.phase()!=GuardDuty.Phase.RETURNING && release)return Kind.RELEASE;
        // A live, retained on-duty appointment belongs to patrol or source
        // selection. EQUIPPED is only the confirmation of an equipment visit.
        if(duty.phase()==GuardDuty.Phase.ON_DUTY)return Kind.UNSUPPORTED;
        if(!carried && duty.phase()==GuardDuty.Phase.RETURNING)return Kind.RETURN_CLEARANCE;
        if(duty.phase()!=GuardDuty.Phase.RETURNING && GuardEquipment.held(state,duty) && !release)return Kind.EQUIPPED;
        if(carried && (duty.phase()!=GuardDuty.Phase.RETURNING || !WorkEquipmentStorage.available(state,state.inventory().items().get(duty.weapon()),duty.source()))
                || !carried && (duty.phase()!=GuardDuty.Phase.EQUIPPING || !GuardAuthority.sourceAvailable(state,duty)))return Kind.UNSUPPORTED;
        if(!duty.order().arrivedAt(state.actorLocations().get(actor).supportingSurface()))return Kind.APPROACH;
        if(!ServiceAccessCoordinator.available(state,GuardAuthority.service(duty)))return Kind.RETRY;
        if(!ActorExecutionCoordinator.coldAvailable(state,actor))return Kind.NATIVE;
        if(ReferenceContainerCustody.hasLiveCustody(state,duty.source().containerId()))return Kind.RETRY;
        return duty.phase()==GuardDuty.Phase.EQUIPPING?Kind.COLD_ISSUED:Kind.COLD_RETURNED;
    }
    private static Optional<ResourceAccessClearance.Prepared> clearance(FrontierWorldState snapshot,GuardDuty duty,Kind kind,long tick) {
        if(!(kind==Kind.RETURN_CLEARANCE || kind==Kind.EQUIPPED || kind==Kind.COLD_ISSUED)
                || ServiceBoundaryComposition.operational(snapshot,duty.source().containerId()).isEmpty())return Optional.empty();
        var after=snapshot;
        if(kind!=Kind.RETURN_CLEARANCE)after=GuardWorkProcess.reduce(snapshot,duty.id(),new GuardDutyEvent.Changed(duty.id(),duty.revision(),
                kind==Kind.EQUIPPED?GuardDutyEvent.Change.EQUIPPED:GuardDutyEvent.Change.COLD_ISSUED,Optional.empty()),tick);
        return Optional.of(ResourceAccessClearance.prepare(after,duty.source().containerId(),duty.execution()));
    }
    private static List<ProposedEvent> events(FrontierWorldState state,ScheduledAction action,GuardDuty duty,Kind kind,
            Optional<ResourceAccessClearance.Prepared> clearance,long tick) {
        var cancel=new ProposedEvent(duty.id(),new ScheduleEffect.Cancelled(action.id()));
        var retry=new ProposedEvent(duty.id(),new ScheduleEffect.Rescheduled(action.id(),GuardContinuation.progress(duty.id(),
                tick+state.bootstrap().ruleset().cadence().resourceHarvestRetryInterval())));
        var events=new ArrayList<ProposedEvent>();
        switch(kind) {
            case RETRY -> events.add(retry);
            case CANCEL -> events.add(cancel);
            case END,RELEASE -> {
                events.add(changed(duty,GuardDutyEvent.Change.ENDED));events.add(cancel);
                if(kind==Kind.RELEASE)events.add(ResidentActivityProcess.wakeAfterActivity(duty.execution().actorId(),tick));
            }
            case APPROACH -> {
                events.addAll(ActorMovementProcess.planStart(new ActorMovement(duty.order(),tick,new ActorMovementContext.GuardEquipment(duty.id(),duty.revision()),duty.execution())));
                events.add(cancel);
            }
            case EQUIPPED,COLD_ISSUED -> {
                events.add(changed(duty,kind==Kind.EQUIPPED?GuardDutyEvent.Change.EQUIPPED:GuardDutyEvent.Change.COLD_ISSUED));
                clearance.flatMap(value->value.movement(tick)).ifPresent(move->events.addAll(ActorMovementProcess.planStart(move)));
                events.add(cancel);events.add(GuardContinuation.wake(duty.id(),tick));
            }
            case COLD_RETURNED -> {events.add(changed(duty,GuardDutyEvent.Change.COLD_RETURNED));events.add(cancel);events.add(GuardContinuation.wake(duty.id(),tick));}
            case AMMUNITION_CANCEL,AMMUNITION_COLD -> {
                GuardAmmunitionEvent event=kind==Kind.AMMUNITION_CANCEL?new GuardAmmunitionEvent.Cancelled(duty.id(),duty.revision())
                        :new GuardAmmunitionEvent.Loaded(duty.id(),duty.revision(),Optional.empty(),List.of(),List.of());
                events.add(new ProposedEvent(duty.id(),event));events.add(cancel);events.add(GuardContinuation.wake(duty.id(),tick));
            }
            case NATIVE -> {
                var intent=duty.phase()==GuardDuty.Phase.EQUIPPING?GuardEquipmentStateSupport.issue(state,duty,tick):GuardEquipmentStateSupport.returned(state,duty,tick);
                events.add(new ProposedEvent(duty.home(),new PhysicalIntentPrepared(intent)));events.add(cancel);
            }
            case RETURN_CLEARANCE -> {
                var move=clearance.flatMap(value->value.movement(tick));
                if(move.isPresent()){events.addAll(ActorMovementProcess.planStart(move.orElseThrow()));events.add(retry);}
                else {events.add(changed(duty,GuardDutyEvent.Change.ENDED));events.add(cancel);events.add(ResidentActivityProcess.wakeAfterActivity(duty.execution().actorId(),tick));}
            }
            case UNSUPPORTED -> throw new IllegalStateException("unsupported equipment decision reached publication");
        }
        return List.copyOf(events);
    }
    private static ProposedEvent changed(GuardDuty duty,GuardDutyEvent.Change change) {
        return new ProposedEvent(duty.id(),new GuardDutyEvent.Changed(duty.id(),duty.revision(),change,Optional.empty()));
    }
    private GuardEquipmentProgressAdvice() { }
}
