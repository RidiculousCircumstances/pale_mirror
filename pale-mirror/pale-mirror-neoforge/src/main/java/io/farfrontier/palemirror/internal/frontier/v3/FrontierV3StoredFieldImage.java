package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.CultivationSurface;
import java.util.*;
import net.minecraft.nbt.*;
import net.minecraft.world.level.block.Blocks;

/** Reads native saved palettes without loading a chunk. Only a matching saved
 * predecessor permits projection; a foreign cell is preserved and isolated. */
final class FrontierV3StoredFieldImage {
    private final FrontierV3StoredBlockImage blocks;
    private final ResourceFieldLayout.ChunkColumn column;
    FrontierV3StoredFieldImage(CompoundTag raw, ResourceFieldLayout.ChunkColumn column) {
        this(raw, column, (position, value) -> { });
    }
    FrontierV3StoredFieldImage(CompoundTag raw, ResourceFieldLayout.ChunkColumn column,
            java.util.function.BiConsumer<io.farfrontier.palemirror.frontier.v3.model.BlockPosition, net.minecraft.world.level.block.state.BlockState> edits) {
        this.column = Objects.requireNonNull(column);
        blocks = new FrontierV3StoredBlockImage(raw, new net.minecraft.world.level.ChunkPos(column.x(), column.z()), edits);
    }
    Optional<ResourceFieldPhysicalSurface.Condition> read(ResourceSiteKind kind, ResourceFieldLayout.Cell cell) {
        var observed = FrontierV3ResourceFieldObservation.classify(kind, blocks.block(cell.soil().support()), blocks.block(cell.crop()), "saved-owned-field");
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
            // Native and canonical age can both advance during a handoff.
            // Merge only successors of the same witnessed plant; a COLD
            // sow/harvest still requires its exact saved preimage.
            if (!actual.equals(Optional.of(before))) {
                var growth = actual.flatMap(value -> frozen.mergeGrowth(cycle, cell.id(), value));
                if (growth.isPresent()) {
                    var accepted = growth.orElseThrow();
                    if (!accepted.equals(actual.orElseThrow())) blocks.set(cell.crop(), FrontierV3FieldBlocks.crop(kind, accepted.growthStage()));
                    presented.put(cell.id(), accepted);
                }
                else {
                    if (conflicts.isEmpty()) io.farfrontier.palemirror.PaleMirrorMod.LOGGER.warn(
                            "PMV3_FIELD_PREIMAGE_CONFLICT column={} cell={} saved={} desired={} actual={}", column, cell.id(), before, next, actual);
                    conflicts.add(cell.id());
                }
                continue;
            }
            if (next.soil() != before.soil()) {
                blocks.set(cell.soil().support(), FrontierV3FieldBlocks.soil(next.soil()));
                // Breaking the ground also tore out the grass that grew on it.
                var above = cell.crop().offset(0, 1, 0); var cover = blocks.block(cell.crop());
                if (!cover.isAir() && FrontierV3FieldBlocks.upperHalf(cover, blocks.block(above))) blocks.set(above, Blocks.AIR.defaultBlockState());
                if (next.crop() == ResourceFieldCycle.Crop.ABSENT) blocks.set(cell.crop(), Blocks.AIR.defaultBlockState());
            }
            if (next.crop() != before.crop() || next.growthStage() != before.growthStage())
                blocks.set(cell.crop(), next.crop() == ResourceFieldCycle.Crop.ABSENT ? Blocks.AIR.defaultBlockState() : FrontierV3FieldBlocks.crop(kind, next.growthStage()));
            presented.put(cell.id(), next);
        }
        return new Projection(blocks.image(), presented, conflicts);
    }
}
