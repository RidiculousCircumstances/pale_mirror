package io.farfrontier.palemirror.internal.frontier.v3;

import com.mojang.serialization.Codec;
import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import java.util.*;
import net.minecraft.nbt.*;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainer;

/** Native saved section palettes. Domain adapters own the meaning and allowed
 * preimages of each edit; this class neither loads chunks nor grants ownership. */
final class FrontierV3StoredBlockImage {
    private static final Codec<PalettedContainer<BlockState>> BLOCKS = PalettedContainer.codecRW(Block.BLOCK_STATE_REGISTRY,
            BlockState.CODEC, PalettedContainer.Strategy.SECTION_STATES, Blocks.AIR.defaultBlockState());
    private final CompoundTag raw;
    private final net.minecraft.world.level.ChunkPos column;
    private final Map<Integer, CompoundTag> tags = new HashMap<>();
    private final Map<Integer, PalettedContainer<BlockState>> sections = new HashMap<>();
    private final java.util.function.BiConsumer<BlockPosition, BlockState> edits;
    private boolean changed;
    FrontierV3StoredBlockImage(CompoundTag raw, net.minecraft.world.level.ChunkPos column) {
        this(raw, column, (position, value) -> { });
    }
    FrontierV3StoredBlockImage(CompoundTag raw, net.minecraft.world.level.ChunkPos column,
            java.util.function.BiConsumer<BlockPosition, BlockState> edits) {
        this.edits = Objects.requireNonNull(edits);
        this.raw = Objects.requireNonNull(raw).copy(); this.column = Objects.requireNonNull(column);
        if (!raw.contains("xPos", Tag.TAG_INT) || !raw.contains("zPos", Tag.TAG_INT) || raw.getInt("xPos") != column.x || raw.getInt("zPos") != column.z)
            throw new IllegalArgumentException("saved block column has a foreign address");
        for (var value : this.raw.getList("sections", Tag.TAG_COMPOUND)) {
            var tag = (CompoundTag) value;
            if (tags.putIfAbsent(tag.getByte("Y") * 16, tag) != null) throw new IllegalArgumentException("duplicate saved block section");
        }
    }
    private PalettedContainer<BlockState> section(BlockPosition position) {
        if (Math.floorDiv(position.x(), 16) != column.x || Math.floorDiv(position.z(), 16) != column.z) throw new IllegalArgumentException("block outside its saved column");
        int y = Math.floorDiv(position.y(), 16) * 16;
        return sections.computeIfAbsent(y, ignored -> {
            var tag = tags.get(y);
            if (tag == null || !tag.contains("block_states", Tag.TAG_COMPOUND)) throw new IllegalArgumentException("saved block section is unknown");
            return BLOCKS.parse(NbtOps.INSTANCE, tag.getCompound("block_states")).result().orElseThrow(() -> new IllegalArgumentException("invalid saved block palette"));
        });
    }
    /** Whether this saved column has block data at that height at all. */
    boolean known(int y) {
        var tag = tags.get(Math.floorDiv(y, 16) * 16);
        return tag != null && tag.contains("block_states", Tag.TAG_COMPOUND);
    }
    BlockState block(BlockPosition position) { return section(position).get(position.x() & 15, position.y() & 15, position.z() & 15); }
    void set(BlockPosition position, BlockState value) {
        var section = section(position);
        if (!section.get(position.x() & 15, position.y() & 15, position.z() & 15).equals(value)) {
            section.getAndSetUnchecked(position.x() & 15, position.y() & 15, position.z() & 15, value); changed = true; edits.accept(position, value);
        }
    }
    CompoundTag image() {
        if (changed) {
            sections.forEach((y, palette) -> tags.get(y).put("block_states", BLOCKS.encodeStart(NbtOps.INSTANCE, palette).result()
                    .orElseThrow(() -> new IllegalArgumentException("cannot encode saved block palette"))));
            raw.remove("Heightmaps"); raw.putBoolean("isLightOn", false); raw.putBoolean("shouldSave", true);
            tags.values().forEach(tag -> { tag.remove("SkyLight"); tag.remove("BlockLight"); });
        }
        return raw;
    }
}
