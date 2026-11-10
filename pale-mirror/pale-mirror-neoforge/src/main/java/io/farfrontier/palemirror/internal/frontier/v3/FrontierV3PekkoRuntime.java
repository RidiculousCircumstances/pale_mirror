package io.farfrontier.palemirror.internal.frontier.v3;

import com.typesafe.config.ConfigFactory;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAdviceService;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledDispatchTurn;
import io.farfrontier.palemirror.frontier.v3.model.ImmutablePlanningScope;
import org.apache.pekko.actor.BootstrapSetup;
import org.apache.pekko.actor.setup.ActorSystemSetup;
import org.apache.pekko.actor.typed.*;
import org.apache.pekko.actor.typed.javadsl.Behaviors;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/** One runtime epoch. Pekko owns mailboxes and execution; admitted work is
 * bounded before tell. No worker writes canonical state or accesses Minecraft. */
final class FrontierV3PekkoRuntime implements AutoCloseable {
    private sealed interface Address permits Owner, Critical, Auxiliary, Realtime { }
    private record Owner(ScheduledExecutionOwner declaration) implements Address { }
    private record Realtime(ScheduledExecutionOwner declaration) implements Address { }
    private record Critical() implements Address { }
    private record Auxiliary() implements Address { }
    private record Dispatch(Address address, List<Work> work) {
        Dispatch { work = List.copyOf(work); }
    }
    private static final AtomicLong EPOCHS = new AtomicLong();
    private static final int MAX_OWNER_ACTORS = 4096;
    private final ActorSystem<Dispatch> system;
    private final Map<Address, List<Work>> staged = new LinkedHashMap<>();
    private boolean dispatchOpen;
    private long dispatchGeneration;
    private final AtomicLong batches = new AtomicLong(), batchedCalculations = new AtomicLong();
    private final int workers;
    private final Set<Work> accepted = new HashSet<>();
    private final Map<ScheduledExecutionOwner, Integer> ownerOutstanding = new HashMap<>();
    private final Set<ScheduledExecutionOwner> responsiveOwners = new HashSet<>();
    private final Set<ScheduledExecutionOwner> realtimeOwners = new HashSet<>();
    private final Set<ScheduledExecutionOwner> combatPlanningOwners = new HashSet<>();
    static final int MAX_WORKERS = 4, REALTIME_BATCH_SIZE = 32, REALTIME_SLICE_SIZE = 8;
    private final AtomicLong realtimeBatches = new AtomicLong(), realtimeCalculations = new AtomicLong(), realtimeSlices = new AtomicLong();
    private final AtomicInteger running = new AtomicInteger(), actors = new AtomicInteger();
    private int commonOutstanding, adviceOutstanding, criticalOutstanding;
    private boolean closed;

    FrontierV3PekkoRuntime(int workers) {
        this(workers, FrontierV3PekkoRuntime.class.getClassLoader());
    }
    FrontierV3PekkoRuntime(int workers, ClassLoader loader) {
        if (workers < 1 || workers > MAX_WORKERS) throw new IllegalArgumentException("preparation workers must be 1..4");
        this.workers = workers;
        Objects.requireNonNull(loader);
        // NeoForge puts libraries in PLUGIN and mod classes in TRANSFORMER.
        // The mod loader can load library classes without enumerating their
        // reference.conf resources. Each library supplies its own defaults.
        var defaults = ConfigFactory.defaultReference(org.apache.pekko.actor.ActorSystem.class.getClassLoader())
                .withFallback(ConfigFactory.defaultReference(ActorSystem.class.getClassLoader()))
                .withFallback(ConfigFactory.defaultReference(loader));
        if (!defaults.hasPath("pekko.loggers") || !defaults.hasPath("pekko.actor.typed.extensions"))
            throw new IllegalStateException("Pekko library reference configuration is unavailable");
        var config = ConfigFactory.parseString("""
                pekko.actor.default-dispatcher {
                  executor = "thread-pool-executor"
                  thread-pool-executor.fixed-pool-size = 1
                  throughput = 1
                }
                pm-owner-dispatcher {
                  type = Dispatcher
                  executor = "thread-pool-executor"
                  thread-pool-executor.fixed-pool-size = %d
                  throughput = 1
                }
                pm-critical-dispatcher {
                  type = Dispatcher
                  executor = "thread-pool-executor"
                  thread-pool-executor.fixed-pool-size = 1
                  throughput = 1
                }
                pm-realtime-dispatcher {
                  type = Dispatcher
                  executor = "thread-pool-executor"
                  thread-pool-executor.fixed-pool-size = 1
                  throughput = 1
                }
                pm-combat-planning-dispatcher {
                  type = Dispatcher
                  executor = "thread-pool-executor"
                  thread-pool-executor.fixed-pool-size = 1
                  throughput = 1
                }
                pm-work-mailbox {
                  mailbox-type = "org.apache.pekko.dispatch.NonBlockingBoundedMailbox"
                  mailbox-capacity = 16
                }
                pekko.loglevel = "WARNING"
                """.formatted(workers)).withFallback(defaults).resolve();
        system = ActorSystem.create(Behaviors.setup(context -> {
            var children = new HashMap<Address, ActorRef<Dispatch>>();
            return Behaviors.receiveMessage(dispatch -> {
                var ref = children.get(dispatch.address());
                if (ref == null) {
                    // Admission bounds simultaneous work; the finite declared owner
                    // directory is retained only for this runtime epoch.
                    if (children.size() >= MAX_OWNER_ACTORS + 2) {
                        dispatch.work().forEach(work -> work.fail(new IllegalStateException("execution owner directory capacity exhausted")));
                        return Behaviors.same();
                    }
                    Props props = MailboxSelector.fromConfig("pm-work-mailbox").withNext(
                            DispatcherSelector.fromConfig(dispatch.address() instanceof Realtime ? "pm-realtime-dispatcher"
                                    : dispatch.address() instanceof Owner owner && owner.declaration().kind()==ScheduledExecutionOwner.Kind.COMBAT
                                        ? "pm-combat-planning-dispatcher"
                                    : dispatch.address() instanceof Critical ? "pm-critical-dispatcher" : "pm-owner-dispatcher"));
                    ref = context.spawn(Behaviors.<Dispatch>setup(ownerContext -> Behaviors.<Dispatch>receiveMessage(batch -> {
                        if (batch.address() instanceof Owner) {
                            batches.incrementAndGet(); batchedCalculations.addAndGet(batch.work().stream().filter(work -> !work.started).count());
                        }
                        var continuing = ImmutablePlanningScope.within(() -> {
                            var unfinished = new ArrayList<Work>();
                            // Priority is within one owner, never a second actor for the same settlement.
                            var ordered = new ArrayList<>(batch.work());
                            ordered.sort(Comparator.comparingInt(work -> work.service == ScheduledAdviceService.RESPONSIVE ? 0 : 1));
                            for (var work : ordered) if (work.run()) unfinished.add(work);
                            return List.copyOf(unfinished);
                        });
                        if (!continuing.isEmpty()) ownerContext.getSelf().tell(new Dispatch(batch.address(), continuing));
                        return Behaviors.same();
                    })), "owner-" + children.size(), props);
                    children.put(dispatch.address(), ref); actors.incrementAndGet();
                }
                ref.tell(dispatch);
                return Behaviors.same();
            });
        }), "pm-preparation-" + EPOCHS.incrementAndGet(),
                ActorSystemSetup.create(BootstrapSetup.create().withClassloader(loader).withConfig(config)));
        system.getWhenTerminated().whenComplete((done, failure) -> {
            List<Work> remaining;
            synchronized (this) { closed = true; remaining = List.copyOf(accepted); staged.clear(); }
            remaining.forEach(work -> { work.task.cancel(true); work.release(); });
        });
    }

    synchronized boolean adviceAvailable() { return !closed && adviceOutstanding < workers + 1 && commonOutstanding < workers + 1; }
    synchronized boolean adviceAvailable(ScheduledExecutionOwner owner) {
        if(Objects.requireNonNull(owner).kind()==ScheduledExecutionOwner.Kind.COMBAT)
            return !closed && combatPlanningOwners.size()<2 && !combatPlanningOwners.contains(owner);
        return adviceAvailable() && ownerOutstanding.getOrDefault(Objects.requireNonNull(owner), 0) < 2;
    }
    synchronized boolean anyAdviceAvailable() { return adviceAvailable() || !closed && (criticalOutstanding < 2 || combatPlanningOwners.size()<2); }
    synchronized boolean adviceAvailable(ScheduledExecutionOwner owner, ScheduledAdviceService service) {
        Objects.requireNonNull(owner); Objects.requireNonNull(service);
        if(owner.kind()==ScheduledExecutionOwner.Kind.COMBAT)
            return !closed && combatPlanningOwners.size()<2 && !combatPlanningOwners.contains(owner);
        return switch (service) {
            case ORDINARY -> adviceAvailable(owner);
            case RESPONSIVE -> !closed && criticalOutstanding < 2 && !responsiveOwners.contains(owner);
        };
    }
    private void admitAdvice(ScheduledExecutionOwner owner, ScheduledAdviceService service) {
        if(owner.kind()==ScheduledExecutionOwner.Kind.COMBAT){combatPlanningOwners.add(owner);return;}
        switch (service) {
            case ORDINARY -> { adviceOutstanding++; commonOutstanding++; ownerOutstanding.merge(owner, 1, Integer::sum); }
            case RESPONSIVE -> { criticalOutstanding++; responsiveOwners.add(owner); }
        }
    }
    synchronized int outstanding() { return accepted.size(); }
    int running() { return running.get(); }
    int actors() { return actors.get(); }
    int workers() { return workers; }
    long batches() { return batches.get(); }
    long batchedCalculations() { return batchedCalculations.get(); }
    long realtimeBatches() { return realtimeBatches.get(); }
    long realtimeCalculations() { return realtimeCalculations.get(); }
    long realtimeSlices() { return realtimeSlices.get(); }
    synchronized int realtimeOutstanding() { return realtimeOwners.size(); }
    synchronized int combatPlanningOutstanding() { return combatPlanningOwners.size(); }
    /** Separate bounded facility for short, immutable, producer-declared real-time batches.
     * It cannot borrow economic/legacy slots or execute behind their long handlers.
     * A cancelled running slice keeps its owner's slot until it actually returns. */
    synchronized <T> Optional<CompletableFuture<List<T>>> realtime(ScheduledExecutionOwner owner,
            List<? extends java.util.function.Supplier<T>> calculations) {
        Objects.requireNonNull(owner);
        var inputs = List.copyOf(calculations);
        if (inputs.isEmpty() || inputs.size() > REALTIME_BATCH_SIZE) throw new IllegalArgumentException("real-time batch must contain 1..32 calculations");
        if (closed || realtimeOwners.size() >= workers + 1 || realtimeOwners.contains(owner)) return Optional.empty();
        realtimeOwners.add(owner);
        var result = new CompletableFuture<List<T>>();
        var values = new ArrayList<T>(inputs.size());
        realtimeBatches.incrementAndGet();
        send(new Realtime(owner), result, () -> {
            realtimeSlices.incrementAndGet();
            int end = Math.min(inputs.size(), values.size() + REALTIME_SLICE_SIZE);
            while (!result.isDone() && values.size() < end) {
                values.add(Objects.requireNonNull(inputs.get(values.size()).get()));
                realtimeCalculations.incrementAndGet();
            }
            if (!result.isDone() && values.size() == inputs.size()) result.complete(List.copyOf(values));
        });
        return Optional.of(result);
    }
    synchronized ScheduledDispatchTurn openDispatchTurn() {
        if (closed) throw new RejectedExecutionException("preparation runtime is stopped");
        if (dispatchOpen) throw new IllegalStateException("preparation dispatch turn already open");
        dispatchOpen = true;
        long generation = ++dispatchGeneration;
        return () -> flushDispatchTurn(generation);
    }
    private synchronized void flushDispatchTurn(long generation) {
        if (!dispatchOpen || generation != dispatchGeneration) throw new IllegalStateException("preparation dispatch turn already closed");
        dispatchOpen = false;
        if (!closed) staged.forEach((address, work) -> system.tell(new Dispatch(address, work)));
        staged.clear();
    }
    synchronized <T> Optional<FutureTask<T>> advice(ScheduledExecutionOwner owner, FutureTask<T> task) {
        return advice(owner, ScheduledAdviceService.ORDINARY, task);
    }
    synchronized <T> Optional<FutureTask<T>> advice(ScheduledExecutionOwner owner, ScheduledAdviceService service, FutureTask<T> task) {
        Objects.requireNonNull(task);
        if (!adviceAvailable(owner, service)) return Optional.empty();
        admitAdvice(owner, service);
        send(new Owner(owner), task, task::run, service);
        return Optional.of(task);
    }
    synchronized <T> Optional<CompletableFuture<T>> advice(ScheduledExecutionOwner owner,
            CompletableFuture<T> result, Runnable slice) {
        return advice(owner, ScheduledAdviceService.ORDINARY, result, slice);
    }
    synchronized <T> Optional<CompletableFuture<T>> advice(ScheduledExecutionOwner owner, ScheduledAdviceService service,
            CompletableFuture<T> result, Runnable slice) {
        Objects.requireNonNull(result); Objects.requireNonNull(slice);
        if (!adviceAvailable(owner, service)) return Optional.empty();
        admitAdvice(owner, service);
        send(new Owner(owner), result, slice, service);
        return Optional.of(result);
    }
    synchronized <T> Optional<FutureTask<T>> auxiliary(FutureTask<T> task) {
        if (closed || commonOutstanding >= workers + 2) return Optional.empty();
        commonOutstanding++; return send(new Auxiliary(), task);
    }
    synchronized boolean critical(FutureTask<?> task) {
        if (closed || criticalOutstanding >= 2) return false;
        criticalOutstanding++; send(new Critical(), task); return true;
    }
    private <T> Optional<FutureTask<T>> send(Address address, FutureTask<T> task) {
        if (closed || system.getWhenTerminated().toCompletableFuture().isDone())
            throw new RejectedExecutionException("preparation runtime is stopped");
        send(address, task, task::run);
        return Optional.of(task);
    }
    private void send(Address address, Future<?> task, Runnable slice) {
        send(address, task, slice, ScheduledAdviceService.ORDINARY);
    }
    private void send(Address address, Future<?> task, Runnable slice, ScheduledAdviceService service) {
        if (closed || system.getWhenTerminated().toCompletableFuture().isDone())
            throw new RejectedExecutionException("preparation runtime is stopped");
        var work = new Work(address, task, slice, service); accepted.add(work);
        if (dispatchOpen && address instanceof Owner)
            staged.computeIfAbsent(address, ignored -> new ArrayList<>()).add(work);
        else system.tell(new Dispatch(address, List.of(work)));
    }
    private final class Work {
        private final Address address;
        private final Future<?> task;
        private final Runnable slice;
        private final ScheduledAdviceService service;
        private final AtomicBoolean released = new AtomicBoolean();
        private boolean started;
        Work(Address address, Future<?> task, Runnable slice, ScheduledAdviceService service) {
            this.service = Objects.requireNonNull(service);
            this.address = address; this.task = Objects.requireNonNull(task); this.slice = Objects.requireNonNull(slice);
        }
        boolean run() {
            started = true;
            if (task.isDone()) { release(); return false; }
            running.incrementAndGet();
            try { slice.run(); }
            catch (RuntimeException | Error failure) { completeFailure(failure); }
            finally {
                // FutureTask.cancel(true) can leave its interrupt set on return.
                // Consume that work's cancellation before giving the shared
                // dispatcher thread back to Pekko's mailbox.
                if (task instanceof FutureTask<?> && task.isCancelled()) Thread.interrupted();
                running.decrementAndGet();
            }
            if (task.isDone()) { release(); return false; }
            return true;
        }
        void fail(RuntimeException failure) {
            // Failure is explicit to the owner; cancelling cannot fabricate a result.
            completeFailure(failure); release();
        }
        private void completeFailure(Throwable failure) {
            if (task instanceof CompletableFuture<?> result) result.completeExceptionally(failure);
            else task.cancel(false);
            system.log().error("Preparation execution owner rejected: {}", failure.getMessage());
        }
        void release() {
            if (!released.compareAndSet(false, true)) return;
            synchronized (FrontierV3PekkoRuntime.this) {
                accepted.remove(this);
                if (address instanceof Realtime owner) {
                    realtimeOwners.remove(owner.declaration());
                } else if (address instanceof Owner owner && owner.declaration().kind()==ScheduledExecutionOwner.Kind.COMBAT) {
                    combatPlanningOwners.remove(owner.declaration());
                } else if (address instanceof Owner owner && service == ScheduledAdviceService.RESPONSIVE) {
                    criticalOutstanding--; responsiveOwners.remove(owner.declaration());
                } else if (address instanceof Critical) criticalOutstanding--;
                else {
                    commonOutstanding--;
                    if (address instanceof Owner owner) {
                        adviceOutstanding--;
                        ownerOutstanding.compute(owner.declaration(), (key, value) -> value == 1 ? null : value - 1);
                    }
                }
            }
        }
    }
    @Override public void close() {
        List<Work> pending;
        synchronized (this) {
            if (closed) return;
            closed = true; pending = List.copyOf(accepted); staged.clear();
        }
        pending.forEach(work -> work.task.cancel(true));
        system.terminate();
        try { system.getWhenTerminated().toCompletableFuture().get(15, TimeUnit.SECONDS); }
        catch (InterruptedException failure) {
            Thread.currentThread().interrupt(); throw new IllegalStateException("preparation shutdown interrupted", failure);
        } catch (ExecutionException | TimeoutException failure) {
            throw new IllegalStateException("preparation actor system did not terminate", failure);
        } finally { pending.forEach(Work::release); }
    }
}
