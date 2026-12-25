package io.farfrontier.palemirror.internal.frontier.v3.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Dynamic;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Lithium's FULL/create=false lookup can still wait for C2ME's pending chunk
 * admission. A loaded-existing lookup must not enter that wait from a native
 * effect whose owner is itself a prerequisite of admission. */
@Mixin(Level.class)
abstract class FrontierV3LithiumLoadedBlockEntityMixin {
    @Dynamic("Optional method contributed by Lithium's block_entity_retrieval mixin")
    @Inject(method = "lithium$getLoadedExistingBlockEntity", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void frontierV3$onlyAlreadyLoaded(BlockPos position, CallbackInfoReturnable<BlockEntity> reply) {
        if ((Object) this instanceof ServerLevel level && (!level.getServer().isSameThread()
                || level.getChunkSource().getChunkNow(position.getX() >> 4, position.getZ() >> 4) == null))
            reply.setReturnValue(null);
    }
}
