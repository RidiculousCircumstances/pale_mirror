package io.farfrontier.palemirror.internal.frontier.v3;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3StorageFlushFenceTest {
    @Test void simultaneousReadersShareOneFlushButNewWritesWaitForTheirOwnFence() {
        var queue = new ArrayDeque<Runnable>(); var fence = new FrontierV3StorageFlushFence();
        var writesBefore = new CompletableFuture<Void>(); var writesAfter = new CompletableFuture<Void>(); var calls = new AtomicInteger();
        var first = fence.synchronize(1, queue::add, () -> { calls.incrementAndGet(); return writesBefore; });
        for (int i = 0; i < 2705; i++) assertSame(first, fence.synchronize(1, queue::add, () -> { throw new AssertionError("duplicate flush"); }));
        var second = fence.synchronize(2, queue::add, () -> { calls.incrementAndGet(); return writesAfter; });
        queue.remove().run(); assertEquals(1, calls.get()); assertFalse(first.isDone()); assertFalse(second.isDone());
        writesBefore.complete(null);
        assertTrue(first.isDone()); assertEquals(1, calls.get(), "IO completion must not start the next native flush inline");
        queue.remove().run(); assertEquals(2, calls.get()); assertFalse(second.isDone());
        writesAfter.complete(null); assertTrue(second.isDone());
    }
    @Test void largePendingWaveDoesNotRecursivelyDrainFlushesAndFailuresNeverGrantARead() {
        var queue = new ArrayDeque<Runnable>(); var fence = new FrontierV3StorageFlushFence(); var calls = new AtomicInteger();
        CompletableFuture<Void> last = null;
        for (int i = 0; i < 10_000; i++) last = fence.synchronize(i, queue::add, () -> { calls.incrementAndGet(); return CompletableFuture.completedFuture(null); });
        while (!queue.isEmpty()) queue.remove().run();
        assertEquals(10_000, calls.get()); assertTrue(last.isDone());
        var failed = fence.synchronize(10_000, queue::add, () -> CompletableFuture.failedFuture(new IllegalStateException("IO failed")));
        var blocked = fence.synchronize(10_001, queue::add, () -> { throw new AssertionError("read fence after failed write"); });
        while (!queue.isEmpty()) queue.remove().run();
        assertTrue(failed.isCompletedExceptionally()); assertTrue(blocked.isCompletedExceptionally());
    }
}
