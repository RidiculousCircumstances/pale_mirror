package io.farfrontier.palemirror.internal.frontier.v3;

import com.mojang.serialization.Codec;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.CultivationSurface;
import java.util.*;
import net.minecraft.nbt.*;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainer;

/** Reads native saved palettes without loading a chunk. Only a matching saved
 * predecessor permits projection; a foreign cell is preserved and isolated. */
final class FrontierV3StoredFieldImage {
    private static final Codec<PalettedContainer<BlockState>> BLOCKS = PalettedContainer.codecRW(Block.BLOCK_STATE_REGISTRY,
            BlockState.CODEC, PalettedContainer.Strategy.SECTION_STATES, Blocks.AIR.defaultBlockState());
    private final CompoundTag raw;
    private final ResourceFieldLayout.ChunkColumn column;
    private final Map<Integer, CompoundTag> tags = new HashMap<>();
    private final Map<Integer, PalettedContainer<BlockState>> sections = new HashMap<>();
    private boolean changed;
    FrontierV3StoredFieldImage(CompoundTag raw, ResourceFieldLayout.ChunkColumn column) {
        this.raw = Objects.requireNonNull(raw).copy(); this.column = column;
        if (!raw.contains("xPos", Tag.TAG_INT) || !raw.contains("zPos", Tag.TAG_INT) || raw.getInt("xPos") != column.x() || raw.getInt("zPos") != column.z())
            throw new IllegalArgumentException("saved field column has a foreign address");
        for (var value : this.raw.getList("sections", Tag.TAG_COMPOUND)) {
            var tag = (CompoundTag) value;
            if (tags.putIfAbsent(tag.getByte("Y") * 16, tag) != null) throw new IllegalArgumentException("duplicate saved field section");
        }
    }
    private PalettedContainer<BlockState> section(BlockPosition position) {
        if (Math.floorDiv(position.x(), 16) != column.x() || Math.floorDiv(position.z(), 16) != column.z()) throw new IllegalArgumentException("field cell outside its saved column");
        int y = Math.floorDiv(position.y(), 16) * 16;
        return sections.computeIfAbsent(y, ignored -> {
            var tag = tags.get(y);
            if (tag == null || !tag.contains("block_states", Tag.TAG_COMPOUND)) throw new IllegalArgumentException("saved field section is unknown");
            return BLOCKS.parse(NbtOps.INSTANCE, tag.getCompound("block_states")).result().orElseThrow(() -> new IllegalArgumentException("invalid saved field palette"));
        });
    }
    private BlockState block(BlockPosition position) { return section(position).get(position.x() & 15, position.y() & 15, position.z() & 15); }
    private void set(BlockPosition position, BlockState value) {
        var section = section(position);
        if (!section.get(position.x() & 15, position.y() & 15, position.z() & 15).equals(value)) {
            section.getAndSetUnchecked(position.x() & 15, position.y() & 15, position.z() & 15, value); changed = true;
        }
    }
    Optional<ResourceFieldPhysicalSurface.Condition> read(ResourceSiteKind kind, ResourceFieldLayout.Cell cell) {
        var observed = FrontierV3ResourceFieldObservation.classify(kind, block(cell.soil().support()), block(cell.crop()), "saved-owned-field");
        return observed instanceof FrontierV3ResourceFieldObservation.Owned value ? Optional.of(value.condition()) : Optional.empty();
    }
    record Projection(CompoundTag raw, Map<ResourceFieldLayout.CellId, ResourceFieldPhysicalSurface.Condition> presented, Set<ResourceFieldLayout.CellId> conflicts) {
        Projection { presented = Map.copyOf(presented); conflicts = Set.copyOf(conflicts); }
    }
    Projection project(ResourceSiteKind kind, ResourceFieldCycle cycle, CultivationSurface frozen) {
        frozen.require(cycle);
        if (!frozen.loading().contains(column)) throw new IllegalArgumentException("field source was not frozen before presentation");
        var presented = new HashMap<ResourceFieldLayout.CellId, ResourceFieldPhysicalSurface.Condition>(); var conflicts = new HashSet<ResourceFieldLayout.CellId>();
        for (var cell : cycle.layout().cellsIn(column)) {
            var before = frozen.saved().get(cell.id()); if (before == null) continue;
            var next = ResourceFieldPhysicalSurface.Condition.of(cycle.cell(cell.id()));
            var actual = read(kind, cell);
            // Native growth may have reached disk after the last observation.
            // Import it only when this cell has no virtual consequence to project;
            // a COLD sow/harvest still requires its exact saved preimage.
            if (!actual.equals(Optional.of(before))) {
                if (next.equals(before) && actual.filter(value -> value.equalsOrGrowsFrom(before)).isPresent()) presented.put(cell.id(), actual.orElseThrow());
                else conflicts.add(cell.id());
                continue;
            }
            if (next.soil() != before.soil()) set(cell.soil().support(), FrontierV3FieldBlocks.soil(next.soil()));
            if (next.crop() != before.crop() || next.growthStage() != before.growthStage())
                set(cell.crop(), next.crop() == ResourceFieldCycle.Crop.ABSENT ? Blocks.AIR.defaultBlockState() : FrontierV3FieldBlocks.crop(kind, next.growthStage()));
            presented.put(cell.id(), next);
        }
        if (changed) {
            sections.forEach((y, palette) -> tags.get(y).put("block_states", BLOCKS.encodeStart(NbtOps.INSTANCE, palette).result().orElseThrow(() -> new IllegalArgumentException("cannot encode field palette"))));
            // ChunkSerializer primes omitted heightmaps, relights isLightOn=false,
            // and marks shouldSave images dirty. Preserve every unrelated tag.
            raw.remove("Heightmaps"); raw.putBoolean("isLightOn", false); raw.putBoolean("shouldSave", true);
            tags.values().forEach(tag -> { tag.remove("SkyLight"); tag.remove("BlockLight"); });
        }
        return new Projection(raw, presented, conflicts);
    }
}
