package io.farfrontier.palemirror.internal.frontier.v3;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.function.Supplier;

/** Shares one read while its consumers retain the future. Guava's weak values
 * release completed images with their last reader; no lifetime image archive.
 * Keys include the exact storage write epoch, never just the column address. */
public final class FrontierV3StorageReadSharing<K, V> {
    private final Cache<K, CompletableFuture<V>> reads = CacheBuilder.newBuilder().weakValues().build();

    public CompletableFuture<V> read(K key, Supplier<CompletableFuture<V>> load) {
        try { return reads.get(key, load::get); }
        catch (ExecutionException failure) { return CompletableFuture.failedFuture(failure.getCause()); }
    }
}
