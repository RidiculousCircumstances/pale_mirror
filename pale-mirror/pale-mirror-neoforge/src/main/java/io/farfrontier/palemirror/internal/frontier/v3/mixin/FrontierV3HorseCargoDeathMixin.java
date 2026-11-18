package io.farfrontier.palemirror.internal.frontier.v3.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ServerLifecycle;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A retained body fatality hands its declared cargo to the stock owner.
 * Saddle and unrelated animals retain their ordinary native loot. */
@Mixin(AbstractHorse.class)
abstract class FrontierV3HorseCargoDeathMixin {
    @WrapOperation(method = "dropEquipment", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/SimpleContainer;getItem(I)Lnet/minecraft/world/item/ItemStack;"), require = 1)
    private ItemStack frontierV3$retainCargo(SimpleContainer inventory, int slot, Operation<ItemStack> original) {
        var horse = (AbstractHorse) (Object) this;
        if (slot > 0 && horse.level() instanceof ServerLevel level && FrontierV3ServerLifecycle.holdsAttachedDeath(level, horse)) return ItemStack.EMPTY;
        return original.call(inventory, slot);
    }
}
