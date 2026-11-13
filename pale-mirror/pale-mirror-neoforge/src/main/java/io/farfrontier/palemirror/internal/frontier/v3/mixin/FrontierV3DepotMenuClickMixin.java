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
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Server-thread transaction boundary for a managed depot's familiar vanilla chest UI. */
@Mixin(AbstractContainerMenu.class)
abstract class FrontierV3DepotMenuClickMixin implements FrontierV3MenuIdentity {
    @Unique private final long frontierV3$menuIncarnation = FrontierV3MenuIdentity.allocate();
    @Override public long frontierV3$menuIncarnation() { return frontierV3$menuIncarnation; }
    @Unique private boolean frontierV3$managedDepotClick;
    @Invoker("doClick") protected abstract void frontierV3$nativeClick(int slot, int button, ClickType kind, Player player);
    @Redirect(method = "clicked", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/inventory/AbstractContainerMenu;doClick(IILnet/minecraft/world/inventory/ClickType;Lnet/minecraft/world/entity/player/Player;)V"))
    private void frontierV3$durableNativeClick(AbstractContainerMenu menu, int slot, int button, ClickType kind, Player player) {
        if (!frontierV3$managedDepotClick) { frontierV3$nativeClick(slot, button, kind, player); return; }
        FrontierV3ServerLifecycle.performDepotMenuClick((ServerPlayer) player, menu,
                () -> frontierV3$nativeClick(slot, button, kind, player));
    }

    @Inject(method = "clicked", at = @At("HEAD"), cancellable = true)
    private void frontierV3$beforeDepotClick(int slot, int button, ClickType kind,
                                              Player player, CallbackInfo callback) {
        frontierV3$managedDepotClick = false;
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
        var disposition = FrontierV3ServerLifecycle.beforeDepotMenuClick(serverPlayer,
                (AbstractContainerMenu) (Object) this, slot, button, kind);
        if (disposition == FrontierV3ServerLifecycle.DepotClickDisposition.REJECTED) {
            callback.cancel(); return;
        }
        frontierV3$managedDepotClick = disposition == FrontierV3ServerLifecycle.DepotClickDisposition.ACCEPTED;
    }

    @Inject(method = "clicked", at = @At("RETURN"))
    private void frontierV3$afterDepotClick(int slot, int button, ClickType kind,
                                             Player player, CallbackInfo callback) {
        if (frontierV3$managedDepotClick && player instanceof ServerPlayer serverPlayer)
            FrontierV3ServerLifecycle.afterDepotMenuClick(serverPlayer, (AbstractContainerMenu) (Object) this);
        frontierV3$managedDepotClick = false;
    }
}
