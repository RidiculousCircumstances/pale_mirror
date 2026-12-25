package io.farfrontier.palemirror.internal.frontier.v3.mixin;

import io.farfrontier.palemirror.internal.frontier.v3.FrontierV3C2meSourceCompletion;

import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import io.reactivex.rxjava3.observers.TestObserver;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3C2meSourceCompletionTest {
    @Test void cancelledDemandCannotStrandAnAlreadyCompletedNativeDowngrade() throws Exception {
        var queue = new LinkedBlockingQueue<Runnable>();
        var transition = io.reactivex.rxjava3.subjects.CompletableSubject.create();
        var released = new java.util.concurrent.atomic.AtomicInteger();
        var releasedOn = new AtomicReference<Thread>();
        var observer = FrontierV3C2meSourceCompletion.handoff(transition,
                () -> { releasedOn.set(Thread.currentThread()); released.incrementAndGet(); }, queue::add).test();
        observer.dispose();
        var nativeWorker = new Thread(transition::onComplete);
        nativeWorker.start(); nativeWorker.join(5000); assertFalse(nativeWorker.isAlive());
        assertEquals(0, released.get(), "worker completion cannot change native ownership");
        var task = queue.poll(5, TimeUnit.SECONDS); assertNotNull(task); task.run();
        assertEquals(1, released.get(), "cancelled interest does not revoke a completed native handoff");
        assertSame(Thread.currentThread(), releasedOn.get());
    }

    @Test void failedNativeDowngradeNeverGrantsColdOwnership() {
        var transition = io.reactivex.rxjava3.subjects.CompletableSubject.create();
        var released = new java.util.concurrent.atomic.AtomicInteger();
        var observer = FrontierV3C2meSourceCompletion.handoff(transition, released::incrementAndGet, Runnable::run).test();
        transition.onError(new IllegalStateException("native downgrade failed"));
        observer.assertError(IllegalStateException.class); assertEquals(0, released.get());
    }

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
