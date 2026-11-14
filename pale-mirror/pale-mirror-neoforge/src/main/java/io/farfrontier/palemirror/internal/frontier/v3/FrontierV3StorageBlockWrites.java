package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.FrontierWorldState;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

/** Early admission precedes vanilla loot/tool wear and onRemove; this adapter owns no storage facts. */
final class FrontierV3StorageBlockWrites implements FrontierV3ManagedBlockWrites.Owner {
    public FrontierV3ManagedBlockWrites.OwnerKind family(){return FrontierV3ManagedBlockWrites.OwnerKind.STORAGE;}
    public boolean defersPlayerInput(ServerLevel level,FrontierV3ServerRuntime<FrontierWorldState,?> runtime,
            List<FrontierV3ManagedBlockWrites.PlannedWrite> writes) {
        var service=FrontierV3PersistentHosts.exactMenuMove(level);return service!=null && service.defers(level,writes);
    }
    public boolean preparePlannedWrites(ServerLevel level,FrontierV3ServerRuntime<FrontierWorldState,?> runtime,
            List<FrontierV3ManagedBlockWrites.PlannedWrite> writes,Runnable resume) {
        var service=FrontierV3PersistentHosts.exactMenuMove(level);return service==null || service.prepareWrites(level,writes);
    }
    public void finishPlannedWrites(ServerLevel level,FrontierV3ServerRuntime<FrontierWorldState,?> runtime,
            List<FrontierV3ManagedBlockWrites.PlannedWrite> writes) {
        var service=FrontierV3PersistentHosts.exactMenuMove(level);if(service!=null)service.finishWrites(level,writes);
    }
    public boolean observe(ServerLevel level,FrontierV3ServerRuntime<FrontierWorldState,?> runtime,
            BlockPos position,BlockState replacement,boolean committed) {
        var service=FrontierV3PersistentHosts.exactMenuMove(level);return service==null || service.allowsWrite(level,position,replacement,committed);
    }
}
