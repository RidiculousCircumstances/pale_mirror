package io.farfrontier.palemirror.internal.frontier.v3;

import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import java.util.*;

/** Transactional outbox inside an explicitly declared physical owner's journal.
 * The owner adds a receipt in the SAME append as its own completed transition.
 * Neither this protocol nor its recovery callback interprets that transition. */
final class FrontierV3LocalOperationReceipts {
    private final Map<UUID, FrontierV3OperationReceipt> receipts;
    FrontierV3LocalOperationReceipts(Map<UUID, FrontierV3OperationReceipt> receipts) {
        validate(receipts); this.receipts = receipts;
    }
    private static void validate(Map<UUID, FrontierV3OperationReceipt> values) {
        if (values.size() > FrontierV3OperationLedger.MAX_NATIVE_RECEIPTS)
            throw new IllegalArgumentException("unbounded local operation confirmations");
        values.forEach((ticket, operation) -> {
            if (!ticket.equals(operation.ticket()) || operation.ownerClosed()
                    || !operation.applied().equals(operation.declaration().participants()))
                throw new IllegalArgumentException("local confirmation has no exact completed operation");
        });
    }
    void add(FrontierV3OperationReceipt operation) {
        validate(Map.of(operation.ticket(), operation));
        var prior = receipts.putIfAbsent(operation.ticket(), operation);
        if (prior != null && !sameOperation(prior, operation))
            throw new IllegalArgumentException("changed local confirmation identity");
    }
    boolean isEmpty() { return receipts.isEmpty(); }
    void complete(ServerLevel level) { complete(FrontierV3OperationLedger.get(level)); }
    /** The local family transition and operation cleanup share one native turn
     * and one full checkpoint. No independent outbox append is needed. */
    void complete(FrontierV3OperationLedger ledger) {
        if (isEmpty()) return;
        close(ledger, receipts.values()); receipts.clear();
    }
    private static void close(FrontierV3OperationLedger ledger, Collection<FrontierV3OperationReceipt> proofs) {
        for (var proof : proofs) {
            var current = ledger.find(proof.ticket()).orElse(null);
            if (current == null) throw new IllegalStateException("local confirmation lost its native continuation");
            if (!sameOperation(current, proof) || ledger.ownerCommand(current.ticket()).isPresent())
                throw new IllegalStateException("local confirmation competes with another operation/owner");
            ledger.closeOwner(current.ticket());
            if (ledger.require(current.ticket()).retirable()) ledger.retire(current.ticket());
        }
    }
    private static boolean sameOperation(FrontierV3OperationReceipt left, FrontierV3OperationReceipt right) {
        return left.ticket().equals(right.ticket()) && left.sequence() == right.sequence()
                && left.declaration().equals(right.declaration());
    }
    ListTag write() {
        var rows = new ListTag();
        receipts.values().stream().sorted(Comparator.comparing(value -> value.ticket().toString()))
                .map(FrontierV3OperationReceiptCodec::write).forEach(rows::add);
        return rows;
    }
    static Map<UUID, FrontierV3OperationReceipt> read(CompoundTag tag, String key) {
        if (!(tag.get(key) instanceof ListTag rows) || !rows.isEmpty() && rows.getElementType() != Tag.TAG_COMPOUND
                || rows.size() > FrontierV3OperationLedger.MAX_NATIVE_RECEIPTS)
            throw new IllegalArgumentException("missing or invalid local operation receipts");
        var values = new LinkedHashMap<UUID, FrontierV3OperationReceipt>();
        for (var row : rows) {
            var value = FrontierV3OperationReceiptCodec.read((CompoundTag) row);
            if (values.putIfAbsent(value.ticket(), value) != null)
                throw new IllegalArgumentException("duplicate local operation receipt");
        }
        validate(values); return values;
    }
}
