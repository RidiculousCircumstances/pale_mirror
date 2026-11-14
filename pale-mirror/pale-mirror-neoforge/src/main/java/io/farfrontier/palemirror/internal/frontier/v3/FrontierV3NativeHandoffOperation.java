package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import net.minecraft.server.level.ServerLevel;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Retains a resource owner's witness across common-operation retirement. The source
 * adapter supplies the causal native callback; this bridge has no inventory policy. */
final class FrontierV3NativeHandoffOperation {
    private FrontierV3NativeHandoffOperation() { }
    static void apply(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime, UUID id,
            FungibleResourceHandoffObserved receipt, FrontierV3OperationReceipt.Protocol protocol,
            List<FrontierV3MinecraftOperation.Participant> ports, BooleanSupplier before, BooleanSupplier mutation, BooleanSupplier after) {
        var declaration = new FrontierV3OperationReceipt.Declaration(protocol, FrontierExecutionSubjects.PHYSICAL_EXECUTOR,
                UUID.randomUUID().toString(), FrontierV3OperationConfirmation.fingerprint(receipt),
                ports.stream().map(FrontierV3MinecraftOperation.Participant::identity).collect(java.util.stream.Collectors.toSet()));
        var operations = FrontierV3OperationLedger.get(level);
        if (!operations.canPrepare(declaration)) {
            FrontierV3OperationDiagnostics.waiting(level, declaration, FrontierV3OperationDiagnostics.Backpressure.JOURNAL_CAPACITY); return;
        }
        var operation = operations.prepare(declaration); var journal = FrontierV3ResourceHandoffLedger.get(level);
        journal.prepareNative(id, receipt, operation); journal.setDirty();
        operations.setDirty(); // Admission/pruning must see the acknowledged common prepare, not merely the owner WAL.
        var result = FrontierV3MinecraftOperation.apply(level, declaration, ports, before, FrontierV3NativeEffect.observed(mutation), after);
        if (result.pending()
                || result.status() == FrontierV3MinecraftOperation.Status.NOT_APPLIED) {
            // Only an explicitly unattempted action can be cancelled. Never retire an
            // ambiguous effect merely because its native callback returned no result.
            if (operations.find(operation.ticket()).isPresent() && !operations.cancelUnattempted(operation.ticket()))
                throw new IllegalStateException("unapplied handoff already consumed its native attempt");
            operations.setDirty(); journal.retire(id, receipt); journal.setDirty(); return;
        }
        if (result.complete()) reconcile(level, runtime, id, receipt);
    }
    static boolean reconcile(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime,
            UUID id, FungibleResourceHandoffObserved receipt) {
        var journal = FrontierV3ResourceHandoffLedger.get(level); var linked = journal.handoffOperation(id).orElseThrow();
        var operations = FrontierV3OperationLedger.get(level); var current = operations.find(linked.ticket()).orElse(null);
        if (current == null) throw new IllegalStateException("local owner lost its native continuation");
        {
            if (!current.declaration().equals(linked.declaration())) throw new IllegalStateException("native handoff changed declaration");
            if (!FrontierV3MinecraftOperation.recoverOutcome(level, current.ticket())) return false;
            current = operations.require(current.ticket());
            journal.bindHandoffOperation(id, current); journal.setDirty();
            if (!FrontierV3OperationConfirmation.submit(level, runtime, current.ticket(), receipt)) return false;
        }
        journal.retire(id, receipt); journal.setDirty(); return true;
    }
}
