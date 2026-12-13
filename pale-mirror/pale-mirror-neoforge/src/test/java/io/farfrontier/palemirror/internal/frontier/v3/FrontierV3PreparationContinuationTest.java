package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.Optional;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3PreparationContinuationTest {
    private static OwnerCalculationDependency identity(long sequence) {
        return new OwnerCalculationDependency("test:preparation", sequence,
                new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, new SubjectId("settlement:test")),
                Optional.of(new CommandId("executor:same-preparation-key")));
    }
    @Test void earlyResultAndReplacedOrRetiredAttemptCannotLoseOrMisaddressItsWake() {
        for (boolean responseFirst : java.util.List.of(false, true)) {
            var continuation = new FrontierV3PreparationContinuation(); var wakes = new AtomicInteger();
            var first = new FrontierV3CalculationFuture<Integer>(identity(1));
            if (responseFirst) first.complete(7);
            continuation.submitted(first, "PREPARATION", 10, wakes::incrementAndGet);
            if (!responseFirst) { assertFalse(continuation.completed(first)); first.complete(7); }
            assertTrue(continuation.completed(first)); assertEquals(1, wakes.get());
            assertEquals("RESULT_READY", continuation.observation().orElseThrow().state());
            assertEquals(first.identity(), continuation.consume(first));

            var old = new FrontierV3CalculationFuture<Integer>(identity(2));
            var current = new FrontierV3CalculationFuture<Integer>(identity(3));
            continuation.submitted(old, "PREPARATION", 11, wakes::incrementAndGet);
            continuation.submitted(current, "PREPARATION", 12, wakes::incrementAndGet);
            old.complete(8); assertEquals(1, wakes.get()); assertFalse(continuation.completed(old));
            assertThrows(IllegalStateException.class, () -> continuation.consume(old));
            assertEquals(current.identity(), continuation.observation().orElseThrow().condition().dependency());
            current.complete(9); assertEquals(2, wakes.get());
            assertEquals(current.identity(), continuation.consume(current));

            var retired = new FrontierV3CalculationFuture<Integer>(identity(4));
            continuation.submitted(retired, "PREPARATION", 13, wakes::incrementAndGet);
            continuation.clear(); retired.cancel(false);
            assertEquals(2, wakes.get()); assertTrue(continuation.observation().isEmpty());
        }
    }
    @Test void failureIsAReadyFailedOutcomeAndDoesNotPreventAnotherPreparationFromCompleting() {
        var failed = new FrontierV3PreparationContinuation(); var sibling = new FrontierV3PreparationContinuation();
        var broken = new FrontierV3CalculationFuture<Integer>(identity(1)); var sound = new FrontierV3CalculationFuture<Integer>(identity(2));
        var wakes = new AtomicInteger();
        failed.submitted(broken, "PREPARATION", 1, wakes::incrementAndGet);
        sibling.submitted(sound, "PREPARATION", 1, wakes::incrementAndGet);
        broken.completeExceptionally(new IllegalStateException("invalid preparation input")); sound.complete(17);
        assertTrue(failed.completed(broken)); assertEquals("FAILED", failed.observation().orElseThrow().state());
        assertThrows(CompletionException.class, broken::join);
        assertEquals(17, sound.join()); assertEquals(sound.identity(), sibling.consume(sound)); assertEquals(2, wakes.get());
        failed.clear(); assertTrue(failed.observation().isEmpty());
    }
}
