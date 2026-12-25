package io.farfrontier.palemirror.internal.frontier.v3;

import com.typesafe.config.ConfigFactory;
import io.farfrontier.palemirror.frontier.v3.api.CommandId;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAdviceService;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionUrgency;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledDispatchTurn;
import io.farfrontier.palemirror.frontier.v3.kernel.CpuServiceScheduler;
import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import org.apache.pekko.actor.typed.javadsl.ActorContext;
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
    private sealed interface Address permits Owner, Critical, Auxiliary, Realtime, Action, ActionAccount, ActionWorker, Forecast { }
    private record Owner(ScheduledExecutionOwner declaration) implements Address { }
    private record Forecast(ScheduledExecutionOwner declaration) implements Address { }
    private record Realtime(ScheduledExecutionOwner declaration) implements Address { }
    private record Action(ScheduledExecutionOwner owner, CommandId command) implements Address { }
    private record ActionAccount(ScheduledExecutionOwner owner) implements Address { }
    private record ActionWorker(int slot) implements Address { }
    private static Address account(Address address) {
        return address instanceof Action action ? new ActionAccount(action.owner()) : address;
    }
    private record Critical() implements Address { }
    private record Auxiliary() implements Address { }
    private sealed interface Message permits Dispatch, Finished, Reclassify { }
    private record Dispatch(Address address, List<Work> work) implements Message {
        Dispatch { work = List.copyOf(work); }
    }
    private record Run(Dispatch dispatch,CpuServiceScheduler.Lease<Address> lease) { }
    private record Finished(Address address,List<Work> continuing,CpuServiceScheduler.Lease<Address> lease,long cpu) implements Message { }
    private record Reclassify(Work work) implements Message { }
    private enum Resource { OWNER, COMBAT, CRITICAL, REALTIME, ACTION, FORECAST }
    private enum Admission { CAPACITY_SLOT, RETAINED_QUEUE }
    enum RetainedRefusal {
        RUNTIME_STOPPED("NEW_RUNTIME"), GLOBAL_FULL("RETAINED_RELEASE"), ADDRESS_FULL("ADDRESS_RELEASE"), SERVICE_FULL("SERVICE_RELEASE");
        final String retryCondition;
        RetainedRefusal(String retryCondition) { this.retryCondition = retryCondition; }
    }
    private static Resource resource(Address address) {
        if (address instanceof Forecast) return Resource.FORECAST;
        if (address instanceof Action || address instanceof ActionAccount) return Resource.ACTION;
        if(address instanceof Realtime)return Resource.REALTIME;
        if(address instanceof Critical)return Resource.CRITICAL;
        if(address instanceof Owner owner && owner.declaration().kind()==ScheduledExecutionOwner.Kind.COMBAT)return Resource.COMBAT;
        return Resource.OWNER;
    }
    private static final AtomicLong EPOCHS = new AtomicLong();
    private static final int ACTION_WORKERS = 2, DEFAULT_FORECAST_WORKERS = 2;
    private static final int MAX_OWNER_ACTORS = 4096;
    private final ActorSystem<Message> system;
    private final Map<Address, List<Work>> staged = new LinkedHashMap<>();
    private boolean dispatchOpen;
    private long dispatchGeneration;
    private final AtomicLong batches = new AtomicLong(), batchedCalculations = new AtomicLong();
    private final AtomicLong cpuServiceNanos=new AtomicLong(),cpuServiceSlices=new AtomicLong();
    private final Map<Resource,Map<CpuServiceScheduler.Service,AtomicLong>> cpuByResource=new EnumMap<>(Resource.class);
    private final int workers, forecastWorkers;
    private final Map<Future<?>, Work> accepted = new IdentityHashMap<>();
    private final Map<Address, Integer> retainedByAddress = new HashMap<>();
    private final EnumMap<Resource, Integer> maximumRetainedAddressDepth = new EnumMap<>(Resource.class);
    private final EnumMap<RetainedRefusal, Long> retainedRefusals = new EnumMap<>(RetainedRefusal.class);
    private final Map<ScheduledExecutionOwner, Integer> ownerOutstanding = new HashMap<>();
    private final Set<ScheduledExecutionOwner> responsiveOwners = new HashSet<>();
    private final Set<ScheduledExecutionOwner> realtimeOwners = new HashSet<>();
    private final Set<ScheduledExecutionOwner> combatPlanningOwners = new HashSet<>();
    private final Set<ScheduledExecutionOwner> urgentCombatPlanningOwners = new HashSet<>();
    static final int MAX_WORKERS = 4, REALTIME_BATCH_SIZE = 32, REALTIME_SLICE_SIZE = 8;
    private final AtomicLong realtimeBatches = new AtomicLong(), realtimeCalculations = new AtomicLong(), realtimeSlices = new AtomicLong();
    private final AtomicInteger running = new AtomicInteger(), actors = new AtomicInteger();
    private int commonOutstanding, adviceOutstanding, criticalOutstanding, queuedOutstanding;
    private boolean closed;

    FrontierV3PekkoRuntime(int workers) {
        this(workers, DEFAULT_FORECAST_WORKERS);
    }
    FrontierV3PekkoRuntime(int workers, int forecastWorkers) {
        this(workers, forecastWorkers, FrontierV3PekkoRuntime.class.getClassLoader());
    }
    FrontierV3PekkoRuntime(int workers, ClassLoader loader) {
        this(workers, DEFAULT_FORECAST_WORKERS, loader);
    }
    FrontierV3PekkoRuntime(int workers, int forecastWorkers, ClassLoader loader) {
        if (workers < 1 || workers > MAX_WORKERS) throw new IllegalArgumentException("preparation workers must be 1..4");
        if (forecastWorkers < 1 || forecastWorkers > MAX_WORKERS) throw new IllegalArgumentException("forecast workers must be 1..4");
        this.workers = workers; this.forecastWorkers = forecastWorkers;
        for(var resource:Resource.values()) {
            var classes=new EnumMap<CpuServiceScheduler.Service,AtomicLong>(CpuServiceScheduler.Service.class);
            for(var service:CpuServiceScheduler.Service.values())classes.put(service,new AtomicLong());
            cpuByResource.put(resource,classes);
        }
        Objects.requireNonNull(loader);
        // NeoForge puts libraries in PLUGIN and mod classes in TRANSFORMER.
        // The mod loader can load library classes without enumerating their
        // reference.conf resources. Each library supplies its own defaults.
        var defaults = io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentOwnerRuntimeConfig.defaults(loader);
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
                pm-forecast-dispatcher {
                  type = Dispatcher
                  executor = "thread-pool-executor"
                  thread-pool-executor.fixed-pool-size = %d
                  throughput = 1
                }
                pm-action-dispatcher {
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
                """.formatted(workers, forecastWorkers, ACTION_WORKERS)).withFallback(defaults).resolve();
        FrontierV3CpuTime.read();
        system = ActorSystem.create(Behaviors.setup(context -> new Coordinator(context).behavior()),
                "pm-preparation-" + EPOCHS.incrementAndGet(),
                ActorSystemSetup.create(BootstrapSetup.create().withClassloader(loader).withConfig(config)));
        system.getWhenTerminated().whenComplete((done, failure) -> {
            List<Work> remaining;
            synchronized (this) { closed = true; remaining = List.copyOf(accepted.values()); staged.clear(); }
            remaining.forEach(work -> { work.task.cancel(true); work.release(); });
        });
    }

    /** Only this control actor chooses runnable owner heads. Owner actors return
     * every yielded batch here, so self-messaging cannot bypass CPU accounting.
     * Legacy and real-time bulkheads remain separate until their callers are all
     * cooperative; each actual executor resource has its own service ledger. */
    private final class Coordinator {
        private final ActorContext<Message> context;
        private final Map<Address,ActorRef<Run>> children=new HashMap<>();
        private final Map<Address,ArrayDeque<Dispatch>> ready=new LinkedHashMap<>();
        private final Set<Address> inFlight=new HashSet<>();
        private final EnumMap<Resource,CpuServiceScheduler<Address>> schedulers=new EnumMap<>(Resource.class);
        // Fixed worker actors execute independent operations. CPU debt belongs to
        // the settlement, while mutual exclusion lasts until the slice returns.
        private final Action[] activeActions = new Action[ACTION_WORKERS];
        private int actionChildren;
        private long childSequence;
        Coordinator(ActorContext<Message> context) {
            this.context=context;
            int serviceClasses = CpuServiceScheduler.Service.values().length;
            int ownerHeads = MAX_OWNER_ACTORS * serviceClasses;
            int accounts = ownerHeads + 2 * serviceClasses;
            for (var resource : Resource.values()) {
                // Retained work can make every admitted owner/service head ready.
                // The pump enforces each resource's running-worker limit separately.
                int readyHeads = switch (resource) {
                    case OWNER, FORECAST -> accounts;
                    case ACTION -> ownerHeads;
                    default -> 32;
                };
                schedulers.put(resource, new CpuServiceScheduler<>(readyHeads, accounts));
            }
        }
        Behavior<Message> behavior() {
            return Behaviors.receiveMessage(message->{
                if(message instanceof Dispatch dispatch) {
                    // Charge each producer's declared class. Same-class members
                    // retain batching/memoization without promoting ordinary CPU
                    // into combat merely by sharing admission rights or an address.
                    enqueue(dispatch);
                    if(dispatch.address() instanceof Owner)batchedCalculations.addAndGet(dispatch.work().size());
                } else if(message instanceof Reclassify changed) {
                    changed.work().urgency = changed.work().requestedUrgency;
                    var pending = ready.remove(account(changed.work().address));
                    if (pending != null) pending.forEach(this::enqueue);
                } else if(message instanceof Finished done) {
                    schedulers.get(resource(done.address())).complete(done.lease(),done.cpu());
                    cpuServiceNanos.addAndGet(done.cpu());cpuServiceSlices.incrementAndGet();
                    cpuByResource.get(resource(done.address())).get(done.lease().request().service()).addAndGet(done.cpu());
                    inFlight.remove(done.address());
                    if (done.address() instanceof Action action) {
                        for (int slot = 0; slot < activeActions.length; slot++)
                            if (action.equals(activeActions[slot])) activeActions[slot] = null;
                    }
                    if(!done.continuing().isEmpty())enqueue(new Dispatch(done.address(),done.continuing()));
                    retireCompletedTerrain(done.address());
                }
                pump();return Behaviors.same();
            });
        }
        private void enqueue(Dispatch dispatch) {
            var queue = ready.computeIfAbsent(account(dispatch.address()), ignored -> new ArrayDeque<>());
            var classes = new LinkedHashMap<ScheduledExecutionUrgency, List<Work>>();
            for (var work : dispatch.work()) classes.computeIfAbsent(work.urgency, ignored -> new ArrayList<>()).add(work);
            classes.values().forEach(work -> queue.addLast(new Dispatch(dispatch.address(), work)));
        }
        private void retireCompletedTerrain(Address address) {
            // A column is a finite preparation owner, unlike a settlement or
            // encounter whose sleeping operations retain their CPU history.
            // Finished is the worker acknowledgement, not merely future.done:
            // cancellation cannot release a still-running slice or its actor.
            if(!(address instanceof Owner owner) || owner.declaration().kind()!=ScheduledExecutionOwner.Kind.TERRAIN
                    || inFlight.contains(address) || ready.containsKey(address))return;
            schedulers.get(resource(address)).retire(address);
            var child=children.remove(address);
            if(child!=null){context.stop(child);actors.decrementAndGet();}
        }
        private CpuServiceScheduler.Service service(Dispatch batch) {
            if(batch.address() instanceof Realtime || batch.address() instanceof Critical)return CpuServiceScheduler.Service.COMBAT;
            if(batch.address() instanceof Auxiliary)return CpuServiceScheduler.Service.BACKGROUND;
            return switch(batch.work().getFirst().urgency) {
                case COMBAT->CpuServiceScheduler.Service.COMBAT;
                case ORDINARY->CpuServiceScheduler.Service.ORDINARY;
                case BACKGROUND->CpuServiceScheduler.Service.BACKGROUND;
            };
        }
        private void pump() {
            for(var resource:Resource.values()) {
                int limit = switch (resource) {
                    case OWNER -> workers;
                    case ACTION -> ACTION_WORKERS;
                    case FORECAST -> forecastWorkers;
                    default -> 1;
                };
                while(inFlight.stream().filter(address->resource(address)==resource).count()<limit) {
                    var heads=ready.entrySet().stream().filter(entry->resource(entry.getKey())==resource && !inFlight.contains(entry.getKey()))
                            .flatMap(entry->entry.getValue().stream().filter(batch -> !inFlight.contains(batch.address())).map(batch->new CpuServiceScheduler.Request<>(entry.getKey(),service(batch),1)).distinct()).toList();
                    var queued=ready.entrySet().stream().filter(entry->resource(entry.getKey())==resource)
                            .flatMap(entry->entry.getValue().stream().map(batch->new CpuServiceScheduler.Request<>(entry.getKey(),service(batch),1))).distinct().toList();
                    var selected=schedulers.get(resource).select(heads,queued);
                    if(selected.isEmpty())break;
                    var lease=selected.orElseThrow();var address=lease.request().owner();
                    var queue=ready.get(address);
                    var batch=queue.stream().filter(value -> !inFlight.contains(value.address())).filter(value->service(value)==lease.request().service()).findFirst().orElseThrow();
                    queue.removeFirstOccurrence(batch);if(queue.isEmpty())ready.remove(address);
                    Address worker = address;
                    if (batch.address() instanceof Action) {
                        int slot = 0;
                        while (activeActions[slot] != null) slot++;
                        worker = new ActionWorker(slot);
                    }
                    var ref=children.get(worker);
                    if(ref==null) {
                        if(!(worker instanceof ActionWorker) && children.size()-actionChildren>=MAX_OWNER_ACTORS+2) {
                            batch.work().forEach(work->work.fail(new IllegalStateException("execution owner directory capacity exhausted")));
                            schedulers.get(resource).complete(lease,0);continue;
                        }
                        String dispatcher=switch(resource) {
                            case REALTIME->"pm-realtime-dispatcher";
                            case COMBAT->"pm-combat-planning-dispatcher";
                            case CRITICAL->"pm-critical-dispatcher";
                            case ACTION->"pm-action-dispatcher";
                            case OWNER->"pm-owner-dispatcher";
                            case FORECAST->"pm-forecast-dispatcher";
                        };
                        var props=MailboxSelector.fromConfig("pm-work-mailbox").withNext(DispatcherSelector.fromConfig(dispatcher));
                        ref=context.spawn(Behaviors.<Run>receiveMessage(run->{
                            if(run.dispatch().address() instanceof Owner)batches.incrementAndGet();
                            long began=FrontierV3CpuTime.read();
                            var unfinished=new ArrayList<Work>();
                            try(var grant=PreparationSliceBudget.bind(()->FrontierV3CpuTime.read()-began<run.lease().request().service().sliceNanos())) {
                                ImmutablePlanningScope.within(()->{
                                    var ordered=new ArrayList<>(run.dispatch().work());
                                    // Each batch has one declared CPU urgency; reserve rights
                                    // do not change its CPU class or owner serialization.
                                    var yielded=new ArrayList<Work>();
                                    int next=0;
                                    while(next<ordered.size()) {
                                        // Each handler guarantees its first algorithm checkpoint.
                                        // That guarantee cannot renew the enclosing batch's CPU
                                        // lease for every additional handler in the same Run.
                                        if(next>0 && FrontierV3CpuTime.read()-began>=run.lease().request().service().sliceNanos()) {
                                            unfinished.addAll(ordered.subList(next,ordered.size()));
                                            break;
                                        }
                                        var work=ordered.get(next++);
                                        if(work.run())yielded.add(work);
                                    }
                                    // Never replay a yielding prefix ahead of members that
                                    // have not received their first attempt yet.
                                    unfinished.addAll(yielded);
                                    return true;
                                });
                            } finally {
                                context.getSelf().tell(new Finished(run.dispatch().address(),List.copyOf(unfinished),run.lease(),FrontierV3CpuTime.read()-began));
                            }
                            return Behaviors.same();
                        }),"owner-"+(++childSequence),props);
                        children.put(worker,ref);actors.incrementAndGet();
                        if (worker instanceof ActionWorker) actionChildren++;
                    }
                    if (worker instanceof ActionWorker slot) activeActions[slot.slot()] = (Action) batch.address();
                    inFlight.add(batch.address());ref.tell(new Run(batch,lease));
                }
            }
        }
    }

    synchronized boolean adviceAvailable() { return !closed && adviceOutstanding < workers + 1 && commonOutstanding < workers + 1; }
    synchronized boolean adviceAvailable(ScheduledExecutionOwner owner) {
        if(Objects.requireNonNull(owner).kind()==ScheduledExecutionOwner.Kind.COMBAT)
            return combatPlanningAvailable(owner,ScheduledExecutionUrgency.ORDINARY);
        return adviceAvailable() && ownerOutstanding.getOrDefault(Objects.requireNonNull(owner), 0) < 2;
    }
    synchronized boolean anyAdviceAvailable() {
        return adviceAvailable() || !closed && (criticalOutstanding < 2 || combatPlanningOwners.size()<2 || urgentCombatPlanningOwners.size()<2);
    }
    synchronized boolean adviceAvailable(ScheduledExecutionOwner owner, ScheduledAdviceService service) {
        return adviceAvailable(owner,service,ScheduledExecutionUrgency.ORDINARY);
    }
    synchronized boolean adviceAvailable(ScheduledExecutionOwner owner, ScheduledAdviceService service,ScheduledExecutionUrgency urgency) {
        Objects.requireNonNull(owner); Objects.requireNonNull(service);Objects.requireNonNull(urgency);
        if(owner.kind()==ScheduledExecutionOwner.Kind.COMBAT)
            return combatPlanningAvailable(owner,urgency);
        return switch (service) {
            case ORDINARY -> adviceAvailable(owner);
            case RESPONSIVE -> !closed && criticalOutstanding < 2 && !responsiveOwners.contains(owner);
        };
    }
    /** Reserve admission before CPU arbitration. Peaceful patrol cannot occupy
     * the addressed response slot; sustained combat cannot consume routine slots.
     * Both classes still share the same serial owner and bounded executor. */
    private Set<ScheduledExecutionOwner> combatPlanningSlots(ScheduledExecutionUrgency urgency) {
        return urgency==ScheduledExecutionUrgency.COMBAT?urgentCombatPlanningOwners:combatPlanningOwners;
    }
    private boolean combatPlanningAvailable(ScheduledExecutionOwner owner,ScheduledExecutionUrgency urgency) {
        var slots=combatPlanningSlots(urgency);
        return !closed && slots.size()<2 && !slots.contains(owner);
    }
    private void admitAdvice(ScheduledExecutionOwner owner, ScheduledAdviceService service,ScheduledExecutionUrgency urgency) {
        if(owner.kind()==ScheduledExecutionOwner.Kind.COMBAT){combatPlanningSlots(urgency).add(owner);return;}
        switch (service) {
            case ORDINARY -> { adviceOutstanding++; commonOutstanding++; ownerOutstanding.merge(owner, 1, Integer::sum); }
            case RESPONSIVE -> { criticalOutstanding++; responsiveOwners.add(owner); }
        }
    }
    synchronized int outstanding() { return accepted.size(); }
    synchronized Map<String, Object> retainedPressure() {
        var current = new TreeMap<String, Integer>();
        var addresses = new TreeMap<String, Integer>();
        var peaks = new TreeMap<String, Integer>();
        var forecastDepthByHome = new TreeMap<String, Integer>();
        retainedByAddress.forEach((address, count) -> {
            String kind = resource(address).name();
            current.merge(kind, count, Math::addExact);
            addresses.merge(kind, 1, Math::addExact);
            if (address instanceof Forecast forecast) forecastDepthByHome.put(forecast.declaration().subject().value(), count);
        });
        maximumRetainedAddressDepth.forEach((kind, count) -> peaks.put(kind.name(), count));
        var refusals = new TreeMap<String, Long>();
        retainedRefusals.forEach((reason, count) -> refusals.put(reason.name(), count));
        return Map.of("outstanding", queuedOutstanding, "globalLimit", io.farfrontier.palemirror.frontier.v3.model.SimulationCapacity.MAX_SCHEDULES,
                "outstandingByResource", current, "activeAddressesByResource", addresses,
                "forecastDepthByHome", forecastDepthByHome, "maximumAddressDepthByResource", peaks, "refusedByReason", refusals);
    }
    int running() { return running.get(); }
    int actors() { return actors.get(); }
    int workers() { return workers; }
    int forecastWorkers() { return forecastWorkers; }
    long batches() { return batches.get(); }
    long batchedCalculations() { return batchedCalculations.get(); }
    long cpuServiceNanos() { return cpuServiceNanos.get(); }
    long cpuServiceSlices() { return cpuServiceSlices.get(); }
    Map<String,Map<String,Long>> cpuServiceByResource() {
        var result=new TreeMap<String,Map<String,Long>>();
        cpuByResource.forEach((resource,classes)->{
            var values=new TreeMap<String,Long>();classes.forEach((service,cpu)->values.put(service.name(),cpu.get()));
            result.put(resource.name(),Map.copyOf(values));
        });
        return Map.copyOf(result);
    }
    long realtimeBatches() { return realtimeBatches.get(); }
    long realtimeCalculations() { return realtimeCalculations.get(); }
    long realtimeSlices() { return realtimeSlices.get(); }
    synchronized int realtimeOutstanding() { return realtimeOwners.size(); }
    synchronized int combatPlanningOutstanding() { return combatPlanningOwners.size()+urgentCombatPlanningOwners.size(); }
    synchronized int urgentCombatPlanningOutstanding() { return urgentCombatPlanningOwners.size(); }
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
        admitAdvice(owner, service,ScheduledExecutionUrgency.ORDINARY);
        send(new Owner(owner), task, task::run, service);
        return Optional.of(task);
    }
    synchronized <T> Optional<CompletableFuture<T>> advice(ScheduledExecutionOwner owner,
            CompletableFuture<T> result, Runnable slice) {
        return advice(owner, ScheduledAdviceService.ORDINARY, result, slice);
    }
    synchronized <T> Optional<CompletableFuture<T>> advice(ScheduledExecutionOwner owner, ScheduledAdviceService service,
            CompletableFuture<T> result, Runnable slice) {
        return advice(owner,service,ScheduledExecutionUrgency.ORDINARY,result,slice);
    }
    synchronized <T> Optional<CompletableFuture<T>> advice(ScheduledExecutionOwner owner, ScheduledAdviceService service,
            ScheduledExecutionUrgency urgency,CompletableFuture<T> result,Runnable slice) {
        Objects.requireNonNull(result);Objects.requireNonNull(slice);Objects.requireNonNull(urgency);
        if(!adviceAvailable(owner,service,urgency))return Optional.empty();
        admitAdvice(owner,service,urgency);send(new Owner(owner),result,slice,service,urgency);
        return Optional.of(result);
    }
    /** Independent continuations keep their place in Pekko's existing owner queue.
     * A yielded patrol must not make every meal compete again for the same slot.
     * The queue is bounded; execution still uses the same serial owners and CPU ledger. */
    synchronized <T> Optional<CompletableFuture<T>> queuedAdvice(ScheduledExecutionOwner owner,
            ScheduledExecutionUrgency urgency, CompletableFuture<T> result, Runnable slice) {
        return queuedAdvice(owner, urgency, result, slice, ignored -> { });
    }
    synchronized <T> Optional<CompletableFuture<T>> queuedAdvice(ScheduledExecutionOwner owner,
            ScheduledExecutionUrgency urgency, CompletableFuture<T> result, Runnable slice,
            java.util.function.Consumer<RetainedRefusal> refusal) {
        Objects.requireNonNull(owner); Objects.requireNonNull(urgency); Objects.requireNonNull(result); Objects.requireNonNull(slice);
        if (owner.kind() == ScheduledExecutionOwner.Kind.COMBAT) {
            var admitted = advice(owner, ScheduledAdviceService.RESPONSIVE, urgency, result, slice);
            if (admitted.isEmpty()) {
                var reason = closed ? RetainedRefusal.RUNTIME_STOPPED : RetainedRefusal.SERVICE_FULL;
                retainedRefusals.merge(reason, 1L, Math::addExact);
                refusal.accept(reason);
            }
            return admitted;
        }
        return retained(new Owner(owner), urgency, result, slice,
                io.farfrontier.palemirror.frontier.v3.model.SimulationCapacity.MAX_SCHEDULES, refusal);
    }
    /** Heavy optimization has bounded CPU capacity separate from control and
     * assigned actions. Fairness remains charged to the originating settlement. */
    synchronized <T> Optional<CompletableFuture<T>> queuedForecast(ScheduledExecutionOwner owner,
            ScheduledExecutionUrgency urgency, CompletableFuture<T> result, Runnable slice) {
        return queuedForecast(owner, urgency, result, slice,
                io.farfrontier.palemirror.frontier.v3.model.SimulationCapacity.MAX_SCHEDULES, ignored -> { });
    }
    synchronized <T> Optional<CompletableFuture<T>> queuedForecast(ScheduledExecutionOwner owner,
            ScheduledExecutionUrgency urgency, CompletableFuture<T> result, Runnable slice, int addressLimit,
            java.util.function.Consumer<RetainedRefusal> refusal) {
        if (owner.kind() != ScheduledExecutionOwner.Kind.SETTLEMENT) throw new IllegalArgumentException("forecast requires its settlement");
        if (addressLimit < 1) throw new IllegalArgumentException("forecast address capacity must be positive");
        return retained(new Forecast(owner), urgency, result, slice, addressLimit, refusal);
    }
    synchronized <T> Optional<CompletableFuture<T>> queuedAction(ScheduledExecutionOwner owner, CommandId command,
            ScheduledExecutionUrgency urgency, CompletableFuture<T> result, Runnable slice) {
        return queuedAction(owner, command, urgency, result, slice, ignored -> { });
    }
    synchronized <T> Optional<CompletableFuture<T>> queuedAction(ScheduledExecutionOwner owner, CommandId command,
            ScheduledExecutionUrgency urgency, CompletableFuture<T> result, Runnable slice,
            java.util.function.Consumer<RetainedRefusal> refusal) {
        if (owner.kind() != ScheduledExecutionOwner.Kind.SETTLEMENT) throw new IllegalArgumentException("action requires its settlement");
        return retained(new Action(owner, Objects.requireNonNull(command)), urgency, result, slice,
                io.farfrontier.palemirror.frontier.v3.model.SimulationCapacity.MAX_SCHEDULES, refusal);
    }
    private <T> Optional<CompletableFuture<T>> retained(Address address, ScheduledExecutionUrgency urgency,
            CompletableFuture<T> result, Runnable slice, int addressLimit, java.util.function.Consumer<RetainedRefusal> refused) {
        RetainedRefusal reason = null;
        if (closed) reason = RetainedRefusal.RUNTIME_STOPPED;
        else if (queuedOutstanding >= io.farfrontier.palemirror.frontier.v3.model.SimulationCapacity.MAX_SCHEDULES)
            reason = RetainedRefusal.GLOBAL_FULL;
        else if (retainedByAddress.getOrDefault(address, 0) >= addressLimit) reason = RetainedRefusal.ADDRESS_FULL;
        if (reason != null) {
            retainedRefusals.merge(reason, 1L, Math::addExact); refused.accept(reason);
            return Optional.empty();
        }
        queuedOutstanding++;
        int count = retainedByAddress.merge(address, 1, Math::addExact);
        try {
            send(address, result, slice, ScheduledAdviceService.ORDINARY, urgency, Admission.RETAINED_QUEUE);
        } catch (RejectedExecutionException stopped) {
            var work = accepted.get(result);
            if (work == null) releaseRetained(address);
            else work.release();
            retainedRefusals.merge(RetainedRefusal.RUNTIME_STOPPED, 1L, Math::addExact);
            refused.accept(RetainedRefusal.RUNTIME_STOPPED);
            return Optional.empty();
        }
        maximumRetainedAddressDepth.merge(resource(address), count, Math::max);
        return Optional.of(result);
    }
    private void releaseRetained(Address address) {
        queuedOutstanding--;
        retainedByAddress.compute(address, (key, count) -> count == 1 ? null : count - 1);
    }
    /** Priority inheritance changes service of this same admitted computation.
     * It cannot acquire another slot, change serialization or restart its cursor. */
    synchronized boolean prioritize(Future<?> task, ScheduledExecutionUrgency urgency) {
        Objects.requireNonNull(task); Objects.requireNonNull(urgency);
        var work = accepted.get(task);
        if (closed || work == null || task.isDone() || urgency.ordinal() >= work.requestedUrgency.ordinal()) return false;
        work.requestedUrgency = urgency;
        system.tell(new Reclassify(work));
        return true;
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
        send(address,task,slice,service,ScheduledExecutionUrgency.ORDINARY);
    }
    private void send(Address address, Future<?> task, Runnable slice, ScheduledAdviceService service,ScheduledExecutionUrgency urgency) {
        send(address, task, slice, service, urgency, Admission.CAPACITY_SLOT);
    }
    private void send(Address address, Future<?> task, Runnable slice, ScheduledAdviceService service, ScheduledExecutionUrgency urgency, Admission admission) {
        if (closed || system.getWhenTerminated().toCompletableFuture().isDone())
            throw new RejectedExecutionException("preparation runtime is stopped");
        var work = new Work(address, task, slice, service, urgency, admission); accepted.put(task, work);
        if (dispatchOpen && address instanceof Owner)
            staged.computeIfAbsent(address, ignored -> new ArrayList<>()).add(work);
        else system.tell(new Dispatch(address, List.of(work)));
    }
    private final class Work {
        private final Address address;
        private final Future<?> task;
        private final Runnable slice;
        private final ScheduledAdviceService service;
        private final Admission admission;
        private volatile ScheduledExecutionUrgency urgency;
        private volatile ScheduledExecutionUrgency requestedUrgency;
        private final ScheduledExecutionUrgency admissionUrgency;
        private final AtomicBoolean released = new AtomicBoolean();
        Work(Address address, Future<?> task, Runnable slice, ScheduledAdviceService service,ScheduledExecutionUrgency urgency, Admission admission) {
            this.admission = Objects.requireNonNull(admission);
            this.urgency=Objects.requireNonNull(urgency);
            this.requestedUrgency = urgency;
            this.admissionUrgency = urgency;
            this.service = Objects.requireNonNull(service);
            this.address = address; this.task = Objects.requireNonNull(task); this.slice = Objects.requireNonNull(slice);
        }
        boolean run() {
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
                accepted.remove(task, this);
                if (admission == Admission.RETAINED_QUEUE) {
                    releaseRetained(address);
                } else if (address instanceof Realtime owner) {
                    realtimeOwners.remove(owner.declaration());
                } else if (address instanceof Owner owner && owner.declaration().kind()==ScheduledExecutionOwner.Kind.COMBAT) {
                    combatPlanningSlots(admissionUrgency).remove(owner.declaration());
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
            closed = true; pending = List.copyOf(accepted.values()); staged.clear();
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
