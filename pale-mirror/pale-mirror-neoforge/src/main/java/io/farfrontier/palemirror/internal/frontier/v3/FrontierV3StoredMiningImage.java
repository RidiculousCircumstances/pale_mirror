package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.MiningSurface;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.ChunkPos;

/** Present accepted finite cuts only against their own saved predecessor.
 * Clearance remains its observed block, including AIR variants. */
final class FrontierV3StoredMiningImage {
    private final FrontierV3StoredBlockImage blocks;
    private final ExtractionGeometryIndex.Chunk column;
    private final Set<BlockPos> foreign;
    FrontierV3StoredMiningImage(FrontierBootstrap bootstrap, CompoundTag raw, ExtractionGeometryIndex.Chunk column) {
        this(bootstrap, raw, column, (position, value) -> { });
    }
    FrontierV3StoredMiningImage(FrontierBootstrap bootstrap, CompoundTag raw, ExtractionGeometryIndex.Chunk column,
            java.util.function.BiConsumer<io.farfrontier.palemirror.frontier.v3.model.BlockPosition, net.minecraft.world.level.block.state.BlockState> edits) {
        this.column = Objects.requireNonNull(column); blocks = new FrontierV3StoredBlockImage(raw, new ChunkPos(column.x(), column.z()), edits);
        foreign = FrontierV3StoredFabric.positions(bootstrap, raw);
    }
    BlockExtraction.Block read(BlockPosition point) { return FrontierV3MinecraftBlockExtraction.describe(blocks.block(point)); }
    boolean foreign(BlockPosition point) { return foreign.contains(new BlockPos(point.x(), point.y(), point.z())); }
    record Projection(CompoundTag raw, Map<BlockPosition, BlockExtraction.Block> presented, Map<BlockPosition, BlockExtraction.Block> conflicts) {
        Projection { presented = Map.copyOf(presented); conflicts = Map.copyOf(conflicts); }
    }
    Projection project(ExtractionDeposit deposit, MiningSurface frozen) {
        frozen.require(deposit); var region = new ExtractionRegion(deposit.site().id(), column.x(), column.z());
        if (!frozen.loading().contains(region)) throw new IllegalArgumentException("mining source was not frozen before presentation");
        var presented = new HashMap<BlockPosition, BlockExtraction.Block>(); var conflicts = new HashMap<BlockPosition, BlockExtraction.Block>();
        for (var entry : frozen.saved().entrySet()) {
            var point = entry.getKey(); if (!region.contains(point)) continue;
            var actual = read(point); var desired = frozen.desired(deposit, point);
            if (foreign(point) || desired.isEmpty() || !actual.equals(entry.getValue())) { conflicts.put(point, actual); continue; }
            if (!desired.orElseThrow().equals(actual)) blocks.set(point, FrontierV3MinecraftBlockExtraction.block(desired.orElseThrow()));
            presented.put(point, desired.orElseThrow());
        }
        return new Projection(blocks.image(), presented, conflicts);
    }
}
