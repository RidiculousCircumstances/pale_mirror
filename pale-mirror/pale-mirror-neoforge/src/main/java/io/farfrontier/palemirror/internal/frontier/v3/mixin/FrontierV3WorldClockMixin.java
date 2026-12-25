package io.farfrontier.palemirror.internal.frontier.v3.mixin;

import io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ServerLifecycle;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerLevel.class)
abstract class FrontierV3WorldClockMixin {
    @Inject(method = "tickTime", at = @At("HEAD"), cancellable = true)
    private void frontierV3$holdClockDuringOwnerRecovery(CallbackInfo callback) {
        var level = (ServerLevel) (Object) this;
        // Non-Overworld levels read this shared saved clock through DerivedLevelData.
        if (level.dimension().equals(Level.OVERWORLD) && FrontierV3ServerLifecycle.holdsRecoveryClock(level.getServer())) {
            callback.cancel();
        }
    }
}
