package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3ScheduledPreparationTest {
    @Test @Timeout(10) void ownerWaitRunsOnPekkoButValidatesAndActivatesOnlyInTheCurrentHostEpoch() throws Exception {
        var hostThread = Thread.currentThread(); var computed = new AtomicReference<Thread>();
        var validated = new AtomicReference<Thread>(); var activated = new AtomicInteger();
        var action = new ScheduledAction(new ScheduleId("schedule:owner-wait"), new SimInstant(1), 1,
                new SubjectId("resident:owner-wait"), "test.owner_wait", 1);
        var address = new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, new SubjectId("settlement:owner-wait"));
        var planner = new ScheduledActionPlanner<Integer>() {
            public boolean admissionInPreparation(ScheduledAction due) { return true; }
            public List<ProposedEvent> plan(Integer value, ScheduledAction due) { throw new AssertionError("owner bypass"); }
            public Optional<ScheduledAdvisory<Integer>> advice(Integer value, ScheduledAction due, SimInstant at) {
                return Optional.of(ScheduledAdvisory.owned(address, () -> {
                    computed.set(Thread.currentThread());
                    return new ScheduledAdvisory.Completion<>() {
                        public Optional<ScheduledPreparation> revalidate(Integer current, SimInstant now) {
                            throw new AssertionError("wait changed into an event preparation");
                        }
                        public Optional<ScheduledWait<Integer>> hold(Integer current, SimInstant now) {
                            return Optional.of(new ScheduledWait<>(ScheduledHold.until(due, Set.of(action.subject()), new SimInstant(5), candidate -> {
                                validated.set(Thread.currentThread()); return candidate.equals(value);
                            }), () -> { assertSame(hostThread, Thread.currentThread()); activated.incrementAndGet(); }));
                        }
                    };
                }));
            }
        };
        ScheduledWait<Integer> late;
        try (var host = new FrontierV3ScheduledPreparation<>(planner, "frontier:owner-wait", 1)) {
            assertTrue(host.admissionInPreparation(action));
            var ready = new CountDownLatch(1); host.onReady(ready::countDown);
            var work = host.beginAdvice(host.advice(3, action, new SimInstant(1)).orElseThrow()).orElseThrow();
            assertTrue(ready.await(3, TimeUnit.SECONDS)); assertNotSame(hostThread, computed.get());
            var completion = work.poll().orElseThrow();
            var wait = completion.hold(3, new SimInstant(2)).orElseThrow();
            assertEquals(Optional.of(new SimInstant(5)), wait.proof().recheckAt());
            assertTrue(wait.proof().current(3, new SimInstant(4))); assertFalse(wait.proof().current(3, new SimInstant(5)));
            assertFalse(wait.proof().stillHeld().test(4)); assertEquals(0, activated.get());
            assertTrue(wait.proof().stillHeld().test(3)); assertSame(hostThread, validated.get());
            wait.activate().run(); assertEquals(1, activated.get());
            assertThrows(IllegalStateException.class, () -> wait.activate().run());
            late = completion.hold(3, new SimInstant(2)).orElseThrow();
        }
        assertFalse(late.proof().stillHeld().test(3));
        assertThrows(CancellationException.class, () -> late.activate().run());
        assertEquals(1, activated.get(), "closed-epoch delivery cannot install subscriptions");
    }

    @ParameterizedTest @ValueSource(ints = {2, 4}) @Timeout(10)
    void disposableAdviceRunsOffOwnerButOnlyCurrentOwnerMayAuthorizeItsExactContinuation(int workers) throws Exception {
        var owner = Thread.currentThread(); var entered = new CountDownLatch(1); var release = new CountDownLatch(1);
        var otherEntered = new CountDownLatch(1); var allEntered = new CountDownLatch(workers);
        var computed = new AtomicReference<Thread>(); var validated = new AtomicReference<Thread>();
        var action = new ScheduledAction(new ScheduleId("schedule:advice"), new SimInstant(1), 0, new SubjectId("subject:advice"), "advice", 1);
        ScheduledActionPlanner<Integer> planner = new ScheduledActionPlanner<>() {
            public List<ProposedEvent> plan(Integer state, ScheduledAction ignored) { throw new AssertionError("advice bypass"); }
            public List<ScheduledAction> reconsideredBy(Integer before, Integer after, SimInstant at) { return List.of(action); }
            public Optional<ScheduledAdvisory<Integer>> advice(Integer captured, ScheduledAction ignored, SimInstant at) {
                return Optional.of(ScheduledAdvisory.owned(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT,
                        new SubjectId("settlement:advice-" + captured)), () -> {
                    computed.set(Thread.currentThread()); allEntered.countDown();
                    if (captured == 7) otherEntered.countDown(); else entered.countDown();
                    try { release.await(); } catch (InterruptedException failure) { throw new IllegalStateException(failure); }
                    return (current, now) -> {
                        validated.set(Thread.currentThread());
                        return current.equals(captured) ? Optional.of(() -> () -> List.of(new ProposedEvent(action.subject(), new ScheduleEffect.Consumed(action.id()))))
                                : Optional.empty();
                    };
                }));
            }
        };
        try (var host = new FrontierV3ScheduledPreparation<>(planner, "frontier:parallel-advice", workers)) {
            var ready = new CountDownLatch(workers + 1); host.onReady(ready::countDown);
            var calculation = host.beginAdvice(host.advice(3, action, new SimInstant(1)).orElseThrow()).orElseThrow();
            entered.await(); assertFalse(calculation.ready()); assertTrue(calculation.poll().isEmpty()); assertNull(validated.get());
            assertNotSame(owner, computed.get());
            var other = host.beginAdvice(host.advice(7, action, new SimInstant(1)).orElseThrow()).orElseThrow();
            otherEntered.await();
            for (int i = 2; i < workers; i++)
                host.beginAdvice(host.advice(100 + i, action, new SimInstant(1)).orElseThrow()).orElseThrow();
            allEntered.await();
            var queued = host.beginAdvice(host.advice(701, action, new SimInstant(1)).orElseThrow()).orElseThrow();
            assertTrue(queued.poll().isEmpty());
            assertFalse(host.adviceCapacity(host.advice(702, action, new SimInstant(1)).orElseThrow()).getAsBoolean());
            assertTrue(host.adviceAvailable(), "global readiness includes the separate responsive reserve");
            assertTrue(host.beginAdvice(host.advice(702, action, new SimInstant(1)).orElseThrow()).isEmpty(),
                    "more compute workers must not expand the waiting queue or consume auxiliary headroom");
            assertTrue(other.poll().isEmpty());
            assertEquals(1, release.getCount(), "one blocked settlement forecast cannot serialize an independent forecast");
            // The live kernel holds its exact predecessor during this stage. An
            // unrelated forecast must not keep it queued behind this blocked work.
            var independentReady = new CountDownLatch(1); host.onReady(independentReady::countDown);
            var independent = host.beginPreparation(() -> () -> List.of(
                    new ProposedEvent(action.subject(), new ScheduleEffect.Consumed(action.id()))));
            independentReady.await();
            assertEquals(1, independent.poll().orElseThrow().size());
            assertEquals(1, release.getCount(), "exact preparation completes while the independent forecast is still blocked");
            host.onReady(ready::countDown);
            release.countDown(); ready.await();
            assertTrue(calculation.ready());
            var completion = calculation.poll().orElseThrow();
            assertTrue(queued.poll().orElseThrow().revalidate(4, new SimInstant(2)).isEmpty());
            assertTrue(other.poll().orElseThrow().revalidate(4, new SimInstant(2)).isEmpty());
            assertTrue(completion.revalidate(4, new SimInstant(2)).isEmpty());
            assertSame(owner, validated.get());
            var exactReady = new CountDownLatch(1); host.onReady(exactReady::countDown);
            var exact = host.beginPreparation(completion.revalidate(3, new SimInstant(2)).orElseThrow());
            exactReady.await(); assertEquals(1, exact.poll().orElseThrow().size());
            assertEquals(List.of(action), host.reconsideredBy(3, 4, new SimInstant(2)), "host wrapping must preserve addressed economic review requests");
        } finally { release.countDown(); }
    }

    @Test @Timeout(10) void combatResponseAndRoutineAdmissionRemainIndependentWhileSharingOneSerialOwner() throws Exception {
        var home=new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.COMBAT,new SubjectId("settlement:response-admission"));
        var other=new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.COMBAT,new SubjectId("settlement:other-admission"));
        var third=new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.COMBAT,new SubjectId("settlement:third-admission"));
        var finishRoutine=new AtomicBoolean();var finishCombat=new AtomicBoolean();
        var routineStarted=new CountDownLatch(1);var combatStarted=new CountDownLatch(1);var active=new AtomicInteger();
        ScheduledActionPlanner<Integer> planner=(state,action)->List.of();
        try(var host=new FrontierV3ScheduledPreparation<>(planner,"frontier:combat-admission",1)) {
            java.util.function.BiFunction<ScheduledExecutionOwner,ScheduledExecutionUrgency,ScheduledAdvisory<Integer>> work=(owner,urgency)->
                    ScheduledAdvisory.sliced(owner,ScheduledAdviceService.RESPONSIVE,urgency,()->{
                        assertEquals(1,active.incrementAndGet(),"one combat executor never runs concurrent owner portions");
                        try {
                            boolean done;
                            if(urgency==ScheduledExecutionUrgency.COMBAT){combatStarted.countDown();done=finishCombat.get();}
                            else {routineStarted.countDown();done=finishRoutine.get();}
                            return done?Optional.of((state,at)->Optional.of(new ScheduledPreparation.Ready(List::of))):Optional.empty();
                        } finally {active.decrementAndGet();}
                    });
            ScheduledAdviceCalculation<Integer> routine,secondRoutine,combat,secondCombat;
            var ready=new Semaphore(0);host.onReady(ready::release);
            try(var batch=host.openDispatchTurn()) {
                routine=host.beginAdvice(work.apply(home,ScheduledExecutionUrgency.ORDINARY)).orElseThrow();
                secondRoutine=host.beginAdvice(work.apply(other,ScheduledExecutionUrgency.BACKGROUND)).orElseThrow();
                assertFalse(host.adviceCapacity(work.apply(third,ScheduledExecutionUrgency.ORDINARY)).getAsBoolean());
                assertTrue(host.adviceCapacity(work.apply(home,ScheduledExecutionUrgency.COMBAT)).getAsBoolean(),
                        "the same home's ordinary post search cannot exclude its response before CPU arbitration");
                combat=host.beginAdvice(work.apply(home,ScheduledExecutionUrgency.COMBAT)).orElseThrow();
                secondCombat=host.beginAdvice(work.apply(other,ScheduledExecutionUrgency.COMBAT)).orElseThrow();
                assertFalse(host.adviceCapacity(work.apply(home,ScheduledExecutionUrgency.COMBAT)).getAsBoolean());
                assertFalse(host.adviceCapacity(work.apply(third,ScheduledExecutionUrgency.COMBAT)).getAsBoolean());
                assertTrue(host.beginAdvice(work.apply(third,ScheduledExecutionUrgency.COMBAT)).isEmpty(),"urgent admission remains bounded");
                assertTrue(host.beginAdvice(work.apply(home,ScheduledExecutionUrgency.ORDINARY)).isEmpty());
            }
            assertTrue(combatStarted.await(3,TimeUnit.SECONDS),"a response must execute before the routine search finishes");
            assertTrue(routineStarted.await(3,TimeUnit.SECONDS),"routine preparation must progress while combat keeps yielding");
            assertFalse(routine.ready());assertFalse(combat.ready());
            finishCombat.set(true);
            assertTrue(ready.tryAcquire(2,3,TimeUnit.SECONDS));
            assertTrue(combat.ready());assertTrue(secondCombat.ready());assertFalse(routine.ready());
            // Running urgent work did not take or release either routine reservation.
            assertFalse(host.adviceCapacity(work.apply(third,ScheduledExecutionUrgency.ORDINARY)).getAsBoolean());
            finishRoutine.set(true);assertTrue(ready.tryAcquire(2,3,TimeUnit.SECONDS));
            assertTrue(routine.ready());assertTrue(secondRoutine.ready());
            assertTrue(combat.poll().orElseThrow().revalidate(1,new SimInstant(2)).isPresent());
        } finally {finishRoutine.set(true);finishCombat.set(true);}
    }

    @Test @Timeout(10) void unfinishedOwnerSlicesYieldBehindTheOtherAdmittedMemberOfTheirBatch() throws Exception {
        var home = new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT,new SubjectId("settlement:cpu-slices"));
        var order = new java.util.concurrent.CopyOnWriteArrayList<String>(); var step = new AtomicInteger();
        ScheduledActionPlanner<Integer> planner = (state, action) -> List.of();
        try(var host = new FrontierV3ScheduledPreparation<>(planner,"frontier:sliced-owner",1)) {
            var ready = new CountDownLatch(2); host.onReady(ready::countDown);
            ScheduledAdviceCalculation<Integer> first,other;
            try(var batch = host.openDispatchTurn()) {
                first = host.beginAdvice(ScheduledAdvisory.sliced(home,()->{
                    int turn=step.incrementAndGet(); order.add("first-"+turn);
                    return turn==1 ? Optional.empty() : Optional.of((state,at)->Optional.of(new ScheduledPreparation.Ready(List::of)));
                })).orElseThrow();
                other = host.beginAdvice(ScheduledAdvisory.owned(home,()->{
                    order.add("other"); return (state,at)->Optional.of(new ScheduledPreparation.Ready(List::of));
                })).orElseThrow();
            }
            assertTrue(ready.await(3,TimeUnit.SECONDS));
            assertEquals(List.of("first-1","other","first-2"),order);
            assertTrue(first.ready()); assertTrue(other.ready());
            assertTrue(first.poll().orElseThrow().revalidate(1,new SimInstant(2)).isPresent());
            var telemetry=com.google.gson.JsonParser.parseString(host.diagnostic(false)).getAsJsonObject();
            assertEquals(2,telemetry.get("adviceCompleted").getAsLong());
            assertEquals(2,telemetry.get("batchedCalculations").getAsLong(),"continuations are not new admitted calculations");
            assertEquals(2,telemetry.get("ownerBatches").getAsLong());
            assertEquals(3,telemetry.get("adviceSlices").getAsLong());
            assertEquals(1,telemetry.get("yieldedAdviceSlices").getAsLong());
        }
    }

    @Test @Timeout(10) void cancellingAnUnfinishedCpuCursorTerminatesItsSelfContinuationAndRetainsEpochFence() throws Exception {
        var home = new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT,new SubjectId("settlement:cancel-slices"));
        var entered = new CountDownLatch(1);var calls = new AtomicInteger();
        var host = new FrontierV3ScheduledPreparation<Integer>((state,action)->List.of(),"frontier:cancel-slices",1);
        try {
            var calculation = host.beginAdvice(ScheduledAdvisory.sliced(home,()->{
                calls.incrementAndGet();entered.countDown();return Optional.empty();
            })).orElseThrow();
            assertTrue(entered.await(3,TimeUnit.SECONDS));calculation.cancel();host.close();
            assertTrue(calls.get()>0);assertThrows(CancellationException.class,calculation::poll);
            var telemetry=com.google.gson.JsonParser.parseString(host.diagnostic(false)).getAsJsonObject();
            assertEquals(0,telemetry.get("running").getAsLong());assertEquals(0,telemetry.get("queued").getAsLong());
        } finally { host.close(); }
    }

    @Test @Timeout(10) void checkedPublicationDoesNotWaitForTheBusyExactWorkerAndRetainsEpochFence() throws Exception {
        var entered = new CountDownLatch(1); var release = new CountDownLatch(1);
        var owner = Thread.currentThread(); var completed = new AtomicReference<Thread>();
        var subject = new SubjectId("subject:checked-publication");
        var id = new ScheduleId("schedule:checked-publication");
        var host = new FrontierV3ScheduledPreparation<Integer>((state, action) -> List.of(),"frontier:ready-publication");
        try {
            var blocked = host.beginPreparation(() -> {
                entered.countDown();
                try { release.await(); } catch (InterruptedException error) { Thread.currentThread().interrupt(); }
                return List::of;
            });
            entered.await(); assertTrue(blocked.poll().isEmpty());
            ScheduledPreparation publication = new ScheduledPreparation.Ready(() -> {
                completed.set(Thread.currentThread()); return List.of(new ProposedEvent(subject,new ScheduleEffect.Consumed(id)));
            });
            var mapped = publication.within(scope -> { throw new AssertionError("ready intent cannot re-enter worker preparation"); },
                    completion -> () -> List.copyOf(completion.get()));
            assertInstanceOf(ScheduledPreparation.Ready.class,mapped);
            var calculation = host.beginPreparation(mapped);
            assertEquals(1,calculation.poll().orElseThrow().size()); assertSame(owner,completed.get());
            assertEquals(1,release.getCount(),"fresh checked publication is independent of a blocked exact preparation");
            host.close();
            assertThrows(CancellationException.class,calculation::poll);
        } finally { release.countDown(); host.close(); }
    }

    @Test @Timeout(10) void preparationRunsOffOwnerAndOnlyOwnerCanCompleteItsEvents() throws Exception {
        var owner = Thread.currentThread(); var entered = new CountDownLatch(1); var release = new CountDownLatch(1);
        var preparedOn = new AtomicReference<Thread>(); var completedOn = new AtomicReference<Thread>();
        var action = new ScheduledAction(new ScheduleId("schedule:test"), new SimInstant(1), 0, new SubjectId("subject:test"), "test", 1);
        ScheduledActionPlanner<Integer> planner = new ScheduledActionPlanner<>() {
            public List<ProposedEvent> plan(Integer state, ScheduledAction action) { throw new AssertionError("preparation capability bypassed"); }
            public Optional<ScheduledPreparation> preparation(Integer state, ScheduledAction ignored, SimInstant at) {
                return Optional.of(() -> {
                    preparedOn.set(Thread.currentThread());
                    FrontierV3DelayTrace.task("EXACT_CHILD", "frontier:trace-test").mark("QUEUED");
                    entered.countDown();
                    try { release.await(); } catch (InterruptedException error) { throw new IllegalStateException(error); }
                    return () -> { completedOn.set(Thread.currentThread()); return List.of(new ProposedEvent(action.subject(), new ScheduleEffect.Consumed(action.id()))); };
                });
            }
        };
        var path = java.nio.file.Files.createTempFile("pm-delay-trace-", ".jfr");
        try (var recording = new jdk.jfr.Recording(); var host = new FrontierV3ScheduledPreparation<>(planner, "frontier:trace-test")) {
            recording.enable("pale_mirror.DelayPoint"); recording.start();
            var ready = new CountDownLatch(1); host.onReady(ready::countDown);
            try (var correlation = FrontierV3DelayTrace.action(new WorldId("frontier:trace-test"), action, new Revision(7), new SimInstant(1))) {
            var calculation = host.begin(3, action, new SimInstant(1));
            entered.await();
            assertTrue(calculation.poll().isEmpty()); assertNull(completedOn.get());
            assertNotSame(owner, preparedOn.get());
            release.countDown();
            ready.await(); assertNull(completedOn.get(), "readiness cannot publish events on the worker");
            Optional<List<ProposedEvent>> result;
            do { result = calculation.poll(); if (result.isEmpty()) Thread.yield(); } while (result.isEmpty());
            assertEquals(1, result.orElseThrow().size()); assertSame(owner, completedOn.get());
            }
            recording.stop(); recording.dump(path);
            var allPoints = jdk.jfr.consumer.RecordingFile.readAllEvents(path).stream()
                    .filter(e -> e.getEventType().getName().equals("pale_mirror.DelayPoint")).toList();
            var points = allPoints.stream().filter(e -> "EXACT".equals(e.getString("type"))).toList();
            assertEquals(Set.of("QUEUED", "RUNNING", "COMPUTED", "READY", "NOTIFY_BEGIN", "OWNER_COMPLETION_BEGIN", "OWNER_COMPLETION_END"),
                    points.stream().map(e -> e.getString("phase")).collect(java.util.stream.Collectors.toSet()));
            assertEquals(1, points.stream().map(e -> e.getLong("id")).distinct().count());
            assertTrue(points.stream().allMatch(e -> "frontier:trace-test".equals(e.getString("world"))
                    && action.id().value().equals(e.getString("action")) && e.getLong("revision") == 7 && e.getLong("parent") > 0));
            var child = allPoints.stream().filter(e -> "EXACT_CHILD".equals(e.getString("type"))).findFirst().orElseThrow();
            assertEquals(points.getFirst().getLong("id"), child.getLong("parent"),
                    "nested route/calculation evidence must inherit the actual worker preparation");
        } finally { release.countDown(); java.nio.file.Files.deleteIfExists(path); }
    }

    @Test @Timeout(10) void slicedAdviceTracesEachCpuTurnAndItsDeclaredOwnerAndChildDependencies() throws Exception {
        var world = new WorldId("frontier:sliced-trace");
        var address = new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, new SubjectId("settlement:sliced-trace"));
        var action = new ScheduledAction(new ScheduleId("schedule:sliced-trace"), new SimInstant(1), 0,
                new SubjectId("resident:sliced-trace"), "sliced-trace", 1);
        var steps = new AtomicInteger();
        var path = java.nio.file.Files.createTempFile("pm-sliced-trace-", ".jfr");
        try (var recording = new jdk.jfr.Recording();
                var host = new FrontierV3ScheduledPreparation<Integer>((state, ignored) -> List.of(), world.value(), 1)) {
            recording.enable("pale_mirror.DelayPoint"); recording.start();
            var ready = new CountDownLatch(1); host.onReady(ready::countDown);
            ScheduledAdviceCalculation<Integer> calculation;
            try (var correlation = FrontierV3DelayTrace.action(world, action, new Revision(7), new SimInstant(1))) {
                calculation = host.beginAdvice(ScheduledAdvisory.sliced(address, () -> {
                    FrontierV3DelayTrace.task("ADVICE_CHILD", world.value()).mark("QUEUED");
                    return steps.incrementAndGet() == 1 ? Optional.empty()
                            : Optional.of((current, at) -> Optional.of(new ScheduledPreparation.Ready(List::of)));
                })).orElseThrow();
            }
            assertTrue(ready.await(3, TimeUnit.SECONDS));
            try (var correlation = FrontierV3DelayTrace.action(world, action, new Revision(8), new SimInstant(2))) {
                var publication=calculation.poll().orElseThrow().revalidate(1,new SimInstant(2)).orElseThrow();
                assertTrue(host.beginPreparation(publication).poll().isPresent());
            }
            recording.stop(); recording.dump(path);
            var points = jdk.jfr.consumer.RecordingFile.readAllEvents(path).stream()
                    .filter(e -> e.getEventType().getName().equals("pale_mirror.DelayPoint")).toList();
            var advice = points.stream().filter(e -> "ADVICE".equals(e.getString("type"))).toList();
            long id = advice.getFirst().getLong("id");
            assertEquals(2, advice.stream().filter(e -> "RUNNING".equals(e.getString("phase"))).count());
            assertTrue(advice.stream().allMatch(e -> address.kind().name().equals(e.getString("executionOwnerKind"))
                    && address.subject().value().equals(e.getString("executionOwnerSubject"))));
            assertTrue(advice.stream().filter(e -> Set.of("RUNNING", "YIELDED", "COMPUTED", "REVALIDATION_BEGIN", "ACCEPTED").contains(e.getString("phase")))
                    .allMatch(e -> e.getLong("cpuNanos") >= 0), "yielded CPU work cannot disappear from its measured total");
            var publications=points.stream().filter(e->"PUBLICATION".equals(e.getString("type"))).toList();
            assertEquals(Set.of("OWNER_COMPLETION_BEGIN","OWNER_COMPLETION_END"),publications.stream()
                    .map(e->e.getString("phase")).collect(java.util.stream.Collectors.toSet()));
            assertTrue(publications.stream().allMatch(e->e.getLong("cpuNanos")>=0 && e.getLong("parent")>0));
            var children = points.stream().filter(e -> "ADVICE_CHILD".equals(e.getString("type"))).toList();
            assertEquals(2, children.size());
            assertTrue(children.stream().allMatch(e -> e.getLong("parent") == id
                    && action.id().value().equals(e.getString("action"))));
        } finally { java.nio.file.Files.deleteIfExists(path); }
    }
    @Test @Timeout(10) void ownerPreparationSlicesYieldAndCancellationCannotPublishAContinuation() throws Exception {
        var owner=new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.COMBAT,new SubjectId("settlement:prepared-owner"));
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var calls=new AtomicInteger();
        try(var host=new FrontierV3ScheduledPreparation<Integer>((state,action)->List.of(),"frontier:prepared-owner",1)) {
            var preparation=host.prepareOwnerSlices(owner,ScheduledExecutionUrgency.COMBAT,()->{
                calls.incrementAndGet();entered.countDown();
                try { release.await(); } catch(InterruptedException failure){throw new AssertionError(failure);}
                return Optional.<Integer>empty();
            }).orElseThrow();
            assertTrue(entered.await(3,TimeUnit.SECONDS));assertTrue(preparation.cancel(false));release.countDown();
            var unrelated=host.prepareOwnerSlices(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.COMBAT,new SubjectId("settlement:other")),ScheduledExecutionUrgency.COMBAT,
                    ()->Optional.of(7)).orElseThrow();
            assertEquals(7,unrelated.get(3,TimeUnit.SECONDS));
            assertThrows(CancellationException.class,preparation::join);
            assertEquals(1,calls.get(),"a cancelled cursor cannot enqueue its next slice");
        } finally { release.countDown(); }
    }

}
