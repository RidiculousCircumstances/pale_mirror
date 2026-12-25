package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Encloses Minecraft's actual ground-to-inventory callback. A partial pickup is
 * an applied handoff even though Vanilla returns false while the entity survives. */
public final class FrontierV3GroundInventoryPickup {
    private FrontierV3GroundInventoryPickup() { }
    public static boolean add(Container destination, ItemEntity source, BooleanSupplier nativePickup) {
        if (!(source.level() instanceof ServerLevel level) || !FrontierV3PhysicalWorld.isPhysical(level)) return nativePickup.getAsBoolean();
        if(FrontierV3OwnedExactAddress.declared(source.getItem()))return false; // Exact container ingress needs its own admitted owner transition.
        if(FrontierV3OwnedGroundAddress.declared(source)) {
            var service=FrontierV3PersistentHosts.stockNative(level);
            return !FrontierV3ServerLifecycle.stopping(level.getServer()) && service!=null
                    && FrontierV3OwnedGroundCallbacks.inventory(level,service,destination,source,nativePickup);
        }
        return nativePickup.getAsBoolean();
    }

}
