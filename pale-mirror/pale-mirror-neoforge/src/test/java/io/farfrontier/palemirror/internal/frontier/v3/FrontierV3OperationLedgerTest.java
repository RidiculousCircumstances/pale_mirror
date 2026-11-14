package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3OperationLedgerTest {
    private static final FrontierV3OperationReceipt.Participant BODY = new FrontierV3OperationReceipt.Participant(
            FrontierV3OperationReceipt.Medium.ENTITIES, "d0da2312-c112-4b2e-9a9e-f12dc413a800", 7);
    private static final FrontierV3OperationReceipt.Participant CHEST = new FrontierV3OperationReceipt.Participant(
            FrontierV3OperationReceipt.Medium.TERRAIN, "container:source", 3);
    private static FrontierV3OperationReceipt.Declaration declaration(String name) {
        return new FrontierV3OperationReceipt.Declaration(FrontierV3OperationReceipt.Protocol.MEAL_TAKE,
                new SubjectId("owner:exact"), name, "retained-" + name, Set.of(BODY, CHEST));
    }
    @Test void recoveryProbesAreBoundedFairAndDerivedAfterReload() {
        var ledger = FrontierV3OperationLedger.inMemory();
        var first = ledger.prepare(declaration("blocked"));
        var second = ledger.prepare(declaration("available"));
        assertEquals(List.of(first), ledger.probe(first.declaration().protocol(), 1));
        assertEquals(List.of(second), ledger.probe(first.declaration().protocol(), 1));
        assertTrue(ledger.cancelUnattempted(first.ticket()));
        assertEquals(List.of(second), ledger.probe(first.declaration().protocol(), 1));
        var recovered = FrontierV3OperationLedger.load(ledger.save(new CompoundTag(), null), null);
        assertEquals(List.of(second), recovered.probe(first.declaration().protocol(), 1));
        assertTrue(recovered.probe(FrontierV3OperationReceipt.Protocol.BODY_FATALITY, 1).isEmpty());
    }

    @Test void exactOwnerIndexSurvivesHydrationAndNeverPinsAnotherOwnerOrClosedOperation(){
        var ledger=FrontierV3OperationLedger.inMemory();var declaration=declaration("owner-lifetime");var op=ledger.prepare(declaration);
        assertTrue(ledger.hasOpen(declaration.protocol(),declaration.owner()));
        assertFalse(ledger.hasOpen(FrontierV3OperationReceipt.Protocol.BODY_FATALITY,declaration.owner()));
        assertFalse(ledger.hasOpen(declaration.protocol(),new SubjectId("actor:foreign")));
        var recovered=FrontierV3OperationLedger.load(ledger.save(new CompoundTag(),null),null);
        assertTrue(recovered.hasOpen(declaration.protocol(),declaration.owner()));
        assertTrue(ledger.cancelUnattempted(op.ticket()));
        assertFalse(ledger.hasOpen(declaration.protocol(),declaration.owner()));
        for(var participant:declaration.participants())recovered.applied(op.nativeReceipt(participant));
        recovered.closeOwner(op.ticket());
        assertFalse(recovered.hasOpen(declaration.protocol(),declaration.owner()));
    }

    @Test void participantIncarnationAndIntentCannotBeSubstituted() {
        var ledger = FrontierV3OperationLedger.inMemory(); var operation = ledger.prepare(declaration("take"));
        var other = new FrontierV3OperationReceipt.Participant(BODY.medium(), BODY.identity(), BODY.incarnation() + 1);
        assertThrows(IllegalArgumentException.class, () -> ledger.applied(new FrontierV3OperationReceipt.NativeReceipt(
                operation.ticket(), operation.sequence(), other, operation.declaration().fingerprint())));
        assertThrows(IllegalArgumentException.class, () -> ledger.prepare(new FrontierV3OperationReceipt.Declaration(
                operation.declaration().protocol(), operation.declaration().owner(), "take", "changed", Set.of(BODY, CHEST))));
        assertTrue(ledger.require(operation.ticket()).applied().isEmpty());
    }
    @Test void onlyTheLiveAttemptMaySealPositiveNativeRefusal() {
        var ledger = FrontierV3OperationLedger.inMemory(); var operation = ledger.prepare(declaration("refused"));
        assertFalse(ledger.rejectCurrentAttempt(operation.ticket()));
        assertTrue(ledger.beginAttempt(operation.ticket())); assertTrue(ledger.rejectCurrentAttempt(operation.ticket()));
        ledger.finishAttempt(operation.ticket());
        var recovered = FrontierV3OperationLedger.load(ledger.save(new CompoundTag(), null), null);
        assertTrue(recovered.require(operation.ticket()).cancelled());
        assertThrows(IllegalStateException.class, () -> recovered.retire(operation.ticket()));
        recovered.closeOwner(operation.ticket()); recovered.retire(operation.ticket());
        assertEquals(0, recovered.pendingCount());
        var unknown = recovered.prepare(declaration("unknown"));
        assertTrue(recovered.beginAttempt(unknown.ticket())); recovered.finishAttempt(unknown.ticket());
        assertFalse(recovered.rejectCurrentAttempt(unknown.ticket()));
        assertThrows(IllegalStateException.class, recovered::beforeShutdown);
    }
}
