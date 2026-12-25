package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.ExactItemStack;
import io.farfrontier.palemirror.frontier.v3.model.InventoryCustody;
import java.util.*;

/** Retained native destruction of one exact ground carrier; retirement is not a zero-sized stack. */
public final class EquipmentGroundLoss {
    private EquipmentGroundLoss() { }
    public enum Removal { KILLED, DISCARDED }
    public record Prepared(CanonicalOwnerId target,OwnerOperationId operation,long expectedRevision,
            ExactItemStack expectedItem,OwnerOperationId intention,long sourceIncarnation,int chunkX,int chunkZ,long columnIncarnation,
            Removal removal) implements ExactEquipmentChange {
        public Prepared {
            Objects.requireNonNull(target);Objects.requireNonNull(operation);Objects.requireNonNull(expectedItem);Objects.requireNonNull(intention);Objects.requireNonNull(removal);
            if(target.kind()!=CanonicalOwnerId.Kind.EXACT_CUSTODY || !target.subject().equals(expectedItem.id())
                    || !operation.producer().equals(EquipmentPlayerToss.publisher(target)) || operation.kind()!=OwnerOperationId.Kind.EQUIPMENT_LOSS_PREPARE
                    || !intention.producer().equals(operation.producer()) || intention.kind()!=operation.kind() || intention.sequence()>operation.sequence()
                    || expectedRevision<0 || expectedRevision==Long.MAX_VALUE || operation.sequence()!=expectedRevision+1
                    || !(expectedItem.custody() instanceof InventoryCustody.WorldCarrier) || expectedItem.count()!=1
                    || sourceIncarnation<1 || columnIncarnation<1)
                throw new IllegalArgumentException("exact ground loss lacks its current owner, source or native column");
        }
        public UUID carrier(){return ((InventoryCustody.WorldCarrier)expectedItem.custody()).carrierId();}
        public boolean matches(ExactEquipmentState state) {
            return target.equals(state.owner()) && expectedRevision==state.revision() && state.currentItem().filter(expectedItem::equals).isPresent()
                    && state.reservation().isEmpty() && state.transfer().isEmpty() && !state.combatPending()
                    && state.death().pending().isEmpty() && state.groundPickup().pending().isEmpty()
                    && state.playerToss().pending().isEmpty() && state.groundLoss().pending().isEmpty() && state.containerMove().pending().isEmpty()
                    && state.groundLoss().continuation().map(this::continues).orElseGet(()->intention.equals(operation));
        }
        // A new column binding continues the same removal, never chooses another item or reason.
        public boolean continues(Prepared previous) {
            return intention.equals(previous.intention()) && target.equals(previous.target()) && expectedItem.equals(previous.expectedItem())
                    && sourceIncarnation==previous.sourceIncarnation() && removal==previous.removal();
        }
    }
    public record Observed(Prepared request,OwnerOperationId operation,ExactEquipmentChange.Outcome outcome,
            UUID nativeTicket,String nativeFingerprint) implements ExactEquipmentChange {
        public Observed {
            Objects.requireNonNull(request);Objects.requireNonNull(operation);Objects.requireNonNull(outcome);
            Objects.requireNonNull(nativeTicket);Objects.requireNonNull(nativeFingerprint);
            if(!operation.producer().equals(EquipmentPlayerToss.publisher(request.target())) || operation.kind()!=OwnerOperationId.Kind.EQUIPMENT_LOSS_OUTCOME
                    || !nativeFingerprint.matches("[a-f0-9]{64}"))throw new IllegalArgumentException("foreign exact loss observation");
        }
        @Override public CanonicalOwnerId target(){return request.target();}
    }
    public record Closed(EquipmentGroundLoss.Observed observed,OwnerOperationId operation) implements ExactEquipmentChange {
        public Closed {
            Objects.requireNonNull(observed);Objects.requireNonNull(operation);
            if(observed.outcome()==ExactEquipmentChange.Outcome.AMBIGUOUS || !operation.producer().equals(observed.operation().producer())
                    || operation.kind()!=OwnerOperationId.Kind.EQUIPMENT_LOSS_CLOSED || operation.sequence()!=observed.operation().sequence())
                throw new IllegalArgumentException("unresolved or foreign exact loss closure");
        }
        @Override public CanonicalOwnerId target(){return observed.target();}
    }
    public record Pending(Prepared request,Optional<Observed> observed) {
        public Pending {
            Objects.requireNonNull(request);Objects.requireNonNull(observed);
            if(observed.filter(value->!value.request().equals(request)).isPresent())throw new IllegalArgumentException("foreign exact loss outcome");
        }
        public boolean accepts(Observed next) {
            return next.request().equals(request) && (observed.isEmpty() || observed.equals(Optional.of(next))
                    || observed.filter(previous->previous.outcome()==ExactEquipmentChange.Outcome.AMBIGUOUS
                        && previous.operation().equals(next.operation()) && previous.nativeTicket().equals(next.nativeTicket())
                        && previous.nativeFingerprint().equals(next.nativeFingerprint())).isPresent());
        }
    }
    public record State(Optional<Pending> pending,Optional<Closed> lastClosed) {
        public State {Objects.requireNonNull(pending);Objects.requireNonNull(lastClosed);
            if(pending.isPresent() && lastClosed.filter(value->value.observed().outcome()==ExactEquipmentChange.Outcome.UNUSED).isPresent()
                    && !pending.orElseThrow().request().continues(lastClosed.orElseThrow().observed().request()))
                throw new IllegalArgumentException("exact removal replaced its retained intention");
        }
        public static State empty(){return new State(Optional.empty(),Optional.empty());}
        /** UNUSED closes one physical binding, not the retained semantic destruction. */
        public Optional<Prepared> continuation() {
            return pending.isEmpty()?lastClosed.filter(value->value.observed().outcome()==ExactEquipmentChange.Outcome.UNUSED)
                    .map(value->value.observed().request()):Optional.empty();
        }
        public boolean active(){return pending.isPresent() || continuation().isPresent();}
        public boolean retired() {
            return pending.flatMap(Pending::observed).filter(value->value.outcome()==ExactEquipmentChange.Outcome.APPLIED).isPresent()
                    || lastClosed.filter(value->value.observed().outcome()==ExactEquipmentChange.Outcome.APPLIED).isPresent();
        }
        public boolean accepted(ExactEquipmentChange change) {
            if(change instanceof Prepared request)return pending.map(Pending::request).filter(request::equals).isPresent()
                    || lastClosed.map(value->value.observed().request()).filter(request::equals).isPresent();
            if(change instanceof Observed observed)return pending.flatMap(Pending::observed).filter(observed::equals).isPresent()
                    || lastClosed.map(Closed::observed).filter(observed::equals).isPresent();
            return change instanceof Closed closed && lastClosed.equals(Optional.of(closed));
        }
    }
    static void validate(CanonicalOwnerId owner,ExactItemStack image,long revision,Optional<ExactEquipmentChange.Reserve> reservation,
            Optional<ExactEquipmentState.PendingTransfer> transfer,MeleeEquipmentUse.State melee,RangedEquipmentUse.State ranged,
            EquipmentDeath.State death,EquipmentGroundPickup.State pickup,EquipmentPlayerToss.State toss,State state) {
        state.pending().ifPresent(pending->{
            var request=pending.request();
            if(!request.target().equals(owner) || request.expectedRevision()>=revision || !request.expectedItem().equals(image)
                    || reservation.isPresent() || transfer.isPresent() || melee.pending().isPresent() || ranged.pending().isPresent()
                    || death.pending().isPresent() || pickup.pending().isPresent() || toss.pending().isPresent())
                throw new IllegalArgumentException("exact loss lost its exclusive source image");
        });
        if(state.continuation().isPresent() && (!state.continuation().orElseThrow().expectedItem().equals(image)
                || reservation.isPresent() || transfer.isPresent() || melee.pending().isPresent() || ranged.pending().isPresent()
                || death.pending().isPresent() || pickup.pending().isPresent() || toss.pending().isPresent()))
            throw new IllegalArgumentException("exact removal continuation lost its exclusive source");
        state.lastClosed().ifPresent(closed->{
            if(!closed.target().equals(owner) || closed.observed().request().expectedRevision()>=revision
                    || closed.observed().outcome()==ExactEquipmentChange.Outcome.APPLIED
                        && (!closed.observed().request().expectedItem().equals(image) || state.pending().isPresent()
                            || reservation.isPresent() || transfer.isPresent() || melee.pending().isPresent() || ranged.pending().isPresent()
                            || death.pending().isPresent() || pickup.pending().isPresent() || toss.pending().isPresent()))
                throw new IllegalArgumentException("foreign, future or resurrected exact loss receipt");
        });
    }
    public static ExactEquipmentState apply(ExactEquipmentState state,ExactEquipmentChange change) {
        if(state.groundLoss().accepted(change))return state;
        if(!change.target().equals(state.owner()) || state.revision()==Long.MAX_VALUE)throw new IllegalArgumentException("foreign exact loss owner");
        State next;
        if(change instanceof Prepared request) {
            if(!request.matches(state))throw new IllegalArgumentException("stale, retired or busy exact loss source");
            next=new State(Optional.of(new Pending(request,Optional.empty())),state.groundLoss().lastClosed());
        }else if(change instanceof Observed observed) {
            var pending=state.groundLoss().pending().orElseThrow(()->new IllegalArgumentException("exact loss lacks its intention"));
            if(!pending.accepts(observed))throw new IllegalArgumentException("exact loss replaced its native outcome");
            next=new State(Optional.of(new Pending(pending.request(),Optional.of(observed))),state.groundLoss().lastClosed());
        }else if(change instanceof Closed closed) {
            if(state.groundLoss().pending().flatMap(Pending::observed).filter(closed.observed()::equals).isEmpty())
                throw new IllegalArgumentException("exact loss closed without its resolved outcome");
            next=new State(Optional.empty(),Optional.of(closed));
        }else throw new IllegalArgumentException("not an exact ground loss transition");
        return new ExactEquipmentState(state.owner(),state.lastItem(),Math.incrementExact(state.revision()),state.permittedUses(),state.acceptedSequences(),
                state.reservation(),Optional.of(change),state.transfer(),state.lastSettled(),state.meleeUse(),state.death(),state.rangedUse(),state.groundPickup(),state.playerToss(),next,state.containerMove(),state.actorDrop(),
                        state.coldUse(), state.lastWork());
    }
}
