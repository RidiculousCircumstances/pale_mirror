package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/** One technical preparation wait. The caller owns its algorithm cursor,
 * policy, result consumption and failure handling; no queue or business state. */
final class FrontierV3PreparationContinuation {
    record Observation(OwnerWait condition, String state) { }
    private record Registration(OwnerWait condition, CompletableFuture<?> future) { }
    private volatile Registration current;

    void submitted(CompletableFuture<?> future, String reason, long tick, Runnable wake) {
        if (!(future instanceof FrontierV3CalculationFuture<?> calculation)) throw new IllegalArgumentException("assigned calculation identity required");
        var registration = new Registration(new OwnerWait(calculation.identity(), OwnerWait.ExpectedResult.CALCULATION_COMPLETION, reason, tick), future);
        current = registration; // Arm before attaching a possibly already completed future.
        future.whenComplete((result, failure) -> { if (current == registration) wake.run(); });
    }
    boolean completed(CompletableFuture<?> future) {
        var registration = current;
        return registration != null && registration.future() == future && future.isDone();
    }
    OwnerCalculationDependency consume(CompletableFuture<?> future) {
        var registration = current;
        if (registration == null || registration.future() != future || !future.isDone()) throw new IllegalStateException("different or unfinished preparation result");
        current = null;
        return (OwnerCalculationDependency) registration.condition().dependency();
    }
    boolean awaitInputs(OwnerCalculationDependency attempt, PedestrianPreparationWaitIndex.Key key,
            PedestrianRoutePlanning.Prepared<?> prepared, String reason, long tick, Runnable wake) {
        if (prepared.observation().requests().isEmpty()) {
            current = null;
            return FrontierV3ResidentNavigation.awaitNative(key, prepared, wake);
        }
        var dependency = new OwnerNavigationDependency(attempt, key, prepared.observation().requests());
        var registration = new Registration(new OwnerWait(dependency, OwnerWait.ExpectedResult.PREPARATION_INPUT, reason, tick), null);
        current = registration;
        boolean blocking = FrontierV3ResidentNavigation.awaitNative(key, prepared, () -> { if (current == registration) wake.run(); });
        // Retained speculative reads do not make a runnable cursor wait.
        if (!blocking && current == registration) current = null;
        return blocking;
    }
    boolean awaitingInputs() {
        var registration = current;
        return registration != null && registration.condition().dependency() instanceof OwnerNavigationDependency;
    }
    boolean inputsReady() {
        var registration = current;
        return registration != null && registration.condition().dependency() instanceof OwnerNavigationDependency dependency
                && FrontierV3ResidentNavigation.nativeReady(dependency);
    }
    Optional<Observation> observation() {
        var registration = current;
        if (registration == null) return Optional.empty();
        var future = registration.future();
        String state = future == null ? "NAVIGATION_INPUT_REGISTERED" : future.isCancelled() ? "CANCELLED"
                : future.isCompletedExceptionally() ? "FAILED" : future.isDone() ? "RESULT_READY" : "QUEUED_OR_COMPUTING";
        return Optional.of(new Observation(registration.condition(), state));
    }
    void clear() { current = null; }
}
