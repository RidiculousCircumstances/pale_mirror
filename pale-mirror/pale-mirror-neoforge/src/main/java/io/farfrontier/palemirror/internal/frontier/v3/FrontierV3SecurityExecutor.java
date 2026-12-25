package io.farfrontier.palemirror.internal.frontier.v3;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Enemy;

/** Native damage ingress for the current independent resident security owner. */
public final class FrontierV3SecurityExecutor {
    public static void observedDamage(ServerLevel level,LivingEntity victim,Entity attacker,float damage) {
        if(!(attacker instanceof ServerPlayer) && !(attacker instanceof Enemy) || damage<=0 || !FrontierV3PhysicalWorld.isPhysical(level))return;
        if(FrontierV3ServerLifecycle.stopping(level.getServer()))return;
        var declaration=FrontierV3ActorCarrierComposition.declaredBy(victim).orElse(null);
        if(declaration==null || declaration.owner()!=FrontierV3ActorCarrierComposition.Owner.ACTOR_BODY)return;
        var independent=FrontierV3PersistentHosts.security(level);
        if(independent!=null)independent.observedDamage(level,victim,attacker,damage);
    }

    private FrontierV3SecurityExecutor(){}
}
