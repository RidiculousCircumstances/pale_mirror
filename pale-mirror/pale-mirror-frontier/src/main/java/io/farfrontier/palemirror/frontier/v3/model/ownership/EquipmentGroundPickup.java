package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.ExactItemStack;
import io.farfrontier.palemirror.frontier.v3.model.InventoryCustody;
import java.util.*;

/** A real player pickup belongs to the exact item owner, independently of a living borrower's activity. */
public final class EquipmentGroundPickup {
    private EquipmentGroundPickup() { }
    public enum Disposition { INVENTORY, CREATIVE_DISCARD }
    public static CanonicalOwnerId publisher(CanonicalOwnerId item) {
        return new CanonicalOwnerId(item.world(),CanonicalOwnerId.Kind.EXACT_PHYSICAL_EXECUTION,item.subject());
    }
    public record Prepared(CanonicalOwnerId target,OwnerOperationId operation,long expectedRevision,
            ExactItemStack expectedItem,long sourceIncarnation,int sourceChunkX,int sourceChunkZ,long sourceColumnIncarnation,UUID player,long playerIncarnation,Disposition disposition) implements ExactEquipmentChange {
        public Prepared {
            Objects.requireNonNull(target);Objects.requireNonNull(operation);Objects.requireNonNull(expectedItem);Objects.requireNonNull(player);Objects.requireNonNull(disposition);
            if(target.kind()!=CanonicalOwnerId.Kind.EXACT_CUSTODY || !target.subject().equals(expectedItem.id())
                    || !operation.producer().equals(publisher(target)) || operation.kind()!=OwnerOperationId.Kind.EQUIPMENT_PICKUP_PREPARE
                    || expectedRevision<0 || expectedRevision==Long.MAX_VALUE || operation.sequence()!=expectedRevision+1
                    || !(expectedItem.custody() instanceof InventoryCustody.WorldCarrier) || expectedItem.count()!=1 || sourceIncarnation<1 || sourceColumnIncarnation<1 || playerIncarnation<1)
                throw new IllegalArgumentException("exact pickup lost its owner, revision, ground source or player");
        }
        public UUID carrier(){return ((InventoryCustody.WorldCarrier)expectedItem.custody()).carrierId();}
        public Optional<ExactItemStack> successor(){return disposition==Disposition.INVENTORY?Optional.of(expectedItem.withCustody(new InventoryCustody.Player(player))):Optional.empty();}
        public boolean matches(ExactEquipmentState state) {
            return !state.retired() && !state.groundLoss().active() && state.containerMove().pending().isEmpty() && target.equals(state.owner()) && expectedRevision==state.revision() && expectedItem.equals(state.item())
                    && state.reservation().isEmpty() && state.transfer().isEmpty() && !state.combatPending()
                    && state.death().pending().isEmpty() && state.groundPickup().pending().isEmpty() && state.playerToss().pending().isEmpty();
        }
    }
    public record Observed(Prepared request,OwnerOperationId operation,ExactEquipmentChange.Outcome outcome,
            UUID nativeTicket,String nativeFingerprint) implements ExactEquipmentChange {
        public Observed {
            Objects.requireNonNull(request);Objects.requireNonNull(operation);Objects.requireNonNull(outcome);
            Objects.requireNonNull(nativeTicket);Objects.requireNonNull(nativeFingerprint);
            if(!operation.producer().equals(publisher(request.target())) || operation.kind()!=OwnerOperationId.Kind.EQUIPMENT_PICKUP_OUTCOME
                    || !nativeFingerprint.matches("[a-f0-9]{64}"))throw new IllegalArgumentException("foreign exact pickup observation");
        }
        @Override public CanonicalOwnerId target(){return request.target();}
    }
    public record Closed(EquipmentGroundPickup.Observed observed,OwnerOperationId operation) implements ExactEquipmentChange {
        public Closed {
            Objects.requireNonNull(observed);Objects.requireNonNull(operation);
            if(observed.outcome()==ExactEquipmentChange.Outcome.AMBIGUOUS || !operation.producer().equals(observed.operation().producer())
                    || operation.kind()!=OwnerOperationId.Kind.EQUIPMENT_PICKUP_CLOSED || operation.sequence()!=observed.operation().sequence())
                throw new IllegalArgumentException("unresolved or foreign exact pickup closure");
        }
        @Override public CanonicalOwnerId target(){return observed.target();}
    }
    public record Pending(Prepared request,Optional<Observed> observed) {
        public Pending {
            Objects.requireNonNull(request);Objects.requireNonNull(observed);
            if(observed.filter(value->!value.request().equals(request)).isPresent())throw new IllegalArgumentException("foreign exact pickup outcome");
        }
        public boolean accepts(Observed next) {
            return next.request().equals(request) && (observed.isEmpty() || observed.equals(Optional.of(next))
                    || observed.filter(previous->previous.outcome()==ExactEquipmentChange.Outcome.AMBIGUOUS
                        && previous.operation().equals(next.operation()) && previous.nativeTicket().equals(next.nativeTicket())
                        && previous.nativeFingerprint().equals(next.nativeFingerprint())).isPresent());
        }
    }
    public record State(Optional<Pending> pending,Optional<Closed> lastClosed) {
        public State {Objects.requireNonNull(pending);Objects.requireNonNull(lastClosed);}
        public static State empty(){return new State(Optional.empty(),Optional.empty());}
        /** Native creative discard is retirement, never a fictitious player-held stack. */
        public boolean retired() {
            return pending.flatMap(Pending::observed).filter(State::retires).isPresent()
                    || lastClosed.map(Closed::observed).filter(State::retires).isPresent();
        }
        private static boolean retires(Observed value) {
            return value.outcome()==ExactEquipmentChange.Outcome.APPLIED && value.request().disposition()==Disposition.CREATIVE_DISCARD;
        }
        public boolean accepted(ExactEquipmentChange change) {
            if(change instanceof Prepared request)return pending.filter(value->value.request().equals(request)).isPresent()
                    || lastClosed.filter(value->value.observed().request().equals(request)).isPresent();
            if(change instanceof Observed observed)return pending.flatMap(Pending::observed).filter(observed::equals).isPresent()
                    || lastClosed.filter(value->value.observed().equals(observed)).isPresent();
            return change instanceof Closed closed && lastClosed.equals(Optional.of(closed));
        }
    }
    public static void validate(CanonicalOwnerId owner,ExactItemStack item,long revision,
            Optional<ExactEquipmentChange.Reserve> reservation,Optional<ExactEquipmentState.PendingTransfer> transfer,
            MeleeEquipmentUse.State melee,RangedEquipmentUse.State ranged,EquipmentDeath.State death,State state) {
        state.pending().ifPresent(pending->{
            var request=pending.request();var expected=pending.observed().filter(value->value.outcome()==ExactEquipmentChange.Outcome.APPLIED)
                    .flatMap(ignored->request.successor()).orElse(request.expectedItem());
            if(!request.target().equals(owner) || request.expectedRevision()>=revision || !expected.equals(item)
                    || reservation.isPresent() || transfer.isPresent() || melee.pending().isPresent() || ranged.pending().isPresent() || death.pending().isPresent())
                throw new IllegalArgumentException("pending exact pickup lost its exclusive source");
        });
        state.lastClosed().ifPresent(closed->{
            if(!closed.target().equals(owner) || closed.observed().request().expectedRevision()>=revision)
                throw new IllegalArgumentException("foreign or future exact pickup receipt");
        });
    }
    public static ExactEquipmentState apply(ExactEquipmentState state,ExactEquipmentChange change) {
        if(state.groundPickup().accepted(change))return state;
        if(!change.target().equals(state.owner()) || state.revision()==Long.MAX_VALUE)throw new IllegalArgumentException("foreign exact pickup owner");
        State next;var item=state.lastItem();
        if(change instanceof Prepared request) {
            if(!request.matches(state))throw new IllegalArgumentException("stale or busy exact pickup source");
            next=new State(Optional.of(new Pending(request,Optional.empty())),state.groundPickup().lastClosed());
        }else if(change instanceof Observed observed) {
            var pending=state.groundPickup().pending().orElseThrow(()->new IllegalArgumentException("exact pickup outcome lacks its retained intention"));
            if(!pending.accepts(observed))throw new IllegalArgumentException("exact pickup replaced its native outcome");
            if(observed.outcome()==ExactEquipmentChange.Outcome.APPLIED)item=observed.request().successor().orElse(observed.request().expectedItem());
            next=new State(Optional.of(new Pending(pending.request(),Optional.of(observed))),state.groundPickup().lastClosed());
        }else if(change instanceof Closed closed) {
            if(state.groundPickup().pending().flatMap(Pending::observed).filter(closed.observed()::equals).isEmpty())
                throw new IllegalArgumentException("exact pickup closed without its resolved native outcome");
            next=new State(Optional.empty(),Optional.of(closed));
        }else throw new IllegalArgumentException("not an exact pickup transition");
        return new ExactEquipmentState(state.owner(),item,Math.incrementExact(state.revision()),state.permittedUses(),state.acceptedSequences(),
                state.reservation(),Optional.of(change),state.transfer(),state.lastSettled(),state.meleeUse(),state.death(),state.rangedUse(),next, state.playerToss(), state.groundLoss(),state.containerMove(),state.actorDrop(),
                        state.coldUse(), state.lastWork());
    }
}
