package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.chunk.storage.ChunkSerializer;
import net.minecraft.world.level.levelgen.Heightmap;

/** One before-FULL boundary. Raw neighbor reads retain COLD ownership. The
 * engine owns this private chunk until its ordinary publication/downgrade; no
 * admission callback waits for getChunkNow or creates another chunk ticket. */
final class FrontierV3SourceChunkAdmission {
    private FrontierV3SourceChunkAdmission() { }
    static CompletableFuture<Void> prepare(ServerLevel level, ChunkAccess privateChunk) {
        var executor = FrontierV3StoredTerrainInspection.loadExecutor(level);
        return CompletableFuture.supplyAsync(() -> {
            if (!FrontierV3PersistentHosts.hasSourceScope(level, privateChunk.getPos())) {
                FrontierV3ChunkTrace.record(level, privateChunk.getPos(), "ADMISSION_SKIPPED", null);
                return null;
            }
            FrontierV3ChunkTrace.record(level, privateChunk.getPos(), "ADMISSION_REQUIRED", null);
            // Invalidate reads even if FULL reuses the same cached LevelChunk
            // and has not autosaved since its previous inactive incarnation.
            FrontierV3StoredTerrainInspection.wrote(level, privateChunk.getPos());
            var target = privateChunk instanceof ImposterProtoChunk wrapped ? wrapped.getWrapped() : privateChunk;
            // Saved FULL chunks retain block-entity NBT in their one-shot
            // post-load processor. Hydrate that private image before taking
            // its snapshot; normal FULL conversion will not run it twice.
            if (target instanceof LevelChunk full) full.runPostLoad();
            return new Image(target, ChunkSerializer.write(level, target));
        }, executor).thenComposeAsync(image -> {
            if (image == null) return CompletableFuture.completedFuture(null);
            return FrontierV3PersistentHosts.restoreSourceImage(level, privateChunk.getPos(),
                    CompletableFuture.completedFuture(Optional.of(image.before())), image.edits()::put)
                    .thenComposeAsync(restored -> {
                        image.apply(level, restored.orElseThrow(() -> new IllegalStateException("source admission lost its private image")));
                        if (image.edits().isEmpty()) return CompletableFuture.completedFuture(null);
                        wakeFoliage(level.getGameTime(), image.chunk(), image.edits());
                        // Palette edits bypass level callbacks while the chunk is private.
                        // Refresh geometry/light before the engine makes it accessible.
                        Heightmap.primeHeightmaps(image.chunk(), EnumSet.allOf(Heightmap.Types.class));
                        image.chunk().setLightCorrect(false);
                        return level.getChunkSource().getLightEngine().lightChunk(image.chunk(), false).thenApply(ignored -> null);
                    }, executor);
        }, executor);
    }
    /** A leaf learns that its support is gone from a neighbour update, which a private edit never sends. The native
     * check is queued instead; it runs with the neighbouring chunks loaded and spreads into their part of the crown. */
    static int wakeFoliage(long now, ChunkAccess chunk, Map<BlockPosition, BlockState> edits) {
        var woken = new HashSet<BlockPos>();
        for (var edit : edits.entrySet()) if (edit.getValue().isAir()) {
            var gone = edit.getKey();
            for (var side : net.minecraft.core.Direction.values()) {
                var at = new BlockPos(gone.x() + side.getStepX(), gone.y() + side.getStepY(), gone.z() + side.getStepZ());
                if (at.getX() >> 4 != chunk.getPos().x || at.getZ() >> 4 != chunk.getPos().z || chunk.isOutsideBuildHeight(at)) continue;
                var state = chunk.getBlockState(at);
                if (state.getBlock() instanceof net.minecraft.world.level.block.LeavesBlock && woken.add(at)
                        && !chunk.getBlockTicks().hasScheduledTick(at, state.getBlock()))
                    chunk.getBlockTicks().schedule(new net.minecraft.world.ticks.ScheduledTick<>(state.getBlock(), at, now + 1, woken.size()));
            }
        }
        return woken.size();
    }
    private record Image(ChunkAccess chunk, CompoundTag before, Map<BlockPosition, BlockState> edits) {
        Image(ChunkAccess chunk, CompoundTag before) { this(chunk, before, new LinkedHashMap<>()); }
        void apply(ServerLevel level, CompoundTag after) {
            for (var edit : edits.entrySet()) {
                var p = edit.getKey();
                if (Math.floorDiv(p.x(), 16) != chunk.getPos().x || Math.floorDiv(p.z(), 16) != chunk.getPos().z)
                    throw new IllegalArgumentException("source projection escaped its private chunk");
                chunk.getSection(chunk.getSectionIndex(p.y())).setBlockState(p.x() & 15, p.y() & 15, p.z() & 15, edit.getValue());
            }
            var oldEntities = entities(before);
            for (var entry : entities(after).entrySet()) if (!entry.getValue().equals(oldEntities.get(entry.getKey()))) {
                var position = entry.getKey(); var state = chunk.getBlockState(position);
                var existing = chunk instanceof LevelChunk full ? full.getBlockEntity(position)
                        : chunk instanceof ProtoChunk proto ? proto.getBlockEntities().get(position) : null;
                if (existing != null) existing.loadWithComponents(entry.getValue(), level.registryAccess());
                else {
                    var entity = BlockEntity.loadStatic(position, state, entry.getValue(), level.registryAccess());
                    if (entity == null) throw new IllegalStateException("source projection lost its private block entity");
                    chunk.setBlockEntity(entity);
                }
            }
            if (!edits.isEmpty() || !before.getList("block_entities", Tag.TAG_COMPOUND).equals(after.getList("block_entities", Tag.TAG_COMPOUND))) chunk.setUnsaved(true);
        }
        private static Map<BlockPos, CompoundTag> entities(CompoundTag image) {
            var result = new HashMap<BlockPos, CompoundTag>();
            for (var entry : image.getList("block_entities", Tag.TAG_COMPOUND)) {
                var tag = (CompoundTag) entry; var position = new BlockPos(tag.getInt("x"), tag.getInt("y"), tag.getInt("z"));
                if (result.putIfAbsent(position, tag) != null) throw new IllegalArgumentException("duplicate private source block entity");
            }
            return result;
        }
    }
}
