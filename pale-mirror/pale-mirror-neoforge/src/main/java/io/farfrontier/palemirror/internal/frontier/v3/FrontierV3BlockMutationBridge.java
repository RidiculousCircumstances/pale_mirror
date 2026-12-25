package io.farfrontier.palemirror.internal.frontier.v3;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import java.util.List;

/** Native block admission belongs to the current storage owners; committed writes invalidate geometry. */
public final class FrontierV3BlockMutationBridge {
    private FrontierV3BlockMutationBridge() { }

    /** destroyBlock emits drops before setBlock, so storage must prepare before the callback begins. */
    public static boolean prepareDestruction(ServerLevel level, BlockPos position, BlockState replacement) {
        if (!FrontierV3PhysicalWorld.isPhysical(level)) return true;
        var storage = FrontierV3PersistentHosts.exactMenuMove(level);
        return storage == null || !storage.owns(level, position)
                || !FrontierV3ServerLifecycle.stopping(level.getServer())
                    && storage.prepareWrites(level, List.of(new FrontierV3ManagedBlockWrites.PlannedWrite(position, replacement)))
                    && storage.allowsWrite(level, position, replacement, false);
    }

    public static boolean observe(ServerLevel level, BlockPos position, BlockState replacement, boolean committed) {
        if (committed) FrontierV3PassageNavigation.observeExternalWrite(level, position);
        if (!FrontierV3PhysicalWorld.isPhysical(level)) return true;
        var host = FrontierV3PersistentHosts.get(level.getServer());
        if (committed && host != null) host.blockChanged(position);
        var storage = FrontierV3PersistentHosts.exactMenuMove(level);
        return storage == null || storage.allowsWrite(level, position, replacement, committed);
    }
}
