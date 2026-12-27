package io.farfrontier.palemirror.internal.frontier.v3.mixin;

import io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ResidentInventoryPersistence;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Every managed body moves items through the witnessed transfer port, never by autonomous Vanilla pickup.
 * The stored flag cannot hold this rule: Vanilla villagers switch it back on at every load. */
@Mixin(Mob.class)
abstract class FrontierV3ManagedPickupMixin {
    @Inject(method = "canPickUpLoot", at = @At("RETURN"), cancellable = true)
    private void paleMirror$noAutonomousPickup(CallbackInfoReturnable<Boolean> result) {
        if (result.getReturnValueZ() && FrontierV3ResidentInventoryPersistence.declared((Mob) (Object) this)) result.setReturnValue(false);
    }
}
