package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.api.CommandId;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;

/** Bounded Pekko calculation service for independent resident owners. No world planner or publication authority. */
final class FrontierV3ResidentCalculations implements AutoCloseable {
    private final FrontierV3PekkoRuntime workers;
    private final String traceWorld;
    private volatile boolean closed;
    private volatile Runnable ready = () -> { };
    FrontierV3ResidentCalculations(String world) {
        this(world, Math.min(FrontierV3PekkoRuntime.MAX_WORKERS,
                Math.max(1, Runtime.getRuntime().availableProcessors() / 2)));
    }
    FrontierV3ResidentCalculations(String world, int workers) {
        this.traceWorld = Objects.requireNonNull(world);
        this.workers = new FrontierV3PekkoRuntime(workers);
    }
    private void requireOpen() { if (closed) throw new CancellationException("preparation runtime epoch closed"); }
    void onReady(Runnable listener) { ready = Objects.requireNonNull(listener); }
    <T> Optional<CompletableFuture<List<T>>> prepareRealtimeBatch(ScheduledExecutionOwner owner,List<? extends Supplier<T>> values) {
        requireOpen();
        var trace = FrontierV3DelayTrace.task("REALTIME",traceWorld,owner); trace.mark("QUEUED");
        var inputs = values.stream().<Supplier<T>>map(value -> () -> trace.call(() -> {
            trace.mark("RUNNING");
            try { var result = value.get(); trace.mark("COMPUTED"); return result; }
            catch (RuntimeException | Error failure) { trace.mark("FAILED"); throw failure; }
        })).toList();
        var result = workers.realtime(owner,inputs);
        if(result.isEmpty())trace.mark("QUEUE_BUSY");
        else result.orElseThrow().whenComplete((done,failure) -> { trace.mark(failure==null?"READY":"FAILED"); if (!result.orElseThrow().isCancelled()) trace.notifyReady(ready); });
        return result;
    }
    <T> Optional<CompletableFuture<T>> prepareOwnerSlices(ScheduledExecutionOwner owner,ScheduledExecutionUrgency urgency,Supplier<Optional<T>> slice) {
        return prepareSlices(owner, null, urgency, slice);
    }
    <T> Optional<CompletableFuture<T>> prepareSlices(ScheduledExecutionOwner owner, CommandId assignedOperation,
            ScheduledExecutionUrgency urgency, Supplier<Optional<T>> slice) {
        return prepareSlices(owner, assignedOperation, urgency, slice, false);
    }
    <T> Optional<CompletableFuture<T>> prepareForecastSlices(ScheduledExecutionOwner owner, Supplier<Optional<T>> slice) {
        return prepareForecastSlices(owner, ScheduledExecutionUrgency.BACKGROUND, slice);
    }
    <T> Optional<CompletableFuture<T>> prepareForecastSlices(ScheduledExecutionOwner owner, ScheduledExecutionUrgency urgency, Supplier<Optional<T>> slice) {
        return prepareSlices(owner, null, urgency, slice, true);
    }
    private <T> Optional<CompletableFuture<T>> prepareSlices(ScheduledExecutionOwner owner, CommandId assignedOperation,
            ScheduledExecutionUrgency urgency, Supplier<Optional<T>> slice, boolean forecast) {
        requireOpen();
        var identity = new io.farfrontier.palemirror.frontier.v3.model.ownership.OwnerCalculationDependency(
                FrontierV3ExecutionIds.PROCESS, FrontierV3ExecutionIds.next(), owner, Optional.ofNullable(assignedOperation));
        var trace = FrontierV3DelayTrace.retainedTask(forecast ? "ECONOMIC_FORECAST" : assignedOperation == null ? "OWNER_PREPARATION" : "ASSIGNED_ACTION", traceWorld, owner, assignedOperation, identity.sequence());
        FrontierV3CalculationFuture<T> result = new FrontierV3DelayTrace.TracedFuture<>(identity, trace);
        trace.mark("QUEUED");
        trace.mark("URGENCY",urgency.name(),0);
        if (assignedOperation != null) trace.mark("ACTION_KEY", assignedOperation.value(), 0);
        result.whenComplete((done,failure)->{trace.mark(result.isCancelled() ? "CANCELLED" : failure==null?"READY":"FAILED");trace.notifyReady(ready);});
        Runnable run = () -> trace.run(()->{
            result.sliceStarted();
            trace.mark("RUNNING");
            try{slice.get().ifPresent(result::complete);trace.mark("SLICE_END");}
            catch(RuntimeException | Error failure){result.completeExceptionally(failure);}
            finally { result.sliceEnded(); }
        });
        var admitted = forecast ? workers.queuedForecast(owner, urgency, result, run)
                : assignedOperation == null ? workers.queuedAdvice(owner, urgency, result, run)
                : workers.queuedAction(owner, assignedOperation, urgency, result, run);
        if (admitted.isEmpty()) trace.mark("QUEUE_BUSY");
        return admitted;
    }
    void prioritize(CompletableFuture<?> future, ScheduledExecutionUrgency urgency) {
        if (workers.prioritize(future, urgency) && future instanceof FrontierV3DelayTrace.TracedFuture<?> traced)
            traced.trace.mark("URGENCY_INHERITED", urgency.name(), 0);
    }
    @Override public void close() { closed = true; workers.close(); }
}
