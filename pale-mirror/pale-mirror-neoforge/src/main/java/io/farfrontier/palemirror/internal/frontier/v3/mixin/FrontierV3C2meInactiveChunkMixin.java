package io.farfrontier.palemirror.internal.frontier.v3.mixin;

import io.farfrontier.palemirror.internal.frontier.v3.FrontierV3InactiveChunkAccess;
import java.lang.ref.WeakReference;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkLevel;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.world.level.chunk.ImposterProtoChunk;
import org.spongepowered.asm.mixin.*;

/** Retain no chunk lifetime beyond the engine holder; only mark its exact downgrade image. */
@Pseudo
@Mixin(targets = "com.ishland.c2me.rewrites.chunksystem.common.NewChunkHolderVanillaInterface", remap = false)
abstract class FrontierV3C2meInactiveChunkMixin implements FrontierV3InactiveChunkAccess {
    @Unique private WeakReference<ImposterProtoChunk> frontierV3$sourceImage = new WeakReference<>(null);

    @Override public void frontierV3$sourceDowngraded() {
        var chunk = ((ChunkHolder) (Object) this).getLatestChunk();
        frontierV3$sourceImage = new WeakReference<>(chunk instanceof ImposterProtoChunk image ? image : null);
    }

    @Override public ImposterProtoChunk frontierV3$inactiveSourceImage() {
        var holder = (ChunkHolder) (Object) this;
        // In this C2ME adapter these are target and completed current status.
        // A cancellation or pending FULL transition cannot authorize COLD work.
        if (ChunkLevel.fullStatus(holder.getTicketLevel()) != FullChunkStatus.INACCESSIBLE
                || ChunkLevel.fullStatus(holder.getQueueLevel()) != FullChunkStatus.INACCESSIBLE) return null;
        var image = frontierV3$sourceImage.get();
        return image != null && holder.getLatestChunk() == image ? image : null;
    }
}
