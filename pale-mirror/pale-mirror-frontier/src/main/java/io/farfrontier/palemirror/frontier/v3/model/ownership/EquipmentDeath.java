package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import java.util.*;

/** A dead borrower's exact hand is disposed by its item owner, never restored from a corpse image. */
public final class EquipmentDeath {
    private EquipmentDeath() { }
    public record Prepared(CanonicalOwnerId target, OwnerOperationId operation, long expectedRevision,
            ExactItemStack expectedItem, OwnerOperationId reservation, ActorBodyDied death, UUID fatalityTicket,
            long sourceIncarnation, UUID carrier, long carrierIncarnation, BodyPosition position) implements ExactEquipmentChange {
        public Prepared {
            Objects.requireNonNull(target); Objects.requireNonNull(operation); Objects.requireNonNull(expectedItem);
            Objects.requireNonNull(reservation); Objects.requireNonNull(death); Objects.requireNonNull(fatalityTicket);
            Objects.requireNonNull(carrier); Objects.requireNonNull(position);
            if (target.kind() != CanonicalOwnerId.Kind.EXACT_CUSTODY || !target.subject().equals(expectedItem.id())
                    || operation.kind() != OwnerOperationId.Kind.EQUIPMENT_DEATH_PREPARE
                    || operation.producer().kind() != CanonicalOwnerId.Kind.PHYSICAL_EXECUTION
                    || !operation.producer().world().equals(target.world()) || !operation.producer().subject().equals(death.body().actorId())
                    || reservation.kind() != OwnerOperationId.Kind.EQUIPMENT_RESERVE || !reservation.producer().world().equals(target.world())
                    || !reservation.producer().subject().equals(expectedItem.economicOwnerId())
                    || !expectedItem.custody().equals(new InventoryCustody.Actor(death.body().actorId()))
                    || expectedRevision < 0 || sourceIncarnation < 1 || carrierIncarnation < 1
                    || carrier.equals(ActorBodyId.entityId(target.world(), death.body().actorId())) || expectedItem.count() != 1)
                throw new IllegalArgumentException("equipment death lost its declared resource, borrower, fatality or native endpoints");
        }
        public ExactItemStack successor() { return expectedItem.withCustody(new InventoryCustody.WorldCarrier(carrier)); }
        public boolean matches(ExactEquipmentState state) {
            return !state.retired() && !state.groundLoss().active() && state.containerMove().pending().isEmpty() && state.owner().equals(target) && state.item().equals(expectedItem) && state.revision() == expectedRevision
                    && state.transfer().isEmpty() && !state.combatPending() && state.death().pending().isEmpty()
                    && state.reservation().filter(loan -> loan.operation().equals(reservation)
                        && loan.activity().target().subject().equals(death.body().actorId())
                        && death.expectedExecution().filter(execution -> execution.actorId().equals(loan.activity().target().subject())
                            && execution.activityKind() == loan.activity().activity().kind()
                            && execution.activityOwnerId().equals(loan.activity().activity().owner())).isPresent()).isPresent();
        }
    }
    /** Only a positive saved native drop receipt can move canonical custody. */
    public record Observed(Prepared request, OwnerOperationId operation, UUID nativeTicket, String nativeFingerprint) implements ExactEquipmentChange {
        public Observed {
            Objects.requireNonNull(request); Objects.requireNonNull(operation); Objects.requireNonNull(nativeTicket); Objects.requireNonNull(nativeFingerprint);
            if (!operation.producer().equals(request.operation().producer()) || operation.kind() != OwnerOperationId.Kind.EQUIPMENT_DEATH_OUTCOME
                    || !nativeFingerprint.matches("[a-f0-9]{64}")) throw new IllegalArgumentException("equipment death lacks its exact native publisher and receipt");
        }
        @Override public CanonicalOwnerId target() { return request.target(); }
    }
    public record Closed(EquipmentDeath.Observed observed, OwnerOperationId operation) implements ExactEquipmentChange {
        public Closed {
            Objects.requireNonNull(observed); Objects.requireNonNull(operation);
            if (!operation.producer().equals(observed.operation().producer()) || operation.kind() != OwnerOperationId.Kind.EQUIPMENT_DEATH_CLOSED
                    || operation.sequence() != observed.operation().sequence()) throw new IllegalArgumentException("equipment death closure changed its native receipt");
        }
        @Override public CanonicalOwnerId target() { return observed.target(); }
    }
    public record Pending(Prepared request, Optional<Observed> observed) {
        public Pending { Objects.requireNonNull(request); Objects.requireNonNull(observed);
            if (observed.filter(value -> !value.request().equals(request)).isPresent()) throw new IllegalArgumentException("foreign equipment death result"); }
    }
    public record State(Optional<Pending> pending, Optional<Closed> lastClosed) {
        public State { Objects.requireNonNull(pending); Objects.requireNonNull(lastClosed); }
        public static State empty() { return new State(Optional.empty(), Optional.empty()); }
        public boolean accepted(ExactEquipmentChange change) {
            if (change instanceof Prepared request) return pending.filter(value -> value.request().equals(request)).isPresent()
                    || lastClosed.filter(value -> value.observed().request().equals(request)).isPresent();
            if (change instanceof Observed observed) return pending.flatMap(Pending::observed).filter(observed::equals).isPresent()
                    || lastClosed.filter(value -> value.observed().equals(observed)).isPresent();
            return change instanceof Closed closed && lastClosed.equals(Optional.of(closed));
        }
    }
    static void validate(CanonicalOwnerId owner, ExactItemStack item, long revision,
            Optional<ExactEquipmentChange.Reserve> reservation, Optional<ExactEquipmentState.PendingTransfer> transfer,
            MeleeEquipmentUse.State use, State death) {
        death.pending().ifPresent(pending -> {
            var request = pending.request(); var expected = pending.observed().isPresent() ? request.successor() : request.expectedItem();
            if (!request.target().equals(owner) || request.expectedRevision() >= revision || !expected.equals(item)
                    || transfer.isPresent() || use.pending().isPresent()
                    || reservation.filter(loan -> loan.operation().equals(request.reservation())).isEmpty())
                throw new IllegalArgumentException("pending equipment death lost its exact item, loan or exclusive operation");
        });
        death.lastClosed().ifPresent(done -> {
            if (!done.target().equals(owner) || done.observed().request().expectedRevision() >= revision)
                throw new IllegalArgumentException("foreign or future equipment death receipt");
        });
    }
    public static ExactEquipmentState apply(ExactEquipmentState state, ExactEquipmentChange change) {
        if (state.death().accepted(change)) return state;
        if (!change.target().equals(state.owner()) || state.revision() == Long.MAX_VALUE) throw new IllegalArgumentException("foreign equipment death owner");
        State next; var item = state.item(); var loan = state.reservation();
        if (change instanceof Prepared request) {
            if (!request.matches(state) || state.death().lastClosed().filter(previous -> previous.observed().request().reservation().equals(request.reservation())).isPresent())
                throw new IllegalArgumentException("equipment death has a stale, busy or already disposed predecessor");
            next = new State(Optional.of(new Pending(request, Optional.empty())), state.death().lastClosed());
        } else if (change instanceof Observed observed) {
            var pending = state.death().pending().orElseThrow();
            if (!pending.request().equals(observed.request()) || pending.observed().isPresent()) throw new IllegalArgumentException("equipment death changed its request or resolved receipt");
            item = observed.request().successor(); next = new State(Optional.of(new Pending(pending.request(), Optional.of(observed))), state.death().lastClosed());
        } else if (change instanceof Closed closed) {
            if (state.death().pending().flatMap(Pending::observed).filter(closed.observed()::equals).isEmpty())
                throw new IllegalArgumentException("equipment death closed without its exact native outcome");
            loan = Optional.empty(); next = new State(Optional.empty(), Optional.of(closed));
        } else throw new IllegalArgumentException("not an equipment death operation");
        return new ExactEquipmentState(state.owner(), item, Math.incrementExact(state.revision()), state.permittedUses(), state.acceptedSequences(),
                loan, Optional.of(change), state.transfer(), state.lastSettled(), state.meleeUse(), next, state.rangedUse(), state.groundPickup(), state.playerToss(), state.groundLoss(),state.containerMove(),state.actorDrop(),
                        state.coldUse(), state.lastWork());
    }
}
