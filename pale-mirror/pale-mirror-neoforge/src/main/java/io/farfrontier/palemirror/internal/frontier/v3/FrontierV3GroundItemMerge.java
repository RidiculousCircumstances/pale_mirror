package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.registries.BuiltInRegistries;

/** Causal native merge adapter. Untracked stock cannot acquire title by proximity; live pickups retain their UUID. */
public final class FrontierV3GroundItemMerge {
    private static final ThreadLocal<java.util.UUID> NATIVE_MERGE = new ThreadLocal<>();
    private FrontierV3GroundItemMerge() { }
    public static boolean before(ItemEntity destination, ItemStack destinationStack, ItemEntity source, ItemStack sourceStack, Runnable nativeMerge) {
        if (source.getUUID().equals(NATIVE_MERGE.get())) return true;
        if (!(source.level() instanceof ServerLevel level) || !FrontierV3PhysicalWorld.isPhysical(level)) return true;
        if(FrontierV3OwnedExactAddress.declared(sourceStack) || FrontierV3OwnedExactAddress.declared(destinationStack))return false;
        if(FrontierV3OwnedGroundAddress.declared(source) || FrontierV3OwnedGroundAddress.declared(destination)) {
            var service=FrontierV3PersistentHosts.stockNative(level);
            if(!FrontierV3ServerLifecycle.stopping(level.getServer()) && service!=null)
                FrontierV3OwnedGroundCallbacks.merge(level,service,destination,destinationStack,source,sourceStack,()-> {
                    var parent=NATIVE_MERGE.get();NATIVE_MERGE.set(source.getUUID());
                    try {nativeMerge.run();}finally {if(parent==null)NATIVE_MERGE.remove();else NATIVE_MERGE.set(parent);}
                });
            return false;
        }
        return true;
    }

}
