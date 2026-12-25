package io.farfrontier.palemirror.internal.frontier.v3.mixin;

import io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ServerLifecycle;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Prevent ambient actors from being stored in ProtoChunks before the join firewall runs. */
@Mixin(NoiseBasedChunkGenerator.class)
abstract class FrontierV3NativeMobGenerationMixin {
    @Inject(method="spawnOriginalMobs",at=@At("HEAD"),cancellable=true,require=1)
    private void frontierV3$sterileInitialMobs(WorldGenRegion region,CallbackInfo callback) {
        if(FrontierV3ServerLifecycle.ownsPhysicalWorld(region.getLevel().getServer()))callback.cancel();
    }
}
