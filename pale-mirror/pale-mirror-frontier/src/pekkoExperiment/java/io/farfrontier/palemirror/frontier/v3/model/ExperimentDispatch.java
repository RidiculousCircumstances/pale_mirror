package io.farfrontier.palemirror.frontier.v3.model;

import com.typesafe.config.ConfigFactory;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import org.apache.pekko.actor.typed.*;
import org.apache.pekko.actor.typed.javadsl.Behaviors;

import java.lang.management.ManagementFactory;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/** Experiment-only controls: same admission bounds and business work. GLOBAL
 * models the current serialized preparation policy, not the complete kernel.
 * JAVA and PEKKO differ only in mailbox execution, not domain calculation. */
final class ExperimentDispatch implements AutoCloseable {
    enum Mode { GLOBAL, JAVA, PEKKO }
    static final int WORKERS = 2, PER_OWNER = 16, TOTAL = 32;
    static final com.sun.management.ThreadMXBean CPU =
            (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
    private static final AtomicLong SYSTEMS = new AtomicLong();
    private final Mode mode;
    private final Semaphore slots = new Semaphore(TOTAL);
    private final Map<SubjectId, AtomicInteger> counts = new HashMap<>();
    private final Map<SubjectId, Mailbox> mailboxes = new HashMap<>();
    private final Mailbox global = new Mailbox();
    private final Map<SubjectId, ActorRef<Work>> actors;
    private final ThreadPoolExecutor executor;
    private final ActorSystem<Void> system;
    private volatile boolean closed;
    final AtomicLong tasks = new AtomicLong(), businessCpu = new AtomicLong(), businessBytes = new AtomicLong();
    final AtomicLong queueNanos = new AtomicLong(), rejected = new AtomicLong();
    final AtomicInteger peak = new AtomicInteger();

    ExperimentDispatch(Mode mode, List<SubjectId> owners) throws Exception {
        this.mode = mode;
        owners.forEach(id -> { counts.put(id, new AtomicInteger()); mailboxes.put(id, new Mailbox()); });
        if (mode == Mode.PEKKO) {
            executor = null;
            var ready = new CompletableFuture<Map<SubjectId, ActorRef<Work>>>();
            var config = ConfigFactory.parseString("""
                    pekko.actor.default-dispatcher {
                      executor = "thread-pool-executor"
                      thread-pool-executor.fixed-pool-size = 2
                      throughput = 1
                    }
                    experiment-mailbox {
                      mailbox-type = "org.apache.pekko.dispatch.NonBlockingBoundedMailbox"
                      mailbox-capacity = 64
                    }
                    pekko.loglevel = "ERROR"
                    pekko.log-dead-letters = 0
                    """).withFallback(ConfigFactory.load());
            system = ActorSystem.create(Behaviors.setup(context -> {
                var refs = new HashMap<SubjectId, ActorRef<Work>>();
                for (int index = 0; index < owners.size(); index++)
                    refs.put(owners.get(index), context.spawn(Behaviors.<Work>receiveMessage(work -> {
                        work.run(); return Behaviors.same();
                    }), "owner-" + index, MailboxSelector.fromConfig("experiment-mailbox")));
                ready.complete(Map.copyOf(refs)); return Behaviors.empty();
            }), "pekko-comparison-" + SYSTEMS.incrementAndGet(), config);
            actors = ready.get(10, TimeUnit.SECONDS);
        } else {
            actors = Map.of(); system = null;
            executor = new ThreadPoolExecutor(WORKERS, WORKERS, 0, TimeUnit.MILLISECONDS,
                    new ArrayBlockingQueue<>(TOTAL), runnable -> new Thread(runnable, "experiment-java-owner"));
            executor.prestartAllCoreThreads();
        }
    }

    synchronized <T> CompletableFuture<T> submit(SubjectId owner, Callable<T> calculation) {
        var answer = new CompletableFuture<T>();
        var count = counts.get(owner);
        if (count == null) throw new IllegalArgumentException("undeclared experiment owner");
        if (closed || count.get() >= PER_OWNER || !slots.tryAcquire()) {
            rejected.incrementAndGet();
            answer.completeExceptionally(new RejectedExecutionException("bounded experiment admission")); return answer;
        }
        count.incrementAndGet(); peak.accumulateAndGet(TOTAL - slots.availablePermits(), Math::max);
        Work work = new Work(() -> {
            try { answer.complete(calculation.call()); }
            catch (Exception failure) { answer.completeExceptionally(failure); }
        }, count);
        if (mode == Mode.PEKKO) actors.get(owner).tell(work);
        else (mode == Mode.GLOBAL ? global : mailboxes.get(owner)).add(work);
        return answer;
    }

    private final class Work implements Runnable {
        private final Runnable calculation;
        private final AtomicInteger count;
        private final long submitted = System.nanoTime();
        Work(Runnable calculation, AtomicInteger count) { this.calculation = calculation; this.count = count; }
        public void run() {
            long cpu = CPU.getCurrentThreadCpuTime(), allocated = CPU.getThreadAllocatedBytes(Thread.currentThread().threadId());
            queueNanos.addAndGet(System.nanoTime() - submitted);
            try { calculation.run(); }
            finally {
                businessCpu.addAndGet(CPU.getCurrentThreadCpuTime() - cpu);
                businessBytes.addAndGet(CPU.getThreadAllocatedBytes(Thread.currentThread().threadId()) - allocated);
                tasks.incrementAndGet(); count.decrementAndGet(); slots.release();
            }
        }
    }

    private final class Mailbox {
        private final ArrayDeque<Work> queue = new ArrayDeque<>();
        private boolean running;
        synchronized void add(Work work) {
            if (queue.size() >= TOTAL) throw new IllegalStateException("admission failed to bound Java mailbox");
            queue.addLast(work);
            if (!running) { running = true; executor.execute(this::turn); }
        }
        private void turn() {
            Work work;
            synchronized (this) { work = queue.removeFirst(); }
            try { work.run(); }
            finally {
                synchronized (this) {
                    if (queue.isEmpty()) running = false;
                    else executor.execute(this::turn);
                }
            }
        }
    }

    void drained() throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (slots.availablePermits() != TOTAL) {
            if (System.nanoTime() > deadline) throw new IllegalStateException("experiment did not drain");
            java.util.concurrent.locks.LockSupport.parkNanos(100_000);
        }
    }
    public void close() throws Exception {
        synchronized (this) { closed = true; }
        drained();
        if (system != null) { system.terminate(); system.getWhenTerminated().toCompletableFuture().get(10, TimeUnit.SECONDS); }
        if (executor != null) {
            executor.shutdown();
            if (!executor.awaitTermination(10, TimeUnit.SECONDS)) {
                executor.shutdownNow(); throw new IllegalStateException("Java executor did not stop");
            }
        }
    }
}
