package io.farfrontier.palemirror.internal.frontier.v3.mixin;

import io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ServerLifecycle;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;

/** Restore COLD inventory before deserialization can expose its old native contents. */
@Mixin(ChunkMap.class)
abstract class FrontierV3StockSourceLoadMixin {
    @Shadow @Final private ServerLevel level;
    @Shadow private CompletableFuture<Optional<CompoundTag>> readChunk(ChunkPos column) { throw new AssertionError(); }
    @Redirect(method = "scheduleChunkLoad", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ChunkMap;readChunk(Lnet/minecraft/world/level/ChunkPos;)Ljava/util/concurrent/CompletableFuture;"), require = 1)
    private CompletableFuture<Optional<CompoundTag>> frontierV3$restoreOwnedSource(ChunkMap storage, ChunkPos column) {
        return FrontierV3ServerLifecycle.restoreStockSourceChunk(level, column, readChunk(column));
    }
}
