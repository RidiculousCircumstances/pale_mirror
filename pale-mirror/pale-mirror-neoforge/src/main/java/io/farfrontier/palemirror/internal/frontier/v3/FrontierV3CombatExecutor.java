package io.farfrontier.palemirror.internal.frontier.v3;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import java.util.*;
/** Role-independent native weapon/LOS facts and exact melee effects. Never owns locomotion. */
public final class FrontierV3CombatExecutor {
    private static final String ATTEMPT="pm_v3_combat_attempt";
    private static final int MAX_PER_PASS=32;
    private static final Map<ServerLevel,Long> NEXT=new WeakHashMap<>();
    private static final Map<ServerLevel,Integer> CURSOR=new WeakHashMap<>();
    private record DecisionEpoch(java.lang.ref.WeakReference<Object> runtime,FrontierV3CombatDecisions decisions){}
    private static final Map<ServerLevel,DecisionEpoch> DECISIONS=new WeakHashMap<>();
    private static FrontierV3CombatDecisions decisions(ServerLevel level,Object runtime){
        var prior=DECISIONS.get(level);
        if(prior!=null && prior.runtime().get()==runtime)return prior.decisions();
        if(prior!=null)prior.decisions().close();
        var next=new FrontierV3CombatDecisions();DECISIONS.put(level,new DecisionEpoch(new java.lang.ref.WeakReference<>(runtime),next));
        NEXT.remove(level);CURSOR.remove(level);return next;
    }

    /** Shared native effect for legacy and independently persisted combat intents.
     * The caller owns permission and durable confirmation; these mechanics have one executor.
     */
    static FrontierV3NativeEffect nativeEffect(ServerLevel level,Mob fighter,LivingEntity target,MeleeStrike strike,
            java.util.function.Supplier<FrontierV3NativeEffect.Admission> preparation,
            java.util.function.Supplier<MeleeRules> rules,java.util.function.Supplier<Set<CombatTarget>> allowed,
            java.util.function.Consumer<CombatTarget> killed){
        return new FrontierV3NativeEffect(preparation,()->{
            boolean hit=applyDeclaredImpact(level,fighter,target,strike,rules.get(),allowed.get(),killed);
            var receipt=new CompoundTag();receipt.putString("owner",strike.owner().value());
            receipt.putLong("ordinal",strike.attemptOrdinal());receipt.putBoolean("hit",hit);
            fighter.getPersistentData().put(ATTEMPT,receipt);
            return FrontierV3NativeEffect.Outcome.APPLIED;
        });
    }
    /** Read only this exact native attempt; absence is never proof that no damage happened. */
    static Optional<MeleeOutcome> observedOutcome(Mob body,MeleeStrike strike){
        return attempt(body,strike)?Optional.of(body.getPersistentData().getCompound(ATTEMPT).getBoolean("hit")?MeleeOutcome.HIT:MeleeOutcome.MISS):Optional.empty();
    }
    /** Every area participant was declared before durable admission. Current permission may revoke a secondary target. */
    static boolean applyDeclaredImpact(ServerLevel level,Mob fighter,LivingEntity primary,MeleeStrike strike,MeleeRules rules,
            Set<CombatTarget> allowed,java.util.function.Consumer<CombatTarget> killed){
        boolean hit=applyImpact(level,fighter,primary,strike,rules);
        if(hit && !primary.isAlive())killed.accept(strike.target());
        for(var victim:strike.additional()){
            var other=level.getEntity(victim.target().entity());
            if(other instanceof LivingEntity living && living.isAlive() && targetPort(living).identity().incarnation()==victim.incarnation() && allowed.contains(victim.target())){
                boolean applied=applyImpact(level,fighter,living,strike,rules);hit|=applied;
                if(applied && !living.isAlive())killed.accept(victim.target());
            }
        }
        return hit;
    }
    /** The transaction's actual native effect: approach latitude can never extend damage reach. */
    static boolean applyImpact(ServerLevel level,Mob fighter,LivingEntity target,MeleeStrike strike,MeleeRules rules){
        boolean inReach=Math.sqrt(target.getBoundingBox().distanceToSqr(fighter.getEyePosition()))<=CombatMechanics.reach(strike.profile(),strike.attack());
        boolean clear=inReach && FrontierV3MeleeReach.clearContact(fighter,target);
        boolean window=FrontierV3CombatPresentation.strikeWindow(level,fighter,strike,rules);
        boolean arc=FrontierV3CombatPresentation.strikeArc(fighter,target,strike,rules);
        boolean contact=inReach && clear && window && arc;
        FrontierV3CombatPresentation.impact(level,fighter,strike,target);
        fighter.swing(InteractionHand.MAIN_HAND);
        var source=fighter.damageSources().mobAttack(fighter);
        float damage=contact?EnchantmentHelper.modifyDamage(level,fighter.getMainHandItem(),target,source,(float)CombatMechanics.damage(strike.actorProfile(),strike.profile(),strike.attack())):0;
        float health=target.getHealth();boolean hit=contact && target.hurt(source,damage);
        if(Boolean.getBoolean("pale_mirror.frontier_v3.combat_trace"))trace(strike,"NATIVE_HIT","hit="+hit+" health="+health+"->"+target.getHealth());
        FrontierV3CombatTrace.strike(level,fighter,target,strike,hit?"HIT":"MISS",
                !inReach?"OUT_OF_REACH":!clear?"BODY_BLOCKED":!window?"WINDOW_CLOSED":!arc?"OUTSIDE_ARC":hit?"DAMAGE_APPLIED":"NATIVE_DAMAGE_REFUSED");
        if(hit){
            if(strike.wear()>0)fighter.getMainHandItem().setDamageValue(strike.before().damage()+strike.wear());
            double knockback=CombatMechanics.knockback(strike.actorProfile(),strike.attack());
            if(knockback>0)target.knockback(knockback,fighter.getX()-target.getX(),fighter.getZ()-target.getZ());
            EnchantmentHelper.doPostAttackEffects(level,target,source);fighter.setLastHurtMob(target);
        }
        return hit;
    }

    /** Runs only after durable intent, before spending the operation's live attempt. */
    static FrontierV3NativeEffect.Admission prepareImpact(ServerLevel level,Mob fighter,LivingEntity target,
            MeleeStrike strike,MeleeRules rules,long canonicalTick){
        fighter.getLookControl().setLookAt(target,30,30);
        // Canonical intent and native operation are durable before this callback.
        // One native warning owns preparation; logical clock catch-up is not a second windup.
        // A retained cue is never restarted.
        long started=FrontierV3CombatPresentation.start(level,fighter,strike,rules,target);
        FrontierV3CombatPresentation.track(level,fighter,strike,rules,target);
        // Journal admission cannot consume the visible contact window.
        if(level.getGameTime()-started<strike.timing(rules).preparationTicks())
            return FrontierV3NativeEffect.Admission.waiting("MELEE_WINDUP");
        if(level.getGameTime()-started>=strike.timing(rules).preparationTicks()+strike.timing(rules).activeTicks())
            return FrontierV3NativeEffect.Admission.READY; // finite observed whiff, still no damage without contact
        if(!FrontierV3MeleeReach.contains(fighter,target,strike.profile())
                || !FrontierV3CombatPresentation.strikeWindow(level,fighter,strike,rules)
                || !FrontierV3CombatPresentation.strikeArc(fighter,target,strike,rules))
            return FrontierV3NativeEffect.Admission.waiting("MELEE_CONTACT_WINDOW");
        return FrontierV3NativeEffect.Admission.READY;
    }
    private static void trace(MeleeStrike strike,String reason,Object detail){
        if(Boolean.getBoolean("pale_mirror.frontier_v3.combat_trace"))io.farfrontier.palemirror.PaleMirrorMod.LOGGER.info(
                "PMV3_MELEE actor={} owner={} ordinal={} reason={} detail={}",strike.attacker().execution().actorId().value(),strike.owner().value(),strike.attemptOrdinal(),reason,detail);
    }
    /** Opt-in bounded native diagnosis; never changes admission or persists another combat state. */
    private static void trace(CombatOrder order,String reason,Object detail){
        if(Boolean.getBoolean("pale_mirror.frontier_v3.combat_trace"))io.farfrontier.palemirror.PaleMirrorMod.LOGGER.info(
                "PMV3_MELEE actor={} owner={} reason={} detail={}",order.execution().actorId().value(),order.owner().value(),reason,detail);
    }
    record ObservedMotion(double x,double z,double separating,double lateral) { }
    static ObservedMotion observedMotion(Mob fighter,LivingEntity target,ActorActuationId observer,boolean visible,int interval){
        var motion=FrontierV3CombatTargetMotion.observe(fighter,target,observer,visible,interval);
        return new ObservedMotion(motion.x(),motion.z(),motion.separating(),motion.lateral());
    }

    /** Only an already visible native swing aimed toward this body can invite a dodge. */
    static boolean threateningSwing(Mob fighter,LivingEntity target,MeleeRules rules){
        return target.swinging && target.swingTime>=0
                && Math.sqrt(fighter.getBoundingBox().distanceToSqr(target.getEyePosition()))<=rules.maneuvers().hurtGapMicros()/1_000_000.0
                && target.getLookAngle().normalize().dot(fighter.getBoundingBox().getCenter().subtract(target.getEyePosition()).normalize())
                    >=Math.cos(Math.toRadians(rules.engagements().quickTurnDegrees()));
    }
    static FrontierV3MinecraftOperation.Participant targetPort(LivingEntity target) {
        return target instanceof ServerPlayer player?FrontierV3OperationPlayers.currentHealth(player):FrontierV3OperationEntityParticipant.nativeObject(target);
    }

    /** Phase alone is insufficient: only a positive unused-operation cancellation withdraws damage authority. */
    static java.util.Optional<FrontierV3OperationReceipt> withdrawPreparation(ServerLevel level,Mob fighter,MeleeStrike strike,MeleeRules rules,
            FrontierV3OperationReceipt.Declaration declaration){
        if(declaration.protocol()!=FrontierV3OperationReceipt.Protocol.MELEE_ATTACK || !declaration.owner().equals(strike.owner())
                || !declaration.operation().equals("strike-"+strike.attemptOrdinal()) || !declaration.fingerprint().equals(strike.toString()))
            throw new IllegalArgumentException("withdrawal lost its exact melee declaration");
        if(!FrontierV3CombatPresentation.reversiblePreparation(level,fighter,strike,rules))return java.util.Optional.empty();
        var cancelled=FrontierV3MinecraftOperation.cancelUnattempted(level,declaration);
        if(cancelled.isPresent())FrontierV3CombatPresentation.cancel(level,fighter,strike);
        return cancelled;
    }

    private static boolean attempt(Mob body,MeleeStrike strike){
        var receipt=body.getPersistentData().getCompound(ATTEMPT);
        return receipt.getString("owner").equals(strike.owner().value())&&receipt.getLong("ordinal")==strike.attemptOrdinal();
    }
    private FrontierV3CombatExecutor(){}
}
