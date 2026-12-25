package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.*;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import java.util.*;

/** Vanilla drop adapter: the exact source slot and actual spawned entity, not proximity matching. */
public final class FrontierV3ContainerDrops {
    private FrontierV3ContainerDrops() { }
    public static void drop(Level level, double x, double y, double z, ItemStack stack, Container container) {
        if (stack.isEmpty() || !(level instanceof ServerLevel server) || !FrontierV3PhysicalWorld.isPhysical(server)) {
            Containers.dropItemStack(level, x, y, z, stack); return;
        }
        var owned=FrontierV3PersistentHosts.exactMenuMove(server);
        if(owned!=null && owned.drop(server,container,stack))return;
        var provider=FrontierV3ItemHandlerStorage.entity(container);
        if(FrontierV3OwnedExactAddress.declared(stack) || owned!=null && provider!=null && owned.owns(server,provider.getBlockPos()))
            throw new IllegalStateException("owned storage drop has no admitted provider-removal context");
        Containers.dropItemStack(level,x,y,z,stack);
    }
    public static boolean addFreshEntity(Level level, Entity entity) {
        return FrontierV3OwnedExactMenuMove.captureDrop(level,entity) || level.addFreshEntity(entity);
    }

}
