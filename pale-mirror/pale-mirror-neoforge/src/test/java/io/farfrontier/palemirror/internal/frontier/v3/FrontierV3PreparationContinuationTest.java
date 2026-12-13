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
            var oldCondition = continuation.observation().orElseThrow().condition();
            assertTrue(continuation.isCurrent(oldCondition));
            continuation.submitted(current, "PREPARATION", 12, wakes::incrementAndGet);
            old.complete(8); assertEquals(1, wakes.get()); assertFalse(continuation.completed(old));
            assertFalse(continuation.isCurrent(oldCondition), "retained predicates cannot adopt a replacement input wait");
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
        for (var cause : java.util.List.of(new IllegalStateException("invalid preparation input"), new UnsatisfiedLinkError("native solver unavailable"))) {
        var failed = new FrontierV3PreparationContinuation(); var sibling = new FrontierV3PreparationContinuation();
        var broken = new FrontierV3CalculationFuture<Integer>(identity(1)); var sound = new FrontierV3CalculationFuture<Integer>(identity(2));
        var wakes = new AtomicInteger();
        failed.submitted(broken, "PREPARATION", 1, wakes::incrementAndGet);
        sibling.submitted(sound, "PREPARATION", 1, wakes::incrementAndGet);
        broken.completeExceptionally(new CompletionException(cause)); sound.complete(17);
        assertTrue(failed.completed(broken)); assertEquals("FAILED", failed.observation().orElseThrow().state());
        var fault = assertInstanceOf(FrontierV3PreparationContinuation.Result.Failed.class, failed.read(broken)).failure();
        assertEquals(broken.identity(), fault.condition().dependency()); assertTrue(fault.description().contains(cause.getMessage()));
        assertEquals(cause instanceof LinkageError, fault.runtimeRestartRequired());
        assertEquals(17, assertInstanceOf(FrontierV3PreparationContinuation.Result.Completed.class, sibling.read(sound)).value());
        assertEquals(sound.identity(), sibling.consume(sound)); assertEquals(2, wakes.get());
        failed.clear(); assertTrue(failed.observation().isEmpty());
        }
    }
    @Test void cancellationIsExplicitButFatalJvmErrorsAreNeverConvertedToWorkRefusals() {
        var continuation = new FrontierV3PreparationContinuation();
        var cancelled = new FrontierV3CalculationFuture<Integer>(identity(1));
        continuation.submitted(cancelled, "PREPARATION", 1, () -> {}); cancelled.cancel(false);
        assertEquals("CANCELLED", assertInstanceOf(FrontierV3PreparationContinuation.Result.Failed.class, continuation.read(cancelled)).failure().state());
        continuation.consume(cancelled);
        var damaged = new FrontierV3CalculationFuture<Integer>(identity(2)); var fatal = new InternalError("damaged VM");
        continuation.submitted(damaged, "PREPARATION", 1, () -> {}); damaged.completeExceptionally(new CompletionException(fatal));
        assertSame(fatal, assertThrows(InternalError.class, () -> continuation.read(damaged)));
    }
}
