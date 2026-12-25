package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import jdk.jfr.Recording;
import jdk.jfr.consumer.RecordingFile;
import java.nio.file.Files;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3ResidentCalculationsTest {
    @ParameterizedTest @ValueSource(ints = {1, 3}) @Timeout(15)
    void identityExistsBeforeWorkerRunsAndReadyMetricsPrecedeCallbacksEvenWhenReadBeforeRegistration(int slices) throws Exception {
        var scope = new io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.Scope(UUID.randomUUID(), new WorldId("test:causality"), new SubjectId("settlement:1"));
        var file = Files.createTempFile(Files.createDirectories(java.nio.file.Path.of("build/tmp/admission-lifecycle")), "admission-lifecycle-", ".jfr");
        var callback = new AtomicReference<FrontierV3CalculationFuture.Service>();
        String key;
        try (var host = new FrontierV3ResidentCalculations(scope.world().value(), 1);
             var capture = io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.start(scope,file,java.time.Duration.ofMinutes(1),1024*1024,Map.of())) {
            var future = host.<Integer>prepareSlices(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, scope.settlement()),
                    new CommandId("field:causal"), ScheduledExecutionUrgency.ORDINARY, actual -> {
                        actual.trace(scope, Map.of("selectionKey", actual.identity().resultKey()));
                        var cursor = new AtomicInteger();
                        return () -> {
                            if (cursor.incrementAndGet() < slices) return Optional.empty();
                            io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.record(scope, null, "field-selection",
                                    io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.Kind.DECISION,"NO_CANDIDATE","CANDIDATES_EXHAUSTED","selection",0,0,"",
                                    Map.of("resultKey",actual.identity().resultKey(),"selectionKey",actual.identity().resultKey()));
                            return Optional.of(17);
                        };
                    }).orElseThrow();
            var measured = (FrontierV3CalculationFuture<?>) future; key = measured.identity().resultKey();
            var notified = future.whenComplete((value,failure) -> callback.set(measured.service()));
            assertEquals(17,future.get(3,TimeUnit.SECONDS)); notified.get(3,TimeUnit.SECONDS);
            assertEquals("RESULT_READY", callback.get().phase()); assertEquals(slices, callback.get().slices()); assertEquals(slices - 1, callback.get().yields());
            assertFalse(callback.get().observed());
            var continuation = new FrontierV3PreparationContinuation(); var wakes = new AtomicInteger();
            continuation.submitted(future,"FIELD_WORKER_PREPARATION",0,wakes::incrementAndGet);
            continuation.read(future); continuation.read(future); continuation.consume(future);
            assertEquals(1,wakes.get());
            var observed = measured.service(); assertEquals(slices, observed.slices()); assertEquals(slices - 1,observed.yields()); assertTrue(observed.observed());
            assertTrue(observed.runningNanos()>0); assertTrue(observed.completedSliceCpuNanos()>=0);

        }
        var report = io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTraceReport.write(file);
        assertTrue(report.get("completeCapture").getAsBoolean()); assertEquals(0,report.get("producerErrors").getAsInt());
        assertEquals(0,report.get("duplicateEffects").getAsInt()); assertEquals(0,report.get("conflictingEffects").getAsInt());
        var rows = Files.readAllLines(java.nio.file.Path.of(file+".events.jsonl")).stream().map(com.google.gson.JsonParser::parseString)
                .map(com.google.gson.JsonElement::getAsJsonObject).filter(row -> row.getAsJsonObject("facts").has("resultKey")
                    && row.getAsJsonObject("facts").get("resultKey").getAsString().equals(key)).toList();
        var phases = rows.stream().map(row -> row.get("phase").getAsString()).collect(java.util.stream.Collectors.toSet());
        assertTrue(phases.containsAll(Set.of("QUEUED","RUNNING","SLICE_FINISHED","RESULT_READY","OBSERVED","CONSUMED","NO_CANDIDATE")));
        assertEquals(1,rows.stream().filter(row -> row.get("phase").getAsString().equals("OBSERVED")).count());
        for (String suffix : List.of("", ".txt", ".events.jsonl", ".summary.json", ".causal.json")) Files.deleteIfExists(java.nio.file.Path.of(file + suffix));
    }
    @ParameterizedTest @CsvSource({"true,pale_mirror.DeliveryDelayPoint", "false,pale_mirror.DeliveryDelayPoint", "true,pale_mirror.EconomicPreparationPoint"}) @Timeout(15)
    void recordingStartedAfterAdmissionSeesTheSameRetainedPreparation(boolean forecast, String eventType) throws Exception {
        var path = Files.createTempFile("pm-retained-preparation-", ".jfr");
        var world = new WorldId("frontier:late-preparation");
        var owner = new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, new SubjectId("settlement:late"));
        var requester = new io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId(
                world, io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId.Kind.LOGISTICS, owner.subject());
        var entered = new CountDownLatch(1); var release = new CountDownLatch(1); var calls = new AtomicInteger();
        try (var host = new FrontierV3ResidentCalculations(world.value(), 1); var recording = new Recording()) {
            assertFalse(FrontierV3DelayTrace.pointsEnabled());
            java.util.function.Supplier<Optional<Integer>> slice = () -> {
                if (calls.incrementAndGet() == 1) {
                    entered.countDown();
                    try { assertTrue(release.await(5, TimeUnit.SECONDS)); }
                    catch (InterruptedException failure) { throw new AssertionError(failure); }
                    return Optional.empty();
                }
                return Optional.of(17);
            };
            CompletableFuture<Integer> result;
            try (var scope = FrontierV3DelayTrace.operation(requester, "delivery:retained", 41, 9)) {
                result = (forecast ? host.prepareForecastSlices(owner, slice)
                        : host.prepareSlices(owner, new CommandId("assigned:retained"), ScheduledExecutionUrgency.ORDINARY, slice)).orElseThrow();
            }
            var resultAddress = ((FrontierV3CalculationFuture<?>) result).identity();
            assertEquals(owner, resultAddress.executor());
            assertFalse(FrontierV3DelayTrace.pointsEnabled(), "result identity must exist before recording");
            assertTrue(entered.await(3, TimeUnit.SECONDS));
            var admittedCalculation = (FrontierV3CalculationFuture<?>) result;
            assertEquals("RUNNING", admittedCalculation.service().phase());
            assertFalse(admittedCalculation.service().observed());
            recording.enable(eventType); recording.start();
            FrontierV3DelayTrace.retainedTask("UNRELATED_RETAINED", world.value(), owner, null, FrontierV3ExecutionIds.next()).mark("QUEUED");
            FrontierV3DelayTrace.prefixObserved(result, "LOCAL_RENEWAL");
            assertFalse(result.isDone(), "a delivered publication is not the calculation's terminal result");
            release.countDown();
            assertEquals(17, result.get(3, TimeUnit.SECONDS));
            FrontierV3DelayTrace.observed(result);
            // The readiness callback may run before the final slice-end mark.
            host.prepareForecastSlices(owner, () -> Optional.of(23)).orElseThrow().get(3, TimeUnit.SECONDS);
            var service = admittedCalculation.service();
            assertEquals("RESULT_READY", service.phase()); assertTrue(service.observed());
            assertEquals(2, service.slices()); assertEquals(1, service.yields());
            assertTrue(service.runningNanos() > 0); assertTrue(service.queuedNanos() >= 0);
            recording.stop(); recording.dump(path);
            var recorded = RecordingFile.readAllEvents(path);
            if (eventType.equals("pale_mirror.EconomicPreparationPoint")) {
                assertTrue(recorded.stream().noneMatch(e -> "UNRELATED_RETAINED".equals(e.getString("type"))));
                assertTrue(recorded.stream().allMatch(e -> e.getEventType().getName().equals(eventType)));
            }
            var events = recorded.stream().filter(e -> "delivery:retained".equals(e.getString("operation"))).toList();
            assertFalse(events.isEmpty(), "the recording must see work admitted before it started");
            long id = events.getFirst().getLong("id");
            assertTrue(id > 0);
            var identity = FrontierV3DelayTrace.preparationIdentity(result);
            assertEquals(id, identity.get("traceTaskId"));
            assertEquals(resultAddress.sequence(), id);
            assertEquals(resultAddress.process(), identity.get("traceProcess"));
            assertTrue(events.stream().allMatch(e -> identity.get("traceProcess").equals(e.getString("traceProcess"))));
            assertTrue(events.stream().allMatch(e -> e.getLong("id") == id
                    && owner.subject().value().equals(e.getString("executionOwnerSubject"))
                    && "LOGISTICS/settlement:late".equals(e.getString("requester"))
                    && e.getLong("operationTick") == 41 && e.getLong("operationRevision") == 9));
            assertTrue(events.stream().allMatch(e -> (forecast ? "" : "assigned:retained").equals(e.getString("assignedActionKey"))));
            var phases = events.stream().map(e -> e.getString("phase")).collect(java.util.stream.Collectors.toSet());
            assertTrue(phases.containsAll(Set.of("RUNNING", "SLICE_END", "READY", "OBSERVED", "PREFIX_OBSERVED")));
            assertFalse(phases.contains("QUEUED"), "pre-recording queue history must not be fabricated");
        } finally { release.countDown(); Files.deleteIfExists(path); }
    }

    @Test @Timeout(10) void saturatedForecastsCannotDelayControlOrAssignedWorkInTheSameSettlement() throws Exception {
        var entered = new CountDownLatch(2); var release = new CountDownLatch(1);
        var home = new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, new SubjectId("settlement:busy-forecast"));
        var peer = new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, new SubjectId("settlement:peer-forecast"));
        try (var host = new FrontierV3ResidentCalculations("frontier:forecast-isolation", 1)) {
            try {
                for (var owner : List.of(home, peer)) host.prepareForecastSlices(owner, () -> {
                    entered.countDown();
                    try { assertTrue(release.await(5, TimeUnit.SECONDS)); }
                    catch (InterruptedException failure) { throw new AssertionError(failure); }
                    return Optional.of(0);
                }).orElseThrow();
                assertTrue(entered.await(3, TimeUnit.SECONDS));
                var staffing = host.prepareOwnerSlices(home, ScheduledExecutionUrgency.ORDINARY, () -> Optional.of(17)).orElseThrow();
                var delivery = host.prepareSlices(home, new CommandId("delivery:ready"), ScheduledExecutionUrgency.ORDINARY, () -> Optional.of(23)).orElseThrow();
                assertEquals(17, staffing.get(2, TimeUnit.SECONDS));
                assertEquals(23, delivery.get(2, TimeUnit.SECONDS));
                assertEquals(1, release.getCount(), "ready work finishes while both forecast workers are still occupied");
            } finally { release.countDown(); }
        }
    }

    @Test @Timeout(10) void ownerPreparationSlicesYieldAndCancellationCannotPublishAContinuation() throws Exception {
        var owner=new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.COMBAT,new SubjectId("settlement:prepared-owner"));
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var calls=new AtomicInteger();
        try(var host=new FrontierV3ResidentCalculations("frontier:prepared-owner",1)) {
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
