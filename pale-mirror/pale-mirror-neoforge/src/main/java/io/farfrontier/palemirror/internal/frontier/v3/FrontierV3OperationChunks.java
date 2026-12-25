package io.farfrontier.palemirror.internal.frontier.v3;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.*;
import java.util.*;

/** Full chunks alone accept physical operations; worldgen/proto chunks cannot receive them.
 * The serializer bridge is strict: receipt failure cannot quietly omit a critical attachment. */
public final class FrontierV3OperationChunks {
    private static final String KEY = "pm_v3_native_chunk_identity";
    private FrontierV3OperationChunks() { }
    private static LevelChunk full(ChunkAccess chunk) {
        return chunk instanceof ImposterProtoChunk wrapper ? wrapper.getWrapped()
                : chunk instanceof LevelChunk level ? level : null;
    }
    public static void read(ProtoChunk chunk, CompoundTag serialized) {
        if (!serialized.contains(KEY)) return;
        var full = full(chunk);
        if (full == null || !serialized.contains(KEY, Tag.TAG_COMPOUND))
            throw new IllegalStateException("block operation receipts require a full native chunk");
        FrontierV3NativeObjectIdentity.lifetime(serialized.getCompound(KEY));
        ((FrontierV3OperationChunkData) full).paleMirror$operationData(serialized.getCompound(KEY).copy());
    }
    public static void write(ChunkAccess chunk, CompoundTag serialized) {
        var full = full(chunk); if (full == null) return;
        var data = ((FrontierV3OperationChunkData) full).paleMirror$operationData();
        if (data == null) return;
        serialized.put(KEY, data.copy());
    }
    static FrontierV3MinecraftOperation.Participant current(ServerLevel level, BlockPos position) {
        var chunk = level.getChunkSource().getChunkNow(position.getX() >> 4, position.getZ() >> 4);
        if (chunk == null || level.isOutsideBuildHeight(position))
            throw new IllegalArgumentException("block operation requires a naturally loaded full chunk");
        var data = data(chunk);
        var participant = new FrontierV3OperationReceipt.Participant(FrontierV3OperationReceipt.Medium.CHUNK_BLOCKS,
                Long.toString(position.asLong()), FrontierV3NativeObjectIdentity.lifetime(data));
        return new FrontierV3MinecraftOperation.Participant(participant, data, () -> chunk.setUnsaved(true));
    }
    static CompoundTag data(LevelChunk chunk) {
        var owner = (FrontierV3OperationChunkData) chunk;
        var data = owner.paleMirror$operationData();
        if (data == null) { data = new CompoundTag(); owner.paleMirror$operationData(data); }
        return data;
    }
}
