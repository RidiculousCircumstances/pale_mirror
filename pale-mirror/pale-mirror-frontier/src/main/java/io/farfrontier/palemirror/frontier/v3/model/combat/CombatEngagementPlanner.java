package io.farfrontier.palemirror.frontier.v3.model.combat;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Pure local encounter calculation over declared participants and registered role permissions. No route search or body writer. */
public final class CombatEngagementPlanner {
    public static CombatState reconcile(FrontierWorldState state, CombatState combat, ExactInventory inventory, CombatEngagement.Key key, long tick, CombatCapabilities capabilities) {
        var before=combat.engagements().get(key);if(before==null)return combat;
        var orders=new LinkedHashMap<SubjectId,CombatOrder>();
        var bodies=new LinkedHashMap<SubjectId,io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId>();
        for(var member:before.participants().values()){
            var execution=member.execution();var actor=state.actorLocations().get(execution.actorId());
            if(actor==null || actor.condition().status()!=ActorLifeStatus.ALIVE || !execution.equals(state.actorExecutions().current(execution.activityKind()).get(execution.actorId())))continue;
            var order=capabilities.current(state,execution,tick).filter(value->CombatEngagement.Key.of(value).equals(key) && value.current(tick)).orElse(null);
            if(order==null)continue;
            var item=inventory.items().get(order.weapon());
            if(item==null || !item.condition().usable() || !item.custody().equals(new InventoryCustody.Actor(execution.actorId())))continue;
            orders.put(order.owner(),order);
            if(ActorBodyAuthority.retainsPhysicalCustody(state,execution.actorId()))
                bodies.put(order.owner(),new io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId(ActorBodyAuthority.current(state,execution.actorId()),execution));
        }
        return reconcile(combat,key,tick,state.bootstrap().ruleset().melee(),orders,bodies);
    }
    /** Explicit current role/item and physical-authority facts supplied by their owners.
     * The encounter algorithm never reads another owner's mutable state or routes a body. */
    public static CombatState reconcile(CombatState combat,CombatEngagement.Key key,long tick,MeleeRules rules,
            Map<SubjectId,CombatOrder> eligible,Map<SubjectId,io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId> bodies){
        if(tick<0 || eligible.size()>CombatEngagement.MAX_PARTICIPANTS || bodies.size()>CombatEngagement.MAX_PARTICIPANTS)
            throw new IllegalArgumentException("encounter frame exceeds its participant/time bound");
        eligible.forEach((id,order)->{if(!id.equals(order.owner()))throw new IllegalArgumentException("foreign encounter order key");});
        bodies.forEach((id,body)->{var order=eligible.get(id);if(order==null || !body.execution().equals(order.execution()))
            throw new IllegalArgumentException("encounter physical fact lacks its exact eligible execution");});
        var before=combat.engagements().get(key);if(before==null)return combat;
        var policy=rules.engagements();var members=new LinkedHashMap<SubjectId,CombatEngagement.Participant>();var orders=new LinkedHashMap<SubjectId,CombatOrder>();
        for(var member:before.participants().values()){
            var order=eligible.get(member.execution().activityOwnerId());
            if(order==null || !order.execution().equals(member.execution()) || !CombatEngagement.Key.of(order).equals(key)
                    || !order.current(tick) || tick-member.renewedAt()>policy.participantLifetime())continue;
            members.put(order.owner(),member);orders.put(order.owner(),order);
        }
        if(members.isEmpty())return combat.withoutEngagement(key);
        boolean promoted=promote(members);
        var newest=orders.values().stream().max(Comparator.comparingLong(CombatOrder::observedAt).thenComparing(CombatOrder::owner)).orElseThrow();
        var pressure=orders.get(members.entrySet().stream().filter(e->e.getValue().role()==MeleeSector.Role.PRESSURE)
                .map(Map.Entry::getKey).findFirst().orElseThrow());
        boolean rebased=CombatFormation.reframe(before,pressure,combat,tick,policy);
        var bearing=rebased?MeleeSector.pressure(pressure.actorPosition(),newest.targetPosition()):new MeleeSector(MeleeSector.Role.PRESSURE,before.axisX(),before.axisZ());
        if(rebased)members.replaceAll((owner,member)->member.reframed(tick));
        promoted|=CombatFormation.reconcile(members,orders,combat,bearing.axisX(),bearing.axisZ(),tick,rules);
        final boolean formationChanged=promoted;
        var wave=before.wave().filter(value->!formationChanged && !rebased && value.endsAt()>=tick && value.slots().stream().anyMatch(slot->!slot.committed())
                && CombatEngagement.distance(value.targetPosition(),newest.targetPosition())<=policy.targetDriftMicros()/1_000_000.0
                && value.slots().stream().allMatch(slot->{var member=members.get(slot.execution().activityOwnerId());return member!=null && member.execution().equals(slot.execution())
                        && slot.participant().equals(bodies.get(slot.execution().activityOwnerId()));}));
        var ready=orders.values().stream().filter(order->ready(combat,order,tick,rules,bodies)).sorted(Comparator.comparingLong((CombatOrder order)->combat.nextAttack().getOrDefault(order.owner(),0L)).thenComparing(CombatOrder::owner)).toList();
        long since=ready.isEmpty()?0:before.assemblySince()==0?tick:before.assemblySince();
        if(wave.isEmpty() && !ready.isEmpty() && (ready.size()>1 || members.size()==1 || tick-since>=policy.assemblyTicks())){
            var slots=new ArrayList<CombatEngagement.Slot>();
            var selected=new ArrayList<CombatOrder>();selected.add(ready.getFirst());
            ready.stream().skip(1).sorted(Comparator.comparing(order->!CombatFormation.differentSides(ready.getFirst(),order,policy)))
                    .limit(policy.maximumWaveSize()-1L).forEach(selected::add);
            boolean paired=selected.size()>1 && CombatFormation.differentSides(selected.getFirst(),selected.get(1),policy);
            for(var order:selected){
                long opens=tick+(members.size()==1?0:policy.releaseLeadTicks())+(paired?0:(long)slots.size()*policy.slotSpacingTicks());
                slots.add(new CombatEngagement.Slot(combat.stances().get(order.owner()).observer(),opens,opens+policy.slotWindowTicks(),false));
            }
            wave=Optional.of(new CombatEngagement.Wave(newest.targetPosition(),slots));since=0;
        }
        var next=new CombatEngagement(key,before.revision()+1,rebased?newest.targetPosition():before.anchor(),bearing.axisX(),bearing.axisZ(),rebased?tick:before.frameSince(),members,since,wave);
        var result=combat.withEngagement(next);
        if(promoted || rebased)for(var entry:members.entrySet()){
            var previous=before.participants().get(entry.getKey());
            if(previous!=null && (previous.role()!=entry.getValue().role() || rebased && entry.getValue().role()!=MeleeSector.Role.PRESSURE))
                result=result.reassigned(entry.getValue().execution());
        }
        return result;
    }
    private static boolean ready(CombatState combat,CombatOrder order,long tick,MeleeRules rules,
            Map<SubjectId,io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId> bodies){
        var stance=combat.stances().get(order.owner());
        return stance!=null && stance.attackReady() && stance.current(order,tick,rules)
                && stance.observer().equals(bodies.get(order.owner()))
                && !combat.pending().containsKey(order.owner()) && !combat.maneuverBlocksStrike(order.owner(),tick,rules.maneuvers())
                && tick>=combat.nextAttack().getOrDefault(order.owner(),0L)
                && combat.affords(order.owner(),tick,rules.readiness().quickCost(),rules);
    }
    static boolean promote(Map<SubjectId,CombatEngagement.Participant> members){
        if(members.values().stream().anyMatch(member->member.role()==MeleeSector.Role.PRESSURE))return false;
        var id=members.keySet().stream().min(Comparator.naturalOrder()).orElseThrow();var member=members.get(id);
        members.put(id,new CombatEngagement.Participant(member.engagement(),member.execution(),MeleeSector.Role.PRESSURE,member.renewedAt(),MeleeSector.Role.PRESSURE,member.roleSince(),-1000,member.progressAt()));return true;
    }
    public static boolean permitsStrike(CombatState state,CombatOrder order,io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId observer,long tick,MeleeRules rules){
        return permitsStrike(state,order,observer,MeleeAttack.LUNGE,tick,rules);
    }
    /** Real close contact may spend an ordinary strike now, while the encounter still caps live commitments. */
    public static boolean permitsStrike(CombatState state,CombatOrder order,io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId observer,MeleeAttack attack,long tick,MeleeRules rules){
        var plan=state.engagements().get(CombatEngagement.Key.of(order));
        if(!order.techniques().contains(attack) || !order.profile().knows(order.weaponSkill(),rules.training().require(attack).minimum())
                || plan==null || state.pending().containsKey(order.owner()) || state.recovering(order.owner(),tick)
                || state.maneuverBlocksStrike(order.owner(),tick,rules.maneuvers()) && !contactHandoff(state,order,observer,attack,tick,rules) && !closedDefenceContact(state,order,observer,tick,rules) || !state.affords(order.owner(),tick,
            CombatMechanics.cost(order.profile(),rules.readiness().cost(attack)),rules)
                || plan.participants().keySet().stream().filter(state.pending()::containsKey).limit(rules.engagements().maximumWaveSize()).count()>=rules.engagements().maximumWaveSize())return false;
        if(plan.permits(order,observer,tick,rules.engagements()))return true;
        var member=plan.participants().get(order.owner());var stance=state.stances().get(order.owner());
        return attack!=MeleeAttack.LUNGE && member!=null && member.execution().equals(order.execution())
                && observer.execution().equals(order.execution()) && stance!=null && stance.observer().equals(observer)
                && stance.current(order,tick,rules) && stance.attackReady();
    }
    /** Admission preview only: the process must checkpoint and close this exact approach before Prepared. */
    public static boolean contactHandoff(CombatState state,CombatOrder order,io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId observer,MeleeAttack attack,long tick,MeleeRules rules){
        var maneuver=state.maneuvers().get(order.owner());var stance=state.stances().get(order.owner());
        return attack!=MeleeAttack.LUNGE && maneuver!=null && maneuver.open() && maneuver.permitsContactTransition(order.profile())
                && (maneuver.launchedAt()>0 && tick>=maneuver.launchedAt() && tick<maneuver.launchedAt()+rules.maneuvers().travelTicks(maneuver.kind())
                    || maneuver.kind()==MeleeManeuver.Kind.PURSUIT_RUN && maneuver.launchedAt()==0)
                && maneuver.matches(order) && maneuver.actor().equals(observer)
                && stance!=null && stance.observer().equals(observer) && stance.current(order,tick,rules) && stance.attackReady();
    }
    /** The same canonical transaction just checkpointed this exact learned evade-to-contact transition. */
    public static boolean closedDefenceContact(CombatState state,CombatOrder order,io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId observer,long tick,MeleeRules rules){
        var m=state.maneuvers().get(order.owner());var stance=state.stances().get(order.owner());
        return m!=null && !m.open() && m.closedAt()==tick && m.launchedAt()>0 && !m.kind().closing()
            && m.permitsContactTransition(order.profile()) && m.matches(order) && m.actor().equals(observer)
            && stance!=null && stance.observer().equals(observer) && stance.current(order,tick,rules) && stance.attackReady();
    }
    /** Consumes an existing reservation when present; the retained pending strike itself owns immediate admission. */
    public static CombatState committed(CombatState state,CombatOrder order,io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId observer){
        var plan=Objects.requireNonNull(state.engagements().get(CombatEngagement.Key.of(order)));
        boolean slot=plan.wave().stream().flatMap(value->value.slots().stream()).anyMatch(value->value.participant().equals(observer) && !value.committed());
        return slot?state.withEngagement(plan.committed(observer)):state;
    }
    private CombatEngagementPlanner() { }
}
