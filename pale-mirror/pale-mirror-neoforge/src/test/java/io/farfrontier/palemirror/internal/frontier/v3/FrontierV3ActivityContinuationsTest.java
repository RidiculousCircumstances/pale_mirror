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

    private static ActorExecutionId execution(String resident, long generation) {
        return new ActorExecutionId(new SubjectId("resident:" + resident), ActorActivityKind.COURIER,
                new SubjectId("work:courier-" + resident + "-" + generation), generation);
    }
}
