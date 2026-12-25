package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/** One technical preparation wait. The caller owns its algorithm cursor,
 * policy, result consumption and failure handling; no queue or business state. */
final class FrontierV3PreparationContinuation {
    record Observation(OwnerWait condition, String state, Optional<FrontierV3CalculationFuture.Service> service) { }
    sealed interface Result<T> {
        record Completed<T>(T value) implements Result<T> { }
        record Failed<T>(Failure failure) implements Result<T> { }
    }
    record Failure(OwnerWait condition, String state, String description, boolean runtimeRestartRequired) { }
    private record Registration(OwnerWait condition, CompletableFuture<?> future) { }
    private volatile Registration current;

    void submitted(CompletableFuture<?> future, String reason, long tick, Runnable wake) {
        if (!(future instanceof FrontierV3CalculationFuture<?> calculation)) throw new IllegalArgumentException("assigned calculation identity required");
        register(future, new OwnerWait(calculation.identity(), OwnerWait.ExpectedResult.CALCULATION_COMPLETION, reason, tick), wake);
    }
    void submittedReply(CompletableFuture<?> future, OwnerReplyDependency reply, String reason, long tick, Runnable wake) {
        register(future, new OwnerWait(reply, OwnerWait.ExpectedResult.OWNER_RESPONSE, reason, tick), wake);
    }
    private void register(CompletableFuture<?> future, OwnerWait condition, Runnable wake) {
        var registration = new Registration(condition, future);
        current = registration; // Arm before attaching a possibly already completed future.
        future.whenComplete((result, failure) -> { if (current == registration) wake.run(); });
    }
    boolean completed(CompletableFuture<?> future) {
        var registration = current;
        return registration != null && registration.future() == future && future.isDone();
    }
    boolean active() { return current != null; }
    boolean isCurrent(OwnerWait condition) {
        var registration = current;
        return registration != null && registration.condition() == condition;
    }
    OwnerCalculationDependency consume(CompletableFuture<?> future) {
        return consumeDependency(future, OwnerCalculationDependency.class);
    }
    OwnerReplyDependency consumeReply(CompletableFuture<?> future) {
        return consumeDependency(future, OwnerReplyDependency.class);
    }
    private <D extends OwnerDependency> D consumeDependency(CompletableFuture<?> future, Class<D> kind) {
        var registration = current;
        if (registration == null || registration.future() != future || !future.isDone() || !kind.isInstance(registration.condition().dependency()))
            throw new IllegalStateException("different or unfinished preparation result");
        current = null;
        if (future instanceof FrontierV3CalculationFuture<?> calculation) { calculation.observed(); calculation.traceStage("CONSUMED"); }
        return kind.cast(registration.condition().dependency());
    }
    /** Only a completed, still-current attempt can be read. Unexpected worker
     * faults are distinct outcomes; a damaged JVM is never a business refusal. */
    <T> Result<T> read(CompletableFuture<T> future) {
        var registration = current;
        if (registration == null || registration.future() != future || !future.isDone())
            throw new IllegalStateException("different or unfinished preparation result");
        if (future instanceof FrontierV3CalculationFuture<?> calculation) calculation.observed();
        return readCompleted(future, registration.condition());
    }
    static <T> Result<T> readCompleted(CompletableFuture<T> future, OwnerWait condition) {
        if (!future.isDone()) throw new IllegalStateException("unfinished owner result");
        try { return new Result.Completed<>(future.join()); }
        catch (java.util.concurrent.CompletionException | java.util.concurrent.CancellationException failed) {
            Throwable cause = failed;
            while ((cause instanceof java.util.concurrent.CompletionException || cause instanceof java.util.concurrent.ExecutionException)
                    && cause.getCause() != null) cause = cause.getCause();
            if (cause instanceof VirtualMachineError fatal) throw fatal;
            if (cause instanceof ThreadDeath fatal) throw fatal;
            String description = cause.getClass().getName() + ": " + String.valueOf(cause.getMessage());
            var failure = new Failure(condition, future.isCancelled() ? "CANCELLED" : "FAILED",
                    description.substring(0, Math.min(512, description.length())), cause instanceof LinkageError);
            var dependency = condition.dependency();
            String reference = dependency instanceof OwnerCalculationDependency calculation ? calculation.resultKey()
                    : dependency instanceof OwnerProductionPlanDependency plan ? plan.resultKey()
                    : dependency instanceof OwnerReplyDependency reply ? reply.resultKey() : dependency.toString();
            org.slf4j.LoggerFactory.getLogger(FrontierV3PreparationContinuation.class)
                    .warn("PMV3_PREPARATION_FAILED attempt={} state={}", reference, failure.state(), cause);
            return new Result.Failed<>(failure);
        }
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
        if (registration.condition().dependency() instanceof OwnerReplyDependency && state.equals("QUEUED_OR_COMPUTING")) state = "WAITING_OWNER_REPLY";
        if (registration.condition().dependency() instanceof OwnerReplyDependency && state.equals("RESULT_READY")) state = "OWNER_REPLY_READY";
        var service = future instanceof FrontierV3CalculationFuture<?> calculation ? Optional.of(calculation.service())
                : Optional.<FrontierV3CalculationFuture.Service>empty();
        if (service.isPresent() && state.equals("QUEUED_OR_COMPUTING")) state = service.orElseThrow().phase();
        return Optional.of(new Observation(registration.condition(), state, service));
    }
    void clear() { current = null; }
}
