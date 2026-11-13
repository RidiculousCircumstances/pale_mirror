package io.farfrontier.palemirror.internal.frontier.v3.mixin;

import io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ServerLifecycle;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** ItemTossEvent runs after removeFromSelected; refusal must precede that removal. */
@Mixin(ServerPlayer.class)
abstract class FrontierV3PlayerDropMixin {
    @Inject(method="drop(Z)Z",at=@At("HEAD"),cancellable=true)
    private void frontierV3$holdUnadoptedDrop(boolean wholeStack,CallbackInfoReturnable<Boolean> callback) {
        var player=(ServerPlayer)(Object)this;
        if(FrontierV3ServerLifecycle.holdExactItemDrop(player.getInventory().getSelected())) {
            player.containerMenu.broadcastFullState();callback.setReturnValue(false);
        }
    }
}
