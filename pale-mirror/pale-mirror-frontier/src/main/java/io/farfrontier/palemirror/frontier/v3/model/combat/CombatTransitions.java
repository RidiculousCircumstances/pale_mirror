package io.farfrontier.palemirror.frontier.v3.model.combat;
import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId;
import java.util.*;
public final class CombatTransitions {
    public static CombatOrder requireOrder(FrontierWorldState state,CombatCapabilities capabilities,ActorActuationId actor,long tick){
        ActorBodyAuthority.requireActuation(state,actor);state.actorExecutions().requireCurrent(actor.execution());
        var order=capabilities.current(state,actor.execution(),tick).orElseThrow(()->new IllegalArgumentException("no current combat permission"));
        if(!order.current(tick))throw new IllegalArgumentException("expired combat permission");requireEquipped(state,order);return order;
    }
    public static FrontierWorldState apply(FrontierWorldState state,SubjectId subject,CombatEvent event,long tick,CombatCapabilities capabilities){
        var combat=state.combat();var inventory=state.inventory();var update=FrontierWorldStateUpdate.begin();
        var execution=switch(event){
            case CombatEvent.Prepared v->v.strike().attacker().execution();
            case CombatEvent.Completed v->state.combat().pending().get(v.owner()).attacker().execution();
            case CombatEvent.ManeuverRequested v->v.observer().execution();
            case CombatEvent.ManeuverPrepared v->v.request().observer().execution();
            case CombatEvent.ManeuverSelected v->v.maneuver().actor().execution();
            case CombatEvent.ManeuverLaunched v->v.observer().execution();
            case CombatEvent.ManeuverClosed v->state.combat().maneuvers().get(v.owner()).actor().execution();
            case CombatEvent.StanceObserved v->v.stance().observer().execution();
            case CombatEvent.PositionPlanned v->v.execution();
            case CombatEvent.WeaponDefined v->v.execution();
            case CombatEvent.WeaponObserved v->v.observer().execution();
            case CombatEvent.PositionBlocked v->v.observer().execution();
        };
        if(execution.equals(state.actorExecutions().current(execution.activityKind()).get(execution.actorId()))
                && combat.armaments().containsKey(execution.activityOwnerId())){
            var current=capabilities.current(state,execution,tick).filter(value->value.current(tick));
            if(current.isPresent())combat=combat.recalled(current.orElseThrow(),capabilities.require(execution).harmedAt(state,current.orElseThrow()),
                    tick,state.bootstrap().ruleset().melee().maneuvers().duel());
        }
        if(event instanceof CombatEvent.ManeuverSelected selected){
            var m=selected.maneuver();var order=requireOrder(state,capabilities,m.actor(),tick).atActorObservation(m.origin());var prior=combat.maneuvers().get(subject);
            if(!subject.equals(m.owner()) || !m.matches(order) || !state.bootstrap().bounds().contains(m.origin().support()) || !order.engagement().contains(m.origin()) || !order.engagement().contains(m.station())
                    || !m.equals(MeleeManeuvers.selected(state,order,m.actor(),m.kind(),m.station(),tick))
                    || !MeleeManeuvers.useful(state,order,m.kind(),m.station())
                    || m.kind().lateral() && MeleeManeuvers.rank(order,m.kind(),List.of(m.station()),state.bootstrap().ruleset().melee().maneuvers()).isEmpty()
                    || !CombatMechanics.permits(order.profile(),m.kind()) || !capabilities.require(order.execution()).maneuvers().contains(m.kind()) || combat.pending().containsKey(subject)
                    || prior!=null && !prior.ready(m.kind(),tick) || state.actorMovements().containsKey(order.execution().actorId()))
                throw new IllegalArgumentException("maneuver lacks exact current permission, checkpoint or cooldown");
            combat=combat.releasePosition(subject).maneuver(m).spent(subject,tick,CombatMechanics.cost(order.profile(),state.bootstrap().ruleset().melee().readiness().cost(m.kind())),state.bootstrap().ruleset().melee());
            if(m.kind().lateral())combat=combat.withExchange(subject,MeleeDuelPolicy.memory(state,order,tick,capabilities.require(execution)).repositioned(m.kind()));
        }else if(event instanceof CombatEvent.ManeuverLaunched launch){
            var m=combat.maneuvers().get(subject);var order=requireOrder(state,capabilities,launch.observer(),tick);
            if(m==null || !m.open() || !m.actor().equals(launch.observer()) || m.attemptOrdinal()!=launch.attemptOrdinal() || !m.matches(order)
                    || !MeleeManeuvers.useful(state,order,m.kind(),m.station())
                    || tick<m.selectedAt()+state.bootstrap().ruleset().melee().maneuvers().preparation(m.kind()))throw new IllegalArgumentException("stale or premature maneuver launch");
            combat=combat.maneuver(m.launched(tick));
        }else if(event instanceof CombatEvent.ManeuverClosed close){
            var m=combat.maneuvers().get(subject);
            if(m==null || !m.open() || !subject.equals(close.owner()) || m.attemptOrdinal()!=close.attemptOrdinal() || state.actorMovements().containsKey(m.actor().execution().actorId()))
                throw new IllegalArgumentException("maneuver closure still owns movement or lost its exact attempt");
            combat=combat.maneuver(m.closed(tick));
        }else if(event instanceof CombatEvent.ManeuverRequested || event instanceof CombatEvent.ManeuverPrepared){throw new IllegalArgumentException("maneuver request is ingress, not a retained outcome");
        }else if(event instanceof CombatEvent.Prepared prepared){
            if(prepared.strike().actorProfile()==null || capabilities.current(state,prepared.strike().attacker().execution(),
                    tick).filter(o->o.permitsStrike(prepared.strike().attack())).isEmpty())throw new IllegalArgumentException("contact effect requires explicit technique permission");
            var strike=prepared.strike();var order=requireOrder(state,capabilities,strike.attacker(),tick);var item=state.inventory().items().get(strike.weapon());
            var followup=combat.followups().get(strike.owner());
            if(state.bootstrap().ruleset().melee().training().require(strike.attack()).use()==CombatTrainingCatalog.Use.CONTINUATION && (followup==null
                    || followup.next()!=strike.attack()
                    || !followup.matches(order,strike.attacker(),strike.targetIncarnation(),tick)
                    || strike.attemptOrdinal()<=followup.missedOrdinal()))
                throw new IllegalArgumentException("followup lacks exact unspent missed-lunge continuation");
            var permitted=capabilities.require(order.execution()).areaTargets(state,order,tick);
            if(strike.additional().stream().anyMatch(v->!permitted.contains(v.target())))throw new IllegalArgumentException("area strike contains an unpermitted target");
            if(!order.permitsStrike(strike.attack()) || !strike.actorProfile().equals(order.profile()) || !strike.profile().skill().equals(order.weaponSkill()) || !subject.equals(strike.owner())
            || !order.owner().equals(strike.owner()) || order.revision()!=strike.ownerRevision()
                    || !order.target().equals(strike.target()) || !order.weapon().equals(strike.weapon()) || strike.preparedAt()!=tick
                    || item==null || !item.condition().equals(strike.before()) || !item.itemKind().equals(strike.profile().itemKind())
                    || combat.maneuverBlocksStrike(strike.owner(),tick,state.bootstrap().ruleset().melee().maneuvers())
                        && !CombatEngagementPlanner.closedDefenceContact(combat,order,strike.attacker(),tick,state.bootstrap().ruleset().melee())
                    || combat.ranged().unsettled(strike.owner()) || tick<combat.nextAttack().getOrDefault(strike.owner(),0L)
                    || state.actorMovements().containsKey(order.execution().actorId())
                        && !capabilities.require(order.execution()).permitsApproach(state,state.actorMovements().get(order.execution().actorId())))
                throw new IllegalArgumentException("melee lacks current owner/target/weapon/readiness");
            boolean contactDefence=CombatContactDefence.permits(order,strike.attack());
            if(contactDefence?!CombatContactDefence.ready(state,order,strike.attacker(),tick)
                    :!CombatEngagementPlanner.permitsStrike(combat,order,strike.attacker(),strike.attack(),tick,state.bootstrap().ruleset().melee()))
                throw new IllegalArgumentException("strike has no current close-contact or coordinated admission");
            combat=(contactDefence?combat:CombatEngagementPlanner.committed(combat,order,strike.attacker()))
                    .prepared(strike).spent(subject,tick,CombatMechanics.cost(order.profile(),state.bootstrap().ruleset().melee().readiness().cost(strike.attack())),state.bootstrap().ruleset().melee());
        }else if(event instanceof CombatEvent.Completed outcome){
            var strike=Objects.requireNonNull(combat.pending().get(outcome.owner()),"pending melee attempt");
            capabilities.require(strike.attacker().execution()).requirePending(state,strike);
            if(!subject.equals(outcome.owner()) || outcome.outcome()!=MeleeOutcome.CANCELLED && tick<strike.impactAt(state.bootstrap().ruleset().melee()) || outcome.attemptOrdinal()!=strike.attemptOrdinal()
                    || !outcome.after().equals(outcome.applied() && strike.wear()>0?strike.before().wear(strike.wear()):strike.before()))
                throw new IllegalArgumentException("melee outcome lost its exact effect/wear declaration");
            var item=state.inventory().items().get(strike.weapon());
            if(outcome.applied() && item!=null){
                if(!item.itemKind().equals(strike.profile().itemKind()) || !item.condition().equals(strike.before()) && !item.condition().equals(outcome.after()))
                    throw new IllegalArgumentException("melee receipt conflicts with current exact weapon condition");
                if(!item.condition().equals(outcome.after())){inventory=inventory.changeCondition(item,outcome.after());update.inventory(inventory);}
            }
            combat=combat.completed(strike,tick,state.bootstrap().ruleset().melee(),outcome.outcome());
        }else if(event instanceof CombatEvent.PositionPlanned position){
            state.actorExecutions().requireCurrent(position.execution());
            var order=capabilities.current(state,position.execution(),tick).filter(value->value.current(tick)).orElseThrow(()->new IllegalArgumentException("expired melee position consumer"));
            if(!subject.equals(order.owner()) || !position.target().equals(order.target()) || !position.targetPosition().equals(order.targetPosition()))
                throw new IllegalArgumentException("foreign melee position target");
            if(position.station().isPresent())CombatPositioning.requireClaim(state,order,position.station().orElseThrow(),tick);
            combat=combat.positioned(order,position.station(),position.reason(),tick,state.bootstrap().ruleset().melee());
        }else if(event instanceof CombatEvent.StanceObserved observed){
            var stance=observed.stance();var order=requireOrder(state,capabilities,stance.observer(),tick);
            if(!subject.equals(order.owner()) || !stance.target().equals(order.target()) || stance.atTick()!=tick)
                throw new IllegalArgumentException("stale or foreign native stance");
            combat=combat.stance(stance);
        }else if(event instanceof CombatEvent.WeaponDefined defined){
            state.actorExecutions().requireCurrent(defined.execution());
            var order=capabilities.current(state,defined.execution(),tick).filter(value->value.current(tick))
                    .orElseThrow(()->new IllegalArgumentException("no current combat definition consumer"));
            requireEquipped(state,order);
            var item=state.inventory().items().get(defined.weapon());
            if(!subject.equals(order.owner()) || !order.weapon().equals(defined.weapon()) || item==null || !item.itemKind().equals(defined.profile().itemKind()))
                throw new IllegalArgumentException("weapon definition lost exact current equipment");
            combat=combat.observed(new CombatState.Armament(order.execution(),defined.weapon(),defined.profile()));
        }else{
            var observer=event instanceof CombatEvent.WeaponObserved weapon?weapon.observer():((CombatEvent.PositionBlocked)event).observer();
            var order=requireOrder(state,capabilities,observer,tick);
            if(!subject.equals(order.owner()))throw new IllegalArgumentException("foreign combat fact owner");
            if(event instanceof CombatEvent.WeaponObserved weapon){
                var item=state.inventory().items().get(weapon.weapon());
                if(!order.weapon().equals(weapon.weapon()) || item==null || !item.itemKind().equals(weapon.profile().itemKind()))
                    throw new IllegalArgumentException("combat weapon fact lost its exact current item");
                combat=combat.observed(new CombatState.Armament(order.execution(),weapon.weapon(),weapon.profile()));
            }else{
                var blocked=(CombatEvent.PositionBlocked)event;
                if(!blocked.target().equals(order.target()) || !order.station().equals(Optional.of(blocked.station())))
                    throw new IllegalArgumentException("rejected melee station lost its exact target/goal");
                combat=combat.blocked(order,blocked.station(),tick,state.bootstrap().ruleset().melee());
            }
        }

        if(execution.equals(state.actorExecutions().current(execution.activityKind()).get(execution.actorId()))){
            var order=capabilities.current(state,execution,tick).filter(value->value.current(tick));
            if(order.isPresent()){
                var current=order.orElseThrow();
                if(combat.armaments().containsKey(current.owner()))combat=combat.recalled(current,capabilities.require(execution).harmedAt(state,current),tick,
                        state.bootstrap().ruleset().melee().maneuvers().duel());
                combat=CombatPositioning.require(current).reconcile(state,combat,inventory,current,tick,capabilities);
            }else combat=combat.withdrawn(execution);
        }else combat=combat.withdrawn(execution);
        return state.withChanges(update.combat(combat));
    }
    private static void requireEquipped(FrontierWorldState state,CombatOrder order){
        var item=state.inventory().items().get(order.weapon());
        if(item==null || !item.condition().usable() || !item.custody().equals(new InventoryCustody.Actor(order.execution().actorId())))
            throw new IllegalArgumentException("combat requires this actor's actual usable equipment custody");
    }
    private CombatTransitions(){}
}
