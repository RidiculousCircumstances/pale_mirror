package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(10)
class FrontierV3PekkoRuntimeTest {
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aBurstOfAdmittedHeadsDrainsThroughOneConfiguredWorker(boolean forecast) throws Exception {
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var blocker = new CompletableFuture<Void>();
        var finished = new java.util.ArrayList<CompletableFuture<Void>>();
        var executions = new AtomicInteger();
        var ordinary = ScheduledExecutionUrgency.ORDINARY;
        try (var runtime = new FrontierV3PekkoRuntime(1, 1)) {
            try {
                Runnable hold = () -> {
                    started.countDown();
                    awaitRelease(release);
                    blocker.complete(null);
                };
                var holdingOwner = owner("burst-hold");
                (forecast ? runtime.queuedForecast(holdingOwner, ordinary, blocker, hold)
                        : runtime.queuedAdvice(holdingOwner, ordinary, blocker, hold)).orElseThrow();
                assertTrue(started.await(3, TimeUnit.SECONDS));
                for (int index = 0; index < 30; index++) {
                    var home = owner("burst-" + index);
                    for (var urgency : java.util.List.of(ordinary, ScheduledExecutionUrgency.BACKGROUND)) {
                        var result = new CompletableFuture<Void>();
                        Runnable run = () -> {
                            executions.incrementAndGet();
                            result.complete(null);
                        };
                        (forecast ? runtime.queuedForecast(home, urgency, result, run)
                                : runtime.queuedAdvice(home, urgency, result, run)).orElseThrow();
                        finished.add(result);
                    }
                }
                assertEquals(61, runtime.outstanding());
                assertEquals(0, executions.get());
            } finally { release.countDown(); }
            CompletableFuture.allOf(finished.toArray(CompletableFuture[]::new)).get(5, TimeUnit.SECONDS);
            assertEquals(60, executions.get());
        }
    }

    @Test void aSerializedBackgroundForecastStartsWhileOrdinaryWorkKeepsYielding() throws Exception {
        var settlement = owner("serialized-forecast");
        var ordinary = new CompletableFuture<Integer>();
        var background = new CompletableFuture<Boolean>();
        var entered = new CountDownLatch(1);
        try (var runtime = new FrontierV3PekkoRuntime(1)) {
            try {
                runtime.queuedForecast(settlement, ScheduledExecutionUrgency.ORDINARY, ordinary, () -> {
                    entered.countDown();
                    long until = System.nanoTime() + 50_000;
                    while (System.nanoTime() < until) Thread.onSpinWait();
                }).orElseThrow();
                assertTrue(entered.await(3, TimeUnit.SECONDS));
                runtime.queuedForecast(settlement, ScheduledExecutionUrgency.BACKGROUND, background,
                        () -> background.complete(!ordinary.isDone())).orElseThrow();
                assertTrue(background.get(3, TimeUnit.SECONDS),
                        "queued background work must start before the ordinary continuation completes");
            } finally { ordinary.cancel(false); }
        }
    }
    @Test void configuredForecastSlotsAreActualAndOneSettlementRemainsSerialUntilReturn() throws Exception {
        var running = new CountDownLatch(3);
        var releaseFirst = new CountDownLatch(1);
        var releaseOthers = new CountDownLatch(1);
        var first = new CompletableFuture<Integer>();
        var second = new CompletableFuture<Integer>();
        var third = new CompletableFuture<Integer>();
        var next = new CompletableFuture<Integer>();
        var returned = new AtomicBoolean();
        var a = owner("forecast-a");
        try (var runtime = new FrontierV3PekkoRuntime(1, 3)) {
            assertEquals(3, runtime.forecastWorkers());
            assertEquals(1, runtime.workers());
            try {
                runtime.queuedForecast(a, ScheduledExecutionUrgency.ORDINARY, first, () -> {
                    running.countDown();
                    try { releaseFirst.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                    returned.set(true); first.complete(1);
                }).orElseThrow();
                runtime.queuedForecast(owner("forecast-b"), ScheduledExecutionUrgency.ORDINARY, second, () -> {
                    running.countDown();
                    try { releaseOthers.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                    second.complete(2);
                }).orElseThrow();
                runtime.queuedForecast(owner("forecast-c"), ScheduledExecutionUrgency.ORDINARY, third, () -> {
                    running.countDown();
                    try { releaseOthers.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                    third.complete(3);
                }).orElseThrow();
                assertTrue(running.await(3, TimeUnit.SECONDS));
                first.cancel(false);
                runtime.queuedForecast(a, ScheduledExecutionUrgency.ORDINARY, next,
                        () -> { if (!returned.get()) next.completeExceptionally(new AssertionError("same address overlapped")); else next.complete(4); }).orElseThrow();
                // Free actual worker capacity while the cancelled first slice
                // remains running. A distinct address can proceed, the same one cannot.
                releaseOthers.countDown();
                assertEquals(2, second.get(3, TimeUnit.SECONDS));
                assertEquals(3, third.get(3, TimeUnit.SECONDS));
                var independent = new CompletableFuture<Integer>();
                runtime.queuedForecast(owner("forecast-d"), ScheduledExecutionUrgency.ORDINARY, independent,
                        () -> independent.complete(5)).orElseThrow();
                assertEquals(5, independent.get(3, TimeUnit.SECONDS));
                assertFalse(next.isDone());
            } finally { releaseOthers.countDown(); releaseFirst.countDown(); }
            assertEquals(4, next.get(3, TimeUnit.SECONDS));
        }
    }
    @Test void retainedAddressLimitIncludesCancelledRunningWorkAndLeavesForeignAddressAdmissible() throws Exception {
        var home = owner("limited-forecast"); var ordinary = ScheduledExecutionUrgency.ORDINARY;
        var entered = new CountDownLatch(1); var release = new CountDownLatch(1);
        var first = new CompletableFuture<Integer>(); var waiting = new CompletableFuture<Integer>();
        var refused = new AtomicReference<FrontierV3PekkoRuntime.RetainedRefusal>();
        try (var runtime = new FrontierV3PekkoRuntime(1)) {
            try {
                runtime.queuedForecast(home, ordinary, first, () -> {
                    entered.countDown(); awaitRelease(release);
                }, 2, refused::set).orElseThrow();
                assertTrue(entered.await(3, TimeUnit.SECONDS));
                runtime.queuedForecast(home, ordinary, waiting, () -> waiting.complete(2), 2, refused::set).orElseThrow();
                first.cancel(false);
                var rejected = new CompletableFuture<Integer>();
                assertTrue(runtime.queuedForecast(home, ordinary, rejected, () -> rejected.complete(99), 2, refused::set).isEmpty());
                assertEquals(FrontierV3PekkoRuntime.RetainedRefusal.ADDRESS_FULL, refused.get());
                assertEquals("ADDRESS_RELEASE", refused.get().retryCondition);
                assertEquals(java.util.Map.of(home.subject().value(), 2), runtime.retainedPressure().get("forecastDepthByHome"));
                var foreign = new CompletableFuture<Integer>();
                runtime.queuedForecast(owner("independent-forecast"), ordinary, foreign, () -> foreign.complete(3), 2, refused::set).orElseThrow();
                assertEquals(3, foreign.get(3, TimeUnit.SECONDS));
                assertFalse(waiting.isDone());
            } finally { release.countDown(); }
            assertEquals(2, waiting.get(3, TimeUnit.SECONDS));
            var successor = new CompletableFuture<Integer>();
            runtime.queuedForecast(home, ordinary, successor, () -> successor.complete(4), 2, refused::set).orElseThrow();
            assertEquals(4, successor.get(3, TimeUnit.SECONDS));
        }
    }
    @Test void domesticPreparationProgressesWithoutCancellingTheSameSettlementsYieldingOutlook() throws Exception {
        var settlement = owner("independent-outlook");
        var background = new CompletableFuture<Integer>(); var domestic = new CompletableFuture<Integer>();
        var started = new CountDownLatch(1); var completeOutlook = new AtomicBoolean();
        try (var runtime = new FrontierV3PekkoRuntime(1)) {
            runtime.queuedForecast(settlement, ScheduledExecutionUrgency.BACKGROUND, background, () -> {
                started.countDown(); if (completeOutlook.get()) background.complete(7);
            }).orElseThrow();
            assertTrue(started.await(3, TimeUnit.SECONDS));
            runtime.queuedForecast(settlement, ScheduledExecutionUrgency.ORDINARY, domestic, () -> domestic.complete(3)).orElseThrow();
            assertEquals(3, domestic.get(3, TimeUnit.SECONDS));
            assertFalse(background.isDone(), "foreground completion must not cancel the independent forecast");
            completeOutlook.set(true);
            assertEquals(7, background.get(3, TimeUnit.SECONDS));
        }
    }
    @Test void assignedOperationsProgressDuringForecastAndSerializeCancelledSlicesUntilReturn() throws Exception {
        var settlement = owner("busy-settlement");
        var first = new io.farfrontier.palemirror.frontier.v3.api.CommandId("test:first");
        var other = new io.farfrontier.palemirror.frontier.v3.api.CommandId("test:other");
        var forecast = new CompletableFuture<Integer>();
        var active = new CompletableFuture<Integer>();
        var next = new CompletableFuture<Integer>();
        var independent = new CompletableFuture<Integer>();
        var forecasting = new CountDownLatch(1);
        var running = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var returned = new AtomicBoolean();
        var ordinary = ScheduledExecutionUrgency.ORDINARY;
        try (var runtime = new FrontierV3PekkoRuntime(1)) {
            try {
                runtime.queuedAdvice(settlement, ordinary, forecast, () -> {
                    forecasting.countDown(); awaitRelease(release); forecast.complete(1);
                }).orElseThrow();
                assertTrue(forecasting.await(3, TimeUnit.SECONDS));
                runtime.queuedAction(settlement, first, ordinary, active, () -> {
                    running.countDown(); awaitRelease(release); returned.set(true);
                }).orElseThrow();
                assertTrue(running.await(3, TimeUnit.SECONDS));
                active.cancel(false);
                runtime.queuedAction(settlement, first, ordinary, next, () -> {
                    assertTrue(returned.get()); next.complete(2);
                }).orElseThrow();
                runtime.queuedAction(settlement, other, ordinary, independent, () -> independent.complete(3)).orElseThrow();
                assertEquals(3, independent.get(3, TimeUnit.SECONDS));
                var otherTown = new CompletableFuture<Integer>();
                runtime.queuedAction(owner("second-settlement"), first, ordinary, otherTown, () -> otherTown.complete(4)).orElseThrow();
                assertEquals(4, otherTown.get(3, TimeUnit.SECONDS), "the same local command can advance in another settlement");
            } finally { release.countDown(); }
            assertEquals(2, next.get(3, TimeUnit.SECONDS));
            assertEquals(1, forecast.get(3, TimeUnit.SECONDS));
        }
    }
    private static void awaitRelease(CountDownLatch release) {
        try { assertTrue(release.await(5, TimeUnit.SECONDS)); }
        catch (InterruptedException failure) { throw new AssertionError(failure); }
    }

    @Test void anActiveReaderPromotesItsExistingSharedCursorWithoutPromotingBackgroundSiblings() throws Exception {
        var entered = new CountDownLatch(1); var release = new CountDownLatch(1);
        var first = new AtomicReference<String>(); var progress = new AtomicInteger(); var active = new AtomicInteger();
        var shared = new CompletableFuture<Integer>(); var background = new CompletableFuture<Integer>();
        try (var runtime = new FrontierV3PekkoRuntime(1)) {
            var blocker = new CompletableFuture<Integer>();
            runtime.queuedAdvice(owner("busy"), ScheduledExecutionUrgency.ORDINARY, blocker, () -> {
                entered.countDown();
                try { assertTrue(release.await(3, TimeUnit.SECONDS)); blocker.complete(0); }
                catch (InterruptedException failure) { throw new AssertionError(failure); }
            }).orElseThrow();
            assertTrue(entered.await(3, TimeUnit.SECONDS));
            try (var turn = runtime.openDispatchTurn()) {
                runtime.queuedAdvice(owner("shared"), ScheduledExecutionUrgency.BACKGROUND, background, () -> {
                    assertEquals(1, active.incrementAndGet());
                    try { first.compareAndSet(null, "background"); if (shared.isDone()) background.complete(4); }
                    finally { active.decrementAndGet(); }
                }).orElseThrow();
                assertSame(shared, runtime.queuedAdvice(owner("shared"), ScheduledExecutionUrgency.BACKGROUND, shared, () -> {
                    assertEquals(1, active.incrementAndGet());
                    try { first.compareAndSet(null, "shared"); if (progress.incrementAndGet() == 3) shared.complete(3); }
                    finally { active.decrementAndGet(); }
                }).orElseThrow());
            }
            int admitted = runtime.outstanding();
            assertTrue(runtime.prioritize(shared, ScheduledExecutionUrgency.ORDINARY));
            assertFalse(runtime.prioritize(shared, ScheduledExecutionUrgency.BACKGROUND));
            assertFalse(runtime.prioritize(new CompletableFuture<>(), ScheduledExecutionUrgency.COMBAT));
            assertEquals(admitted, runtime.outstanding(), "inheriting urgency grants no additional admission");
            var control = new FutureTask<>(() -> 0); assertTrue(runtime.critical(control)); control.get(3, TimeUnit.SECONDS);
            release.countDown();
            assertEquals(3, shared.get(3, TimeUnit.SECONDS));
            assertEquals(4, background.get(3, TimeUnit.SECONDS), "background service must still progress");
            assertEquals("shared", first.get(), "a mixed original batch must be split before its CPU lease");
            assertEquals(3, progress.get(), "promotion must continue the same cursor");
            assertFalse(runtime.prioritize(shared, ScheduledExecutionUrgency.COMBAT));
        } finally { release.countDown(); }
    }
    @Test void cancellingAPromotedComputationReturnsItsOriginalAdmissionSlot() throws Exception {
        var entered = new CountDownLatch(1); var release = new CountDownLatch(1);
        var home = new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.COMBAT, owner("promoted-slot").subject());
        try (var runtime = new FrontierV3PekkoRuntime(1)) {
            var result = new CompletableFuture<Integer>();
            runtime.advice(home, ScheduledAdviceService.RESPONSIVE, ScheduledExecutionUrgency.BACKGROUND, result, () -> {
                entered.countDown();
                try { assertTrue(release.await(3, TimeUnit.SECONDS)); }
                catch (InterruptedException failure) { throw new AssertionError(failure); }
            }).orElseThrow();
            assertTrue(entered.await(3, TimeUnit.SECONDS));
            assertTrue(runtime.prioritize(result, ScheduledExecutionUrgency.COMBAT)); result.cancel(false);
            assertFalse(runtime.adviceAvailable(home, ScheduledAdviceService.RESPONSIVE, ScheduledExecutionUrgency.BACKGROUND));
            var barrier = new CompletableFuture<Integer>();
            runtime.advice(home, ScheduledAdviceService.RESPONSIVE, ScheduledExecutionUrgency.COMBAT, barrier, () -> barrier.complete(1)).orElseThrow();
            release.countDown(); assertEquals(1, barrier.get(3, TimeUnit.SECONDS));
            assertTrue(runtime.adviceAvailable(home, ScheduledAdviceService.RESPONSIVE, ScheduledExecutionUrgency.BACKGROUND));
        } finally { release.countDown(); }
    }
    @Test void sleepingNavigationProducerRetainsItsExecutionOwnerAndCpuHistory() throws Exception {
        var navigation = new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.NAVIGATION, new SubjectId("navigation:admission"));
        try (var runtime = new FrontierV3PekkoRuntime(1)) {
            for (int pulse = 0; pulse < 3; pulse++) {
                var result = new CompletableFuture<Integer>();
                runtime.queuedAdvice(navigation, ScheduledExecutionUrgency.ORDINARY, result, () -> result.complete(1)).orElseThrow();
                assertEquals(1, result.get(3, TimeUnit.SECONDS));
                // Same-resource fence cannot execute until navigation's Finished
                // releases its execution slot, including its retirement decision.
                var fence = new CompletableFuture<Integer>();
                runtime.queuedAdvice(owner("navigation-fence"), ScheduledExecutionUrgency.ORDINARY, fence,
                        () -> fence.complete(runtime.actors())).orElseThrow();
                assertEquals(2, fence.get(3, TimeUnit.SECONDS),
                        "sleeping navigation retains its owner rather than recreating actors and resetting CPU debt every pulse");
            }
        }
    }
    @Test @Timeout(30) void completedTerrainColumnsCannotExhaustTheExecutionOwnerDirectory() throws Exception {
        try(var runtime=new FrontierV3PekkoRuntime(1)) {
            for(int i=0;i<4200;i++) {
                int value=i;
                var column=new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.TERRAIN,new SubjectId("column:"+i));
                var result=new CompletableFuture<Integer>();
                runtime.queuedAdvice(column,ScheduledExecutionUrgency.BACKGROUND,result,()->result.complete(value)).orElseThrow();
                assertEquals(value,result.get(3,TimeUnit.SECONDS));
            }
            // A different resource's barrier may overtake the last Finished,
            // so allow its one still-acknowledging column in this live count.
            var barrier=new FutureTask<>(()->1);assertTrue(runtime.critical(barrier));barrier.get(3,TimeUnit.SECONDS);
            assertTrue(runtime.actors()<=2,"completed columns must release their actors");
        }
    }
    @Test void cancelledTerrainRetainsSerializationUntilItsRunningSliceReturns() throws Exception {
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var active=new AtomicInteger();
        var column=new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.TERRAIN,new SubjectId("column:shared"));
        try(var runtime=new FrontierV3PekkoRuntime(2)) {
            var cancelled=new CompletableFuture<Integer>();
            runtime.queuedAdvice(column,ScheduledExecutionUrgency.BACKGROUND,cancelled,()->{
                assertEquals(1,active.incrementAndGet());entered.countDown();
                try{assertTrue(release.await(3,TimeUnit.SECONDS));}
                catch(InterruptedException failure){throw new AssertionError(failure);}
                finally{active.decrementAndGet();}
            }).orElseThrow();
            assertTrue(entered.await(3,TimeUnit.SECONDS));cancelled.cancel(false);
            var successor=new CompletableFuture<Integer>();
            runtime.queuedAdvice(column,ScheduledExecutionUrgency.BACKGROUND,successor,()->{
                assertEquals(1,active.incrementAndGet());active.decrementAndGet();successor.complete(2);
            }).orElseThrow();
            assertFalse(successor.isDone());release.countDown();assertEquals(2,successor.get(3,TimeUnit.SECONDS));
            var revisited=new CompletableFuture<Integer>();
            runtime.queuedAdvice(column,ScheduledExecutionUrgency.BACKGROUND,revisited,()->revisited.complete(3)).orElseThrow();
            assertEquals(3,revisited.get(3,TimeUnit.SECONDS));
        }finally{release.countDown();}
    }
    @Test void aWaitingMealRunsBeforeTheSameOwnersYieldingPatrolFinishes() throws Exception {
        var entered = new CountDownLatch(1); var mealRan = new AtomicBoolean(); var active = new AtomicInteger();
        var patrol = new CompletableFuture<Integer>(); var meal = new CompletableFuture<Integer>();
        var home = owner("meal-and-patrol");
        try (var runtime = new FrontierV3PekkoRuntime(1)) {
            runtime.queuedAdvice(home, ScheduledExecutionUrgency.ORDINARY, patrol, () -> {
                assertEquals(1, active.incrementAndGet());
                try { entered.countDown(); if (mealRan.get()) patrol.complete(1); }
                finally { active.decrementAndGet(); }
            }).orElseThrow();
            assertTrue(entered.await(3, TimeUnit.SECONDS));
            runtime.queuedAdvice(home, ScheduledExecutionUrgency.ORDINARY, meal, () -> {
                assertEquals(1, active.incrementAndGet());
                try { mealRan.set(true); meal.complete(2); }
                finally { active.decrementAndGet(); }
            }).orElseThrow();
            assertEquals(2, meal.get(3, TimeUnit.SECONDS));
            assertEquals(1, patrol.get(3, TimeUnit.SECONDS));
        }
    }
    @Test void interruptingAStaleCriticalTaskKeepsTheSharedDispatcherWorkerUsable() throws Exception {
        var entered = new CountDownLatch(1);
        var firstWorker = new AtomicReference<Thread>();
        try (var runtime = new FrontierV3PekkoRuntime(1)) {
            var stale = new FutureTask<>(() -> {
                firstWorker.set(Thread.currentThread());
                entered.countDown();
                long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
                while (!Thread.currentThread().isInterrupted() && System.nanoTime() < limit)
                    java.util.concurrent.locks.LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1));
                return 0;
            });
            assertTrue(runtime.critical(stale));
            assertTrue(entered.await(3, TimeUnit.SECONDS));
            var next = new FutureTask<>(() -> {
                assertFalse(Thread.currentThread().isInterrupted());
                return Thread.currentThread();
            });
            assertTrue(runtime.critical(next));
            assertTrue(stale.cancel(true));
            assertSame(firstWorker.get(), next.get(3, TimeUnit.SECONDS));
        }
    }
    @Test void realtimeBatchProgressesWhileEconomicAndLegacyThreadsAreBothBlocked() throws Exception {
        var entered=new CountDownLatch(3);var release=new CountDownLatch(1);
        try(var runtime=new FrontierV3PekkoRuntime(1)){
            runtime.advice(owner("economy"),new FutureTask<>(()->{entered.countDown();release.await();return 0;})).orElseThrow();
            assertTrue(runtime.critical(new FutureTask<>(()->{entered.countDown();release.await();return 0;})));
            var combat=new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.COMBAT,owner("economy").subject());
            runtime.advice(combat,ScheduledAdviceService.RESPONSIVE,new FutureTask<>(()->{
                assertTrue(Thread.currentThread().getName().contains("pm-combat-planning-dispatcher"));entered.countDown();release.await();return 0;
            })).orElseThrow();
            assertTrue(entered.await(3,TimeUnit.SECONDS));
            var batch=runtime.realtime(combat,java.util.List.<java.util.function.Supplier<String>>of(()->Thread.currentThread().getName())).orElseThrow();
            assertTrue(batch.get(3,TimeUnit.SECONDS).getFirst().contains("pm-realtime-dispatcher"));
            assertEquals(1,runtime.realtimeCalculations());
        }finally{release.countDown();}
    }
    @Test void declaredCombatPositionPlanningDoesNotQueueBehindEconomicOrExactWork() throws Exception {
        var entered=new CountDownLatch(2);var release=new CountDownLatch(1);
        try(var runtime=new FrontierV3PekkoRuntime(1)){
            runtime.advice(owner("same-home"),new FutureTask<>(()->{entered.countDown();release.await();return 0;})).orElseThrow();
            assertTrue(runtime.critical(new FutureTask<>(()->{entered.countDown();release.await();return 0;})));
            assertTrue(runtime.critical(new FutureTask<>(()->0)));
            assertTrue(entered.await(3,TimeUnit.SECONDS));
            var combat=new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.COMBAT,owner("same-home").subject());
            var position=new FutureTask<>(()->Thread.currentThread().getName());
            runtime.advice(combat,ScheduledAdviceService.RESPONSIVE,position).orElseThrow();
            assertTrue(position.get(3,TimeUnit.SECONDS).contains("pm-combat-planning-dispatcher"));
        }finally{release.countDown();}
    }
    @ParameterizedTest @EnumSource(ScheduledExecutionUrgency.class)
    void cancelledCombatPlanningRetainsItsOwnerAndFacilitySlotUntilReturning(ScheduledExecutionUrgency urgency) throws Exception {
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);
        var home=new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.COMBAT,owner("planning-cancelled").subject());
        var other=new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.COMBAT,owner("planning-other").subject());
        var third=new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.COMBAT,owner("planning-third").subject());
        try(var runtime=new FrontierV3PekkoRuntime(1)){
            var result=new CompletableFuture<Integer>();
            runtime.advice(home,ScheduledAdviceService.RESPONSIVE,urgency,result,()->{
                entered.countDown();try{assertTrue(release.await(3,TimeUnit.SECONDS));}catch(InterruptedException failure){throw new AssertionError(failure);}
            }).orElseThrow();
            assertTrue(entered.await(3,TimeUnit.SECONDS));result.cancel(false);
            var barrier=new CompletableFuture<Integer>();runtime.advice(other,ScheduledAdviceService.RESPONSIVE,urgency,barrier,()->barrier.complete(1)).orElseThrow();
            assertFalse(runtime.adviceAvailable(home,ScheduledAdviceService.RESPONSIVE,urgency));
            assertFalse(runtime.adviceAvailable(third,ScheduledAdviceService.RESPONSIVE,urgency));
            release.countDown();assertEquals(1,barrier.get(3,TimeUnit.SECONDS));
            var next=new CompletableFuture<Integer>();runtime.advice(home,ScheduledAdviceService.RESPONSIVE,urgency,next,()->next.complete(2)).orElseThrow();
            assertEquals(2,next.get(3,TimeUnit.SECONDS));
        }finally{release.countDown();}
    }
    @Test void realtimeYieldLetsAnotherEncounterRunBeforeThisBatchFinishes() throws Exception {
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var foreignRan=new CountDownLatch(1);
        try(var runtime=new FrontierV3PekkoRuntime(1)){
            // Materialize the other encounter before occupying the sole real-time
            // worker; actor initialization is not a tactical calculation turn.
            runtime.realtime(owner("second"),java.util.List.<java.util.function.Supplier<Integer>>of(()->0)).orElseThrow().get(3,TimeUnit.SECONDS);
            var work=new java.util.ArrayList<java.util.function.Supplier<Integer>>();
            for(int i=0;i<32;i++){
                int ordinal=i;
                work.add(()->{
                    try{
                        if(ordinal==0){entered.countDown();assertTrue(release.await(3,TimeUnit.SECONDS));}
                        if(ordinal==8)assertTrue(foreignRan.await(3,TimeUnit.SECONDS),"a second encounter must not wait for the whole 32-fighter batch");
                    }catch(InterruptedException error){throw new AssertionError(error);}
                    return ordinal;
                });
            }
            var first=runtime.realtime(owner("first"),work).orElseThrow();
            assertTrue(entered.await(3,TimeUnit.SECONDS));
            var second=runtime.realtime(owner("second"),java.util.List.<java.util.function.Supplier<Integer>>of(()->{foreignRan.countDown();return -1;})).orElseThrow();
            var dispatched=new FutureTask<>(()->0);assertTrue(runtime.critical(dispatched));dispatched.get(3,TimeUnit.SECONDS);
            assertTrue(runtime.realtime(owner("third"),work).isEmpty(),"real-time admission has its own finite region budget");
            release.countDown();assertEquals(-1,second.get(3,TimeUnit.SECONDS).getFirst());
            assertEquals(java.util.stream.IntStream.range(0,32).boxed().toList(),first.get(3,TimeUnit.SECONDS));
        }finally{release.countDown();}
    }
    @Test void cancelledRealtimeWorkKeepsItsOwnerSlotUntilItsSliceReturns() throws Exception {
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);
        try(var runtime=new FrontierV3PekkoRuntime(1)){
            var batch=runtime.realtime(owner("cancelled-combat"),java.util.List.<java.util.function.Supplier<Integer>>of(()->{
                entered.countDown();try{assertTrue(release.await(3,TimeUnit.SECONDS));}catch(InterruptedException error){throw new AssertionError(error);}return 1;
            })).orElseThrow();
            assertTrue(entered.await(3,TimeUnit.SECONDS));batch.cancel(false);
            assertTrue(runtime.realtime(owner("cancelled-combat"),java.util.List.<java.util.function.Supplier<Integer>>of(()->2)).isEmpty());
            release.countDown();
            runtime.realtime(owner("barrier"),java.util.List.<java.util.function.Supplier<Integer>>of(()->3)).orElseThrow().get(3,TimeUnit.SECONDS);
            assertEquals(4,runtime.realtime(owner("cancelled-combat"),java.util.List.<java.util.function.Supplier<Integer>>of(()->4)).orElseThrow().get(3,TimeUnit.SECONDS).getFirst());
        }finally{release.countDown();}
    }
    @Test void closingAnEpochCancelsItsRealtimeResultsAndRejectsNewWork() {
        var runtime=new FrontierV3PekkoRuntime(1);runtime.close();
        assertTrue(runtime.realtime(owner("closed"),java.util.List.<java.util.function.Supplier<Integer>>of(()->1)).isEmpty());
        assertThrows(IllegalArgumentException.class,()->runtime.realtime(owner("oversized"),java.util.Collections.nCopies(33,()->1)));
    }
    private static ScheduledExecutionOwner owner(String id) {
        return new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, new SubjectId("settlement:" + id));
    }
    @Test void responsiveWorkEntersASaturatedOwnerWithoutConcurrentExecutionOrRaisingTheBound() throws Exception {
        var entered = new CountDownLatch(1); var release = new CountDownLatch(1);
        var secondReturned = new CountDownLatch(1);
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
                assertEquals(1, active.incrementAndGet()); active.decrementAndGet(); secondReturned.countDown();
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
            assertTrue(secondReturned.await(3, TimeUnit.SECONDS));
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
    @Test void anOwnerBatchCannotSpendANewLeaseForEveryMemberBeforeServingAnotherOwner() throws Exception {
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var completed=new AtomicInteger();
        var cancelledRan=new AtomicBoolean();var results=new java.util.ArrayList<CompletableFuture<Integer>>();
        try(var runtime=new FrontierV3PekkoRuntime(1)) {
            try(var turn=runtime.openDispatchTurn()) {
                for(int i=0;i<32;i++) {
                    int index=i;var result=new CompletableFuture<Integer>();results.add(result);
                    runtime.queuedAdvice(owner("large-batch"),ScheduledExecutionUrgency.ORDINARY,result,()->{
                        spendOrdinaryLease();
                        if(index==0) {
                            entered.countDown();
                            try{assertTrue(release.await(3,TimeUnit.SECONDS));}catch(InterruptedException failure){throw new AssertionError(failure);}
                        }
                        if(index==1)cancelledRan.set(true);
                        completed.incrementAndGet();result.complete(index);
                    }).orElseThrow();
                }
            }
            assertTrue(entered.await(3,TimeUnit.SECONDS));
            results.get(1).cancel(false);
            var other=new CompletableFuture<Integer>();
            runtime.queuedAdvice(owner("other-batch"),ScheduledExecutionUrgency.ORDINARY,other,()->other.complete(completed.get())).orElseThrow();
            // The separate executor fences coordinator admission while the owner
            // worker is held; this is not a timing assumption about mailbox delivery.
            var admitted=new FutureTask<>(()->1);assertTrue(runtime.critical(admitted));admitted.get(3,TimeUnit.SECONDS);
            release.countDown();
            assertTrue(other.get(3,TimeUnit.SECONDS)<31,"the other owner must run before the entire expensive batch finishes");
            for(int i=0;i<results.size();i++)if(i!=1)assertEquals(i,results.get(i).get(3,TimeUnit.SECONDS));
            assertFalse(cancelledRan.get());assertEquals(31,completed.get());
        }finally{release.countDown();}
    }
    @Test void yieldingPrefixCannotStarveUnstartedMembersAfterTheCpuCut() throws Exception {
        var lastRan=new AtomicBoolean();var first=new CompletableFuture<Integer>();var second=new CompletableFuture<Integer>();var last=new CompletableFuture<Integer>();
        try(var runtime=new FrontierV3PekkoRuntime(1)) {
            try(var turn=runtime.openDispatchTurn()) {
                runtime.queuedAdvice(owner("rotating-batch"),ScheduledExecutionUrgency.ORDINARY,first,()->{
                    spendOrdinaryLease();if(lastRan.get())first.complete(1);
                }).orElseThrow();
                runtime.queuedAdvice(owner("rotating-batch"),ScheduledExecutionUrgency.ORDINARY,second,()->{
                    spendOrdinaryLease();if(lastRan.get())second.complete(2);
                }).orElseThrow();
                runtime.queuedAdvice(owner("rotating-batch"),ScheduledExecutionUrgency.ORDINARY,last,()->{
                    lastRan.set(true);last.complete(3);
                }).orElseThrow();
            }
            assertEquals(3,last.get(3,TimeUnit.SECONDS));
            assertEquals(1,first.get(3,TimeUnit.SECONDS));assertEquals(2,second.get(3,TimeUnit.SECONDS));
        }
    }
    private static void spendOrdinaryLease() {
        long began=FrontierV3CpuTime.read();
        while(FrontierV3CpuTime.read()-began<CpuServiceScheduler.Service.ORDINARY.sliceNanos()*2)Thread.onSpinWait();
    }
    @Test void oneHandlerReusesExactImmutableBranchesWithoutPublishingDecisions() throws Exception {
        var view = new io.farfrontier.palemirror.frontier.v3.model.ImmutableInputView<Object>();
        var a = new Object(); var b = new Object(); var computes = new AtomicInteger();
        var firstValue = new AtomicReference<Object>();
        try (var runtime = new FrontierV3PekkoRuntime(2)) {
            var first = new FutureTask<>(() -> {
                firstValue.set(view.get(java.util.List.of(a), () -> { computes.incrementAndGet(); return new Object(); }));
                view.get(java.util.List.of(b), () -> { computes.incrementAndGet(); return new Object(); });
                return view.get(java.util.List.of(a), () -> { computes.incrementAndGet(); return new Object(); });
            });
            try (var turn = runtime.openDispatchTurn()) {
                runtime.advice(owner("one"), first).orElseThrow();
                assertFalse(first.isDone());
                assertThrows(IllegalStateException.class, runtime::openDispatchTurn);
            }
            var result = first.get(3, TimeUnit.SECONDS);
            assertSame(firstValue.get(), result);
            assertEquals(2, computes.get(), "A->B->A uses exact inputs retained in this handler's planning scope");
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
