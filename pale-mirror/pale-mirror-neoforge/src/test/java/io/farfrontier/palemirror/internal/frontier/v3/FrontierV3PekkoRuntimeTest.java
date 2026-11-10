package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(10)
class FrontierV3PekkoRuntimeTest {
    private static ScheduledExecutionOwner owner(String id) {
        return new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, new SubjectId("settlement:" + id));
    }
    @Test void sameOwnerIsSerialWhileAnotherOwnerProgressesAndAdmissionIsBounded() throws Exception {
        var entered = new CountDownLatch(1); var release = new CountDownLatch(1);
        var secondRan = new AtomicBoolean();
        try (var runtime = new FrontierV3PekkoRuntime(2)) {
            var first = new FutureTask<>(() -> { entered.countDown(); release.await(); return 1; });
            assertTrue(runtime.advice(owner("one"), first).isPresent());
            assertTrue(entered.await(3, TimeUnit.SECONDS));
            var second = new FutureTask<>(() -> { secondRan.set(true); return 2; });
            assertTrue(runtime.advice(owner("one"), second).isPresent());
            assertTrue(runtime.advice(owner("one"), new FutureTask<>(() -> 99)).isEmpty());
            var foreign = new FutureTask<>(() -> 3);
            assertTrue(runtime.advice(owner("two"), foreign).isPresent());
            assertEquals(3, foreign.get(3, TimeUnit.SECONDS));
            assertFalse(secondRan.get(), "one owner cannot execute simultaneous handlers");
            release.countDown();
            assertEquals(1, first.get(3, TimeUnit.SECONDS));
            assertEquals(2, second.get(3, TimeUnit.SECONDS));
        } finally { release.countDown(); }
    }
    @Test void failedWorkIsReportedAndNextMessageStillExecutes() throws Exception {
        try (var runtime = new FrontierV3PekkoRuntime(2)) {
            var failed = new FutureTask<Integer>(() -> { throw new IllegalArgumentException("calculation failed"); });
            runtime.advice(owner("one"), failed).orElseThrow();
            assertInstanceOf(IllegalArgumentException.class, assertThrows(ExecutionException.class,
                    () -> failed.get(3, TimeUnit.SECONDS)).getCause());
            var next = new FutureTask<>(() -> 7);
            runtime.advice(owner("one"), next).orElseThrow();
            assertEquals(7, next.get(3, TimeUnit.SECONDS));
        }
    }
    @Test void closingEpochCancelsAcceptedWorkAndCannotAcceptLateWork() throws Exception {
        var entered = new CountDownLatch(1); var interrupted = new CountDownLatch(1);
        var runtime = new FrontierV3PekkoRuntime(1);
        var first = new FutureTask<>(() -> {
            entered.countDown();
            try { new CountDownLatch(1).await(); }
            catch (InterruptedException expected) { interrupted.countDown(); throw expected; }
            return 1;
        });
        runtime.advice(owner("one"), first).orElseThrow();
        try {
            assertTrue(entered.await(3, TimeUnit.SECONDS));
            var queued = new FutureTask<>(() -> 2);
            runtime.advice(owner("one"), queued).orElseThrow();
            runtime.close();
            assertTrue(interrupted.await(3, TimeUnit.SECONDS));
            assertTrue(first.isCancelled()); assertTrue(queued.isCancelled());
            assertEquals(0, runtime.outstanding());
            assertTrue(runtime.advice(owner("two"), new FutureTask<>(() -> 3)).isEmpty());
        } finally { runtime.close(); }
    }
    @Test void completedAdviceCannotAuthorizeWorkAfterItsRuntimeEpochCloses() throws Exception {
        ScheduledActionPlanner<Integer> planner = (state, action) -> java.util.List.of();
        var host = new FrontierV3ScheduledPreparation<>(planner);
        try {
            var ready = new CountDownLatch(1); host.onReady(ready::countDown);
            var work = host.beginAdvice(ScheduledAdvisory.<Integer>owned(owner("one"),
                    () -> (state, at) -> java.util.Optional.of(() -> java.util.List::of))).orElseThrow();
            assertTrue(ready.await(3, TimeUnit.SECONDS));
            var completion = work.poll().orElseThrow();
            host.close();
            assertThrows(CancellationException.class, () -> completion.revalidate(1,
                    new io.farfrontier.palemirror.frontier.v3.api.SimInstant(1)));
            assertThrows(CancellationException.class, work::poll);
        } finally { host.close(); }
    }
    @Test void modLoaderNeedNotEnumerateLibraryReferenceResources() throws Exception {
        var isolated = new ClassLoader(FrontierV3PekkoRuntime.class.getClassLoader()) {
            @Override public java.util.Enumeration<java.net.URL> getResources(String name) throws java.io.IOException {
                return name.equals("reference.conf") ? java.util.Collections.emptyEnumeration() : super.getResources(name);
            }
        };
        assertFalse(com.typesafe.config.ConfigFactory.defaultReference(isolated).hasPath("pekko.loggers"),
                "reproduce the NeoForge layer visibility mismatch before applying library defaults");
        try (var runtime = new FrontierV3PekkoRuntime(2, isolated)) {
            var task = new FutureTask<>(() -> 17);
            runtime.advice(owner("one"), task).orElseThrow();
            assertEquals(17, task.get(3, TimeUnit.SECONDS));
        }
    }
    @Test void undeclaredOwnerIsRejectedBeforeAsynchronousCalculation() {
        ScheduledAdvisory<Integer> work = () -> (current, at) -> java.util.Optional.empty();
        assertThrows(IllegalStateException.class, work::executionOwner);
        assertThrows(NullPointerException.class, () -> ScheduledAdvisory.owned(null, work));
    }
}
