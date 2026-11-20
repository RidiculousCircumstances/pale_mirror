package io.farfrontier.palemirror.internal.frontier.v3.mixin;

import io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ServerLifecycle;
import io.farfrontier.palemirror.internal.frontier.v3.FrontierV3MenuIdentity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Server-thread transaction boundary for a managed depot's familiar vanilla chest UI. */
@Mixin(AbstractContainerMenu.class)
abstract class FrontierV3DepotMenuClickMixin implements FrontierV3MenuIdentity {
    @Unique private final long frontierV3$menuIncarnation = FrontierV3MenuIdentity.allocate();
    @Override public long frontierV3$menuIncarnation() { return frontierV3$menuIncarnation; }
    @Inject(method = "clicked", at = @At("HEAD"), cancellable = true)
    private void frontierV3$beforeDepotClick(int slot, int button, ClickType kind,
                                              Player player, CallbackInfo callback) {
        if (!(player instanceof ServerPlayer serverPlayer)) return;
        if(FrontierV3ServerLifecycle.admittedExactMenuDrop(serverPlayer,
                (AbstractContainerMenu)(Object)this,slot,button,kind))return;
        if(io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ServerLifecycle.holdExactMenuDrop(
                serverPlayer,(AbstractContainerMenu)(Object)this,slot,button,kind)) {
            ((AbstractContainerMenu)(Object)this).broadcastFullState();callback.cancel();return;
        }
        if(FrontierV3ServerLifecycle.admittedExactMenuMove(serverPlayer,(AbstractContainerMenu)(Object)this,slot,button,kind))return;
        if(FrontierV3ServerLifecycle.holdExactMenuMove(serverPlayer,(AbstractContainerMenu)(Object)this,slot,button,kind)) {
            ((AbstractContainerMenu)(Object)this).broadcastFullState();callback.cancel();return;
        }
        if(FrontierV3ServerLifecycle.admittedQuantityMenuMove(serverPlayer,(AbstractContainerMenu)(Object)this,slot,button,kind))return;
        if(FrontierV3ServerLifecycle.holdQuantityMenuMove(serverPlayer,(AbstractContainerMenu)(Object)this,slot,button,kind)) {
            ((AbstractContainerMenu)(Object)this).broadcastFullState();callback.cancel();
        }
    }
}
