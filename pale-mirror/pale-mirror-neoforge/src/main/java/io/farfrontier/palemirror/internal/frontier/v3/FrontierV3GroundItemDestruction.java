package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import java.util.*;

/** Exact removal callback. Chunk departure, a witnessed merge and courier pickup are not destruction. */
public final class FrontierV3GroundItemDestruction {
    private static final ThreadLocal<UUID> CONSUMED_REMOVAL = new ThreadLocal<>();
    private static final ThreadLocal<UUID> NATIVE_REMOVAL = new ThreadLocal<>();
    /** Only an effect executor may remove the empty source of its retained causal witness. */
    public static void discardConsumed(ItemEntity entity) {
        if (!entity.getItem().isEmpty()) throw new IllegalArgumentException("consumed ground source is not empty");
        if (CONSUMED_REMOVAL.get() != null) throw new IllegalStateException("nested ground source removal");
        CONSUMED_REMOVAL.set(entity.getUUID());
        try { entity.discard(); } finally { CONSUMED_REMOVAL.remove(); }
    }
    static void nativeRemoval(ItemEntity entity,Runnable callback) {
        var parent=NATIVE_REMOVAL.get();NATIVE_REMOVAL.set(entity.getUUID());
        try {callback.run();}finally {if(parent==null)NATIVE_REMOVAL.remove();else NATIVE_REMOVAL.set(parent);}
    }
    public static boolean before(Entity nativeEntity, Entity.RemovalReason reason) {
        if (!(nativeEntity instanceof ItemEntity entity) || entity.isRemoved()
                || reason != Entity.RemovalReason.KILLED && reason != Entity.RemovalReason.DISCARDED
                || !(entity.level() instanceof ServerLevel level) || !FrontierV3PhysicalWorld.isPhysical(level)) return true;
        boolean active = !FrontierV3ServerLifecycle.stopping(level.getServer());
        if(entity.getUUID().equals(NATIVE_REMOVAL.get()) || entity.getUUID().equals(CONSUMED_REMOVAL.get()) && entity.getItem().isEmpty())return true;
        if(FrontierV3OwnedExactAddress.declared(entity.getItem())) {
            var loss=FrontierV3PersistentHosts.exactLoss(level);
            if(active && loss!=null)loss.request(entity,reason);
            return false; // The original callback waits for this exact item's persisted loss intention.
        }
        if(FrontierV3OwnedGroundAddress.declared(entity)) {
            var service=FrontierV3PersistentHosts.stockNative(level);
            if(active && service!=null)service.removal(entity,reason);
            return false;
        }
        return true;
    }

    private FrontierV3GroundItemDestruction() { }
}
