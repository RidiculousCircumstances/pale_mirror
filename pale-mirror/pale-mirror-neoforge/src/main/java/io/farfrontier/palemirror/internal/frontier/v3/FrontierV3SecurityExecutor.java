package io.farfrontier.palemirror.internal.frontier.v3;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.security.*;
import io.farfrontier.palemirror.frontier.v3.process.ActorMovementProcess;
import io.farfrontier.palemirror.frontier.v3.process.ActivityInterruptionPlanner;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.InteractionHand;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import java.util.*;

/** Native sensors and melee effects. Movement is exclusively guard missions through UAE/navigation. */
public final class FrontierV3SecurityExecutor {
    private static final int MAX_GUARDS_PER_PASS=32;
    private static final Map<ServerLevel,Integer> OBSERVATION_CURSOR=new WeakHashMap<>();
    private static final Map<ServerLevel,Long> NEXT_OBSERVATION_TICK=new WeakHashMap<>();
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
