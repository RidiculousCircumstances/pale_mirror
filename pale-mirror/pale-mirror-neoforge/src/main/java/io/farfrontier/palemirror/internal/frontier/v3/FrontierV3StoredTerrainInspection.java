package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.internal.frontier.v3.mixin.FrontierV3UnloadingTerrainAccessor;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ImposterProtoChunk;
import net.minecraft.world.level.chunk.storage.ChunkSerializer;
import java.lang.ref.WeakReference;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** No-load terrain reads fenced by storage writes and native residency. */
public final class FrontierV3StoredTerrainInspection {
    private static final Epochs<ServerLevel> WRITES = new Epochs<>();
    private FrontierV3StoredTerrainInspection() { }
    static long epoch(ServerLevel level) { return WRITES.epoch(level); }
    /** getChunk's managedBlock pumps this queue, not MinecraftServer's TickTasks.
     * A chunk-load prerequisite must use it to remain runnable during a synchronous load. */
    static java.util.concurrent.Executor loadExecutor(ServerLevel level) {
        return ((FrontierV3UnloadingTerrainAccessor) level.getChunkSource().chunkMap).frontierV3$getMainThreadExecutor();
    }
    public static void wrote(ServerLevel level, ChunkPos column) { WRITES.wrote(level, column); }
    static boolean unloaded(ServerLevel level, ChunkPos column) {
        var ownership = (FrontierV3UnloadingTerrainAccessor) level.getChunkSource().chunkMap;
        // C2ME replaces holder lookup, not the vanilla backing map. Invoke
        // that lookup so an in-flight read cannot masquerade as unloaded.
        return ownership.frontierV3$getUpdatingChunk(column.toLong()) == null
                && !level.getChunkSource().hasChunk(column.x, column.z)
                && !((FrontierV3UnloadingTerrainAccessor) level.getChunkSource().chunkMap)
                    .frontierV3$getPendingUnloads().containsKey(column.toLong());
    }
    /** An inactive prior-FULL image can remain in C2ME for neighbor lighting.
     * It is not a live source, and reading an older disk image would be wrong. */
    static boolean coldReadable(ServerLevel level, ChunkPos column) {
        return unloaded(level, column) || inactiveHolder(level, column) != null;
    }
    private static ChunkHolder inactiveHolder(ServerLevel level, ChunkPos column) {
        var ownership = (FrontierV3UnloadingTerrainAccessor) level.getChunkSource().chunkMap;
        var holder = ownership.frontierV3$getUpdatingChunk(column.toLong());
        return holder instanceof FrontierV3InactiveChunkAccess inactive && inactive.frontierV3$inactiveSourceImage() != null
                && !level.getChunkSource().hasChunk(column.x, column.z)
                && !ownership.frontierV3$getPendingUnloads().containsKey(column.toLong()) ? holder : null;
    }
    static CompletableFuture<Snapshot> inspect(ServerLevel level, ChunkPos column) {
        var storage = level.getChunkSource().chunkMap;
        var stamp = WRITES.stamp(level, column);
        var holder = inactiveHolder(level, column);
        var access = (FrontierV3TerrainStorageAccess) storage;
        if (holder != null) {
            if (!level.getServer().isSameThread()) throw new IllegalStateException("inactive source serialization requires the native owner thread");
            var image = ((FrontierV3InactiveChunkAccess) holder).frontierV3$inactiveSourceImage();
            var origin = new NativeImage(holder, image);
            return access.frontierV3$terrainReads().read(new ReadKey(column, stamp, origin), () -> {
                FrontierV3ChunkTrace.record(level, column, "INACTIVE_SOURCE_READ", null);
                return CompletableFuture.completedFuture(new Snapshot(column,
                        Optional.of(ChunkSerializer.write(level, image.getWrapped())), stamp, origin));
            });
        }
        if (!unloaded(level, column)) throw new IllegalArgumentException("stored terrain inspection requires an inactive column");
        long before = epoch(level);
        // execute() may run inline on this thread; tell() always queues. In
        // C2ME a flush drains its own worker queue, so recursively submitting
        // many flushes/read continuations there can overflow the worker stack.
        var main = ((FrontierV3UnloadingTerrainAccessor) storage).frontierV3$getMainThreadExecutor();
        java.util.concurrent.Executor queued = main::tell;
        return access.frontierV3$terrainReads().read(new ReadKey(column, stamp), () -> access.frontierV3$synchronizeTerrain(before, queued)
                .thenComposeAsync(ignored -> {
                    FrontierV3ChunkTrace.record(level, column, "STORED_READ", null);
                    return storage.read(column);
                }, queued)
                .thenApplyAsync(raw -> new Snapshot(column, raw, stamp), queued));
    }
    /** Identity retained by the snapshot/read future, never saved or inferred. */
    static final class ColumnStamp { }
    /** Guava weak values retain invalidation only for actual live readers. A
     * write to an unobserved column allocates no column history. The separate
     * global epoch still orders shared native flushes, never snapshot validity. */
    static final class Epochs<K> {
        private static final class Counter {
            long epoch;
            final com.google.common.cache.Cache<ChunkPos,ColumnStamp> columns=
                    com.google.common.cache.CacheBuilder.newBuilder().weakValues().build();
        }
        private final Map<K,Counter> levels=new WeakHashMap<>();
        synchronized long epoch(K level) {
            var counter=levels.get(level);return counter==null ? 0L : counter.epoch;
        }
        synchronized ColumnStamp stamp(K level,ChunkPos column) {
            var counter=levels.computeIfAbsent(Objects.requireNonNull(level),ignored->new Counter());
            var stamp=counter.columns.getIfPresent(column);
            if(stamp==null){stamp=new ColumnStamp();counter.columns.put(column,stamp);}
            return stamp;
        }
        synchronized void wrote(K level,ChunkPos column) {
            var counter=levels.computeIfAbsent(Objects.requireNonNull(level),ignored->new Counter());
            counter.epoch=Math.incrementExact(counter.epoch);counter.columns.invalidate(column);
        }
        synchronized boolean current(K level,ChunkPos column,ColumnStamp stamp) {
            var counter=levels.get(level);
            return counter!=null && counter.columns.getIfPresent(column)==Objects.requireNonNull(stamp);
        }
    }
    /** Cache keys must not keep Minecraft chunks alive after their last reader. */
    private static final class NativeImage {
        private final WeakReference<ChunkHolder> holder;
        private final WeakReference<ImposterProtoChunk> image;
        private final int hash;
        NativeImage(ChunkHolder holder, ImposterProtoChunk image) {
            this.holder = new WeakReference<>(Objects.requireNonNull(holder));
            this.image = new WeakReference<>(Objects.requireNonNull(image));
            hash = 31 * System.identityHashCode(holder) + System.identityHashCode(image);
        }
        boolean current(ServerLevel level, ChunkPos column) {
            var expected = holder.get(); var captured = image.get();
            return expected != null && captured != null && inactiveHolder(level, column) == expected
                    && ((FrontierV3InactiveChunkAccess) expected).frontierV3$inactiveSourceImage() == captured;
        }
        @Override public int hashCode() { return hash; }
        @Override public boolean equals(Object other) {
            if (this == other) return true;
            var ownHolder = holder.get(); var ownImage = image.get();
            return other instanceof NativeImage that && ownHolder != null && ownImage != null
                    && ownHolder == that.holder.get() && ownImage == that.image.get();
        }
    }
    public record ReadKey(ChunkPos column, ColumnStamp stamp, NativeImage origin) {
        public ReadKey(ChunkPos column, ColumnStamp stamp) { this(column, stamp, null); }
        public ReadKey { Objects.requireNonNull(column); Objects.requireNonNull(stamp); }
    }
    public record Snapshot(ChunkPos column, Optional<CompoundTag> data, ColumnStamp stamp, NativeImage origin) {
        public Snapshot(ChunkPos column, Optional<CompoundTag> data, ColumnStamp stamp) { this(column, data, stamp, null); }
        public Snapshot {
            Objects.requireNonNull(column); Objects.requireNonNull(stamp);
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
        boolean current(ServerLevel level) {
            return WRITES.current(level, column, stamp) && (origin == null ? unloaded(level, column) : origin.current(level, column));
        }
    }
}
