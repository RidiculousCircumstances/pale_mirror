package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3ActivityContinuationsTest {
    @Test void actualWaitLifecycleRemainsConsumableWhenItsOptionalObserverFails() {
        var owner = new CanonicalOwnerId(new WorldId("test:observer"), CanonicalOwnerId.Kind.RESOURCE_CUSTODY, new SubjectId("settlement:test"));
        var condition = new OwnerWait(new OwnerVersionDependency(Map.of(owner, 1L)), OwnerWait.ExpectedResult.PUBLICATION_CHANGE, "STOCK_CHANGED", 10);
        for (boolean broken : java.util.List.of(false, true)) {
            var phases = new java.util.ArrayList<String>(); var done = new java.util.concurrent.atomic.AtomicBoolean();
            var callbacks = new java.util.concurrent.atomic.AtomicInteger();
            var ready = new FrontierV3ActivityContinuations((observation, phase) -> {
                callbacks.incrementAndGet();
                if (broken) throw new IllegalStateException("recorder unavailable");
                assertEquals(Optional.of(condition), observation.condition()); phases.add(phase);
            });
            var execution = execution("observed", 1);
            assertFalse(ready.await(execution, condition, done::get));
            done.set(true); assertTrue(ready.published(owner));
            assertEquals(Optional.of(execution), ready.select(ready.eligible(actor -> execution, Optional.empty())));
            assertTrue(ready.consume(execution, "REVIEWING"));
            assertTrue(ready.observations().isEmpty()); assertFalse(ready.hasReady());
            if (broken) assertEquals(1, callbacks.get(), "a failed observer is disabled, not retried on every publication");
            else assertEquals(java.util.List.of("ARMED", "CONDITION_READY", "REVIEWING"), phases);
        }
    }
    @Test void calculationCompletionBeforeRegistrationAndReplacedAttemptCannotLoseOrMisaddressService() {
        var executor = new io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner(
                io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner.Kind.SETTLEMENT, new SubjectId("settlement:test"));
        var command = Optional.of(new io.farfrontier.palemirror.frontier.v3.api.CommandId("following:same-key"));
        var execution = execution("first", 1);
        for (boolean responseFirst : java.util.List.of(false, true)) {
            var ready = new FrontierV3ActivityContinuations();
            var dependency = new OwnerCalculationDependency("process:test", 1, executor, command);
            var condition = new OwnerWait(dependency, OwnerWait.ExpectedResult.CALCULATION_COMPLETION, "RECEIVING_APPROACH", 10);
            var result = new FrontierV3CalculationFuture<Integer>(dependency);
            var services = new java.util.concurrent.atomic.AtomicInteger();
            if (responseFirst) result.complete(17);
            assertEquals(responseFirst, ready.awaitCompletion(execution, condition, result, services::incrementAndGet));
            if (!responseFirst) result.complete(17);
            assertTrue(ready.hasReady()); assertEquals(17, result.join());
            assertTrue(ready.consume(execution));

            var old = new FrontierV3CalculationFuture<Integer>(dependency);
            assertFalse(ready.awaitCompletion(execution, condition, old, services::incrementAndGet));
            var replacement = new OwnerCalculationDependency("process:test", 2, executor, command);
            var replacementWait = new OwnerWait(replacement, OwnerWait.ExpectedResult.CALCULATION_COMPLETION, "RECEIVING_APPROACH", 20);
            var current = new FrontierV3CalculationFuture<Integer>(replacement);
            assertFalse(ready.awaitCompletion(execution, replacementWait, current, services::incrementAndGet));
            int beforeOldReply = services.get();
            old.complete(23);
            assertFalse(ready.hasReady()); assertEquals(beforeOldReply, services.get(), "late reply under the reused key cannot wake the replacement");

            var nativeInput = new java.util.concurrent.atomic.AtomicBoolean();
            var inputWait = new OwnerWait(replacement, OwnerWait.ExpectedResult.PREPARATION_INPUT, "RECEIVING_APPROACH", 21);
            ready.await(execution, inputWait, nativeInput::get);
            current.complete(31);
            assertFalse(ready.hasReady(), "the calculation's callback cannot claim the later input stage is ready");
            nativeInput.set(true);
            assertTrue(ready.completed(execution, inputWait));
            assertTrue(ready.consume(execution));
            assertFalse(ready.completed(execution, inputWait), "a consumed result cannot revive a finished wait");
        }
    }

    @Test void versionedConditionSurvivesQueueSelectionAndDefersUntilMissingPublicationArrives() {
        var world = new WorldId("test:continuations"); var home = new SubjectId("settlement:test");
        var stock = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.RESOURCE_CUSTODY, home);
        var body = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, new SubjectId("resident:first"));
        var versions = new java.util.concurrent.ConcurrentHashMap<CanonicalOwnerId, Long>(Map.of(stock, 10L, body, 0L));
        var dependency = new OwnerVersionDependency(Map.of(stock, 10L));
        var execution = execution("first", 1); var ready = new FrontierV3ActivityContinuations();
        var reads = new java.util.concurrent.atomic.AtomicInteger();
        java.util.function.BooleanSupplier changed = () -> { reads.incrementAndGet(); return dependency.changed(versions::get); };
        assertFalse(ready.await(execution, new OwnerWait(dependency, OwnerWait.ExpectedResult.PUBLICATION_CHANGE, "STOCK_CHANGED", 10), changed));
        assertFalse(ready.await(execution, new OwnerWait(dependency, OwnerWait.ExpectedResult.PUBLICATION_CHANGE, "STOCK_CHANGED", 20), changed));
        int beforeInspect = reads.get();
        assertEquals(10, ready.observations().getFirst().condition().orElseThrow().sinceTick());
        assertEquals(beforeInspect, reads.get(), "inspection must not evaluate an executable predicate");
        versions.put(body, 1L); assertFalse(ready.published(body), "an unrelated publication cannot satisfy the stock condition");
        versions.put(stock, 11L); assertTrue(ready.published(stock));
        assertEquals(FrontierV3ActivityContinuations.Phase.QUEUED_FOR_REVIEW, ready.observations().getFirst().phase());
        assertEquals(Optional.of(execution), ready.select(ready.eligible(actor -> execution, Optional.empty())));
        assertTrue(ready.hasReady()); assertEquals(Optional.of(dependency), ready.dependency(execution));
        var missing = new OwnerVersionDependency(Map.of(body, 1L));
        assertFalse(ready.defer(execution, new OwnerWait(missing, OwnerWait.ExpectedResult.PUBLICATION_CHANGE, "BODY_REQUIRED", 21), () -> missing.changed(versions::get)));
        assertFalse(ready.hasReady()); assertEquals(21, ready.observations().getFirst().condition().orElseThrow().sinceTick());
        versions.put(body, 2L); assertTrue(ready.published(body));
        assertTrue(ready.consume(execution)); assertTrue(ready.observations().isEmpty());

        // The prerequisite arrives after absence was observed but BEFORE defer
        // registers it. Discarding the old queued wake must not lose this reply.
        var capturedBeforeAbsenceCheck = new OwnerVersionDependency(Map.of(body, 2L));
        ready.signal(execution);
        versions.put(body, 3L);
        assertTrue(ready.defer(execution, new OwnerWait(capturedBeforeAbsenceCheck, OwnerWait.ExpectedResult.PUBLICATION_CHANGE,
                "BODY_REQUIRED", 30), () -> capturedBeforeAbsenceCheck.changed(versions::get)));
        assertEquals(Optional.of(execution), ready.select(ready.eligible(actor -> execution, Optional.empty())));
        assertTrue(ready.consume(execution));
    }

    @Test void readyResponseRequestsServiceEvenIfItsWakeWasAlreadyPendingAndParked() {
        var execution = execution("first", 1); var holder = execution("second", 1);
        var world = new WorldId("test:continuations"); var home = new SubjectId("settlement:test");
        var producer = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.RESOURCE_CUSTODY, home);
        var client = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.LOGISTICS, home);
        var dependency = new OwnerOperationDependency(producer, new OwnerOperationId(client, OwnerOperationId.Kind.RESOURCE_TRANSFER, 1));
        for (boolean responseFirst : java.util.List.of(false, true)) {
            var done = new java.util.concurrent.atomic.AtomicBoolean(responseFirst);
            var ready = new FrontierV3ActivityContinuations();
            ready.signal(execution);
            assertTrue(ready.eligible(actor -> execution, Optional.of(holder)).isEmpty(), "the previous service turn parked this pending wake");
            assertEquals(responseFirst, ready.await(execution, waitFor(dependency), done::get));
            if (!responseFirst) { done.set(true); assertTrue(ready.published(producer), "the caller must schedule another service turn"); }
            assertEquals(Optional.of(execution), ready.next(ready.eligible(actor -> execution, Optional.empty())));
            assertFalse(ready.hasReady());
        }
    }

    @Test void unrelatedResponseDoesNotWakeTheWaiterAndLateRegistrationPreservesAnAlreadyQueuedWake() {
        var execution = execution("first", 1);
        var home = new SubjectId("settlement:test"); var world = new WorldId("test:continuations");
        var producer = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.RESOURCE_CUSTODY, home);
        var client = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.LOGISTICS, home);
        var expected = new OwnerOperationId(client, OwnerOperationId.Kind.RESOURCE_TRANSFER, 2);
        var unrelated = new OwnerOperationId(client, OwnerOperationId.Kind.RESOURCE_TRANSFER, 1);
        var response = new java.util.concurrent.atomic.AtomicReference<>(unrelated);
        var ready = new FrontierV3ActivityContinuations();
        var dependency = new OwnerOperationDependency(producer, expected);
        assertFalse(ready.await(execution, waitFor(dependency), () -> expected.equals(response.get())));
        assertFalse(ready.published(producer)); assertFalse(ready.hasReady());
        response.set(expected);
        assertTrue(ready.published(producer));
        // A caller may still finish arming an older observation after the
        // publication callback. Its false predicate cannot erase the wake.
        ready.await(execution, waitFor(dependency), () -> false);
        assertEquals(Optional.of(execution), ready.next(ready.eligible(actor -> execution, Optional.empty())));
        assertTrue(ready.dependency(execution).isEmpty());
        assertFalse(ready.published(producer));
    }

    @Test void supersededWaitCannotWakeOrDisplaceTheReplacementExecution() {
        var old = execution("first", 1); var current = execution("first", 2);
        var world = new WorldId("test:continuations"); var home = new SubjectId("settlement:test");
        var producer = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.RESOURCE_CUSTODY, home);
        var client = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.LOGISTICS, home);
        var dependency = new OwnerOperationDependency(producer, new OwnerOperationId(client, OwnerOperationId.Kind.RESOURCE_TRANSFER, 1));
        var done = new java.util.concurrent.atomic.AtomicBoolean(); var ready = new FrontierV3ActivityContinuations();
        ready.await(old, waitFor(dependency), done::get);
        assertTrue(ready.eligible(actor -> current, Optional.empty()).isEmpty());
        done.set(true); assertFalse(ready.published(producer));
        assertTrue(ready.signal(current));
        assertEquals(current, ready.observations().getFirst().execution());
        assertTrue(ready.observations().getFirst().condition().isEmpty(), "replacement has a real queue entry, not the old generation's prerequisite");
        ready.await(old, waitFor(dependency), () -> false);
        assertEquals(Optional.of(current), ready.next(ready.eligible(actor -> current, Optional.empty())));
        assertTrue(ready.dependency(old).isEmpty());
    }

    @Test void arrivalWaitsWithoutLosingItsWakeWhenAnotherCourierHoldsStock() {
        var waiting = execution("first", 1);
        var holder = execution("second", 1);
        var current = Map.of(waiting.actorId(), waiting, holder.actorId(), holder);
        var ready = new FrontierV3ActivityContinuations();

        assertTrue(ready.signal(waiting));
        var queued = ready.observations().getFirst();
        assertEquals(waiting, queued.execution());
        assertEquals(FrontierV3ActivityContinuations.Phase.QUEUED_FOR_REVIEW, queued.phase());
        assertTrue(queued.condition().isEmpty(), "a direct ready signal must not invent an upstream wait");
        assertFalse(ready.signal(waiting), "another position notification coalesces");
        assertTrue(ready.eligible(current::get, Optional.of(holder)).isEmpty());
        assertEquals(java.util.List.of(queued), ready.observations(), "a parked service stays queued and inspection consumes no turn");
        assertTrue(ready.signal(holder));
        assertEquals(Optional.of(holder), ready.next(ready.eligible(current::get, Optional.of(holder))));
        assertTrue(ready.eligible(current::get, Optional.of(holder)).isEmpty());

        assertTrue(ready.requestService(waiting), "a repeated meal arrival must request service even while its existing wake is parked");
        assertEquals(Optional.of(waiting), ready.next(ready.eligible(current::get, Optional.empty())));
        assertFalse(ready.hasReady());
    }

    @Test void lateWakeFromPreviousExecutionCannotDisplaceTheNewJob() {
        var interrupted = execution("first", 1);
        var replacement = execution("first", 2);
        var ready = new FrontierV3ActivityContinuations();
        assertTrue(ready.signal(interrupted));
        assertTrue(ready.signal(replacement));
        assertFalse(ready.signal(interrupted));
        assertFalse(ready.consume(interrupted), "ordinary polling of the old job must leave the replacement wake");
        assertEquals(Optional.of(replacement), ready.next(ready.eligible(actor -> replacement, Optional.empty())));

        assertTrue(ready.signal(interrupted));
        assertTrue(ready.eligible(actor -> replacement, Optional.empty()).isEmpty());
        assertFalse(ready.hasReady());
    }

    @Test void eitherCapacityPublisherCanResumeAParkedCourierIncludingPublicationBeforeRegistration() {
        var world = new WorldId("test:continuations"); var home = new SubjectId("settlement:test");
        var stock = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.RESOURCE_CUSTODY, home);
        var station = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.PRODUCTION_STATION, new SubjectId("station:oven"));
        var unrelated = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.PRODUCTION_STATION, new SubjectId("station:forge"));
        var dependency = new OwnerPublicationDependency(java.util.Set.of(stock, station));
        var courier = execution("waiting", 1); var holder = execution("holder", 1);
        for (var publisher : java.util.List.of(stock, station)) for (boolean resultFirst : java.util.List.of(false, true)) {
            var changed = new java.util.concurrent.atomic.AtomicBoolean(resultFirst);
            var ready = new FrontierV3ActivityContinuations();
            ready.signal(courier);
            assertTrue(ready.eligible(actor -> courier, Optional.of(holder)).isEmpty());
            assertEquals(resultFirst, ready.await(courier, waitFor(dependency), changed::get));
            if (!resultFirst) {
                assertFalse(ready.published(publisher), "unchanged source is not ready merely because it published");
                changed.set(true);
                assertFalse(ready.published(unrelated), "another station cannot complete this wait");
                assertTrue(ready.published(publisher), "either real producer must request another service turn");
            }
            assertEquals(Optional.of(courier), ready.next(ready.eligible(actor -> courier, Optional.empty())));
            assertFalse(ready.published(publisher), "one readiness transition is consumed once");
        }
    }

    @Test void localLogisticsPublicationWakesItsWaiterWithoutAnotherStockChangeOrDuplicateFeedback() {
        var world = new WorldId("test:continuations"); var home = new SubjectId("settlement:test");
        var producer = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.LOGISTICS, home);
        var courier = execution("waiting", 1);
        var initial = LogisticsOwnerState.fresh(producer, java.util.Set.of(courier.actorId()));
        var handle = new FrontierV3SecurityOwners.LogisticsHandle(producer, null);
        var publication = new io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentLogistics.Projection(0, initial, Optional.empty(), java.util.Set.of());
        handle.published(publication);
        var ready = new FrontierV3ActivityContinuations(); var service = new java.util.concurrent.atomic.AtomicInteger();
        handle.onPublication(producer, () -> { if (ready.published(producer)) service.incrementAndGet(); });
        var dependency = new OwnerPublicationDependency(producer);
        assertFalse(ready.await(courier, waitFor(dependency), () -> handle.state().orElseThrow().revision() > initial.revision()));
        assertFalse(ready.consume(courier), "ordinary preparation is not consumption of a queued wake");
        assertEquals(Optional.of(dependency), ready.dependency(courier), "the scan must not erase the unresolved wait");
        handle.published(publication); assertEquals(0, service.get());
        var next = new LogisticsOwnerState(producer, 1, initial.residents(), initial.jobs(), initial.stock(), initial.sequence());
        var completed = new io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentLogistics.Projection(1, next, Optional.empty(), java.util.Set.of());
        handle.published(completed); handle.published(completed);
        assertEquals(1, service.get());
        assertEquals(Optional.of(courier), ready.next(ready.eligible(actor -> courier, Optional.empty())));
    }

    private static OwnerWait waitFor(OwnerDependency dependency) {
        return new OwnerWait(dependency, dependency instanceof OwnerOperationDependency ? OwnerWait.ExpectedResult.OWNER_RESPONSE
                : OwnerWait.ExpectedResult.PUBLICATION_CHANGE, "TEST_DEPENDENCY", 0);
    }

    private static ActorExecutionId execution(String resident, long generation) {
        return new ActorExecutionId(new SubjectId("resident:" + resident), ActorActivityKind.COURIER,
                new SubjectId("work:courier-" + resident + "-" + generation), generation);
    }
}
