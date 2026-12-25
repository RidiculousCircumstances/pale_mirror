package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import java.util.*;
import java.util.function.Supplier;

/** Fixed-storage owner of an actual block replacement, before palette mutation/onRemove.
 * Slot drops keep their own custody owner; an emptying call cannot retire a provider. */
public final class FrontierV3ContainerBlockOperation {
    private FrontierV3ContainerBlockOperation() { }
    public static BlockState replace(LevelChunk chunk, BlockPos position, BlockState replacement, Supplier<BlockState> mutation) {
        if (!(chunk.getLevel() instanceof ServerLevel level) || !FrontierV3PhysicalWorld.isPhysical(level)) return mutation.get();
        var before = chunk.getBlockState(position);
        if (before.is(replacement.getBlock())) return mutation.get();
        var service = FrontierV3PersistentHosts.exactMenuMove(level);
        if (service == null || !service.owns(level, position)) return mutation.get();
        if (FrontierV3ServerLifecycle.stopping(level.getServer()) || service.blocks(position)) return null;
        var writes = List.of(new FrontierV3ManagedBlockWrites.PlannedWrite(position, replacement));
        if (!service.prepareWrites(level, writes)) return null;
        try { return service.replace(level, chunk, position, replacement, mutation); }
        finally { service.finishWrites(level, writes); }
    }

    record Preparation(FrontierV3ContainerRemovalWitness witness,FrontierV3MinecraftOperation.Participant port) { }

}
