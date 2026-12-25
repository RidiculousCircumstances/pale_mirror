package io.farfrontier.palemirror.internal.frontier.v3.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ServerLifecycle;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.level.GenerationChunkHolder;
import net.minecraft.util.StaticCache2D;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.*;
import org.spongepowered.asm.mixin.Mixin;

/** Restore current owned images only when the engine really requests FULL. */
@Mixin(ChunkStatusTasks.class)
abstract class FrontierV3SourceFullAdmissionMixin {
    @WrapMethod(method = "full")
    private static CompletableFuture<ChunkAccess> frontierV3$admit(WorldGenContext context, ChunkStep step,
            StaticCache2D<GenerationChunkHolder> cache, ChunkAccess chunk, Operation<CompletableFuture<ChunkAccess>> original) {
        return FrontierV3ServerLifecycle.prepareSourceChunk(context.level(), chunk)
                .thenCompose(ignored -> original.call(context, step, cache, chunk));
    }
}
