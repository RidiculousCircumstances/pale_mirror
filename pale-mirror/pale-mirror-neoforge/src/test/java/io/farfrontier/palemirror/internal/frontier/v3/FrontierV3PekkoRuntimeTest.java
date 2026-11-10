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
    @Test void responsiveWorkEntersASaturatedOwnerWithoutConcurrentExecutionOrRaisingTheBound() throws Exception {
        var entered = new CountDownLatch(1); var release = new CountDownLatch(1);
        var active = new AtomicInteger(); var home = owner("saturated");
        var first = new CompletableFuture<Integer>(); var second = new CompletableFuture<Integer>();
        var foreign = new CompletableFuture<Integer>();
        try (var runtime = new FrontierV3PekkoRuntime(2)) {
            runtime.advice(home, first, () -> {
                assertEquals(1, active.incrementAndGet()); entered.countDown();
                try { assertTrue(release.await(3, TimeUnit.SECONDS)); }
                catch (InterruptedException failure) { throw new AssertionError(failure); }
                finally { active.decrementAndGet(); }
            }).orElseThrow();
            assertTrue(entered.await(3, TimeUnit.SECONDS));
            runtime.advice(home, second, () -> {
                assertEquals(1, active.incrementAndGet()); active.decrementAndGet();
            }).orElseThrow();
            runtime.advice(owner("foreign"), foreign, () -> { }).orElseThrow();
            assertFalse(runtime.adviceAvailable()); assertFalse(runtime.adviceAvailable(home));
            var urgent = new FutureTask<>(() -> { assertEquals(1, active.incrementAndGet()); active.decrementAndGet(); return 42; });
            runtime.advice(home, ScheduledAdviceService.RESPONSIVE, urgent).orElseThrow();
            assertTrue(runtime.advice(home, ScheduledAdviceService.RESPONSIVE, new FutureTask<>(() -> 0)).isEmpty());
            // Auxiliary and critical work still share exactly the previous total bound.
            var auxiliary = new FutureTask<>(() -> { new CountDownLatch(1).await(); return 0; });
            runtime.auxiliary(auxiliary).orElseThrow();
            assertTrue(runtime.critical(new FutureTask<>(() -> { new CountDownLatch(1).await(); return 0; })));
            assertFalse(runtime.critical(new FutureTask<>(() -> 0)));
            assertEquals(runtime.workers() + 4, runtime.outstanding());
            assertFalse(urgent.isDone(), "an admitted urgent message cannot preempt its current owner handler");
            release.countDown(); assertEquals(42, urgent.get(3, TimeUnit.SECONDS));
            assertFalse(first.isDone()); assertFalse(second.isDone());
            assertEquals(0, active.get());
            first.cancel(false); second.cancel(false); foreign.cancel(false);
        } finally { release.countDown(); }
    }
    @Test void cancelledResponsiveSliceRetainsItsReserveUntilTheActualHandlerReturns() throws Exception {
        var entered = new CountDownLatch(1); var release = new CountDownLatch(1);
        var result = new CompletableFuture<Integer>(); var home = owner("cancelled-urgent");
        try (var runtime = new FrontierV3PekkoRuntime(2)) {
            runtime.advice(home, ScheduledAdviceService.RESPONSIVE, result, () -> {
                entered.countDown();
                try { assertTrue(release.await(3, TimeUnit.SECONDS)); }
                catch (InterruptedException failure) { throw new AssertionError(failure); }
            }).orElseThrow();
            assertTrue(entered.await(3, TimeUnit.SECONDS)); result.cancel(false);
            assertFalse(runtime.adviceAvailable(home, ScheduledAdviceService.RESPONSIVE));
            assertTrue(runtime.critical(new FutureTask<>(() -> { new CountDownLatch(1).await(); return 0; })));
            assertFalse(runtime.critical(new FutureTask<>(() -> 0)), "cancel cannot oversubscribe a running reserve");
            release.countDown();
            var next = new FutureTask<>(() -> 7);
            // The completion of a separately queued owner message proves the previous
            // handler has returned; a cancelled future alone would not prove that.
            var barrier = new FutureTask<>(() -> 1); runtime.advice(home, barrier).orElseThrow();
            assertEquals(1, barrier.get(3, TimeUnit.SECONDS));
            runtime.advice(home, ScheduledAdviceService.RESPONSIVE, next).orElseThrow();
            assertEquals(7, next.get(3, TimeUnit.SECONDS));
        } finally { release.countDown(); }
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
            assertTrue(runtime.adviceAvailable(), "global capacity can remain free while this owner is full");
            assertFalse(runtime.adviceAvailable(owner("one")));
            assertTrue(runtime.adviceAvailable(owner("two")));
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
    @Test void oneOwnerBatchReusesExactImmutableBranchesWithoutPublishingDecisions() throws Exception {
        var view = new io.farfrontier.palemirror.frontier.v3.model.ImmutableInputView<Object>();
        var a = new Object(); var b = new Object(); var computes = new AtomicInteger();
        var firstValue = new AtomicReference<Object>();
        try (var runtime = new FrontierV3PekkoRuntime(2)) {
            var first = new FutureTask<>(() -> {
                firstValue.set(view.get(java.util.List.of(a), () -> { computes.incrementAndGet(); return new Object(); }));
                return view.get(java.util.List.of(b), () -> { computes.incrementAndGet(); return new Object(); });
            });
            var second = new FutureTask<>(() -> view.get(java.util.List.of(a),
                    () -> { computes.incrementAndGet(); return new Object(); }));
            try (var turn = runtime.openDispatchTurn()) {
                runtime.advice(owner("one"), first).orElseThrow();
                runtime.advice(owner("one"), second).orElseThrow();
                assertFalse(first.isDone()); assertFalse(second.isDone());
                assertThrows(IllegalStateException.class, runtime::openDispatchTurn);
            }
            first.get(3, TimeUnit.SECONDS);
            assertSame(firstValue.get(), second.get(3, TimeUnit.SECONDS));
            assertEquals(2, computes.get(), "A->B->A uses exact inputs retained across this owner batch");
            assertEquals(1, runtime.batches()); assertEquals(2, runtime.batchedCalculations());
        }
    }
    @Test void closingAnEpochCancelsStagedBatchAndOldTurnCannotFlushANewTurn() {
        var runtime = new FrontierV3PekkoRuntime(2);
        var firstTurn = runtime.openDispatchTurn(); firstTurn.close();
        var nextTurn = runtime.openDispatchTurn();
        assertThrows(IllegalStateException.class, firstTurn::close);
        var staged = new FutureTask<>(() -> 9);
        runtime.advice(owner("one"), staged).orElseThrow();
        runtime.close(); nextTurn.close();
        assertTrue(staged.isCancelled()); assertEquals(0, runtime.outstanding());
        assertEquals(0, runtime.batches());
    }
    @Test void realKernelFlushesOwnerBatchBeforeReturningAndPublishesFreshSequentialDecisions() throws Exception {
        var base = FrontierV3RuntimeCounterTestFixture.configuration();
        var home = owner("batch-home");
        var actions = java.util.List.of("one", "two").stream().map(id -> new ScheduledAction(
                new io.farfrontier.palemirror.frontier.v3.api.ScheduleId("schedule:batch-" + id),
                new io.farfrontier.palemirror.frontier.v3.api.SimInstant(1), 0,
                new SubjectId("subject:batch-" + id), "test.batch", 1)).toList();
        ScheduledActionPlanner<FrontierV3RuntimeCounterTestFixture.Counter> policy = new ScheduledActionPlanner<>() {
            public java.util.List<io.farfrontier.palemirror.frontier.v3.api.ProposedEvent> plan(
                    FrontierV3RuntimeCounterTestFixture.Counter state, ScheduledAction action) {
                throw new AssertionError("conditional preparation bypass");
            }
            public java.util.Optional<ScheduledAdvisory<FrontierV3RuntimeCounterTestFixture.Counter>> advice(
                    FrontierV3RuntimeCounterTestFixture.Counter state, ScheduledAction action,
                    io.farfrontier.palemirror.frontier.v3.api.SimInstant at) {
                return java.util.Optional.of(ScheduledAdvisory.owned(home, () -> (current, now) ->
                        java.util.Optional.of(() -> () -> java.util.List.of(new io.farfrontier.palemirror.frontier.v3.api.ProposedEvent(
                                action.subject(), new FrontierV3RuntimeCounterTestFixture.Delta(current.value() + 1))))));
            }
        };
        try (var host = new FrontierV3ScheduledPreparation<>(policy)) {
            var ready = new Semaphore(0); host.onReady(ready::release);
            var config = new FrontierEngineConfiguration<>(base.worldId(), base.initialState(), base.initialInstant(),
                    base.commandPlanner(), host, base.reducer(), base.stateCodec(), base.projectionMapper(),
                    base.limits(), actions, base.transactionCommitter());
            var engine = FrontierEngines.createCanonicalStateAccess(config);
            var at = new io.farfrontier.palemirror.frontier.v3.api.SimInstant(1);
            var budget = new WorkBudget(16,16);
            engine.advanceTo(at, budget);
            assertTrue(ready.tryAcquire(2,3,TimeUnit.SECONDS), "returning the host turn must flush its admitted work");
            assertEquals(0, engine.canonicalState().state().value(), "worker results have no mutation authority");
            for (int turn = 0; turn < 16 && !engine.checkpoint().schedules().isEmpty(); turn++) {
                engine.advanceTo(at,budget);
                if (engine.hasPendingCalculation()) assertTrue(ready.tryAcquire(3,TimeUnit.SECONDS));
            }
            assertTrue(engine.checkpoint().schedules().isEmpty());
            assertEquals(3, engine.canonicalState().state().value(), "second exact decision uses the first committed result");
            var telemetry = com.google.gson.JsonParser.parseString(host.diagnostic(false)).getAsJsonObject();
            assertEquals(1, telemetry.get("ownerBatches").getAsLong());
            assertEquals(2, telemetry.get("batchedCalculations").getAsLong());
        }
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
