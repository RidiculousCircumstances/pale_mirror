package io.farfrontier.palemirror.internal.frontier.v3.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ServerLifecycle;
import io.farfrontier.palemirror.internal.frontier.v3.FrontierV3TerrainStorageOwner;
import io.farfrontier.palemirror.internal.frontier.v3.FrontierV3PhysicalWorld;
import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.schedulers.Schedulers;
import java.lang.reflect.InvocationTargetException;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.Coerce;

/** C2ME has its own FULL conversion. Use its existing RxJava completion rather
 * than blocking its worker or freezing sources during ReadFromDisk. */
@Pseudo
@Mixin(targets = "com.ishland.c2me.rewrites.chunksystem.common.statuses.ServerAccessible", remap = false)
abstract class FrontierV3C2meSourceFullAdmissionMixin {
    @WrapMethod(method = "upgradeToThis(Lcom/ishland/c2me/rewrites/chunksystem/common/ChunkLoadingContext;Lcom/ishland/flowsched/scheduler/Cancellable;)Lio/reactivex/rxjava3/core/Completable;", remap = false)
    private Completable frontierV3$admit(@Coerce Object context, @Coerce Object cancellation, Operation<Completable> original) {
        return Completable.defer(() -> {
            var storage = (ChunkMap) invoke(context, "tacs");
            var holder = invoke(context, "holder");
            var item = (AtomicReference<?>) invoke(holder, "getItem");
            var chunk = (ChunkAccess) invoke(item.get(), "chunk");
            var level = ((FrontierV3TerrainStorageOwner) storage).frontierV3$terrainLevel();
            if (!FrontierV3PhysicalWorld.isPhysical(level)) return original.call(context, cancellation);
            // Once a handoff starts, finish the finite native promotion even if
            // demand changes. C2ME's existing downgrade releases it afterward;
            // disposing an observer must not strand a frozen source midway.
            var completed = FrontierV3ServerLifecycle.prepareSourceChunk(level, chunk)
                    .thenCompose(ignored -> original.call(context, cancellation).toCompletionStage(null));
            return frontierV3$completeOnOwner(completed,
                    ((FrontierV3UnloadingTerrainAccessor) storage).frontierV3$getMainThreadExecutor());
        });
    }
    /** A precompleted CompletionStage otherwise replays on its subscriber's
     * worker. C2ME's next postUpgradeToThis requires the native owner thread. */
    @Unique static Completable frontierV3$completeOnOwner(java.util.concurrent.CompletionStage<?> completed,
            java.util.concurrent.Executor owner) {
        return Completable.fromCompletionStage(completed).observeOn(Schedulers.from(owner));
    }
    @Unique private static Object invoke(Object target, String method) {
        try { return target.getClass().getMethod(method).invoke(target); }
        catch (ReflectiveOperationException error) {
            var cause = error instanceof InvocationTargetException invocation ? invocation.getCause() : error;
            throw new IllegalStateException("unsupported C2ME FULL admission API: " + method, cause);
        }
    }
}
