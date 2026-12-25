package io.farfrontier.palemirror.internal.frontier.v3;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import java.util.Optional;

/** Live native effect address. Exact item/body ownership is validated by the
 * producer; column receipt files and synchronous recovery reads are unnecessary. */
final class FrontierV3OperationEntityColumns {
    private FrontierV3OperationEntityColumns() { }
    static Optional<FrontierV3MinecraftOperation.Participant> current(ServerLevel level, ChunkPos chunk) {
        if (!level.getServer().isSameThread()) throw new IllegalStateException("entity-column effect outside server thread");
        if (level.getChunkSource().getChunkNow(chunk.x, chunk.z) == null) return Optional.empty();
        var identity = new FrontierV3OperationReceipt.Participant(FrontierV3OperationReceipt.Medium.ENTITY_COLUMN,
                Long.toString(chunk.toLong()), 0L);
        return Optional.of(new FrontierV3MinecraftOperation.Participant(identity, new CompoundTag(), () -> { }));
    }
}
