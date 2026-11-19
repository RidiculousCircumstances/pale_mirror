package io.farfrontier.palemirror.internal.frontier.v3.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.farfrontier.palemirror.internal.frontier.v3.*;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.ChunkPos;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;

/** C2ME bypasses ChunkMap.scheduleChunkLoad. Fence actual construction,
 * including its deferred lambda, without changing auxiliary storage reads. */
@Pseudo
@Mixin(targets="com.ishland.c2me.rewrites.chunksystem.common.statuses.ReadFromDisk", remap=false)
abstract class FrontierV3C2meSourceLoadMixin {
    @WrapOperation(method="*", at=@At(value="INVOKE",
            target="Lcom/ishland/c2me/base/mixin/access/IThreadedAnvilChunkStorage;invokeGetUpdatedChunkNbt(Lnet/minecraft/world/level/ChunkPos;)Ljava/util/concurrent/CompletableFuture;"), require=1)
    private static CompletableFuture<Optional<CompoundTag>> frontierV3$restoreOwnedSource(@Coerce Object storage, ChunkPos column,
            Operation<CompletableFuture<Optional<CompoundTag>>> original) {
        return FrontierV3ServerLifecycle.restoreStockSourceChunk(((FrontierV3TerrainStorageOwner)storage).frontierV3$terrainLevel(), column, original.call(storage, column));
    }
}
