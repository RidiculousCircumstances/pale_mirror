package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.seating.SeatUse;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/** One live invocation after this producer's positively acknowledged preparation.
 * A recovered pending reservation is observation evidence, never a new mutation permit. */
final class FrontierV3SeatAttempt {
    private final SeatUse before, prepared;
    private boolean attempted;
    private FrontierV3NativeEffect.Outcome outcome;

    private FrontierV3SeatAttempt(SeatUse before, SeatUse prepared) {
        this.before = before; this.prepared = prepared;
    }

    static Optional<FrontierV3SeatAttempt> accepted(SeatUse before, SeatUse prepared, boolean accepted, Optional<SeatUse> retained) {
        if (!accepted || before.pendingBody().isPresent() || prepared.pendingBody().isEmpty()
                || !before.execution().equals(prepared.execution()) || before.phase() != prepared.phase()
                || prepared.pendingAction().filter(action -> action == SeatUse.Action.RESTORE).isPresent()
                || !retained.equals(Optional.of(prepared))
                || !prepared.equals(before.prepared(prepared.pendingBody().orElseThrow(),
                        prepared.pendingAction().orElseThrow(), SeatUse.ExecutionMode.LOCAL))) return Optional.empty();
        return Optional.of(new FrontierV3SeatAttempt(before, prepared));
    }

    boolean awaitingPublication(SeatUse current) { return before.equals(current); }
    boolean addresses(SeatUse current) { return prepared.equals(current); }
    Optional<FrontierV3NativeEffect.Outcome> outcome() { return Optional.ofNullable(outcome); }

    Optional<FrontierV3NativeEffect.Outcome> invoke(SeatUse current, Supplier<FrontierV3NativeEffect.Outcome> mutation) {
        Objects.requireNonNull(mutation);
        if (!addresses(current) || attempted) return Optional.empty();
        // Consume before calling third-party code, including exceptions and an unknown result.
        attempted = true; outcome = FrontierV3NativeEffect.Outcome.UNKNOWN;
        outcome = Objects.requireNonNull(mutation.get());
        return Optional.of(outcome);
    }
}
