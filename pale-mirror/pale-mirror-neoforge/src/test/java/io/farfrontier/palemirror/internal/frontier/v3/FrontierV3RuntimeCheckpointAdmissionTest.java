package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.CommandId;
import io.farfrontier.palemirror.frontier.v3.api.CommandResult;
import io.farfrontier.palemirror.frontier.v3.api.Revision;
import io.farfrontier.palemirror.frontier.v3.api.SimInstant;
import io.farfrontier.palemirror.frontier.v3.kernel.EngineLimits;
import io.farfrontier.palemirror.frontier.v3.kernel.FrontierEngineConfiguration;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static io.farfrontier.palemirror.internal.frontier.v3.FrontierV3RuntimeCounterTestFixture.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Actual runtime/file-store capacity admission and exact recovery after its asynchronous checkpoint. */
class FrontierV3RuntimeCheckpointAdmissionTest {
    @Test
    void commandAtFullHistoryWaitsForAsyncSnapshotWithoutAdmittingAnEffect(@TempDir Path directory) {
        var base = configuration();
        var bounded = new FrontierEngineConfiguration<>(base.worldId(), base.initialState(), base.initialInstant(),
                base.commandPlanner(), base.scheduledPlanner(), base.reducer(), base.stateCodec(), base.projectionMapper(),
                new EngineLimits(32, 100, 2, 8), base.initialSchedules(), base.transactionCommitter());
        var delayed = new java.util.concurrent.atomic.AtomicBoolean();
        var writes = new java.util.concurrent.ConcurrentLinkedQueue<Runnable>();
        var disk = new FrontierFileStore(directory, codecs(), task -> {
            if (delayed.get()) writes.add(task); else task.run();
        });
        var runtime = FrontierV3ServerRuntime.start(bounded, disk, 200);
        var waitingId = new CommandId("command:capacity-wait");
        try {
            for (int index = 0; index < 2; index++) assertInstanceOf(CommandResult.Accepted.class,
                    runtime.submit(command("command:fill-" + index, new Revision(index), SimInstant.ZERO, 1)).orElseThrow());
            assertEquals(0, runtime.commandAdmissionCapacity().orElseThrow().availableTransactions());
            delayed.set(true);
            runtime.runPersistenceTurn(() -> {
                for (int retry = 0; retry < 2; retry++) {
                    var result = assertInstanceOf(CommandResult.Pending.class,
                            runtime.submit(command(waitingId.value(), new Revision(2), SimInstant.ZERO, 1)).orElseThrow());
                    assertEquals(CommandResult.Pending.Reason.PREDECESSOR, result.reason());
                    assertEquals(waitingId, result.commandId());
                    assertEquals(new Revision(2), result.revision());
                    assertEquals(FrontierV3RuntimeStatus.Kind.ACTIVE, runtime.status().kind());
                    assertEquals(2, runtime.decodedState().orElseThrow().value());
                    assertTrue(runtime.commandReceipt(waitingId).isEmpty(), "capacity wait must not admit or acknowledge this effect");
                }
            });
            delayed.set(false);
            Runnable write; while ((write = writes.poll()) != null) write.run();
            runtime.checkpoint().orElseThrow();
            assertInstanceOf(CommandResult.Accepted.class,
                    runtime.submit(command(waitingId.value(), new Revision(2), SimInstant.ZERO, 1)).orElseThrow());
            assertEquals(3, runtime.decodedState().orElseThrow().value());
        } finally {
            delayed.set(false);
            Runnable write; while ((write = writes.poll()) != null) write.run();
            runtime.shutdown();
        }
        var recovered = FrontierV3ServerRuntime.start(bounded, new FrontierFileStore(directory, codecs()), 200);
        try {
            assertEquals(3, recovered.decodedState().orElseThrow().value(), "the delayed command must survive exactly once");
            var duplicate = assertInstanceOf(CommandResult.Rejected.class,
                    recovered.submit(command(waitingId.value(), new Revision(2), SimInstant.ZERO, 1)).orElseThrow());
            assertEquals(io.farfrontier.palemirror.frontier.v3.api.RejectionCode.DUPLICATE_COMMAND, duplicate.rejection().code());
            assertEquals(3, recovered.decodedState().orElseThrow().value());
        } finally { recovered.shutdown(); }
    }

}
