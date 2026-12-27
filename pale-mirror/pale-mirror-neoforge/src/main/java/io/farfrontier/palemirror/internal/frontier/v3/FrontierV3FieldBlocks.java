package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.ResourceFieldCycle;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Block;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

/** Exact engine representation of owned cultivable soils; grass is not silently rewritten as dirt. */
final class FrontierV3FieldBlocks {
    /** Owned field states are already validated by their owner. Neighbour and
     * shape propagation may synchronously load another column while its source
     * admission waits for this very effect to finish. Publish the known state
     * and client notification without opening that recursive loading boundary. */
    static boolean updateLoaded(ServerLevel level, BlockPos position, BlockState state) {
        return FrontierV3LoadedWorld.chunk(level, position) != null
                && level.setBlock(position, state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
    }
    static BlockState crop(io.farfrontier.palemirror.frontier.v3.model.ResourceSiteKind kind, int age) {
        var id = net.minecraft.resources.ResourceLocation.parse(kind.crop().blockKind());
        var registry = net.minecraft.core.registries.BuiltInRegistries.BLOCK;
        if (!registry.containsKey(id) || !(registry.get(id) instanceof net.minecraft.world.level.block.CropBlock crop)
                || crop.getMaxAge() != io.farfrontier.palemirror.frontier.v3.model.ResourceSiteLifecycle.MATURE_STAGE)
            throw new IllegalArgumentException("configured crop is unavailable or has an unsupported growth scale: " + id);
        return crop.getStateForAge(age);
    }
    static boolean isCrop(BlockState state, io.farfrontier.palemirror.frontier.v3.model.ResourceSiteKind kind) {
        return state.getBlock() == crop(kind, 0).getBlock();
    }
    /** Room for work above a field soil: air, or wild grass and flowers on ground that was never tilled. */
    static boolean open(ResourceFieldCycle.Soil soil, BlockState crop) {
        return crop.is(Blocks.AIR) || soil != null && soil.untilled() && io.farfrontier.palemirror.frontier.v3.model.agriculture.GroundCover.covers(
                net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(crop.getBlock()).toString());
    }
    /** The second half of a wild plant whose lower half stands in the crop space. */
    static boolean upperHalf(BlockState lower, BlockState above) {
        return above.is(lower.getBlock()) && io.farfrontier.palemirror.frontier.v3.model.agriculture.GroundCover.tall(
                net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(lower.getBlock()).toString());
    }
    static ResourceFieldCycle.Soil soil(BlockState block) {
        return ResourceFieldCycle.Soil.fromBlock(net.minecraft.core.registries.BuiltInRegistries.BLOCK
                .getKey(block.getBlock()).toString());
    }
    static BlockState soil(ResourceFieldCycle.Soil value) {
        var id = net.minecraft.resources.ResourceLocation.parse(value.blockKind());
        var registry = net.minecraft.core.registries.BuiltInRegistries.BLOCK;
        if (!registry.containsKey(id)) throw new IllegalArgumentException("configured soil block is unavailable: " + id);
        return registry.get(id).defaultBlockState();
    }
    private FrontierV3FieldBlocks() { }
}
