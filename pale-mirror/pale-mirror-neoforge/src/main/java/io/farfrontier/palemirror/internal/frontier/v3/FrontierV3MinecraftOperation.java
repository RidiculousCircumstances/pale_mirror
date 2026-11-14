package io.farfrontier.palemirror.internal.frontier.v3;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import java.util.*;
import java.util.function.BooleanSupplier;
import static io.farfrontier.palemirror.internal.frontier.v3.FrontierV3OperationDiagnostics.Reason.*;

/** Common application boundary. Owners provide an already-admitted intent and physical
 * ports; this class cannot inspect a meal, harvest, recipe, job or cargo phase. */
final class FrontierV3MinecraftOperation {
    record Participant(FrontierV3OperationReceipt.Participant identity, CompoundTag persistent, Runnable dirty) {
        Participant { Objects.requireNonNull(identity); Objects.requireNonNull(persistent); Objects.requireNonNull(dirty); }
    }
    enum Status { APPLIED, OBSERVED, NOT_APPLIED, SOURCE_CHANGED, AMBIGUOUS, WAITING_PREPARATION }
    record Result(Status status, Optional<UUID> operation) {
        Result {
            Objects.requireNonNull(status); Objects.requireNonNull(operation);
            if ((status == Status.WAITING_PREPARATION) != operation.isEmpty())
                throw new IllegalArgumentException("physical result has an invalid operation identity");
        }
        Result(Status status, UUID ticket) { this(status, Optional.of(ticket)); }
        UUID ticket() { return operation.orElseThrow(); }
        static Result waiting() { return new Result(Status.WAITING_PREPARATION, Optional.empty()); }
        static Result preparing() { return new Result(Status.WAITING_PREPARATION, Optional.empty()); }
        boolean pending() { return status == Status.WAITING_PREPARATION; }
        boolean complete() { return status == Status.APPLIED || status == Status.OBSERVED; }
    }
    record Request(FrontierV3OperationReceipt.Declaration declaration, List<Participant> participants,
            BooleanSupplier before, FrontierV3NativeEffect effect, BooleanSupplier after) {
        Request {
            Objects.requireNonNull(declaration); participants = List.copyOf(participants);
            Objects.requireNonNull(before); Objects.requireNonNull(effect); Objects.requireNonNull(after);
            if (participants.stream().anyMatch(p -> p.identity().medium() == FrontierV3OperationReceipt.Medium.ENTITY_SNAPSHOT
                    || p.identity().medium() == FrontierV3OperationReceipt.Medium.OBSERVED_EVENT))
                throw new IllegalArgumentException("a saved observation is not a mutation port");
            var identities = participants.stream().map(Participant::identity).collect(java.util.stream.Collectors.toSet());
            if (identities.size() != participants.size() || !identities.equals(declaration.participants()))
                throw new IllegalArgumentException("physical ports do not cover the exact operation participants");
        }
    }
    private FrontierV3MinecraftOperation() { }
    /** A producer may cancel its exact durable action only while the live attempt
     * is still unused. Matching a native preimage after recovery is not evidence. */
    static Optional<FrontierV3OperationReceipt> cancelUnattempted(ServerLevel level,
            FrontierV3OperationReceipt.Declaration declaration) {
        if (!level.getServer().isSameThread()) throw new IllegalStateException("native cancellation outside server thread");
        var ledger = FrontierV3OperationLedger.get(level);
        if (!ledger.canPrepare(declaration)) return Optional.empty();
        var retained = ledger.find(declaration).orElse(null);
        if (retained != null && !retained.declaration().equals(declaration)) return Optional.empty();
        var operation = ledger.prepare(declaration);
        return ledger.sealUnattemptedCancellation(operation.ticket()) ? Optional.of(ledger.require(operation.ticket())) : Optional.empty();
    }
    /** A durable owner preparation without an operation entry could never have mutated
     * Minecraft through this sole executor. Existing entries need a positive unused-attempt
     * cancellation; matching preimages never authorize cancellation after an attempt. */
    record UnusedPreparation(Optional<UUID> cancelledTicket) { }
    static Optional<UnusedPreparation> cancelUnusedPreparation(ServerLevel level, FrontierV3OperationReceipt.Protocol protocol,
            io.farfrontier.palemirror.frontier.v3.api.SubjectId owner,
            io.farfrontier.palemirror.frontier.v3.api.FrontierPayload preparation) {
        return cancelUnusedOperation(level, protocol, owner, FrontierV3OperationConfirmation.fingerprint(preparation));
    }
    /** The producer supplies the same complete operation key used at native admission.
     * A joint activity may deliberately key its effect independently of its preparation payload. */
    static Optional<UnusedPreparation> cancelUnusedOperation(ServerLevel level, FrontierV3OperationReceipt.Protocol protocol,
            io.farfrontier.palemirror.frontier.v3.api.SubjectId owner, String operationKey) {
        if (!level.getServer().isSameThread()) throw new IllegalStateException("native cancellation outside server thread");
        var ledger = FrontierV3OperationLedger.get(level);
        var operation = ledger.find(protocol, owner, operationKey);
        if (operation.isEmpty()) return Optional.of(new UnusedPreparation(Optional.empty()));
        var retained = operation.orElseThrow();
        if (retained.cancelled()) return Optional.of(new UnusedPreparation(Optional.of(retained.ticket())));
        return cancelUnattempted(level, retained.declaration())
                .map(cancelled -> new UnusedPreparation(Optional.of(cancelled.ticket())));
    }
    /** Historical APPLIED is not evidence that all independent native files
     * survived a crash. Resolve only the missing participants, without loading
     * chunks, recreating entities, replaying effects or inventing compensation. */
    static boolean recoverOutcome(ServerLevel level, UUID ticket) {
        if (!level.getServer().isSameThread()) throw new IllegalStateException("native recovery outside server thread");
        return FrontierV3OperationLedger.get(level).nativeOutcomeAvailable(ticket);
    }
    /** Observe the retained result, never the present-day participant state. The
     * participant may have unloaded, changed or died after this exact effect. */
    static Optional<Result> observe(ServerLevel level, FrontierV3OperationReceipt.Declaration declaration,
            List<Participant> participants, BooleanSupplier after) {
        if (!level.getServer().isSameThread()) throw new IllegalStateException("native observation outside server thread");
        var retained = FrontierV3OperationLedger.get(level).find(declaration).orElse(null);
        if (retained == null) return Optional.empty();
        var status = !retained.declaration().equals(declaration) ? Status.AMBIGUOUS
                : retained.cancelled() ? Status.NOT_APPLIED
                : retained.applied().equals(declaration.participants()) ? Status.OBSERVED : Status.AMBIGUOUS;
        return Optional.of(FrontierV3OperationDiagnostics.result(level, retained, status));
    }
    static FrontierV3OperationReceipt.Declaration declaration(FrontierV3OperationReceipt.Protocol protocol,
            io.farfrontier.palemirror.frontier.v3.api.SubjectId owner,
            io.farfrontier.palemirror.frontier.v3.api.FrontierPayload prepared, List<Participant> participants) {
        String fingerprint = FrontierV3OperationConfirmation.fingerprint(prepared);
        return new FrontierV3OperationReceipt.Declaration(protocol, owner, fingerprint, fingerprint,
                participants.stream().map(Participant::identity).collect(java.util.stream.Collectors.toSet()));
    }
    /** Already-admitted intent, executed once in this process. A joint checkpoint retains
     * the outcome until its domain accepts it; no independent native-file proof is needed. */
    static Result apply(ServerLevel level, FrontierV3OperationReceipt.Declaration declaration,
            List<Participant> participants, BooleanSupplier before, FrontierV3NativeEffect effect, BooleanSupplier after) {
        if (!level.getServer().isSameThread()) throw new IllegalStateException("native operation outside server thread");
        var request = new Request(declaration,participants,before,effect,after);
        var ledger = FrontierV3OperationLedger.get(level);
        if (!ledger.canPrepare(declaration)) return FrontierV3OperationDiagnostics.waiting(level,declaration,
                FrontierV3OperationDiagnostics.Backpressure.JOURNAL_CAPACITY);
        var operation = ledger.find(declaration).orElse(null);
        if (operation != null && !operation.declaration().equals(declaration))
            return FrontierV3OperationDiagnostics.result(level,operation,Status.AMBIGUOUS,DECLARATION_CHANGED);
        operation = ledger.prepare(declaration);
        if (operation.cancelled()) return FrontierV3OperationDiagnostics.result(level,operation,Status.NOT_APPLIED);
        if (operation.applied().equals(declaration.participants()))
            return FrontierV3OperationDiagnostics.result(level,operation,Status.OBSERVED);
        if (!ledger.unattempted(operation.ticket()))
            return FrontierV3OperationDiagnostics.result(level,operation,Status.AMBIGUOUS,NO_LIVE_ATTEMPT_PERMISSION);
        if (!request.before().getAsBoolean()) {
            ledger.sealUnattemptedCancellation(operation.ticket());
            return FrontierV3OperationDiagnostics.result(level,ledger.require(operation.ticket()),Status.NOT_APPLIED,PRECONDITION_CHANGED);
        }
        var admission = Objects.requireNonNull(effect.preparation().get());
        if (!admission.ready()) return FrontierV3OperationDiagnostics.waiting(level,declaration,
                FrontierV3OperationDiagnostics.Backpressure.EFFECT_PREPARATION,admission.waitingFor().orElseThrow());
        if (!request.before().getAsBoolean()) {
            ledger.sealUnattemptedCancellation(operation.ticket());
            return FrontierV3OperationDiagnostics.result(level,ledger.require(operation.ticket()),Status.NOT_APPLIED,PRECONDITION_CHANGED);
        }
        if (!ledger.beginAttempt(operation.ticket()))
            return FrontierV3OperationDiagnostics.result(level,operation,Status.AMBIGUOUS,NO_LIVE_ATTEMPT_PERMISSION);
        try {
            var outcome = Objects.requireNonNull(effect.mutation().get());
            if (outcome != FrontierV3NativeEffect.Outcome.APPLIED) {
                boolean refused = outcome == FrontierV3NativeEffect.Outcome.REFUSED_WITHOUT_EFFECT && ledger.rejectCurrentAttempt(operation.ticket());
                return FrontierV3OperationDiagnostics.result(level,ledger.require(operation.ticket()),refused ? Status.NOT_APPLIED : Status.AMBIGUOUS,
                        refused ? REFUSED_BEFORE_EFFECT : EFFECT_OUTCOME_UNKNOWN);
            }
            if (!request.after().getAsBoolean())
                return FrontierV3OperationDiagnostics.result(level,operation,Status.AMBIGUOUS,POSTCONDITION_MISMATCH);
            for (var participant : participants) {
                participant.dirty().run(); ledger.applied(operation.nativeReceipt(participant.identity()));
            }
            return FrontierV3OperationDiagnostics.result(level,ledger.require(operation.ticket()),Status.APPLIED);
        } finally { ledger.finishAttempt(operation.ticket()); }
    }
    /** Validate batch separation before executing any effect. Each effect has its
     * own once token; the batch itself is not an atomic Minecraft transaction. */
    static List<Result> applyBatch(ServerLevel level, List<Request> requests) {
        if (requests.isEmpty() || requests.size() > 256) throw new IllegalArgumentException("unbounded native operation batch");
        var seen = new HashSet<FrontierV3OperationReceipt.Participant>();
        for (var request : requests) for (var participant : request.participants())
            if (!seen.add(participant.identity())) throw new IllegalArgumentException("native batch has overlapping effects");
        return requests.stream().map(request -> apply(level, request.declaration(), request.participants(),
                request.before(), request.effect(), request.after())).toList();
    }
    static Result apply(ServerLevel level, Request request) {
        return apply(level, request.declaration(), request.participants(), request.before(), request.effect(), request.after());
    }
}
