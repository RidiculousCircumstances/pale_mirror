package io.farfrontier.palemirror.internal.frontier.v3.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ServerLifecycle;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.animal.horse.AbstractChestedHorse;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(AbstractChestedHorse.class)
abstract class FrontierV3ChestedHorseDeathMixin {
    @WrapOperation(method = "dropEquipment", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/animal/horse/AbstractChestedHorse;hasChest()Z"), require = 1)
    private boolean frontierV3$retainDeclaredCompartment(AbstractChestedHorse horse, Operation<Boolean> original) {
        if (horse.level() instanceof ServerLevel level && FrontierV3ServerLifecycle.holdsAttachedDeath(level, horse)) return false;
        return original.call(horse);
    }
}
