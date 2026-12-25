package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3OperationCheckpointTest {
    @BeforeAll static void version() { net.minecraft.SharedConstants.tryDetectVersion(); }
    @TempDir Path directory;
    private static final FrontierV3OperationReceipt.Participant BODY = new FrontierV3OperationReceipt.Participant(
            FrontierV3OperationReceipt.Medium.ENTITIES, "d0da2312-c112-4b2e-9a9e-f12dc413a800", 7);
    private static FrontierV3OperationReceipt.Declaration declaration(String name, FrontierV3OperationReceipt.Protocol protocol) {
        return new FrontierV3OperationReceipt.Declaration(protocol, new SubjectId("owner:exact"), name, "exact-" + name, Set.of(BODY));
    }
    private FrontierV3OperationLedger point(FrontierV3OperationLedger ledger, String name) throws Exception {
        ledger.beforeShutdown(); var path = directory.resolve(name + ".dat");
        FrontierV3CheckpointData.writeImage(ledger, null, path);
        return FrontierV3OperationLedger.load(NbtIo.readCompressed(path, NbtAccounter.create(64L * 1024 * 1024)).getCompound("data"), null);
    }
    @Test void effectAwaitingItsOwnerSurvivesJointPointWithoutReplay() throws Exception {
        var ledger = FrontierV3OperationLedger.inMemory();
        var operation = ledger.prepare(declaration("issue", FrontierV3OperationReceipt.Protocol.OWNED_EQUIPMENT_TRANSFER));
        assertTrue(ledger.beginAttempt(operation.ticket())); ledger.applied(operation.nativeReceipt(BODY)); ledger.finishAttempt(operation.ticket());
        assertTrue(ledger.isDirty());
        var recovered = point(ledger, "applied");
        assertTrue(recovered.nativeOutcomeAvailable(operation.ticket())); assertFalse(recovered.beginAttempt(operation.ticket()));
        var unrelated = recovered.prepare(declaration("unrelated", FrontierV3OperationReceipt.Protocol.OWNED_EQUIPMENT_TRANSFER));
        recovered.acknowledgeOwner(UUID.randomUUID());
        assertTrue(recovered.find(operation.ticket()).isPresent()); assertTrue(recovered.find(unrelated.ticket()).isPresent());
        recovered.closeOwner(operation.ticket());
        recovered = point(recovered, "closed-before-forget");
        recovered.acknowledgeOwner(operation.ticket()); recovered.acknowledgeOwner(operation.ticket());
        assertTrue(recovered.find(unrelated.ticket()).isPresent(), "acknowledgement closes only its exact UUID");
        var again = point(recovered, "closed");
        assertTrue(again.find(operation.ticket()).isEmpty());
        assertTrue(again.prepare(declaration("return", FrontierV3OperationReceipt.Protocol.OWNED_EQUIPMENT_TRANSFER)).sequence() > operation.sequence());
    }
    @Test void everyNativeProtocolResumesItsUnusedAttemptOnlyOnce() throws Exception {
        for (var protocol : List.of(FrontierV3OperationReceipt.Protocol.BODY_ADMISSION, FrontierV3OperationReceipt.Protocol.MEAL_TAKE,
                FrontierV3OperationReceipt.Protocol.OWNED_EQUIPMENT_TRANSFER)) {
            var ledger = FrontierV3OperationLedger.inMemory(); var operation = ledger.prepare(declaration("unused", protocol));
            var recovered = point(ledger, protocol.name());
            assertTrue(recovered.beginAttempt(operation.ticket())); assertFalse(recovered.beginAttempt(operation.ticket()));
            recovered.applied(operation.nativeReceipt(BODY)); recovered.finishAttempt(operation.ticket());
            assertFalse(point(recovered, protocol.name() + "-done").beginAttempt(operation.ticket()));
        }
    }
    @Test void lostOrPartialEffectCannotBecomeAnUnusedContinuationAtTheNextPoint() {
        var ledger = FrontierV3OperationLedger.inMemory();
        var operation = ledger.prepare(declaration("unknown", FrontierV3OperationReceipt.Protocol.BODY_ADMISSION));
        assertTrue(ledger.beginAttempt(operation.ticket())); ledger.finishAttempt(operation.ticket());
        assertThrows(IllegalStateException.class, ledger::beforeShutdown);
        var other = new FrontierV3OperationReceipt.Participant(FrontierV3OperationReceipt.Medium.TERRAIN, "2", 8);
        var partial = FrontierV3OperationLedger.inMemory();
        var split = partial.prepare(new FrontierV3OperationReceipt.Declaration(FrontierV3OperationReceipt.Protocol.MEAL_TAKE,
                new SubjectId("owner:split"), "split", "split", Set.of(BODY, other)));
        assertTrue(partial.beginAttempt(split.ticket())); partial.applied(split.nativeReceipt(BODY)); partial.finishAttempt(split.ticket());
        assertThrows(IllegalStateException.class, partial::beforeShutdown);
    }
    @Test void completedStrikeRetainsItsExactImpactAndTimeUntilOwnerAcceptance() throws Exception {
        var ledger = FrontierV3OperationLedger.inMemory();
        var operation = ledger.prepare(declaration("strike", FrontierV3OperationReceipt.Protocol.OWNED_MELEE_ATTACK));
        var impact = new FrontierV3OperationLedger.CheckpointResult(1, 417);
        assertThrows(IllegalArgumentException.class, () -> ledger.retainCheckpointResult(operation.ticket(), impact));
        assertTrue(ledger.beginAttempt(operation.ticket())); ledger.applied(operation.nativeReceipt(BODY)); ledger.finishAttempt(operation.ticket());
        assertThrows(IllegalStateException.class, ledger::beforeShutdown);
        ledger.setDirty(false); ledger.retainCheckpointResult(operation.ticket(), impact); assertTrue(ledger.isDirty());
        var recovered = point(ledger, "strike");
        assertEquals(impact, recovered.checkpointResult(operation.ticket()).orElseThrow());
        assertFalse(recovered.beginAttempt(operation.ticket()));
        assertThrows(IllegalStateException.class, () -> recovered.retainCheckpointResult(operation.ticket(), new FrontierV3OperationLedger.CheckpointResult(0, 418)));
    }
    @Test void pendingFatalityKeepsItsOwnerConsequenceAndContextInTheSamePoint() throws Exception {
        var ledger=FrontierV3OperationLedger.inMemory();
        var id=new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId(new SubjectId("resident:checkpoint"),7);
        var pose=new io.farfrontier.palemirror.frontier.v3.model.BodyPosition(1,64,1);
        var death=new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyDied(id,pose,FixedScalar.whole(20),Optional.of(pose),Optional.empty(),"test:death");
        var participant=new FrontierV3OperationReceipt.Participant(FrontierV3OperationReceipt.Medium.ENTITIES,
                io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId.entityId(new WorldId("frontier:checkpoint-test"),id.actorId()).toString(),7);
        var operation=ledger.prepare(new FrontierV3OperationReceipt.Declaration(FrontierV3OperationReceipt.Protocol.OWNED_BODY_FATALITY,
                id.actorId(),"death-7",FrontierV3OperationConfirmation.fingerprint(death),Set.of(participant)));
        byte[] context={3,17,42};var command=new FrontierV3OperationLedger.OwnerCommand(new CommandId("test:fatality"),death,
                FrontierV3OperationLedger.OwnerCommand.Closure.EXPLICIT_OWNER,context);
        ledger.retainOwnerIntent(operation.ticket(),command);
        assertTrue(ledger.beginAttempt(operation.ticket()));ledger.applied(operation.nativeReceipt(participant));ledger.finishAttempt(operation.ticket());
        var accepted=new java.util.concurrent.atomic.AtomicBoolean();var pins=new HashSet<CommandId>();
        var owner=new FrontierV3OperationConfirmation.ReceiptBoundary() {
            public void pin(CommandId value){pins.add(value);}
            public void release(CommandId value){pins.remove(value);}
            public boolean accepted(CommandId value){return accepted.get() && value.equals(command.id());}
            public CommandResult submit(CommandId value,SubjectId subject,FrontierPayload payload){
                return new CommandResult.Pending(value,new Revision(0),CommandResult.Pending.Reason.DURABILITY);
            }
        };
        assertEquals(FrontierV3OperationConfirmation.Outcome.AWAITING_CANONICAL_COMMIT,
                FrontierV3OperationConfirmation.submitOutcome(ledger,owner,operation.ticket(),death));
        var recovered=point(ledger,"fatality");var retained=recovered.ownerCommand(operation.ticket()).orElseThrow();
        assertEquals(death,retained.consequence());assertArrayEquals(context,retained.context());
        assertFalse(recovered.beginAttempt(operation.ticket()),"native death cannot repeat after a lost owner reply");
        accepted.set(true);
        assertTrue(FrontierV3OperationConfirmation.submitRecovery(recovered,owner,operation.ticket(),death));
        assertTrue(FrontierV3OperationConfirmation.completeOwner(recovered,owner,operation.ticket()));
        assertTrue(pins.isEmpty());assertTrue(recovered.isDirty(),"owner acceptance must be included in the next full image");
        // The resource owner's terminal acknowledgement can arrive after parent closure or another joint restart.
        var awaitingChild=point(recovered,"fatality-awaiting-child");
        assertTrue(awaitingChild.require(operation.ticket()).ownerClosed());
        assertArrayEquals(context,awaitingChild.ownerCommand(operation.ticket()).orElseThrow().context());
        awaitingChild.forgetCheckpoint(operation.ticket());
        assertTrue(awaitingChild.isDirty(),"consumed aftermath is removed in the next full image");
    }
}
