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
            assertEquals(responseFirst, ready.await(execution, dependency, done::get));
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
        assertFalse(ready.await(execution, dependency, () -> expected.equals(response.get())));
        assertFalse(ready.published(producer)); assertFalse(ready.hasReady());
        response.set(expected);
        assertTrue(ready.published(producer));
        // A caller may still finish arming an older observation after the
        // publication callback. Its false predicate cannot erase the wake.
        ready.await(execution, dependency, () -> false);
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
        ready.await(old, dependency, done::get);
        assertTrue(ready.eligible(actor -> current, Optional.empty()).isEmpty());
        done.set(true); assertFalse(ready.published(producer));
        assertTrue(ready.signal(current));
        ready.await(old, dependency, () -> false);
        assertEquals(Optional.of(current), ready.next(ready.eligible(actor -> current, Optional.empty())));
        assertTrue(ready.dependency(old).isEmpty());
    }

    @Test void arrivalWaitsWithoutLosingItsWakeWhenAnotherCourierHoldsStock() {
        var waiting = execution("first", 1);
        var holder = execution("second", 1);
        var current = Map.of(waiting.actorId(), waiting, holder.actorId(), holder);
        var ready = new FrontierV3ActivityContinuations();

        assertTrue(ready.signal(waiting));
        assertFalse(ready.signal(waiting), "another position notification coalesces");
        assertTrue(ready.eligible(current::get, Optional.of(holder)).isEmpty());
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
            assertEquals(resultFirst, ready.await(courier, dependency, changed::get));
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
        assertFalse(ready.await(courier, dependency, () -> handle.state().orElseThrow().revision() > initial.revision()));
        assertFalse(ready.consume(courier), "ordinary preparation is not consumption of a queued wake");
        assertEquals(Optional.of(dependency), ready.dependency(courier), "the scan must not erase the unresolved wait");
        handle.published(publication); assertEquals(0, service.get());
        var next = new LogisticsOwnerState(producer, 1, initial.residents(), initial.jobs(), initial.stock(), initial.sequence());
        var completed = new io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentLogistics.Projection(1, next, Optional.empty(), java.util.Set.of());
        handle.published(completed); handle.published(completed);
        assertEquals(1, service.get());
        assertEquals(Optional.of(courier), ready.next(ready.eligible(actor -> courier, Optional.empty())));
    }

    private static ActorExecutionId execution(String resident, long generation) {
        return new ActorExecutionId(new SubjectId("resident:" + resident), ActorActivityKind.COURIER,
                new SubjectId("work:courier-" + resident + "-" + generation), generation);
    }
}
