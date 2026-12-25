package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.FrontierPayload;
import io.farfrontier.palemirror.frontier.v3.model.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import java.util.*;

/** Native slot -> item-entity transfer. Resource owners supply the admitted slot and
 * canonical consequence; the adapter never classifies their work or death state. */
final class FrontierV3EntityResourceDropOperation {
    private FrontierV3EntityResourceDropOperation() { }
    static ResourceCustody.Ground ground(ItemEntity drop) {
        var position = drop.blockPosition();
        return new ResourceCustody.Ground(drop.getUUID(), new BlockPosition(position.getX(), position.getY(), position.getZ()));
    }

    /** One shared native slot-to-entity actuator for both legacy and independent resource owners. */
    static FrontierV3NativeEffect effect(ServerLevel level, Mob body, ActorItemSlot slot, ItemStack witness, ItemEntity drop) {
        var before = witness.copy(); var after = drop.getItem().copy();
        if (before.isEmpty() || !ItemStack.isSameItem(before, after) || before.getCount() != after.getCount())
            throw new IllegalArgumentException("resource drop changed the admitted item kind or count");
        return FrontierV3NativeEffect.refusing(() -> {
            if (!level.addFreshEntity(drop)) return false;
            if (!ItemStack.matches(before, FrontierV3ActorResourceSlots.get(body, slot))
                    || level.getEntity(drop.getUUID()) != drop || drop.isRemoved() || !ItemStack.matches(after, drop.getItem()))
                throw new IllegalStateException("resource endpoints changed during native drop admission");
            FrontierV3ActorResourceSlots.set(body, slot, ItemStack.EMPTY); return true;
        }, () -> !drop.isAddedToLevel() && level.getEntity(drop.getUUID()) == null
                && ItemStack.matches(before, FrontierV3ActorResourceSlots.get(body, slot)));
    }
    static boolean completed(ServerLevel level, Mob body, ActorItemSlot slot, ItemEntity drop, ItemStack after) {
        return FrontierV3ActorResourceSlots.get(body, slot).isEmpty() && level.getEntity(drop.getUUID()) == drop && !drop.isRemoved() && ItemStack.matches(after, drop.getItem());
    }

}
