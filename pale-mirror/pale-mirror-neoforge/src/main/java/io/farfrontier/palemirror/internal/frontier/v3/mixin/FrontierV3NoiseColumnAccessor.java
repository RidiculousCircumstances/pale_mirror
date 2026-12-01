package io.farfrontier.palemirror.internal.frontier.v3.mixin;

import java.util.OptionalInt;
import java.util.function.Predicate;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.*;
import org.apache.commons.lang3.mutable.MutableObject;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Use the decoded generator instance and its native column iterator, including mod transformations. */
@Mixin(NoiseBasedChunkGenerator.class)
public interface FrontierV3NoiseColumnAccessor {
    @Invoker("iterateNoiseColumn") OptionalInt frontierV3$iterateColumn(LevelHeightAccessor height, RandomState random,
            int x, int z, MutableObject<NoiseColumn> column, Predicate<BlockState> stop);
}
