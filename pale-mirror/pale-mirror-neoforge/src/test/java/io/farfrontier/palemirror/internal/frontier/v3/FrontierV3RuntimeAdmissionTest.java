package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.CommandId;
import io.farfrontier.palemirror.frontier.v3.api.SimInstant;
import io.farfrontier.palemirror.frontier.v3.kernel.EngineLimits;
import io.farfrontier.palemirror.frontier.v3.kernel.FrontierEngineConfiguration;
import io.farfrontier.palemirror.frontier.v3.kernel.PayloadCodecs;
import io.farfrontier.palemirror.frontier.v3.api.ProposedEvent;
import io.farfrontier.palemirror.frontier.v3.kernel.TransactionCommitter;
import io.farfrontier.palemirror.frontier.v3.kernel.WorkBudget;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.List;
import static io.farfrontier.palemirror.internal.frontier.v3.FrontierV3RuntimeCounterTestFixture.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Canonical/native producer fairness under actual asynchronous WAL admission. */
class FrontierV3RuntimeAdmissionTest {
    @org.junit.jupiter.api.Test
    void realtimeCompletionWakesTheExistingOwnerWithoutGrantingTimeOrPublishingState(@TempDir Path directory) throws Exception {
        var runtime = FrontierV3ServerRuntime.start(configuration(), new FrontierFileStore(directory, codecs()), 100);
        var notifications = new java.util.concurrent.LinkedBlockingQueue<Boolean>();
        runtime.onReady(() -> notifications.add(true));
        var owner = new io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner(
                io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner.Kind.COMBAT, SUBJECT);
        try {
            var future = runtime.prepareRealtimeBatch(owner, List.of(() -> 42)).orElseThrow();
            assertEquals(List.of(42), future.get(2, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(Boolean.TRUE, notifications.poll(2, java.util.concurrent.TimeUnit.SECONDS),
                    "a computed combat result cannot wait for an unrelated WAL/host wake");
            assertTrue(notifications.isEmpty());
            assertEquals(0, runtime.pendingOrdinaryTicks());
            assertEquals(0, runtime.canonicalState().orElseThrow().instant().ticks());
            assertEquals(0, runtime.decodedState().orElseThrow().value());
        } finally { runtime.shutdown(); }
    }
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
    void continuousDurablePhysicalTrafficCannotStarveObservedTime(boolean scheduledWork, @TempDir Path directory) {
        var tasks = new java.util.ArrayDeque<Runnable>();
        var delayed = new java.util.concurrent.atomic.AtomicBoolean(true);
        java.util.concurrent.Executor lane = action -> { if (delayed.get()) tasks.add(action); else action.run(); };
        var payloads = PayloadCodecs.merge(codecs(), io.farfrontier.palemirror.frontier.v3.kernel.KernelPayloadCodecs.scheduleEffects());
        var disk = new FrontierFileStore(directory, payloads, lane);
        var delegate = new FrontierStoreTransactionCommitter(disk);
        TransactionCommitter durable = new TransactionCommitter() {
            public void commit(io.farfrontier.palemirror.frontier.v3.kernel.TransactionRecord record,
                    io.farfrontier.palemirror.frontier.v3.persistence.Durability ignored) {
                delegate.commit(record, io.farfrontier.palemirror.frontier.v3.persistence.Durability.DURABLE_BEFORE_EFFECT);
            }
            public Confirmation prepare(io.farfrontier.palemirror.frontier.v3.kernel.TransactionRecord record,
                    io.farfrontier.palemirror.frontier.v3.persistence.Durability ignored) {
                return delegate.prepare(record, io.farfrontier.palemirror.frontier.v3.persistence.Durability.DURABLE_BEFORE_EFFECT);
            }
        };
        var base = scheduledWork ? denseConfiguration() : configuration();
        // Retain this finite burst without unrelated receipt or snapshot pressure
        // accidentally opening a hole in the continuously ready physical producer.
        var definition = new FrontierEngineConfiguration<>(base.worldId(), base.initialState(), base.initialInstant(),
                base.commandPlanner(), base.scheduledPlanner(), base.reducer(), base.stateCodec(), base.projectionMapper(),
                new EngineLimits(128, 100, 256, 8), base.initialSchedules(), base.transactionCommitter());
        var runtime = FrontierV3ServerRuntime.startRecovered(definition, disk, disk.recover(WORLD), 100,
                io.farfrontier.palemirror.frontier.v3.model.DiagnosticRuntimeIdentity.unavailable(), durable);
        var effects = new java.util.concurrent.atomic.AtomicInteger();
        var attempts = new java.util.concurrent.atomic.AtomicInteger();
        Runnable physical = () -> {
            var state = runtime.canonicalState().orElseThrow();
            var id = new CommandId("test:continuous-physical-" + attempts.incrementAndGet());
            var result = runtime.submit(command(id.value(), state.revision(), state.instant(), 100)).orElseThrow();
            runtime.afterCommand(result, () -> {
                assertTrue(runtime.commandReceipt(id).isPresent(), "physical effects require their own durable receipt");
                effects.incrementAndGet();
            });
        };
        try {
            for (int tick = 0; tick < 40; tick++) {
                runtime.observeOrdinaryHostTick();
                runtime.beginOrdinaryTurn(new WorkBudget(8, 64));
                runtime.runPersistenceTurn(() -> runtime.resumeOrdinaryAndPhysical(physical));
                int writes = 0;
                while (!tasks.isEmpty()) { assertTrue(writes++ < 100, "bounded persistence drain"); tasks.remove().run(); }
            }
            assertTrue(effects.get() > 0, "canonical work cannot monopolize admission either");
            assertTrue(runtime.canonicalState().orElseThrow().instant().ticks() > 0,
                    "completed WAL traffic cannot perpetually pin the observed-time owner");
            assertTrue(runtime.canonicalState().orElseThrow().instant().ticks() <= 40);
            // A fresh observed host tick grants the final drain allowance. Ready
            // callbacks themselves must not renew an exhausted admission budget.
            runtime.observeOrdinaryHostTick();
            runtime.beginOrdinaryTurn(new WorkBudget(64, 512));
            long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
            while (runtime.pendingOrdinaryTicks() > 0 && System.nanoTime() < deadline) {
                runtime.runPersistenceTurn(runtime::resumeOrdinaryTurn);
                while (!tasks.isEmpty()) tasks.remove().run();
                java.util.concurrent.locks.LockSupport.parkNanos(100_000L);
            }
            runtime.runPersistenceTurn(() -> { });
            assertEquals(41, runtime.canonicalState().orElseThrow().instant().ticks(), "readiness invents no host ticks");
            assertEquals(effects.get() * 100 + (scheduledWork ? 6 : 0), runtime.decodedState().orElseThrow().value(),
                    "each durable physical effect and scheduled operation publishes exactly once");
            var expected = runtime.checkpointImage().orElseThrow();
            delayed.set(false);
            runtime.shutdown();
            var recovered = FrontierV3ServerRuntime.start(definition, new FrontierFileStore(directory, payloads), 100);
            assertEquals(expected, recovered.checkpointImage().orElseThrow());
            recovered.shutdown();
        } finally {
            delayed.set(false); while (!tasks.isEmpty()) tasks.remove().run();
            runtime.shutdown();
        }
    }

    private static FrontierEngineConfiguration<Counter, CounterProjection> denseConfiguration() {
        var base = configuration();
        var schedules = java.util.stream.IntStream.range(0, 6).mapToObj(index ->
                new io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAction(
                        new io.farfrontier.palemirror.frontier.v3.api.ScheduleId("schedule:dense-" + index), new SimInstant(1),
                        1, SUBJECT, "test.dense", 1)).toList();
        return new FrontierEngineConfiguration<>(base.worldId(), base.initialState(), base.initialInstant(), base.commandPlanner(),
                (state, action) -> List.of(new ProposedEvent(action.subject(), new Delta(1))), base.reducer(),
                base.stateCodec(), base.projectionMapper(), new EngineLimits(32, 100, 2, 8), schedules, base.transactionCommitter());
    }

}
