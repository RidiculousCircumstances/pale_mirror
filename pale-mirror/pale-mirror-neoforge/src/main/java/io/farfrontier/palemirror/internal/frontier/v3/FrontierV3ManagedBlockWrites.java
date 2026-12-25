package io.farfrontier.palemirror.internal.frontier.v3;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import java.util.List;
import java.util.Objects;

/** One bounded native write set. Storage owners prepare removal; actual writes invalidate resident geometry. */
final class FrontierV3ManagedBlockWrites {
    static final int MAX_PLANNED_WRITES = 256;
    record PlannedWrite(BlockPos position, BlockState replacement) {
        PlannedWrite { position = Objects.requireNonNull(position).immutable(); Objects.requireNonNull(replacement); }
    }
    private FrontierV3ManagedBlockWrites() { }
    static FrontierV3NativeEffect effect(ServerLevel level, List<PlannedWrite> writes,
            java.util.function.BooleanSupplier mutation) {
        var retained = List.copyOf(writes);
        if (retained.isEmpty() || retained.size() > MAX_PLANNED_WRITES)
            throw new IllegalArgumentException("native block effect needs a bounded declared write set");
        return FrontierV3NativeEffect.observed(() -> {
            try { return mutation.getAsBoolean(); }
            finally {
                var storage = FrontierV3PersistentHosts.exactMenuMove(level);
                if (storage != null) storage.finishWrites(level, retained);
            }
        }).preparedBy(() -> {
            if (!FrontierV3PhysicalWorld.isPhysical(level)) return FrontierV3NativeEffect.Admission.READY;
            var host = FrontierV3PersistentHosts.get(level.getServer());
            if (host == null || host.phase() != FrontierV3PersistentHost.Phase.REGISTERED
                    || FrontierV3ServerLifecycle.stopping(level.getServer()))
                return FrontierV3NativeEffect.Admission.waiting("resident-world");
            return host.exactMenuMove().prepareWrites(level, retained) ? FrontierV3NativeEffect.Admission.READY
                    : FrontierV3NativeEffect.Admission.waiting("storage-removal");
        });
    }
}
