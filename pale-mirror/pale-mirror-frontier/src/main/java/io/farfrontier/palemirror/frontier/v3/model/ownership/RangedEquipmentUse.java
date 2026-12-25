package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.RangedShot;
import java.util.*;

/** The exact weapon participant of a shot. Its ammunition participant retains
 * the same native receipt; neither participant alone authorizes an emission.
 */
public final class RangedEquipmentUse {
    private RangedEquipmentUse() { }
    public record Prepared(CanonicalOwnerId target, OwnerOperationId operation, OwnerOperationId reservation,
            long expectedRevision, ExactItemStack expectedItem, RangedShot shot,
            ResourceStockChange.Consume ammunition, long attackerIncarnation) implements ExactEquipmentChange {
        public Prepared {
            Objects.requireNonNull(target); Objects.requireNonNull(operation); Objects.requireNonNull(reservation);
            Objects.requireNonNull(expectedItem); Objects.requireNonNull(shot); Objects.requireNonNull(ammunition);
            if (target.kind() != CanonicalOwnerId.Kind.EXACT_CUSTODY || !target.subject().equals(expectedItem.id())
                    || operation.kind() != OwnerOperationId.Kind.RANGED_EQUIPMENT_USE
                    || operation.producer().kind() != CanonicalOwnerId.Kind.COMBAT
                    || !operation.producer().world().equals(target.world()) || !operation.producer().subject().equals(shot.owner())
                    || operation.sequence() != shot.attemptOrdinal() || !operation.producer().equals(ammunition.operation().producer())
                    || operation.sequence() != ammunition.operation().sequence() || !target.world().equals(ammunition.target().world())
                    || !ammunition.target().subject().equals(expectedItem.economicOwnerId())
                    || !ammunition.actuation().equals(shot.attacker()) || !ammunition.binding().equals(shot.binding())
                    || !ammunition.lots().equals(Map.of(shot.ammunitionLot(), 1))
                    || reservation.kind() != OwnerOperationId.Kind.EQUIPMENT_RESERVE
                    || !reservation.producer().equals(ammunition.access().activity().request().operation().producer())
                    || !reservation.producer().world().equals(target.world())
                    || !reservation.producer().subject().equals(expectedItem.economicOwnerId())
                    || expectedRevision < 0 || attackerIncarnation < 1 || expectedItem.count() != 1
                    || !expectedItem.id().equals(shot.weapon()) || !expectedItem.itemKind().equals("minecraft:crossbow")
                    || !expectedItem.condition().equals(shot.before())
                    || !expectedItem.custody().equals(new InventoryCustody.Actor(shot.attacker().body().actorId())))
                throw new IllegalArgumentException("ranged weapon use lost its exact loan, shot or ammunition participant");
        }
        public ItemCondition conditionAfter(ResourceStockChange.Outcome outcome) {
            return outcome == ResourceStockChange.Outcome.APPLIED ? expectedItem.condition().wear(1) : expectedItem.condition();
        }
    }
    public record Observed(Prepared request, OwnerOperationId operation, ResourceStockChange.Observed ammunition,
            long atTick) implements ExactEquipmentChange {
        public Observed {
            Objects.requireNonNull(request); Objects.requireNonNull(operation); Objects.requireNonNull(ammunition);
            if (operation.kind() != OwnerOperationId.Kind.RANGED_EQUIPMENT_OUTCOME
                    || !operation.producer().equals(ammunition.operation().producer())
                    || operation.sequence() != ammunition.operation().sequence()
                    || !ammunition.request().equals(request.ammunition()) || atTick < request.shot().preparedAt()
                    || ammunition.outcome() == ResourceStockChange.Outcome.APPLIED
                        && (!ammunition.source().equals(request.ammunition().remaining()) || !ammunition.destination().isEmpty()))
                throw new IllegalArgumentException("ranged weapon observation changed its exact ammunition effect");
        }
        @Override public CanonicalOwnerId target() { return request.target(); }
    }
    public record Closed(RangedEquipmentUse.Observed observed, OwnerOperationId operation) implements ExactEquipmentChange {
        public Closed {
            Objects.requireNonNull(observed); Objects.requireNonNull(operation);
            if (observed.ammunition().outcome() == ResourceStockChange.Outcome.AMBIGUOUS
                    || operation.kind() != OwnerOperationId.Kind.RANGED_EQUIPMENT_CLOSED
                    || !operation.producer().equals(observed.operation().producer())
                    || operation.sequence() != observed.operation().sequence())
                throw new IllegalArgumentException("ranged weapon closure lacks its resolved shared native receipt");
        }
        @Override public CanonicalOwnerId target() { return observed.target(); }
    }
    public record Pending(Prepared request, Optional<Observed> observed) {
        public Pending {
            Objects.requireNonNull(request); Objects.requireNonNull(observed);
            if (observed.filter(value -> !value.request().equals(request)).isPresent())
                throw new IllegalArgumentException("foreign ranged weapon result");
        }
        public boolean accepts(Observed value) {
            return value.request().equals(request) && (observed.isEmpty() || observed.equals(Optional.of(value))
                    || observed.filter(previous -> previous.ammunition().outcome() == ResourceStockChange.Outcome.AMBIGUOUS
                        && previous.operation().equals(value.operation())
                        && previous.ammunition().nativeTicket().equals(value.ammunition().nativeTicket())
                        && previous.ammunition().nativeFingerprint().equals(value.ammunition().nativeFingerprint())
                        && value.atTick() >= previous.atTick()).isPresent());
        }
        public boolean resolved() { return observed.filter(value -> value.ammunition().outcome() != ResourceStockChange.Outcome.AMBIGUOUS).isPresent(); }
        public ExactItemStack currentItem() {
            return observed.filter(value -> value.ammunition().outcome() == ResourceStockChange.Outcome.APPLIED)
                    .map(value -> request.expectedItem().withCondition(request.conditionAfter(value.ammunition().outcome())))
                    .orElse(request.expectedItem());
        }
    }
    public record State(Optional<Pending> pending, Optional<Closed> lastClosed) {
        public State { Objects.requireNonNull(pending); Objects.requireNonNull(lastClosed);
            if (pending.filter(value -> !fresh(lastClosed, value.request())).isPresent())
                throw new IllegalArgumentException("ranged use reuses a completed combat operation");
        }
        public static State empty() { return new State(Optional.empty(), Optional.empty()); }
        public boolean fresh(Prepared request) { return fresh(lastClosed, request); }
        private static boolean fresh(Optional<Closed> previous, Prepared request) {
            return previous.filter(value -> value.observed().request().operation().producer().equals(request.operation().producer()))
                    .map(value -> request.operation().sequence() > value.observed().request().operation().sequence()).orElse(true);
        }
        public boolean accepted(ExactEquipmentChange change) {
            if (change instanceof Prepared request) return pending.filter(value -> value.request().equals(request)).isPresent()
                    || lastClosed.filter(value -> value.observed().request().equals(request)).isPresent();
            if (change instanceof Observed value) return pending.flatMap(Pending::observed).filter(value::equals).isPresent()
                    || lastClosed.filter(closed -> closed.observed().equals(value)).isPresent();
            return change instanceof Closed closed && lastClosed.equals(Optional.of(closed));
        }
    }
    public static boolean borrowerMatches(ExactEquipmentChange.Reserve loan, Prepared request) {
        var activity = loan.activity(); var execution = request.shot().attacker().execution();
        return request.reservation().equals(loan.operation())
                && activity.operation().producer().equals(request.ammunition().access().activity().controller())
                && activity.target().subject().equals(execution.actorId()) && activity.activity().kind() == execution.activityKind()
                && activity.activity().owner().equals(execution.activityOwnerId());
    }
    static void validate(CanonicalOwnerId owner, ExactItemStack item, long revision,
            Optional<ExactEquipmentChange.Reserve> reservation, Optional<ExactEquipmentState.PendingTransfer> transfer,
            MeleeEquipmentUse.State melee, EquipmentDeath.State death, State ranged) {
        ranged.pending().ifPresent(value -> {
            if (transfer.isPresent() || melee.pending().isPresent() || death.pending().isPresent()
                    || !value.request().target().equals(owner) || value.request().expectedRevision() >= revision
                    || !value.currentItem().equals(item)
                    || reservation.filter(loan -> borrowerMatches(loan, value.request())).isEmpty())
                throw new IllegalArgumentException("pending ranged use lost its exclusive item or loan");
        });
        ranged.lastClosed().ifPresent(value -> {
            if (!value.target().equals(owner) || value.observed().request().expectedRevision() >= revision)
                throw new IllegalArgumentException("foreign or future ranged weapon receipt");
        });
    }
    public static ExactEquipmentState apply(ExactEquipmentState state, ExactEquipmentChange change) {
        var uses = state.rangedUse();
        if (uses.accepted(change)) return state;
        if (!change.target().equals(state.owner()) || state.revision() == Long.MAX_VALUE)
            throw new IllegalArgumentException("foreign or exhausted ranged weapon owner");
        State next;
        if (change instanceof Prepared request) {
            if (state.death().pending().isPresent() || state.transfer().isPresent() || state.combatPending() || !uses.fresh(request)
                    || request.expectedRevision() != state.revision() || !request.expectedItem().equals(state.item())
                    || state.reservation().filter(loan -> borrowerMatches(loan, request)).isEmpty())
                throw new IllegalArgumentException("ranged weapon has a stale borrower, preimage or outstanding effect");
            next = new State(Optional.of(new Pending(request, Optional.empty())), uses.lastClosed());
        } else if (change instanceof Observed observed) {
            var pending = uses.pending().orElseThrow(() -> new IllegalArgumentException("ranged outcome without retained preparation"));
            if (!pending.accepts(observed)) throw new IllegalArgumentException("ranged result changed its request or shared native receipt");
            next = new State(Optional.of(new Pending(pending.request(), Optional.of(observed))), uses.lastClosed());
        } else if (change instanceof Closed closed) {
            var pending = uses.pending().orElseThrow(() -> new IllegalArgumentException("ranged closure without retained preparation"));
            if (!pending.resolved() || !pending.observed().equals(Optional.of(closed.observed())))
                throw new IllegalArgumentException("ranged closure differs from the retained native result");
            next = new State(Optional.empty(), Optional.of(closed));
        } else throw new IllegalArgumentException("not a ranged weapon operation");
        return new ExactEquipmentState(state.owner(), next.pending().map(Pending::currentItem).orElse(state.item()),
                Math.incrementExact(state.revision()), state.permittedUses(), state.acceptedSequences(), state.reservation(),
                Optional.of(change), state.transfer(), state.lastSettled(), state.meleeUse(), state.death(), next, state.groundPickup(), state.playerToss(), state.groundLoss(),state.containerMove(),state.actorDrop(), state.coldUse(),
                        state.lastWork());
    }
}
