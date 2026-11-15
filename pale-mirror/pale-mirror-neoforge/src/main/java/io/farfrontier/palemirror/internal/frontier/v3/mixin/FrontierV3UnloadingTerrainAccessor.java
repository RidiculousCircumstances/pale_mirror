package io.farfrontier.palemirror.internal.frontier.v3.mixin;

import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.util.thread.BlockableEventLoop;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Native storage ownership and its existing main-thread chunk task queue. */
@Mixin(ChunkMap.class)
public interface FrontierV3UnloadingTerrainAccessor {
    @Accessor("updatingChunkMap") Long2ObjectLinkedOpenHashMap<ChunkHolder> frontierV3$getUpdatingChunks();
    @Accessor("pendingUnloads") Long2ObjectLinkedOpenHashMap<ChunkHolder> frontierV3$getPendingUnloads();
    @Accessor("mainThreadExecutor") BlockableEventLoop<Runnable> frontierV3$getMainThreadExecutor();
}
