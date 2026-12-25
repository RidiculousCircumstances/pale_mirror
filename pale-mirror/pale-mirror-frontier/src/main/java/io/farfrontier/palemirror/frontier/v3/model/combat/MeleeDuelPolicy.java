package io.farfrontier.palemirror.frontier.v3.model.combat;

import io.farfrontier.palemirror.frontier.v3.model.FrontierWorldState;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;

/** One common local arbiter; roles grant capabilities, geometry supplies destinations, navigation moves. */
public final class MeleeDuelPolicy {
    public enum Action { ATTACK, MANEUVER, APPROACH, WAIT }
    public record Choice(Action action, Optional<MeleeManeuver.Kind> maneuver) {
        public Choice { if ((action==Action.MANEUVER)!=maneuver.isPresent()) throw new IllegalArgumentException("invalid duel choice"); }
        static Choice of(Action action) { return new Choice(action,Optional.empty()); }
        static Choice maneuver(MeleeManeuver.Kind kind) { return new Choice(Action.MANEUVER,Optional.of(kind)); }
    }
    public static MeleeExchange memory(FrontierWorldState state,CombatOrder order,long tick,CombatCapability capability) {
        return memory(state.combat(),order,tick,state.bootstrap().ruleset().melee(),capability.harmedAt(state,order));
    }
    private static MeleeExchange memory(CombatState combat,CombatOrder order,long tick,MeleeRules rules,OptionalLong harm) {
        var prior=combat.exchanges().get(order.owner());
        return (prior!=null && prior.matches(order)?prior:MeleeExchange.first(order)).observed(harm,tick,rules.maneuvers().duel());
    }
    /** Does not authorize strike cancellation. The native journal and exact visible phase do that. */
    public static Optional<MeleeManeuver.Kind> lateral(FrontierWorldState state,CombatOrder order,MeleeManeuvers.Facts facts,long tick,CombatCapability capability) {
        return lateral(state.combat(),order,facts,tick,state.bootstrap().ruleset().melee(),capability.harmedAt(state,order),capability.maneuvers());
    }
    private static Optional<MeleeManeuver.Kind> lateral(CombatState combat,CombatOrder order,MeleeManeuvers.Facts facts,long tick,
            MeleeRules rules,OptionalLong harm,Set<MeleeManeuver.Kind> allowed) {
        var duel=rules.maneuvers().duel();var prior=combat.maneuvers().get(order.owner());var memory=memory(combat,order,tick,rules,harm);
        var stance=combat.stances().get(order.owner());
        if(CombatFormation.pressureNeeded(combat,order,tick,rules) && stance!=null && stance.current(order,tick,rules) && stance.attackReady())return Optional.empty();
        if(!memory.pressured(tick,duel) || facts.distance()>duel.maximumGapMicros()/1_000_000.0
                || prior!=null && prior.busy(tick,rules.maneuvers()))return Optional.empty();
        return side(combat,order,tick,rules,memory,allowed);
    }
    private static Optional<MeleeManeuver.Kind> side(CombatState combat,CombatOrder order,long tick,MeleeRules rules,
            MeleeExchange memory,Set<MeleeManeuver.Kind> allowed){
        var prior=combat.maneuvers().get(order.owner());
        int side=memory.side();
        if(side==0){
            var sector=MeleeTactics.sector(combat,order,tick,rules);
            side=switch(sector.role()){
                case FLANK_LEFT -> 1;case FLANK_RIGHT -> -1;
                default -> (order.execution().actorId().value().hashCode()&1)==0?1:-1;
            };
        }
        var kind=order.profile().knows(CombatSkillId.EVASION,rules.training().number("defence.advance"))
            ?(side>0?MeleeManeuver.Kind.ADVANCE_LEFT:MeleeManeuver.Kind.ADVANCE_RIGHT)
            :order.profile().knows(CombatSkillId.EVASION,rules.training().number("defence.diagonal"))
            ?(side>0?MeleeManeuver.Kind.DIAGONAL_LEFT:MeleeManeuver.Kind.DIAGONAL_RIGHT)
            :(side>0?MeleeManeuver.Kind.SIDESTEP_LEFT:MeleeManeuver.Kind.SIDESTEP_RIGHT);
        if((!allowed.contains(kind) || !CombatMechanics.permits(order.profile(),kind)))kind=kind.opposite();
        return allowed.contains(kind) && CombatMechanics.permits(order.profile(),kind) && (prior==null || prior.ready(kind,tick))
                && combat.affords(order.owner(),tick,CombatMechanics.cost(order.profile(),rules.readiness().cost(kind)),rules)?Optional.of(kind):Optional.empty();
    }
    public static Choice choose(FrontierWorldState state,CombatOrder order,MeleeManeuvers.Facts facts,long tick,CombatCapability capability) {
        var profile=MeleePositions.weapon(state.combat(),order);
        boolean opportunity=profile.filter(weapon->MeleeTactics.opportunity(weapon,
                MeleeTactics.attack(weapon,facts.distance(),facts.separatingSpeed(),state.bootstrap().ruleset().melee()),facts.distance(),state.bootstrap().ruleset().melee())).isPresent();
        return choose(state,order,facts,tick,capability,opportunity);
    }
    public static Choice choose(FrontierWorldState state,CombatOrder order,MeleeManeuvers.Facts facts,long tick,CombatCapability capability,boolean attackReady) {
        return choose(state.combat(),order,facts,tick,state.bootstrap().ruleset().melee(),capability.harmedAt(state,order),capability.maneuvers(),attackReady);
    }
    /** Pure arbitration over retained mechanics and owner-supplied observations/capabilities. */
    public static Choice choose(CombatState combat,CombatOrder order,MeleeManeuvers.Facts facts,long tick,MeleeRules rules,
            OptionalLong harm,Set<MeleeManeuver.Kind> allowed,boolean attackReady) {
        boolean contact=MeleePositions.weapon(combat,order).filter(profile->facts.distance()<=profile.reach()).isPresent();
        if(combat.pending().containsKey(order.owner()))return Choice.of(Action.WAIT);
        var prior=combat.maneuvers().get(order.owner());
        if(prior!=null && prior.busy(tick,rules.maneuvers()))
            return Choice.of(prior.permitsContactTransition(order.profile()) && (!prior.open() || prior.launchedAt()>0 || prior.kind()==MeleeManeuver.Kind.PURSUIT_RUN) && contact && attackReady
                    ?Action.ATTACK:Action.WAIT);
        var stance=combat.stances().get(order.owner());
        if((facts.threateningSwing() || harm.isPresent() && tick>=harm.getAsLong() && tick-harm.getAsLong()<=rules.training().number("observation.counterTicks"))
                && facts.distance()<=rules.maneuvers().hurtGapMicros()/1_000_000.0 && stance!=null && stance.current(order,tick,rules) && stance.threat().reacts(order.profile(),tick)){
            var defensive=side(combat,order,tick,rules,memory(combat,order,tick,rules,harm),allowed);
            if(defensive.isPresent() && order.style().lateralWeight()>=order.style().retreatWeight())return Choice.maneuver(defensive.orElseThrow());
            if(allowed.contains(MeleeManeuver.Kind.BLOCK) && CombatMechanics.permits(order.profile(),MeleeManeuver.Kind.BLOCK)
                    && (prior==null || prior.ready(MeleeManeuver.Kind.BLOCK,tick))
                    && combat.affords(order.owner(),tick,CombatMechanics.cost(order.profile(),rules.readiness().backstepCost()),rules))
                return Choice.maneuver(MeleeManeuver.Kind.BLOCK);
            if(defensive.isPresent())return Choice.maneuver(defensive.orElseThrow());
        }
        if(contact && attackReady && !combat.recovering(order.owner(),tick) && CombatFormation.pressureNeeded(combat,order,tick,rules))return Choice.of(Action.ATTACK);
        if(!contact && facts.distance()>rules.maneuvers().duel().maximumGapMicros()/1_000_000.0
                && CombatFormation.pressureNeeded(combat,order,tick,rules) && !combat.recovering(order.owner(),tick)){
            var closing=new java.util.ArrayList<Weighted>();
            offer(closing,combat,order,MeleeManeuver.Kind.PURSUIT_RUN,order.style().runWeight(),allowed,tick,rules);
            if(!closing.isEmpty())return closing.getFirst().choice();
        }
        var lateral=lateral(combat,order,facts,tick,rules,harm,allowed);
        if(lateral.isPresent())return Choice.maneuver(lateral.orElseThrow());
        // A resolved strike's weapon cooldown does not immobilize its owner.
        // Keep ordinary pursuit available; another attack and burst still wait.
        // The pending-effect and busy-maneuver gates above remain authoritative.
        if(combat.recovering(order.owner(),tick))return Choice.of(contact?Action.WAIT:Action.APPROACH);
        return styled(combat,order,facts,tick,rules,harm,allowed,attackReady,contact);
    }
    private record Weighted(Choice choice,int weight) { }
    /** The retained accepted-action clocks salt a stable choice; inspecting/retrying never rerolls it. */
    private static Choice styled(CombatState combat,CombatOrder order,MeleeManeuvers.Facts facts,long tick,MeleeRules rules,
            OptionalLong harm,Set<MeleeManeuver.Kind> allowed,boolean attackReady,boolean contact){
        var style=order.style();var options=new java.util.ArrayList<Weighted>();var prior=combat.maneuvers().get(order.owner());
        int attackCost=CombatMechanics.cost(order.profile(),rules.readiness().cost(contact?MeleeAttack.QUICK:MeleeAttack.LUNGE))+(contact?0:style.effortReserve());
        if(attackReady && CombatReadiness.available(combat.readiness().get(order.owner()),tick,rules.readiness())>=attackCost)
            options.add(new Weighted(Choice.of(Action.ATTACK),style.attackWeight()));
        if(!contact){
            offer(options,combat,order,MeleeManeuver.Kind.PURSUIT_RUN,style.runWeight(),allowed,tick,rules);
            options.add(new Weighted(Choice.of(Action.APPROACH),style.approachWeight()));
        }
        var ordinary=MeleeManeuvers.ordinaryPreference(combat,order,facts,tick,rules,harm,allowed);
        if(ordinary.isPresent()){
            var kind=ordinary.orElseThrow();
            offer(options,combat,order,kind,kind==MeleeManeuver.Kind.BACKSTEP?style.retreatWeight():style.burstWeight(),allowed,tick,rules);
        }
        if(style.lateralWeight()>0 && facts.distance()<=rules.maneuvers().duel().maximumGapMicros()/1_000_000.0
                && !CombatFormation.pressureNeeded(combat,order,tick,rules))
            side(combat,order,tick,rules,memory(combat,order,tick,rules,harm),allowed)
                    .ifPresent(kind->offer(options,combat,order,kind,style.lateralWeight(),allowed,tick,rules));
        int sum=options.stream().mapToInt(Weighted::weight).sum();
        if(sum==0)return Choice.of(contact?Action.WAIT:Action.APPROACH);
        long salt=order.execution().actorId().value().hashCode()^order.style().id().value().hashCode()
                ^combat.nextAttack().getOrDefault(order.owner(),0L)^(prior==null?0:prior.attemptOrdinal());
        salt=(salt^(salt>>>30))*0xbf58476d1ce4e5b9L;salt=(salt^(salt>>>27))*0x94d049bb133111ebL;salt^=salt>>>31;
        int pick=(int)Math.floorMod(salt,sum);
        for(var option:options){pick-=option.weight();if(pick<0)return option.choice();}
        throw new IllegalStateException("combat preference weight accounting");
    }
    private static void offer(java.util.List<Weighted> options,CombatState combat,CombatOrder order,MeleeManeuver.Kind kind,int weight,
            Set<MeleeManeuver.Kind> allowed,long tick,MeleeRules rules){
        var prior=combat.maneuvers().get(order.owner());
        if(weight==0 || (!allowed.contains(kind) || !CombatMechanics.permits(order.profile(),kind)) || prior!=null && !prior.ready(kind,tick)
                || CombatReadiness.available(combat.readiness().get(order.owner()),tick,rules.readiness())<CombatMechanics.cost(order.profile(),rules.readiness().cost(kind))+order.style().effortReserve())return;
        options.add(new Weighted(Choice.maneuver(kind),prior!=null && prior.kind()==kind?Math.max(1,weight/2):weight));
    }
    private MeleeDuelPolicy() { }
}
