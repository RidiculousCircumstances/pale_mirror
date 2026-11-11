package io.farfrontier.palemirror.frontier.v3.model.combat;

import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId;
import java.util.*;

/** Disposable recommendation, never an admitted action or physical effect.
 * Captures no world adapter. Current mechanics, permission and native geometry
 * still admit the action; unrelated economic publications cannot invalidate it. */
public record MeleeDecisionAdvice(ScheduledExecutionOwner owner,CombatState combat,CombatOrder order,
        ActorActuationId observer,long targetIncarnation,WeaponProfile weapon,
        MeleeManeuvers.Facts facts,long tick,long serverTick,MeleeRules rules,OptionalLong harmedAt,
        Set<MeleeManeuver.Kind> allowed,boolean attackReady) {
    public MeleeDecisionAdvice {
        Objects.requireNonNull(owner);Objects.requireNonNull(combat);Objects.requireNonNull(order);Objects.requireNonNull(observer);
        Objects.requireNonNull(weapon);Objects.requireNonNull(facts);Objects.requireNonNull(rules);Objects.requireNonNull(harmedAt);
        allowed=Set.copyOf(allowed);
        if(tick<0 || serverTick<0 || targetIncarnation<1 || !order.current(tick) || !observer.execution().equals(order.execution()))throw new IllegalArgumentException("foreign or expired combat observation");
    }
    public Recommendation calculate(){
        return new Recommendation(this,MeleeDuelPolicy.choose(combat,order,facts,tick,rules,harmedAt,allowed,attackReady));
    }
    public enum Invalidation { IDENTITY, EXPIRED, WEAPON, RULES, HARM, MANEUVERS, ATTACK_READY, PERMISSION, OWN_COMBAT, FORMATION, STANCE, RECOVERY, MANEUVER_TIME, MOTION, RANGE }
    public record Recommendation(MeleeDecisionAdvice input,MeleeDuelPolicy.Choice choice) {
        public Recommendation {Objects.requireNonNull(input);Objects.requireNonNull(choice);}
        public boolean currentFor(MeleeDecisionAdvice now){return invalidation(now).isEmpty();}
        public Optional<Invalidation> invalidation(MeleeDecisionAdvice now){return Optional.ofNullable(input.invalidation(now));}
    }
    private Invalidation invalidation(MeleeDecisionAdvice now){
        if(!owner.equals(now.owner) || !observer.equals(now.observer) || targetIncarnation!=now.targetIncarnation)return Invalidation.IDENTITY;
        if(expired(now.tick,now.serverTick) || !order.current(now.tick))return Invalidation.EXPIRED;
        if(!weapon.equals(now.weapon))return Invalidation.WEAPON;
        if(!rules.equals(now.rules))return Invalidation.RULES;
        if(!harmedAt.equals(now.harmedAt))return Invalidation.HARM;
        if(!allowed.equals(now.allowed))return Invalidation.MANEUVERS;
        if(attackReady!=now.attackReady)return Invalidation.ATTACK_READY;
        if(!samePermission(order,now.order))return Invalidation.PERMISSION;
        var id=order.owner();var fresh=now.combat;
        if(!Objects.equals(combat.pending().get(id),fresh.pending().get(id))
                || !Objects.equals(combat.nextAttack().get(id),fresh.nextAttack().get(id))
                || !Objects.equals(combat.armaments().get(id),fresh.armaments().get(id))
                || !Objects.equals(combat.maneuvers().get(id),fresh.maneuvers().get(id))
                || !Objects.equals(combat.readiness().get(id),fresh.readiness().get(id))
                || !Objects.equals(combat.exchanges().get(id),fresh.exchanges().get(id))
                || !Objects.equals(combat.followups().get(id),fresh.followups().get(id)))return Invalidation.OWN_COMBAT;
        // The advice reads the tactical role and the need to keep pressure. Wave
        // revisions and lease/formation bookkeeping are not tactical inputs.
        // Strike admission still checks the current exact wave and participant.
        if(MeleeTactics.sector(combat,order,tick,rules).role()!=MeleeTactics.sector(fresh,now.order,now.tick,rules).role()
                || CombatFormation.pressureNeeded(combat,order,tick,rules)!=CombatFormation.pressureNeeded(fresh,now.order,now.tick,rules))
            return Invalidation.FORMATION;
        // Advice selects a tactical action, not the concrete weapon technique.
        // Holding, exact swing dates and counter-window timing are read afresh by the
        // native technique/contact checks. Only actual policy inputs invalidate advice.
        if(stanceChange(now).isPresent())return Invalidation.STANCE;
        if(combat.recovering(id,tick)!=fresh.recovering(id,now.tick))return Invalidation.RECOVERY;
        var maneuver=combat.maneuvers().get(id);
        if(maneuver!=null && maneuver.busy(tick,rules.maneuvers())!=maneuver.busy(now.tick,rules.maneuvers()))return Invalidation.MANEUVER_TIME;
        if(facts.threateningSwing()!=now.facts.threateningSwing()
                || (facts.separatingSpeed()>=rules.maneuvers().retreatSpeedMicros()/1_000_000.0)
                    !=(now.facts.separatingSpeed()>=rules.maneuvers().retreatSpeedMicros()/1_000_000.0))return Invalidation.MOTION;
        // Continuous movement within the same tactical ranges does not require
        // exact floating-point equality (which would starve a moving opponent).
        for(double boundary: new double[]{weapon.reach(),rules.maneuvers().duel().maximumGapMicros()/1_000_000.0,
                rules.maneuvers().hurtGapMicros()/1_000_000.0,rules.maneuvers().crowdedGapMicros()/1_000_000.0,
                rules.maneuvers().minimumBurstGapMicros()/1_000_000.0,rules.maneuvers().maximumBurstGapMicros()/1_000_000.0,
                rules.maneuvers().distantGapMicros()/1_000_000.0})
            if(Double.compare(facts.distance(),boundary)!=Double.compare(now.facts.distance(),boundary))return Invalidation.RANGE;
        return null;
    }
    public enum StanceChange { PRESENCE, OBSERVER, OPPORTUNITY, CURRENCY, REACTION_TIME }
    /** Exact diagnostic cause; no persisted tag or independent permission. */
    public Optional<StanceChange> stanceChange(MeleeDecisionAdvice now) {
        var before=combat.stances().get(order.owner());var after=now.combat.stances().get(now.order.owner());
        if((before==null)!=(after==null))return Optional.of(StanceChange.PRESENCE);
        if(before==null)return Optional.empty();
        if(!before.observer().equals(after.observer()))return Optional.of(StanceChange.OBSERVER);
        if(before.attackReady()!=after.attackReady())return Optional.of(StanceChange.OPPORTUNITY);
        if(before.current(order,tick,rules)!=after.current(now.order,now.tick,rules))return Optional.of(StanceChange.CURRENCY);
        if(before.threat().reacts(order.profile(),tick)!=after.threat().reacts(now.order.profile(),now.tick))
            return Optional.of(StanceChange.REACTION_TIME);
        return Optional.empty();
    }
    public boolean expired(long logicalTick,long physicalTick){
        return logicalTick<tick || logicalTick-tick>2L*rules.sensingInterval()
                || physicalTick<serverTick || physicalTick-serverTick>2L*rules.sensingInterval();
    }
    private static boolean samePermission(CombatOrder a,CombatOrder b){
        return a.execution().equals(b.execution()) && a.revision()==b.revision() && a.weapon().equals(b.weapon())
                && a.party().equals(b.party()) && a.engagement().equals(b.engagement()) && a.navigation().equals(b.navigation())
                && a.style().equals(b.style()) && a.profile().equals(b.profile()) && a.use().equals(b.use());
    }
}
