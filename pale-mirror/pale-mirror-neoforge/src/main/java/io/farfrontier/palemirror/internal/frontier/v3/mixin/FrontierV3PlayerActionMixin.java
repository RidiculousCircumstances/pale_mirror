package io.farfrontier.palemirror.internal.frontier.v3.mixin;

import io.farfrontier.palemirror.internal.frontier.v3.FrontierV3BlockBreakProgress;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Captures the authoritative server receipt before vanilla mutates the physical block. */
@Mixin(ServerPlayerGameMode.class)
abstract class FrontierV3PlayerActionMixin implements FrontierV3BlockBreakProgress {
    @com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod(method="destroyBlock")
    private boolean frontierV3$prepareCompleteDestruction(BlockPos position,
            com.llamalad7.mixinextras.injector.wrapoperation.Operation<Boolean> original) {
        return io.farfrontier.palemirror.internal.frontier.v3.FrontierV3PlayerNativeInputs.destroy(player,level,position,() -> original.call(position));
    }
    @Shadow protected ServerPlayer player;
    @Shadow protected ServerLevel level;
    @Shadow private boolean isDestroyingBlock;
    @Shadow private BlockPos destroyPos;
    @Shadow private boolean hasDelayedDestroy;
    @Shadow private BlockPos delayedDestroyPos;

    @Override
    public boolean frontierV3$isMining(BlockPos position) {
        return isDestroyingBlock && position.equals(destroyPos)
                || hasDelayedDestroy && position.equals(delayedDestroyPos);
    }



}
