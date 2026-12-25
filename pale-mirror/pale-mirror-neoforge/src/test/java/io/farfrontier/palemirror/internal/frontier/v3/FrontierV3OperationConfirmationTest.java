package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3OperationConfirmationTest {
    @BeforeAll static void version() { net.minecraft.SharedConstants.tryDetectVersion(); }
    @TempDir Path directory;
    @Test void deferredCanonicalDurabilityKeepsTheOwnerOpenAndPinnedUntilPublication() {
        var ledger = FrontierV3OperationLedger.inMemory();
        var participant = new FrontierV3OperationReceipt.Participant(FrontierV3OperationReceipt.Medium.ENTITIES, UUID.randomUUID().toString(), 1);
        var consequence = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyDied(
                new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId(new SubjectId("resident:deferred"), 1),
                new BodyPosition(1, 65, 1), FixedScalar.whole(20), Optional.empty(), Optional.empty(), "test:deferred-owner");
        var operation = ledger.prepare(new FrontierV3OperationReceipt.Declaration(FrontierV3OperationReceipt.Protocol.BODY_FATALITY,
                new SubjectId("resident:deferred"), "fatality", FrontierV3OperationConfirmation.fingerprint(consequence), Set.of(participant)));
        ledger.applied(operation.nativeReceipt(participant));
        var pins = new HashSet<CommandId>();
        var receipts = new HashMap<CommandId, CommandReceipt>();
        var completion = new java.util.concurrent.atomic.AtomicReference<Runnable>();
        var canonical = new FrontierV3OperationConfirmation.ReceiptBoundary() {
            public void pin(CommandId id) { pins.add(id); }
            public void release(CommandId id) { pins.remove(id); }
            public boolean accepted(CommandId id) { return receipts.containsKey(id); }
            public CommandResult submit(CommandId id, SubjectId owner, FrontierPayload payload) {
                return new CommandResult.Pending(id, new Revision(1), CommandResult.Pending.Reason.DURABILITY);
            }
            public void afterCommit(CommandResult result, Runnable continuation) { completion.set(continuation); }
        };
        assertEquals(FrontierV3OperationConfirmation.Outcome.AWAITING_CANONICAL_COMMIT,
                FrontierV3OperationConfirmation.submitOutcome(ledger, canonical, operation.ticket(), consequence));
        var command = ledger.ownerCommand(operation.ticket()).orElseThrow();
        assertEquals(Set.of(command.id()), pins);
        assertFalse(ledger.require(operation.ticket()).ownerClosed());
        var checkpoint = ledger.save(new net.minecraft.nbt.CompoundTag(), null);
        var recovered = FrontierV3OperationLedger.load(checkpoint, null);
        // A native reload drops process-local pins and the old instance's continuation.
        pins.clear(); completion.set(null);
        FrontierV3OperationConfirmation.submitRecovery(recovered, canonical, operation.ticket(), consequence);
        assertFalse(recovered.require(operation.ticket()).ownerClosed(), "a retained submission is not a successful receipt");
        // The runtime dispatches the retained continuation only after exact receipt publication.
        receipts.put(command.id(), new CommandReceipt(command.id(), SimInstant.ZERO, new TransactionId("test:deferred"), new Revision(1)));
        completion.get().run();
        assertTrue(recovered.require(operation.ticket()).ownerClosed());
        assertTrue(pins.isEmpty());
        var replay = FrontierV3OperationLedger.load(checkpoint, null);
        assertTrue(FrontierV3OperationConfirmation.submitRecovery(replay, canonical, operation.ticket(), consequence));
        assertTrue(replay.require(operation.ticket()).ownerClosed(), "restart closes the same operation without a second native effect");
        assertEquals(Set.of(participant), replay.require(operation.ticket()).applied());
    }

    @Test void explicitAftermathSurvivesAcceptanceAndRestartUntilItsOwnerClosesIt() {
        var ledger = FrontierV3OperationLedger.inMemory();
        var participant = new FrontierV3OperationReceipt.Participant(FrontierV3OperationReceipt.Medium.ENTITIES, UUID.randomUUID().toString(), 7);
        var consequence = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyDied(
                new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId(new SubjectId("resident:aftermath"), 7),
                new BodyPosition(1, 65, 1), FixedScalar.whole(20), Optional.empty(), Optional.empty(), "test:aftermath");
        var operation = ledger.prepare(new FrontierV3OperationReceipt.Declaration(FrontierV3OperationReceipt.Protocol.BODY_FATALITY,
                new SubjectId("resident:aftermath"), "fatality", FrontierV3OperationConfirmation.fingerprint(consequence), Set.of(participant)));
        var evidence = new byte[] { 1, 2, 3 };
        var command = new FrontierV3OperationLedger.OwnerCommand(new CommandId("physical-operation:" + operation.ticket()), consequence,
                FrontierV3OperationLedger.OwnerCommand.Closure.EXPLICIT_OWNER, evidence);
        evidence[0] = 9; command.context()[1] = 9;
        assertArrayEquals(new byte[] { 1, 2, 3 }, command.context(), "retained owner evidence cannot be mutated by its producer");
        ledger.retainOwnerIntent(operation.ticket(), command);
        var pins = new HashSet<CommandId>(); var accepted = new HashMap<CommandId, CommandReceipt>();
        var calls = new AtomicInteger();
        var canonical = new FrontierV3OperationConfirmation.ReceiptBoundary() {
            public void pin(CommandId id) { pins.add(id); }
            public void release(CommandId id) { pins.remove(id); }
            public boolean accepted(CommandId id) { assertTrue(pins.contains(id)); return accepted.containsKey(id); }
            public CommandResult submit(CommandId id, SubjectId owner, FrontierPayload payload) {
                calls.incrementAndGet();
                var result = new CommandResult.Accepted(id, new TransactionId("test:aftermath"), new Revision(1));
                accepted.put(id, new CommandReceipt(id, SimInstant.ZERO, result.transactionId(), result.revision()));
                return result;
            }
        };
        assertFalse(FrontierV3OperationConfirmation.completeOwner(ledger, canonical, operation.ticket()));
        assertTrue(pins.isEmpty(), "owner completion cannot invent canonical acceptance");
        ledger.applied(operation.nativeReceipt(participant));
        assertTrue(FrontierV3OperationConfirmation.submit(ledger, canonical, operation.ticket(), consequence));
        assertFalse(ledger.require(operation.ticket()).ownerClosed());
        assertEquals(Set.of(command.id()), pins, "canonical receipt remains pinned while the owner has outstanding consequences");
        assertThrows(IllegalArgumentException.class, () -> FrontierV3ConfirmedNativeEvent.confirm(ledger, canonical, operation.ticket()));
        assertEquals(command, ledger.ownerCommand(operation.ticket()).orElseThrow(), "an unrelated producer cannot discard the retained aftermath");
        assertThrows(IllegalStateException.class, () -> ledger.retire(operation.ticket()));
        var recovered = FrontierV3OperationLedger.load(ledger.save(new net.minecraft.nbt.CompoundTag(), null), null);
        assertEquals(command, recovered.ownerCommand(operation.ticket()).orElseThrow());
        pins.clear();
        FrontierV3OperationConfirmation.submitRecovery(recovered, canonical, operation.ticket(), consequence);
        assertEquals(Set.of(command.id()), pins); assertFalse(recovered.require(operation.ticket()).ownerClosed());
        assertEquals(1, calls.get(), "recovery must not reapply the already accepted parent consequence");
        assertTrue(FrontierV3OperationConfirmation.completeOwner(recovered, canonical, operation.ticket()));
        assertTrue(recovered.require(operation.ticket()).ownerClosed()); assertTrue(pins.isEmpty());
        var invalid = ledger.save(new net.minecraft.nbt.CompoundTag(), null); invalid.putInt("format", 3);
        assertThrows(IllegalArgumentException.class, () -> FrontierV3OperationLedger.load(invalid, null));
    }

    @Test void preEffectConsequenceSurvivesRestartButCannotConfirmWithoutNativeProof() {
        var ledger = FrontierV3OperationLedger.inMemory();
        var participant = new FrontierV3OperationReceipt.Participant(FrontierV3OperationReceipt.Medium.ENTITIES, UUID.randomUUID().toString(), 1);
        var consequence = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyPresent(
                new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId(new SubjectId("resident:intent"), 1),
                new BodyPosition(1, 65, 1), FixedScalar.whole(20), new BodyPosition(1, 65, 1), FixedScalar.whole(20), Optional.empty(), Optional.empty());
        var operation = ledger.prepare(new FrontierV3OperationReceipt.Declaration(FrontierV3OperationReceipt.Protocol.BODY_FATALITY,
                new SubjectId("resident:intent"), "fatality", FrontierV3OperationConfirmation.fingerprint(consequence), Set.of(participant)));
        var command = new FrontierV3OperationLedger.OwnerCommand(new CommandId("physical-operation:" + operation.ticket()), consequence);
        ledger.retainOwnerIntent(operation.ticket(), command);
        var recovered = FrontierV3OperationLedger.load(ledger.save(new net.minecraft.nbt.CompoundTag(), null), null);
        assertEquals(command, recovered.ownerCommand(operation.ticket()).orElseThrow());
        assertTrue(recovered.beginAttempt(operation.ticket()), "the whole point resumes its exact unused intent");
        assertFalse(recovered.beginAttempt(operation.ticket()), "the same intent cannot acquire a second native attempt");
        var calls = new AtomicInteger();
        var canonical = new FrontierV3OperationConfirmation.ReceiptBoundary() {
            public void pin(CommandId id) { }
            public void release(CommandId id) { }
            public boolean accepted(CommandId id) { return false; }
            public CommandResult submit(CommandId id, SubjectId owner, FrontierPayload payload) {
                assertEquals(consequence, payload); calls.incrementAndGet();
                return new CommandResult.Accepted(id, new TransactionId("test:intent"), new Revision(1));
            }
        };
        assertFalse(FrontierV3OperationConfirmation.submit(recovered, canonical, operation.ticket(), consequence));
        assertEquals(0, calls.get());
        recovered.applied(operation.nativeReceipt(participant));
        recovered.finishAttempt(operation.ticket());
        assertTrue(FrontierV3OperationConfirmation.submit(recovered, canonical, operation.ticket(), consequence));
        assertEquals(1, calls.get());
        assertTrue(recovered.require(operation.ticket()).ownerClosed());
        var wrong = ledger.prepare(new FrontierV3OperationReceipt.Declaration(FrontierV3OperationReceipt.Protocol.BODY_FATALITY,
                new SubjectId("resident:intent"), "other", "different", Set.of(participant)));
        assertThrows(IllegalArgumentException.class, () -> ledger.retainOwnerIntent(wrong.ticket(), command));
    }

    @Test void sealedCancellationAndItsTypedConsequenceRecoverWithoutInventingNativeApplication() {
        var ledger = FrontierV3OperationLedger.inMemory();
        var participant = new FrontierV3OperationReceipt.Participant(FrontierV3OperationReceipt.Medium.ENTITIES, UUID.randomUUID().toString(), 1);
        var operation = ledger.prepare(new FrontierV3OperationReceipt.Declaration(FrontierV3OperationReceipt.Protocol.BODY_ADMISSION,
                new SubjectId("resident:cancelled"), "take", "exact", Set.of(participant)));
        var recoveredBefore = FrontierV3OperationLedger.load(ledger.save(new net.minecraft.nbt.CompoundTag(), null), null);
        assertTrue(recoveredBefore.sealUnattemptedCancellation(operation.ticket()), "a whole point retains the exact unused attempt");
        assertTrue(ledger.sealUnattemptedCancellation(operation.ticket()));
        var sealed = ledger.require(operation.ticket()); assertTrue(sealed.cancelled()); assertTrue(sealed.applied().isEmpty());
        assertThrows(IllegalStateException.class, () -> ledger.applied(operation.nativeReceipt(participant)));
        var consequence = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyReleased(
                new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId(new SubjectId("resident:cancelled"), 1));
        var command = new FrontierV3OperationLedger.OwnerCommand(new CommandId("test:cancelled-native"), consequence);
        ledger.bindOwnerCommand(operation.ticket(), command);
        var recovered = FrontierV3OperationLedger.load(ledger.save(new net.minecraft.nbt.CompoundTag(), null), null);
        assertEquals(consequence, recovered.ownerCommand(operation.ticket()).orElseThrow().consequence());
        assertTrue(recovered.sealUnattemptedCancellation(operation.ticket()), "a persisted cancellation is positive evidence across restart");
        var calls = new AtomicInteger();
        var canonical = new FrontierV3OperationConfirmation.ReceiptBoundary() {
            public void pin(CommandId id) { }
            public void release(CommandId id) { }
            public boolean accepted(CommandId id) { return false; }
            public CommandResult submit(CommandId id, SubjectId owner, FrontierPayload payload) {
                assertEquals(consequence, payload); calls.incrementAndGet();
                return new CommandResult.Accepted(id, new TransactionId("test:cancelled"), new Revision(1));
            }
        };
        assertTrue(FrontierV3OperationConfirmation.submit(recovered, canonical, operation.ticket(), consequence));
        assertEquals(1, calls.get()); assertTrue(recovered.require(operation.ticket()).ownerClosed());
    }

    @Test void ownerRecoveryCanReplaceOnlyAnUnacceptedPinnedConsequence() {
        var ledger = FrontierV3OperationLedger.inMemory();
        var participant = new FrontierV3OperationReceipt.Participant(FrontierV3OperationReceipt.Medium.CHUNK_BLOCKS, "1", 9);
        var operation = ledger.prepare(new FrontierV3OperationReceipt.Declaration(FrontierV3OperationReceipt.Protocol.CONTAINER_REMOVAL,
                FrontierExecutionSubjects.PHYSICAL_EXECUTOR, "effect", "exact", Set.of(participant)));
        ledger.applied(operation.nativeReceipt(participant));
        var first = new ContainerSurfaceTransition(new SubjectId("container:owner-recovery"), ContainerSurfaceStatus.CONFLICT);
        var recovery = new ContainerSurfaceTransition(new SubjectId("container:owner-recovery"), ContainerSurfaceStatus.RETIRED);
        var pins = new HashSet<CommandId>(); var calls = new AtomicInteger();
        var canonical = new FrontierV3OperationConfirmation.ReceiptBoundary() {
            public void pin(CommandId id) { pins.add(id); }
            public void release(CommandId id) { pins.remove(id); }
            public boolean accepted(CommandId id) { assertTrue(pins.contains(id)); return false; }
            public CommandResult submit(CommandId id, SubjectId owner, FrontierPayload payload) {
                if (calls.incrementAndGet() == 1) return new CommandResult.Rejected(id, new Revision(1),
                        new CommandRejection(RejectionCode.REJECTED_BY_POLICY, "owner needs explicit reconciliation"));
                assertEquals(recovery, payload);
                return new CommandResult.Accepted(id, new TransactionId("test:accepted"), new Revision(2));
            }
        };
        assertEquals(FrontierV3OperationConfirmation.Outcome.REJECTED,
                FrontierV3OperationConfirmation.submitOutcome(ledger, canonical, operation.ticket(), first));
        assertTrue(pins.isEmpty(), "a rejected command has no receipt to retain while awaiting owner recovery");
        assertThrows(IllegalArgumentException.class, () -> FrontierV3OperationConfirmation.submit(ledger, canonical, operation.ticket(), recovery));
        assertTrue(FrontierV3OperationConfirmation.submitRecovery(ledger, canonical, operation.ticket(), recovery));
        assertTrue(ledger.require(operation.ticket()).ownerClosed()); assertTrue(pins.isEmpty()); assertEquals(2, calls.get());
    }
}
