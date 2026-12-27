package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction;
import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.SaplingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

/** Saplings and growth where somebody may be looking. It writes only into the settlement's own replanted places and
 * reports what stands there; the forest owner decides what that means. */
final class FrontierV3TreeSaplings {
    record Tended(ForestryOwnerState.Source source, ForestryOwnerState.Change change) { }
    private final Map<TreeId, Long> fertilized = new HashMap<>();
    void fertilized(TreeId tree, long tick) { fertilized.put(tree, tick); }

    /** The native growth stage of a sapling is not ours to track: any stage is the same sapling. */
    static BlockExtraction.Block describe(BlockState state) {
        return FrontierV3MinecraftBlockExtraction.describe(state.getBlock() instanceof SaplingBlock ? state.setValue(SaplingBlock.STAGE, 0) : state);
    }
    /** Natural leaves around the upper trunk of a tree that just grew. */
    static Map<BlockPosition, BlockState> crown(TreeDescriptor tree, Collection<BlockPosition> grown) {
        int top = tree.origin().y();
        for (int log = 0; log < tree.logs().size(); log++) top = Math.max(top, tree.logs().position(tree.origin(), log).y());
        var result = new LinkedHashMap<BlockPosition, BlockState>();
        for (var log : grown) if (log.y() >= top - 2 && log.y() > tree.origin().y())
            for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) for (int y = 0; y <= 1; y++) {
                int distance = Math.abs(x) + Math.abs(z) + y; var position = log.offset(x, y, z);
                if (distance == 0 || distance > (log.y() == top ? 2 : 3) || tree.logs().indexOf(tree.origin(), position) >= 0) continue;
                var known = result.get(position);
                if (known == null || known.getValue(LeavesBlock.DISTANCE) > distance) result.put(position, FrontierV3MinecraftBlockExtraction.block(
                        new BlockExtraction.Block(tree.species() + "_leaves", Map.of("distance", Integer.toString(distance), "persistent", "false", "waterlogged", "false"))));
            }
        return result;
    }
    /** The next thing one replanted site in the loaded world needs, already done in that world. */
    Optional<Tended> tend(ServerLevel level, ForestryOwnerState state) {
        long tick = level.getGameTime();
        for (var source : state.sources().values().stream().filter(ForestryOwnerState.Source::inSight)
                .sorted(Comparator.comparing(value -> value.tree().declaration().id())).toList()) {
            var tree = source.tree().declaration();
            if (tree.footprint().stream().anyMatch(column -> !FrontierV3LoadedWorld.ready(level, new BlockPos(column.x() * 16 + 8, tree.origin().y(), column.z() * 16 + 8)))) continue;
            var change = plant(level, source);
            if (change.isEmpty() && fertilized.remove(tree.id()) != null && source.ripeAt().orElseThrow() > tick)
                change = Optional.of(new ForestryOwnerState.Fertilized(source, tick));
            if (change.isEmpty() && source.ripeInSight(tick) && grow(level, tree)) change = Optional.of(new ForestryOwnerState.Regrown(source, tick));
            if (change.isPresent()) return Optional.of(new Tended(source, change.orElseThrow()));
        }
        return Optional.empty();
    }
    static Optional<ForestryOwnerState.Change> plant(ServerLevel level, ForestryOwnerState.Source source) {
        var tree = source.tree().declaration(); var sapling = FrontierV3MinecraftBlockExtraction.block(tree.sapling());
        var saved = source.surface().orElseThrow().saved(); var missing = new HashMap<Integer, BlockPos>();
        for (int root : tree.roots()) {
            var point = tree.logs().position(tree.origin(), root); var at = new BlockPos(point.x(), point.y(), point.z()); var actual = level.getBlockState(at);
            boolean stands = describe(actual).equals(tree.sapling());
            if (tree.sapling().equals(saved.get(root))) { if (!stands) return Optional.of(new ForestryOwnerState.SaplingLost(source, root)); continue; }
            if (!stands && !(actual.canBeReplaced() && actual.getFluidState().isEmpty() && sapling.canSurvive(level, at))) return Optional.of(new ForestryOwnerState.SaplingLost(source, root));
            missing.put(root, at);
        }
        missing.values().forEach(at -> { if (!describe(level.getBlockState(at)).equals(tree.sapling())) level.setBlock(at, sapling, 3); });
        return missing.isEmpty() ? Optional.empty() : Optional.of(new ForestryOwnerState.SaplingsShown(source, missing.keySet()));
    }
    /** Like a native tree it waits until its whole trunk has room, and never closes around anybody. */
    static boolean grow(ServerLevel level, TreeDescriptor tree) {
        var trunk = new LinkedHashMap<BlockPosition, BlockState>();
        for (int log = 0; log < tree.logs().size(); log++) {
            var point = tree.logs().position(tree.origin(), log); var at = new BlockPos(point.x(), point.y(), point.z()); var state = level.getBlockState(at);
            boolean root = tree.roots().contains(log) && describe(state).equals(tree.sapling());
            if (!root && !(state.canBeReplaced() && state.getFluidState().isEmpty()) && !(state.getBlock() instanceof LeavesBlock && !state.getValue(LeavesBlock.PERSISTENT))
                    || !level.getEntitiesOfClass(LivingEntity.class, new AABB(at)).isEmpty()) return false;
            trunk.put(point, FrontierV3MinecraftBlockExtraction.block(tree.logs().block(log)));
        }
        trunk.forEach((point, state) -> level.setBlock(new BlockPos(point.x(), point.y(), point.z()), state, 3));
        crown(tree, trunk.keySet()).forEach((point, leaf) -> {
            var at = new BlockPos(point.x(), point.y(), point.z());
            if (level.isLoaded(at) && level.getBlockState(at).isAir()) level.setBlock(at, leaf, 3);
        });
        return true;
    }
}
