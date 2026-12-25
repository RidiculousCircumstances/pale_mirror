package io.farfrontier.palemirror.internal.frontier.v3;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import net.minecraft.nbt.CompoundTag;

/** A source postimage must survive even a loader which discards its constructed
 * chunk before FULL. Native storage, including the ordinary joint checkpoint
 * flush, owns persistence; this boundary neither loads chunks nor edits sources. */
final class FrontierV3StoredSourcePresentation {
    private FrontierV3StoredSourcePresentation() { }
    static CompletableFuture<Optional<CompoundTag>> persistBeforeExposure(Optional<CompoundTag> before,
            CompoundTag image, Function<CompoundTag, CompletableFuture<Void>> write) {
        var projected = Optional.ofNullable(image);
        if (projected.equals(before)) return CompletableFuture.completedFuture(projected);
        if (image == null) throw new IllegalArgumentException("source presentation cannot delete its native column");
        // A dirty constructed chunk is insufficient: C2ME intentionally omits
        // saving a transient LevelChunk which never reached FULL. Keep the
        // acknowledged postimage in the same ordered native storage read path.
        return write.apply(image.copy()).thenApply(ignored -> projected);
    }
}
