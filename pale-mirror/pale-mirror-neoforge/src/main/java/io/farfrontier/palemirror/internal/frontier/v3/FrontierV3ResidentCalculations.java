package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.api.CommandId;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;

/** Bounded Pekko calculation service for independent resident owners. No world planner or publication authority. */
final class FrontierV3ResidentCalculations implements AutoCloseable {
    // One local renewal, domestic and portfolio preparation, plus four trade
    // route slots, one inspection and one finalization. A cancelled running
    // slice retains one additional slot until the actual handler returns.
    static final int FORECAST_ADDRESS_LIMIT = 3 + 4 + 1 + 1 + 1;
    private final FrontierV3PekkoRuntime workers;
    private final String traceWorld;
    private volatile boolean closed;
    private volatile Runnable ready = () -> { };
    FrontierV3ResidentCalculations(String world) {
        this(world, Math.min(FrontierV3PekkoRuntime.MAX_WORKERS,
                Math.max(1, Runtime.getRuntime().availableProcessors() / 2)),
                io.farfrontier.palemirror.internal.world.PaleMirrorServerConfig.ADVICE_WORKERS.get());
    }
    FrontierV3ResidentCalculations(String world, int workers) {
        this.traceWorld = Objects.requireNonNull(world);
        this.workers = new FrontierV3PekkoRuntime(workers);
    }
    FrontierV3ResidentCalculations(String world, int workers, int forecastWorkers) {
        this.traceWorld = Objects.requireNonNull(world);
        this.workers = new FrontierV3PekkoRuntime(workers, forecastWorkers);
    }
    Map<String, Object> retainedPressure() {
        var result = new TreeMap<String, Object>(workers.retainedPressure());
        result.put("forecastAddressLimit", FORECAST_ADDRESS_LIMIT);
        return result;
    }
    int forecastWorkers() { return workers.forecastWorkers(); }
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
        return prepareSlices(owner, assignedOperation, urgency, ignored -> slice, false);
    }
    <T> Optional<CompletableFuture<T>> prepareForecastSlices(ScheduledExecutionOwner owner, Supplier<Optional<T>> slice) {
        return prepareForecastSlices(owner, ScheduledExecutionUrgency.BACKGROUND, slice);
    }
    <T> Optional<CompletableFuture<T>> prepareForecastSlices(ScheduledExecutionOwner owner, ScheduledExecutionUrgency urgency, Supplier<Optional<T>> slice) {
        return prepareSlices(owner, null, urgency, ignored -> slice, true);
    }
    <T> Optional<CompletableFuture<T>> prepareSlices(ScheduledExecutionOwner owner, CommandId command, ScheduledExecutionUrgency urgency,
            java.util.function.Function<FrontierV3CalculationFuture<T>, Supplier<Optional<T>>> factory) {
        return prepareSlices(owner, command, urgency, factory, false);
    }
    private <T> Optional<CompletableFuture<T>> prepareSlices(ScheduledExecutionOwner owner, CommandId assignedOperation,
            ScheduledExecutionUrgency urgency, java.util.function.Function<FrontierV3CalculationFuture<T>, Supplier<Optional<T>>> factory, boolean forecast) {
        requireOpen();
        var identity = new io.farfrontier.palemirror.frontier.v3.model.ownership.OwnerCalculationDependency(
                FrontierV3ExecutionIds.PROCESS, FrontierV3ExecutionIds.next(), owner, Optional.ofNullable(assignedOperation));
        var trace = FrontierV3DelayTrace.retainedTask(forecast ? "ECONOMIC_FORECAST" : assignedOperation == null ? "OWNER_PREPARATION" : "ASSIGNED_ACTION", traceWorld, owner, assignedOperation, identity.sequence());
        FrontierV3CalculationFuture<T> result = new FrontierV3DelayTrace.TracedFuture<>(identity, trace);
        var slice = factory.apply(result);
        trace.mark("QUEUED");
        trace.mark("URGENCY",urgency.name(),0);
        if (assignedOperation != null) trace.mark("ACTION_KEY", assignedOperation.value(), 0);
        result.whenComplete((done,failure)->{trace.mark(result.isCancelled() ? "CANCELLED" : failure==null?"READY":"FAILED");trace.notifyReady(ready);});
        Runnable run = () -> trace.run(()->{
            result.sliceStarted();
            trace.mark("RUNNING");
            Optional<T> value = Optional.empty(); Throwable failure = null;
            try { value = slice.get(); trace.mark("SLICE_END"); }
            catch (RuntimeException | Error fault) { failure = fault; }
            finally { result.sliceEnded(failure == null && value.isEmpty()); }
            if (failure != null) result.completeExceptionally(failure);
            else value.ifPresent(result::complete);
        });
        java.util.function.Consumer<FrontierV3PekkoRuntime.RetainedRefusal> refused =
                refusal -> trace.mark("QUEUE_BUSY", refusal.name() + "/" + refusal.retryCondition, 0);
        var admitted = forecast ? workers.queuedForecast(owner, urgency, result, run, FORECAST_ADDRESS_LIMIT, refused)
                : assignedOperation == null ? workers.queuedAdvice(owner, urgency, result, run, refused)
                : workers.queuedAction(owner, assignedOperation, urgency, result, run, refused);
        if (admitted.isEmpty()) result.cancel(false);
        return admitted;
    }
    void prioritize(CompletableFuture<?> future, ScheduledExecutionUrgency urgency) {
        if (workers.prioritize(future, urgency) && future instanceof FrontierV3DelayTrace.TracedFuture<?> traced)
            traced.trace.mark("URGENCY_INHERITED", urgency.name(), 0);
    }
    @Override public void close() { closed = true; workers.close(); }
}
