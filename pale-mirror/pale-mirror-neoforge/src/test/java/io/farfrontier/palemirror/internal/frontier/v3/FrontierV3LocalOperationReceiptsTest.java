package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3LocalOperationReceiptsTest {
    @Test void incompleteOrForeignOwnerProofCannotCloseAnOperation() {
        var ledger = FrontierV3OperationLedger.inMemory();
        var port = new FrontierV3OperationReceipt.Participant(FrontierV3OperationReceipt.Medium.CHUNK_BLOCKS, "1", 1);
        var declaration = new FrontierV3OperationReceipt.Declaration(FrontierV3OperationReceipt.Protocol.FIELD_PROJECTION,
                new SubjectId("field:a"), "a", "a", Set.of(port));
        var operation = ledger.prepare(declaration);
        var receipts = new FrontierV3LocalOperationReceipts(new LinkedHashMap<>());
        assertThrows(IllegalArgumentException.class, () -> receipts.add(operation));
        ledger.applied(operation.nativeReceipt(port));
        var foreign = FrontierV3OperationReceipt.prepare(declaration, operation.sequence());
        var completedForeign = foreign.applied(foreign.nativeReceipt(port));
        receipts.add(completedForeign);
        assertThrows(IllegalStateException.class, () -> receipts.complete(ledger));
        assertFalse(ledger.require(operation.ticket()).ownerClosed());
    }
    @Test void completeFamilyAndCleanupRecoverTogetherWithoutReplayingTheEffect() {
        var ledger = FrontierV3OperationLedger.inMemory();
        var port = new FrontierV3OperationReceipt.Participant(FrontierV3OperationReceipt.Medium.CHUNK_BLOCKS, "1", 1);
        var operation = ledger.prepare(new FrontierV3OperationReceipt.Declaration(FrontierV3OperationReceipt.Protocol.FIELD_PROJECTION,
                new SubjectId("field:a"), "a", "a", Set.of(port)));
        ledger.applied(operation.nativeReceipt(port));
        var receipts = new FrontierV3LocalOperationReceipts(new LinkedHashMap<>());
        receipts.add(ledger.require(operation.ticket()));
        var image = new CompoundTag(); image.put("receipts", receipts.write());
        var recovered = FrontierV3OperationLedger.load(ledger.save(new CompoundTag(), null), null);
        var pending = new FrontierV3LocalOperationReceipts(FrontierV3LocalOperationReceipts.read(image, "receipts"));
        pending.complete(recovered);
        assertTrue(pending.isEmpty()); assertTrue(recovered.find(operation.ticket()).isEmpty());
        pending.complete(recovered); // A second owner callback cannot recreate the native obligation.
        assertEquals(0, recovered.pendingCount());
    }
}
