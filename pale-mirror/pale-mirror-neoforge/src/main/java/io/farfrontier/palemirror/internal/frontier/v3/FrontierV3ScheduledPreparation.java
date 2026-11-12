package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/** Pekko-backed bounded snapshot preparation. Exact-predecessor preparation never queues behind
 * independent forecasts/checkpoints; the kernel alone owns publication. */
final class FrontierV3ScheduledPreparation<S> implements ScheduledActionPlanner<S>, AutoCloseable {
    private final ScheduledActionPlanner<S> delegate;
    private final FrontierV3ApplicationScheduler applications=new FrontierV3ApplicationScheduler();
    @Override public boolean arbitratesApplications() { return true; }
    @Override public ScheduledApplicationTurn applicationTurn(List<ScheduledApplicationTurn.Candidate> ready) {
        requireOpen();return applications.select(ready);
    }
    private final String traceWorld;
    private final java.util.concurrent.atomic.AtomicLong completed = new java.util.concurrent.atomic.AtomicLong();
    private final java.util.concurrent.atomic.AtomicLong totalNanos = new java.util.concurrent.atomic.AtomicLong();
    private final java.util.concurrent.atomic.AtomicLong maxNanos = new java.util.concurrent.atomic.AtomicLong();
    private final java.util.concurrent.atomic.AtomicLong adviceCompleted = new java.util.concurrent.atomic.AtomicLong();
    private final java.util.concurrent.atomic.AtomicLong adviceNanos = new java.util.concurrent.atomic.AtomicLong();
    private final AtomicLong adviceSlices = new AtomicLong(), yieldedAdviceSlices = new AtomicLong();
    private long adviceAccepted, adviceRejected, readyPublications;
    private final Map<String, Long> adviceRejectionReasons = new TreeMap<>();
    private long cancelled;
    private long cancelledReady;
    private FrontierV3DelayTrace.Task exactTrace = FrontierV3DelayTrace.Task.OFF;
    long pendingTraceId(ScheduledAction action, long revision) { return exactTrace.matches(action, revision) ? exactTrace.id : 0; }
    private volatile boolean closed;
    private void requireOpen() { if (closed) throw new CancellationException("preparation runtime epoch closed"); }
    private volatile Runnable ready = () -> { };
    void onReady(Runnable listener) { ready = Objects.requireNonNull(listener); }
    String diagnostic(boolean pending) {
        return "{\"pending\":" + pending + ",\"running\":" + workers.running()
                + ",\"queued\":" + Math.max(0, workers.outstanding() - workers.running()) + ",\"completed\":" + completed.get()
                + ",\"cancelled\":" + cancelled + ",\"cancelledReady\":" + cancelledReady + ",\"totalNanos\":" + totalNanos.get() + ",\"maxNanos\":" + maxNanos.get()
                + ",\"ownerActors\":" + workers.actors()
                + ",\"ownerBatches\":" + workers.batches()
                + ",\"workerCpuServiceNanos\":" + workers.cpuServiceNanos()
                + ",\"workerCpuServiceSlices\":" + workers.cpuServiceSlices()
                + ",\"workerCpuServiceByResource\":" + new com.google.gson.Gson().toJson(workers.cpuServiceByResource())
                + ",\"applicationCpuService\":" + new com.google.gson.Gson().toJson(applications.snapshot())
                + ",\"batchedCalculations\":" + workers.batchedCalculations()
                + ",\"realtimeBatches\":" + workers.realtimeBatches()
                + ",\"realtimeCalculations\":" + workers.realtimeCalculations()
                + ",\"realtimeSlices\":" + workers.realtimeSlices()
                + ",\"realtimeOutstanding\":" + workers.realtimeOutstanding()
                + ",\"combatPlanningOutstanding\":" + workers.combatPlanningOutstanding()
                + ",\"urgentCombatPlanningOutstanding\":" + workers.urgentCombatPlanningOutstanding()
                + ",\"hiveScoutRouteProcessTotals\":" + new com.google.gson.Gson().toJson(
                    io.farfrontier.palemirror.frontier.v3.model.HiveGroundNavigation.scoutRouteStatistics())
                + ",\"adviceWorkers\":" + workers.workers()
                + ",\"adviceCompleted\":" + adviceCompleted.get() + ",\"adviceNanos\":" + adviceNanos.get()
                + ",\"adviceSlices\":" + adviceSlices.get() + ",\"yieldedAdviceSlices\":" + yieldedAdviceSlices.get()
                + ",\"readyPublications\":" + readyPublications
                + ",\"adviceAccepted\":" + adviceAccepted + ",\"adviceRejected\":" + adviceRejected
                + ",\"adviceRejectionReasons\":" + new com.google.gson.Gson().toJson(adviceRejectionReasons) + "}";
    }
    private final FrontierV3PekkoRuntime workers;
    @Override public ScheduledDispatchTurn openDispatchTurn() { requireOpen(); return workers.openDispatchTurn(); }
    FrontierV3ScheduledPreparation(ScheduledActionPlanner<S> delegate) { this(delegate, "unbound"); }
    FrontierV3ScheduledPreparation(ScheduledActionPlanner<S> delegate, String world) { this(delegate, world, 2); }
    FrontierV3ScheduledPreparation(ScheduledActionPlanner<S> delegate, String world, int adviceWorkers) {
        if (adviceWorkers < 1 || adviceWorkers > 4) throw new IllegalArgumentException("advice workers must be 1..4");
        this.delegate = Objects.requireNonNull(delegate); this.traceWorld = Objects.requireNonNull(world);
        workers = new FrontierV3PekkoRuntime(adviceWorkers);
    }
    <T> java.util.Optional<java.util.concurrent.Future<T>> prepareValue(Supplier<T> value) {
        var trace = FrontierV3DelayTrace.task("AUXILIARY", traceWorld); trace.mark("QUEUED");
        var task = new FutureTask<T>(() -> trace.call(() -> {
            trace.mark("RUNNING");
            try { var result = value.get(); trace.mark("COMPUTED"); return result; }
            catch (RuntimeException | Error failure) { trace.mark("FAILED"); throw failure; }
        })) {
            @Override protected void done() { if (!isCancelled()) { trace.mark("READY"); trace.notifyReady(ready); } }
        };
        var accepted = workers.auxiliary(task);
        if (accepted.isEmpty()) trace.mark("QUEUE_BUSY");
        return accepted.map(valueTask -> (java.util.concurrent.Future<T>) valueTask);
    }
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
        requireOpen();var result=new CompletableFuture<T>();
        var trace=FrontierV3DelayTrace.task("OWNER_PREPARATION",traceWorld,owner);trace.mark("QUEUED");
        trace.mark("URGENCY",urgency.name(),0);
        result.whenComplete((done,failure)->{trace.mark(failure==null?"READY":"FAILED");trace.notifyReady(ready);});
        return workers.advice(owner,ScheduledAdviceService.RESPONSIVE,urgency,result,()->trace.run(()->{
            trace.mark("RUNNING");
            try{slice.get().ifPresent(result::complete);trace.mark("SLICE_END");}
            catch(RuntimeException | Error failure){result.completeExceptionally(failure);}
        }));
    }
    @Override public ScheduledCalculation begin(S state, ScheduledAction action, SimInstant instant) {
        var preparation = delegate.preparation(state, action, instant);
        if (preparation.isEmpty()) return delegate.begin(state, action, instant);
        return beginPreparation(preparation.orElseThrow());
    }
    @Override public ScheduledCalculation beginPreparation(ScheduledPreparation preparation) {
        requireOpen();
        if (preparation instanceof ScheduledPreparation.Ready publication) {
            var trace = FrontierV3DelayTrace.task("PUBLICATION", traceWorld);
            return ScheduledCalculation.immediate(() -> trace.call(() -> {
                requireOpen(); trace.mark("OWNER_COMPLETION_BEGIN");
                try { var result = publication.completion().get(); readyPublications++; return result; }
                finally { trace.mark("OWNER_COMPLETION_END"); }
            }));
        }
        var trace = FrontierV3DelayTrace.task("EXACT", traceWorld); exactTrace = trace; trace.mark("QUEUED");
        var task = new FutureTask<Supplier<List<ProposedEvent>>>(() -> trace.call(() -> {
            long began = System.nanoTime(); trace.mark("RUNNING");
            try { var result = preparation.prepare(); trace.mark("COMPUTED"); return result; }
            catch (RuntimeException | Error failure) { trace.mark("FAILED"); throw failure; }
            finally {
                long elapsed = System.nanoTime() - began;
                totalNanos.addAndGet(elapsed); maxNanos.accumulateAndGet(elapsed, Math::max); completed.incrementAndGet();
            }
        })) {
            @Override protected void done() { if (!isCancelled()) { trace.mark("READY"); trace.notifyReady(ready); } }
        };
        final boolean initiallySubmitted = workers.critical(task);
        return new ScheduledCalculation() {
            private boolean submitted = initiallySubmitted;
            @Override public Optional<List<ProposedEvent>> poll() {
                requireOpen();
                if (!submitted) {
                    trace.mark("QUEUED"); submitted = workers.critical(task);
                    if (!submitted) { trace.mark("QUEUE_BUSY"); return Optional.empty(); }
                }
                if (!task.isDone()) return Optional.empty();
                trace.mark("OWNER_COMPLETION_BEGIN");
                try { return Optional.of(List.copyOf(task.get().get())); }
                catch (InterruptedException error) {
                    Thread.currentThread().interrupt(); throw new IllegalStateException("scheduled preparation interrupted", error);
                } catch (ExecutionException error) {
                    throw new IllegalStateException("scheduled exact preparation failed", error.getCause());
                } finally { trace.mark("OWNER_COMPLETION_END"); }
            }
            @Override public void cancel() {
                trace.mark("CANCELLED"); cancelled++;
                if (task.isDone() && !task.isCancelled()) cancelledReady++;
                task.cancel(true);
            }
        };
    }
    @Override public Optional<ScheduledAdvisory<S>> advice(S state, ScheduledAction action, SimInstant instant) {
        return delegate.advice(state, action, instant);
    }
    @Override public boolean adviceAvailable() { return workers.anyAdviceAvailable(); }
    @Override public java.util.function.BooleanSupplier adviceCapacity(ScheduledAdvisory<S> advice) {
        var owner = advice.executionOwner(); var service = advice.executionService();var urgency=advice.executionUrgency();
        return () -> workers.adviceAvailable(owner, service,urgency);
    }
    @Override public Optional<ScheduledAdviceCalculation<S>> beginAdvice(ScheduledAdvisory<S> advice) {
        requireOpen();
        var trace = FrontierV3DelayTrace.task("ADVICE", traceWorld, advice.executionOwner()); trace.mark("QUEUED", advice.executionService().name(), 0);
        trace.mark("URGENCY",advice.executionUrgency().name(),0);
        var task = new CompletableFuture<ScheduledAdvisory.Completion<S>>();
        task.whenComplete((result, failure) -> {
            if (!task.isCancelled()) { trace.mark("READY"); trace.notifyReady(ready); }
        });
        var accumulatedNanos = new AtomicLong();
        Runnable slice = () -> trace.run(() -> {
            adviceSlices.incrementAndGet();
            long began = System.nanoTime(); trace.mark("RUNNING");
            try {
                var result = advice.advance();
                if (result.isPresent()) {
                    trace.mark("COMPUTED"); adviceCompleted.incrementAndGet(); completed.incrementAndGet();
                    task.complete(result.orElseThrow());
                } else { yieldedAdviceSlices.incrementAndGet(); trace.mark("YIELDED"); }
            } catch (RuntimeException | Error failure) { trace.mark("FAILED"); task.completeExceptionally(failure); }
            finally {
                long elapsed = System.nanoTime() - began;
                adviceNanos.addAndGet(elapsed); totalNanos.addAndGet(elapsed);
                maxNanos.accumulateAndGet(accumulatedNanos.addAndGet(elapsed), Math::max);
            }
        });
        if (workers.advice(advice.executionOwner(), advice.executionService(), advice.executionUrgency(), task, slice).isEmpty()) {
            trace.mark("QUEUE_BUSY"); return Optional.empty();
        }
        return Optional.of(new ScheduledAdviceCalculation<>() {
            @Override public boolean ready() { return task.isDone(); }
            @Override public Optional<ScheduledAdvisory.Completion<S>> poll() {
                requireOpen();
                if (!task.isDone()) return Optional.empty();
                try {
                    trace.mark("OBSERVED");
                    var completion = task.get();
                    return Optional.of(new ScheduledAdvisory.Completion<S>() {
                        @Override public Optional<io.farfrontier.palemirror.frontier.v3.kernel.ScheduledWait<S>> hold(S current, SimInstant at) {
                            requireOpen();
                            var result = completion.hold(current, at).map(wait -> {
                                var activated = new AtomicBoolean();
                                return new io.farfrontier.palemirror.frontier.v3.kernel.ScheduledWait<S>(
                                        new ScheduledHold<S>(wait.proof().action(), wait.proof().wakeKeys(), wait.proof().recheckAt(),
                                                candidate -> !closed && wait.proof().stillHeld().test(candidate)), () -> {
                                            requireOpen();
                                            if (!activated.compareAndSet(false, true)) throw new IllegalStateException("owner wait activated twice");
                                            wait.activate().run();
                                        });
                            });
                            if (result.isPresent()) trace.mark("WAIT_PROOF");
                            return result;
                        }
                        @Override public String rejectionReason() { return completion.rejectionReason(); }
                        @Override public Optional<ScheduledPreparation> revalidate(S current, SimInstant at) {
                            requireOpen();
                            trace.mark("REVALIDATION_BEGIN");
                            var result = completion.revalidate(current, at);
                            if (result.isPresent()) {
                                trace.mark("ACCEPTED", result.orElseThrow() instanceof ScheduledPreparation.Ready ? "READY" : "EXACT_REQUIRED", 0);
                                adviceAccepted++;
                            }
                            else {
                                adviceRejected++;
                                String reason = completion.rejectionReason();
                                trace.mark("REJECTED", reason, 0);
                                if (reason == null || !reason.matches("[A-Z_]{1,32}")
                                        || !adviceRejectionReasons.containsKey(reason) && adviceRejectionReasons.size() >= 16)
                                    reason = "OTHER";
                                adviceRejectionReasons.merge(reason, 1L, Long::sum);
                            }
                            return result;
                        }
                    });
                }
                catch (InterruptedException error) {
                    Thread.currentThread().interrupt(); throw new IllegalStateException("scheduled advice interrupted", error);
                } catch (ExecutionException error) { throw new IllegalStateException("scheduled advice failed", error.getCause()); }
            }
            @Override public void cancel() {
                trace.mark("CANCELLED"); cancelled++; if (task.isDone() && !task.isCancelled()) cancelledReady++;
                task.cancel(true);
            }
        });
    }
    @Override public List<ProposedEvent> plan(S state, ScheduledAction action) { return delegate.plan(state, action); }
    @Override public List<ProposedEvent> plan(S state, ScheduledAction action, SimInstant instant) { return delegate.plan(state, action, instant); }
    @Override public Optional<ScheduledPreparation> preparation(S state, ScheduledAction action, SimInstant instant) { return delegate.preparation(state, action, instant); }
    @Override public boolean held(S state, ScheduledAction action) { return delegate.held(state, action); }
    @Override public boolean admissionInPreparation(ScheduledAction action) { return delegate.admissionInPreparation(action); }
    @Override public Optional<ScheduledHold<S>> technicalHold(S state, ScheduledAction action, SimInstant at) { return delegate.technicalHold(state, action, at); }
    @Override public Optional<ScheduledHold<S>> holdProof(S state, ScheduledAction action) { return delegate.holdProof(state, action); }
    @Override public int admissionWeight(S state, ScheduledAction action) { return delegate.admissionWeight(state, action); }
    @Override public Set<SubjectId> holdWakeKeys(S state, ScheduledAction action) { return delegate.holdWakeKeys(state, action); }
    @Override public Set<SubjectId> wakeKeys(S previous, S next, FrontierEvent event) { return delegate.wakeKeys(previous, next, event); }
    @Override public List<ScheduledAction> reconsideredBy(S previous, S next, SimInstant instant) {
        return delegate.reconsideredBy(previous, next, instant);
    }
    @Override public List<ScheduledAction> retiredBy(S previous, S next, FrontierEvent event, Supplier<List<ScheduledAction>> pending) {
        return delegate.retiredBy(previous, next, event, pending);
    }
    @Override public void close() { closed = true; workers.close(); }
}
