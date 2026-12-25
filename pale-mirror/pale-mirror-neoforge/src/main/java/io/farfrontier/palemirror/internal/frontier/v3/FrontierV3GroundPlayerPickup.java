package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import java.util.*;

/** Wraps the causal Vanilla inventory add. It never discovers ownership by matching player stacks. */
public final class FrontierV3GroundPlayerPickup {
    private static final class Touch {
        final UUID entity,player;boolean inventory;
        Touch(ItemEntity entity,net.minecraft.world.entity.player.Player player){this.entity=entity.getUUID();this.player=player.getUUID();}
    }
    private static final ThreadLocal<Touch> TOUCH=new ThreadLocal<>();
    public static void touch(ItemEntity entity,net.minecraft.world.entity.player.Player player,Runnable nativeTouch) {
        var parent=TOUCH.get();var current=new Touch(entity,player);TOUCH.set(current);boolean completed=false;
        try {nativeTouch.run();completed=true;}finally {
            if(parent==null)TOUCH.remove();else TOUCH.set(parent);
            if(completed && !current.inventory && FrontierV3OwnedExactAddress.declared(entity.getItem()) && entity.level() instanceof ServerLevel level) {
                var service=FrontierV3PersistentHosts.exactPickup(level);if(service!=null)service.denied(entity,current.player);
            }
            if(completed && !current.inventory && FrontierV3OwnedGroundAddress.declared(entity) && entity.level() instanceof ServerLevel level) {
                var service=FrontierV3PersistentHosts.stockNative(level);if(service!=null)service.nativePickupDenied(entity,current.player);
            }
        }
    }
    public static boolean add(ItemEntity entity, Inventory inventory, ItemStack stack) {
        var touch=TOUCH.get();if(touch!=null && touch.entity.equals(entity.getUUID()) && touch.player.equals(inventory.player.getUUID()))touch.inventory=true;
        if (!(entity.level() instanceof ServerLevel level) || !FrontierV3PhysicalWorld.isPhysical(level)) return inventory.add(stack);
        boolean active = !FrontierV3ServerLifecycle.stopping(level.getServer());
        if(FrontierV3OwnedExactAddress.declared(stack)) {
            var service=FrontierV3PersistentHosts.exactPickup(level);
            return active && service!=null && service.pickup(level,entity,inventory,stack);
        }
        if(FrontierV3OwnedGroundAddress.declared(entity)) {
            var service=FrontierV3PersistentHosts.stockNative(level);
            return active && service!=null
                    && FrontierV3OwnedGroundCallbacks.player(level,service,entity,inventory,stack);
        }
        return inventory.add(stack);
    }

    /** Ordinary Vanilla add(-1): main slots, matching offhand, never an empty offhand or armour slot. */
    static int capacity(Inventory inventory, ItemStack source) {
        int result = 0;
        for (var destination : inventory.items) result = Math.addExact(result, capacity(inventory, source, destination, true));
        result = Math.addExact(result, capacity(inventory, source, inventory.getItem(40), false));
        return result;
    }
    private static int capacity(Inventory inventory, ItemStack source, ItemStack destination, boolean emptyAllowed) {
        if (destination.isEmpty()) return emptyAllowed ? inventory.getMaxStackSize(source) : 0;
        return destination.isStackable() && ItemStack.isSameItemSameComponents(source, destination)
                ? Math.max(0, inventory.getMaxStackSize(destination) - destination.getCount()) : 0;
    }
    private FrontierV3GroundPlayerPickup() { }
}
