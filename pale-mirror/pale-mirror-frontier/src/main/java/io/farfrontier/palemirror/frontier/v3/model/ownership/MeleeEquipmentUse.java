package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import java.util.*;

/** The borrowed weapon's part of one melee effect. It grants neither combat
 * permission nor a native hit; physical execution must recheck their owners.
 */
public final class MeleeEquipmentUse {
    private MeleeEquipmentUse() { }
    public record Prepared(CanonicalOwnerId target, OwnerOperationId operation, OwnerOperationId reservation,
            long expectedRevision, ExactItemStack expectedItem, MeleeStrike strike, long attackerIncarnation) implements ExactEquipmentChange {
        public Prepared {
            Objects.requireNonNull(target); Objects.requireNonNull(operation); Objects.requireNonNull(reservation);
            Objects.requireNonNull(expectedItem); Objects.requireNonNull(strike);
            if (target.kind() != CanonicalOwnerId.Kind.EXACT_CUSTODY || !target.subject().equals(expectedItem.id())
                    || operation.kind() != OwnerOperationId.Kind.MELEE_EQUIPMENT_USE
                    || operation.sequence() != strike.attemptOrdinal() || operation.producer().kind() != CanonicalOwnerId.Kind.COMBAT
                    || !operation.producer().world().equals(target.world()) || !operation.producer().subject().equals(strike.owner())
                    || reservation.kind() != OwnerOperationId.Kind.EQUIPMENT_RESERVE || !reservation.producer().world().equals(target.world())
                    || !reservation.producer().subject().equals(expectedItem.economicOwnerId())
                    || reservation.producer().kind() != CanonicalOwnerId.Kind.SETTLEMENT_SECURITY
                        && reservation.producer().kind() != CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY
                    || expectedRevision < 0 || attackerIncarnation < 1 || !expectedItem.id().equals(strike.weapon()) || expectedItem.count() != 1
                    || !expectedItem.itemKind().equals(strike.profile().itemKind()) || !expectedItem.condition().equals(strike.before())
                    || !expectedItem.custody().equals(new InventoryCustody.Actor(strike.attacker().body().actorId())))
                throw new IllegalArgumentException("melee equipment use lost its exact loan, weapon, combat owner or body");
        }
        public ItemCondition conditionAfter(MeleeOutcome result) {
            return result == MeleeOutcome.HIT && strike.wear() > 0 ? expectedItem.condition().wear(strike.wear()) : expectedItem.condition();
        }
    }
    public record Observed(Prepared request, OwnerOperationId operation, ExactEquipmentChange.Outcome outcome,
            Optional<MeleeOutcome> impact, Optional<ItemCondition> condition, long atTick, UUID nativeTicket, String nativeFingerprint)
            implements ExactEquipmentChange {
        public Observed {
            Objects.requireNonNull(request); Objects.requireNonNull(operation); Objects.requireNonNull(outcome);
            Objects.requireNonNull(impact); Objects.requireNonNull(condition); Objects.requireNonNull(nativeTicket); Objects.requireNonNull(nativeFingerprint);
            var publisher = operation.producer();
            if (operation.kind() != OwnerOperationId.Kind.MELEE_EQUIPMENT_OUTCOME || publisher.kind() != CanonicalOwnerId.Kind.PHYSICAL_EXECUTION
                    || !publisher.world().equals(request.target().world()) || !publisher.subject().equals(request.strike().attacker().body().actorId())
                    || atTick < request.strike().preparedAt() || !nativeFingerprint.matches("[a-f0-9]{64}")
                    || (outcome != ExactEquipmentChange.Outcome.AMBIGUOUS) != impact.isPresent()
                    || impact.filter(value -> (value == MeleeOutcome.CANCELLED) != (outcome == ExactEquipmentChange.Outcome.UNUSED)).isPresent()
                    || impact.filter(value -> !condition.equals(Optional.of(request.conditionAfter(value)))).isPresent())
                throw new IllegalArgumentException("melee equipment observation lost its exact physical outcome or condition");
        }
        @Override public CanonicalOwnerId target() { return request.target(); }
    }
    public record Closed(MeleeEquipmentUse.Observed observed, OwnerOperationId operation) implements ExactEquipmentChange {
        public Closed {
            Objects.requireNonNull(observed); Objects.requireNonNull(operation);
            if (observed.outcome() == ExactEquipmentChange.Outcome.AMBIGUOUS
                    || operation.kind() != OwnerOperationId.Kind.MELEE_EQUIPMENT_CLOSED
                    || !operation.producer().equals(observed.operation().producer()) || operation.sequence() != observed.operation().sequence())
                throw new IllegalArgumentException("melee equipment closure lacks its exact resolved native outcome");
        }
        @Override public CanonicalOwnerId target() { return observed.target(); }
    }
    public record Pending(Prepared request, Optional<Observed> observed) {
        public Pending {
            Objects.requireNonNull(request); Objects.requireNonNull(observed);
            if (observed.filter(value -> !value.request().equals(request)).isPresent()) throw new IllegalArgumentException("foreign melee equipment result");
        }
        public boolean accepts(Observed value) {
            return value.request().equals(request) && (observed.isEmpty() || observed.equals(Optional.of(value))
                    || observed.filter(previous -> previous.outcome() == ExactEquipmentChange.Outcome.AMBIGUOUS
                        && previous.operation().equals(value.operation()) && previous.nativeTicket().equals(value.nativeTicket())
                        && previous.nativeFingerprint().equals(value.nativeFingerprint()) && value.atTick() >= previous.atTick()).isPresent());
        }
        public boolean resolved() { return observed.filter(value -> value.outcome() != ExactEquipmentChange.Outcome.AMBIGUOUS).isPresent(); }
        public ExactItemStack currentItem() {
            return observed.filter(value -> value.outcome() == ExactEquipmentChange.Outcome.APPLIED)
                    .map(value -> request.expectedItem().withCondition(value.condition().orElseThrow())).orElse(request.expectedItem());
        }
    }
    /** One outstanding effect and one terminal retry receipt; never an unbounded use history. */
    public record State(Optional<Pending> pending, Optional<Closed> lastClosed) {
        public State {
            Objects.requireNonNull(pending); Objects.requireNonNull(lastClosed);
            pending.ifPresent(value -> lastClosed.ifPresent(previous -> {
                var prior = previous.observed().request(); var request = value.request();
                if (prior.reservation().equals(request.reservation()) && prior.operation().producer().equals(request.operation().producer())
                        && request.operation().sequence() <= prior.operation().sequence())
                    throw new IllegalArgumentException("pending melee use reuses a completed loan operation");
            }));
        }
        public static State empty() { return new State(Optional.empty(), Optional.empty()); }
        public boolean accepted(ExactEquipmentChange change) {
            if (change instanceof Prepared request) return pending.filter(value -> value.request().equals(request)).isPresent()
                    || lastClosed.filter(value -> value.observed().request().equals(request)).isPresent();
            if (change instanceof Observed observed) return pending.flatMap(Pending::observed).filter(observed::equals).isPresent()
                    || lastClosed.filter(value -> value.observed().equals(observed)).isPresent();
            return change instanceof Closed closed && lastClosed.equals(Optional.of(closed));
        }
        public boolean fresh(Prepared request) {
            return lastClosed.filter(previous -> previous.observed().request().reservation().equals(request.reservation())
                    && previous.observed().request().operation().producer().equals(request.operation().producer()))
                    .map(previous -> request.operation().sequence() > previous.observed().request().operation().sequence()).orElse(true);
        }
    }
    /** The loan delegates use to this activity lineage. The resident authority
     * alone grants its current execution generation, checked again at native effect. */
    public static boolean borrowerMatches(ExactEquipmentChange.Reserve loan, Prepared request) {
        var activity = loan.activity(); var execution = request.strike().attacker().execution();
        return request.reservation().equals(loan.operation()) && activity.target().subject().equals(execution.actorId())
                && activity.activity().kind() == execution.activityKind() && activity.activity().owner().equals(execution.activityOwnerId());
    }
    public static void validate(CanonicalOwnerId owner, ExactItemStack item, long revision,
            Optional<ExactEquipmentChange.Reserve> reservation, Optional<ExactEquipmentState.PendingTransfer> transfer, State uses) {
        uses.pending().ifPresent(pending -> {
            if (transfer.isPresent() || !pending.request().target().equals(owner)
                    || pending.request().expectedRevision() >= revision || !pending.currentItem().equals(item)
                    || reservation.filter(loan -> borrowerMatches(loan, pending.request())).isEmpty())
                throw new IllegalArgumentException("pending melee effect lost its weapon, loan or exclusive custody");
        });
        uses.lastClosed().ifPresent(closed -> {
            if (!closed.target().equals(owner) || closed.observed().request().expectedRevision() >= revision)
                throw new IllegalArgumentException("melee equipment receipt belongs to another item or future revision");
        });
    }
    public static ExactEquipmentState apply(ExactEquipmentState state, ExactEquipmentChange change) {
        var uses = state.meleeUse();
        if (uses.accepted(change)) return state;
        if (!change.target().equals(state.owner()) || state.revision() == Long.MAX_VALUE)
            throw new IllegalArgumentException("foreign or exhausted melee equipment effect");
        State next;
        if (change instanceof Prepared request) {
            if (state.death().pending().isPresent() || state.transfer().isPresent() || state.combatPending() || !uses.fresh(request)
                    || request.expectedRevision() != state.revision() || !request.expectedItem().equals(state.item())
                    || state.reservation().filter(loan -> borrowerMatches(loan, request)).isEmpty())
                throw new IllegalArgumentException("melee equipment use has a stale item, borrower, operation or outstanding effect");
            next = new State(Optional.of(new Pending(request, Optional.empty())), uses.lastClosed());
        } else if (change instanceof Observed observed) {
            var pending = uses.pending().orElseThrow(() -> new IllegalArgumentException("melee outcome without retained intention"));
            if (!pending.accepts(observed)) throw new IllegalArgumentException("melee outcome changed its request, native ticket or resolved result");
            next = new State(Optional.of(new Pending(pending.request(), Optional.of(observed))), uses.lastClosed());
        } else if (change instanceof Closed closed) {
            var pending = uses.pending().orElseThrow(() -> new IllegalArgumentException("melee closure without retained intention"));
            if (!pending.resolved() || !pending.observed().equals(Optional.of(closed.observed())))
                throw new IllegalArgumentException("melee closure differs from its resolved native result");
            next = new State(Optional.empty(), Optional.of(closed));
        } else throw new IllegalArgumentException("not a melee equipment operation");
        var item = next.pending().map(Pending::currentItem).orElse(state.item());
        return new ExactEquipmentState(state.owner(), item, Math.incrementExact(state.revision()), state.permittedUses(), state.acceptedSequences(),
                state.reservation(), Optional.of(change), state.transfer(), state.lastSettled(), next, state.death(), state.rangedUse(), state.groundPickup(), state.playerToss(), state.groundLoss(),state.containerMove(),state.actorDrop(),
                state.coldUse(), state.lastWork());
    }
}
