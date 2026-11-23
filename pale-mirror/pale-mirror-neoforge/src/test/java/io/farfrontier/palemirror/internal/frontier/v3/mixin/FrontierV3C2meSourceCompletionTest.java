package io.farfrontier.palemirror.internal.frontier.v3.mixin;

import io.farfrontier.palemirror.internal.frontier.v3.FrontierV3C2meSourceCompletion;

import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import io.reactivex.rxjava3.observers.TestObserver;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3C2meSourceCompletionTest {
    @Test void alreadyCompletedAdmissionStillPublishesOnTheNativeOwner() throws Exception { completion(true); }
    @Test void foreignFutureCompletionCannotRunTheNextChunkUpgradeOnItsThread() throws Exception { completion(false); }

    private static void completion(boolean alreadyComplete) throws Exception {
        var owner = Thread.currentThread(); var queue = new LinkedBlockingQueue<Runnable>();
        var future = new CompletableFuture<Void>(); if (alreadyComplete) future.complete(null);
        var observer = new AtomicReference<TestObserver<Void>>(); var completedOn = new AtomicReference<Thread>();
        var subscriber = new Thread(() -> observer.set(FrontierV3C2meSourceCompletion.onOwner(future, queue::add)
                .doOnComplete(() -> completedOn.set(Thread.currentThread())).test()));
        subscriber.start(); subscriber.join(5000); assertFalse(subscriber.isAlive());
        if (!alreadyComplete) {
            var producer = new Thread(() -> future.complete(null)); producer.start(); producer.join(5000); assertFalse(producer.isAlive());
        }
        assertNull(completedOn.get(), "a ready future may not bypass the native completion boundary");
        var task = queue.poll(5, TimeUnit.SECONDS); assertNotNull(task); task.run();
        observer.get().assertComplete().assertNoErrors();
        assertSame(owner, completedOn.get());
    }
}
