package io.farfrontier.palemirror.internal.frontier.v3;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

/** One native flush in flight per storage. A later write epoch waits for the
 * previous fence; completion never submits another flush on the IO worker.
 * The supplied executor must enqueue, even when called from its own thread. */
public final class FrontierV3StorageFlushFence {
    private long epoch = -1;
    private CompletableFuture<Void> pending = CompletableFuture.completedFuture(null);

    public synchronized CompletableFuture<Void> synchronize(long writeEpoch, Executor queued,
            Supplier<CompletableFuture<Void>> flush) {
        if (writeEpoch < epoch) throw new IllegalArgumentException("storage write epoch moved backwards");
        if (writeEpoch == epoch && !pending.isDone()) return pending;
        epoch = writeEpoch;
        pending = pending.thenComposeAsync(ignored -> flush.get(), queued);
        return pending;
    }
}
