package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction;
import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.ForestrySurface;
import io.farfrontier.palemirror.frontier.v3.model.FrontierBootstrap;
import io.farfrontier.palemirror.internal.forestry.GeneratedForest;
import java.util.*;
import net.minecraft.nbt.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.LeavesBlock;

/** Presents only accepted cuts of this positively saved tree. No native loot,
 * resource credit, generation fallback or dependence on field classification. */
final class FrontierV3StoredForestryImage {
    private final FrontierV3StoredBlockImage blocks;
    private final ForestRegion column;
    private final CompoundTag attachments;
    FrontierV3StoredForestryImage(CompoundTag raw, ForestRegion column) {
        this(raw, column, (position, value) -> { });
    }
    FrontierV3StoredForestryImage(CompoundTag raw, ForestRegion column,
            java.util.function.BiConsumer<io.farfrontier.palemirror.frontier.v3.model.BlockPosition, net.minecraft.world.level.block.state.BlockState> edits) {
        this.column = Objects.requireNonNull(column); blocks = new FrontierV3StoredBlockImage(raw, new ChunkPos(column.x(), column.z()), edits);
        attachments = raw.getCompound(net.neoforged.neoforge.attachment.AttachmentHolder.ATTACHMENTS_NBT_KEY);
    }
    BlockExtraction.Block read(TreeDescriptor tree, int log) {
        return FrontierV3MinecraftBlockExtraction.describe(blocks.block(tree.logs().position(tree.origin(), log)));
    }
    /** Saved metadata must name this generation. A same-looking building log
     * is a different source, even when its old tree metadata survived. */
    Optional<Set<BlockPos>> foreignFabric(FrontierBootstrap bootstrap, TreeDescriptor tree) {
        var captured = GeneratedForest.CODEC.optionalFieldOf("forest").codec().parse(NbtOps.INSTANCE, attachments.getCompound("pale_mirror:generated_forest"))
                .result().orElseThrow(() -> new IllegalArgumentException("invalid saved forest provenance"));
        if (captured.isEmpty()) return Optional.empty(); var forest = captured.orElseThrow();
        FrontierV3GenerationConfiguration.require(bootstrap, forest.seed(), forest.configuration());
        var reference = TreeReference.declaredBy(tree);
        if (!forest.region().equals(column) || !(forest.trees().stream().anyMatch(tree::grewFrom) || forest.links().stream().anyMatch(value -> value.tree().equals(reference.id())
                && value.generation() <= reference.generation() && value.owner().equals(reference.region())))) return Optional.empty();
        // Use the neutral structure grammar shared by every natural source.
        return Optional.of(FrontierV3StoredFabric.positions(bootstrap, blocks.image()));
    }
    record Projection(CompoundTag raw, Map<Integer, BlockExtraction.Block> presented, Set<Integer> conflicts) {
        Projection { presented = Map.copyOf(presented); conflicts = Set.copyOf(conflicts); }
    }
    /** Logs that grew unseen get natural leaves around the top of the trunk, only into air of this column. */
    private void crown(TreeDescriptor tree, List<io.farfrontier.palemirror.frontier.v3.model.BlockPosition> grown) {
        if (grown.isEmpty()) return;
        int top = 0;
        for (int log = 0; log < tree.logs().size(); log++) top = Math.max(top, tree.logs().position(tree.origin(), log).y());
        for (var log : grown) if (log.y() >= top - 2 && log.y() > tree.origin().y())
            for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) for (int y = 0; y <= 1; y++) {
                int distance = Math.abs(x) + Math.abs(z) + y;
                var position = log.offset(x, y, z);
                if (distance == 0 || distance > (log.y() == top ? 2 : 3) || !ForestRegion.containing(position).equals(column)
                        || !ForestrySurface.AIR.equals(FrontierV3MinecraftBlockExtraction.describe(blocks.block(position)))) continue;
                blocks.set(position, FrontierV3MinecraftBlockExtraction.block(new BlockExtraction.Block(tree.species() + "_leaves",
                        Map.of("distance", Integer.toString(distance), "persistent", "false", "waterlogged", "false"))));
            }
    }
    /** Logs cut unseen take along the natural leaves nothing else in this column holds, by the native rule: a leaf
     * needs a log within six leaf steps. On the column's border the holder may stand next door, so such a leaf stays
     * for the native decay that starts once its neighbours are loaded. */
    private void fall(ForestTree tree, List<io.farfrontier.palemirror.frontier.v3.model.BlockPosition> cut) {
        if (cut.isEmpty()) return;
        var declared = tree.declaration(); var gone = new ArrayList<io.farfrontier.palemirror.frontier.v3.model.BlockPosition>();
        for (int log = 0; log < declared.logs().size(); log++) if (!tree.present(log)) gone.add(declared.logs().position(declared.origin(), log));
        int reach = LeavesBlock.DECAY_DISTANCE - 1;
        int low = cut.stream().mapToInt(value -> value.y()).min().orElseThrow() - reach, high = cut.stream().mapToInt(value -> value.y()).max().orElseThrow() + reach;
        var steps = new HashMap<io.farfrontier.palemirror.frontier.v3.model.BlockPosition, Integer>();
        var leaves = new HashMap<io.farfrontier.palemirror.frontier.v3.model.BlockPosition, net.minecraft.world.level.block.state.BlockState>();
        var held = new ArrayDeque<io.farfrontier.palemirror.frontier.v3.model.BlockPosition>();
        // Support may itself reach into the crown from as far again.
        for (int y = low - reach; y <= high + reach; y++) if (blocks.known(y)) for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
            var position = new io.farfrontier.palemirror.frontier.v3.model.BlockPosition(column.x() * 16 + x, y, column.z() * 16 + z);
            var state = blocks.block(position);
            if (state.is(net.minecraft.tags.BlockTags.LOGS)) { steps.put(position, 0); held.add(position); }
            else if (state.getBlock() instanceof LeavesBlock) leaves.put(position, state);
        }
        var orphans = new HashSet<io.farfrontier.palemirror.frontier.v3.model.BlockPosition>();
        leaves.forEach((position, state) -> {
            int distance = state.getValue(LeavesBlock.DISTANCE);
            boolean ours = position.y() >= low && position.y() <= high && !state.getValue(LeavesBlock.PERSISTENT)
                    && FrontierV3MinecraftBlockExtraction.describe(state).kind().equals(declared.species() + "_leaves")
                    && gone.stream().anyMatch(log -> Math.abs(log.x() - position.x()) + Math.abs(log.y() - position.y()) + Math.abs(log.z() - position.z()) <= distance);
            if (ours) orphans.add(position);
        });
        // A border leaf nearer to another trunk than to this one is held from the next column.
        var next = new ArrayList<>(leaves.keySet().stream().filter(position -> border(position) && !orphans.contains(position))
                .sorted(Comparator.comparingInt(position -> leaves.get(position).getValue(LeavesBlock.DISTANCE))).toList());
        for (int distance = 0; distance <= reach; distance++) {
            for (var position : next) if (leaves.get(position).getValue(LeavesBlock.DISTANCE) == distance && steps.putIfAbsent(position, distance) == null) held.add(position);
            var ring = new ArrayDeque<io.farfrontier.palemirror.frontier.v3.model.BlockPosition>();
            while (!held.isEmpty()) {
                var from = held.remove();
                for (var side : net.minecraft.core.Direction.values()) {
                    var position = from.offset(side.getStepX(), side.getStepY(), side.getStepZ());
                    if (distance < reach && leaves.containsKey(position) && steps.putIfAbsent(position, distance + 1) == null) ring.add(position);
                }
            }
            held = ring;
        }
        for (var position : orphans) {
            var step = steps.get(position);
            if (step != null) blocks.set(position, leaves.get(position).setValue(LeavesBlock.DISTANCE, step));
            else if (!border(position)) blocks.set(position, FrontierV3MinecraftBlockExtraction.block(ForestrySurface.AIR));
        }
    }
    private static boolean border(io.farfrontier.palemirror.frontier.v3.model.BlockPosition position) {
        int x = position.x() & 15, z = position.z() & 15;
        return x == 0 || x == 15 || z == 0 || z == 15;
    }
    Projection project(ForestTree tree, ForestrySurface frozen) {
        frozen.require(tree);
        if (!frozen.loading().contains(column)) throw new IllegalArgumentException("tree source was not frozen before presentation");
        var presented = new HashMap<Integer, BlockExtraction.Block>(); var conflicts = new HashSet<Integer>();
        var grown = new ArrayList<io.farfrontier.palemirror.frontier.v3.model.BlockPosition>();
        var cut = new ArrayList<io.farfrontier.palemirror.frontier.v3.model.BlockPosition>();
        for (var entry : frozen.saved().entrySet()) {
            int log = entry.getKey(); var position = tree.declaration().logs().position(tree.declaration().origin(), log);
            if (!ForestRegion.containing(position).equals(column)) continue;
            var desired = ForestrySurface.desired(tree, log);
            var actual = read(tree.declaration(), log);
            if (desired.isEmpty() || !actual.equals(entry.getValue())) {
                if (conflicts.isEmpty()) io.farfrontier.palemirror.PaleMirrorMod.LOGGER.warn(
                        "PMV3_FOREST_PREIMAGE_CONFLICT column={} tree={} log={} saved={} desired={} actual={}", column,
                        TreeReference.declaredBy(tree.declaration()), log, entry.getValue(), desired, actual);
                conflicts.add(log); continue;
            }
            if (!desired.orElseThrow().equals(entry.getValue())) {
                blocks.set(position, FrontierV3MinecraftBlockExtraction.block(desired.orElseThrow()));
                (tree.present(log) ? grown : cut).add(position);
            }
            presented.put(log, desired.orElseThrow());
        }
        crown(tree.declaration(), grown); fall(tree, cut);
        // A leaf cut while nobody was near goes with the logs. Anything else placed there since stays.
        for (var entry : tree.cleared().entrySet()) if (ForestRegion.containing(entry.getKey()).equals(column)) {
            var actual = FrontierV3MinecraftBlockExtraction.describe(blocks.block(entry.getKey()));
            if (actual.kind().equals(entry.getValue().before().kind()) && "false".equals(actual.properties().get("persistent")))
                blocks.set(entry.getKey(), FrontierV3MinecraftBlockExtraction.block(ForestrySurface.AIR));
        }
        return new Projection(blocks.image(), presented, conflicts);
    }
}
