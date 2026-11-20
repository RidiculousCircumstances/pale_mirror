package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.internal.frontier.v3.mixin.FrontierV3UnloadingTerrainAccessor;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Ordered, flushed no-load terrain reads; no cached image grants authority across a native write. */
public final class FrontierV3StoredTerrainInspection {
    private static final Map<ServerLevel, Long> WRITES = new WeakHashMap<>();
    private FrontierV3StoredTerrainInspection() { }
    static long epoch(ServerLevel level) { return WRITES.getOrDefault(level, 0L); }
    /** getChunk's managedBlock pumps this queue, not MinecraftServer's TickTasks.
     * A chunk-load prerequisite must use it to remain runnable during a synchronous load. */
    static java.util.concurrent.Executor loadExecutor(ServerLevel level) {
        return ((FrontierV3UnloadingTerrainAccessor) level.getChunkSource().chunkMap).frontierV3$getMainThreadExecutor();
    }
    public static void wrote(ServerLevel level) { WRITES.put(level, Math.incrementExact(epoch(level))); }
    static boolean unloaded(ServerLevel level, ChunkPos column) {
        var ownership = (FrontierV3UnloadingTerrainAccessor) level.getChunkSource().chunkMap;
        // C2ME replaces holder lookup, not the vanilla backing map. Invoke
        // that lookup so an in-flight read cannot masquerade as unloaded.
        return ownership.frontierV3$getUpdatingChunk(column.toLong()) == null
                && !level.getChunkSource().hasChunk(column.x, column.z)
                && !((FrontierV3UnloadingTerrainAccessor) level.getChunkSource().chunkMap)
                    .frontierV3$getPendingUnloads().containsKey(column.toLong());
    }
    static CompletableFuture<Snapshot> inspect(ServerLevel level, ChunkPos column) {
        if (!unloaded(level, column)) throw new IllegalArgumentException("stored terrain inspection requires an unloaded column");
        var storage = level.getChunkSource().chunkMap;
        long before = epoch(level);
        // execute() may run inline on this thread; tell() always queues. In
        // C2ME a flush drains its own worker queue, so recursively submitting
        // many flushes/read continuations there can overflow the worker stack.
        var main = ((FrontierV3UnloadingTerrainAccessor) storage).frontierV3$getMainThreadExecutor();
        java.util.concurrent.Executor queued = main::tell;
        var access = (FrontierV3TerrainStorageAccess) storage;
        return access.frontierV3$terrainReads().read(new ReadKey(column, before), () -> access.frontierV3$synchronizeTerrain(before, queued)
                .thenComposeAsync(ignored -> storage.read(column), queued)
                .thenApplyAsync(raw -> new Snapshot(column, raw, before), queued));
    }
    public record ReadKey(ChunkPos column, long writeEpoch) { }
    public record Snapshot(ChunkPos column, Optional<CompoundTag> data, long writeEpoch) {
        public Snapshot {
            data = data.map(CompoundTag::copy);
            data.ifPresent(tag -> {
                if (!tag.contains("xPos", Tag.TAG_INT) || !tag.contains("zPos", Tag.TAG_INT)
                        || tag.getInt("xPos") != column.x || tag.getInt("zPos") != column.z)
                    throw new IllegalArgumentException("stored terrain has a foreign column address");
            });
        }
        // The shared private image is never exposed for a reader to mutate.
        // Copy on consumption, not once per outstanding container request.
        @Override public Optional<CompoundTag> data() { return data.map(CompoundTag::copy); }
        boolean hasData() { return data.isPresent(); }
        boolean current(ServerLevel level) { return epoch(level) == writeEpoch && unloaded(level, column); }
    }
}
