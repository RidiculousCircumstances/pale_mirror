package io.farfrontier.palemirror.internal.frontier.v3;

import net.minecraft.world.level.chunk.ImposterProtoChunk;

/** C2ME's completed FULL downgrade, not an arbitrary prefetched proto chunk. */
public interface FrontierV3InactiveChunkAccess {
    void frontierV3$sourceDowngraded();
    ImposterProtoChunk frontierV3$inactiveSourceImage();
}
