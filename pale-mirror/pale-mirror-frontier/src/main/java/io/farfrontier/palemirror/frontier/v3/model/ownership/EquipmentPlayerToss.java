package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.ExactItemStack;
import io.farfrontier.palemirror.frontier.v3.model.InventoryCustody;
import java.util.*;

/** One retained ordinary player drop; its declared source remains intact until native admission. */
public final class EquipmentPlayerToss {
    private EquipmentPlayerToss() { }
    public sealed interface Source permits SelectedSlot, MenuSlot, MenuCursor { }
    public record SelectedSlot(int slot) implements Source {
        public SelectedSlot { if(slot<0 || slot>=9)throw new IllegalArgumentException("invalid selected toss slot"); }
    }
    public enum Button { PRIMARY, SECONDARY }
    public enum CursorAction { PICKUP, QUICK_MOVE }
    public record MenuSlot(int menuId,long menuIncarnation,int slot,int inventorySlot,Button button) implements Source {
        public MenuSlot {
            Objects.requireNonNull(button);
            if(menuId<0 || menuIncarnation<1 || slot<0 || inventorySlot<0 || inventorySlot>=41)
                throw new IllegalArgumentException("invalid exact menu slot source");
        }
    }
    public record MenuCursor(int menuId,long menuIncarnation,CursorAction action,Button button) implements Source {
        public MenuCursor {
            Objects.requireNonNull(action);Objects.requireNonNull(button);
            if(menuId<0 || menuIncarnation<1)throw new IllegalArgumentException("invalid exact menu cursor source");
        }
    }
    public static CanonicalOwnerId publisher(CanonicalOwnerId item) {
        return new CanonicalOwnerId(item.world(),CanonicalOwnerId.Kind.EXACT_PHYSICAL_EXECUTION,item.subject());
    }
    public record Prepared(CanonicalOwnerId target,OwnerOperationId operation,long expectedRevision,
            ExactItemStack expectedItem,UUID player,long playerIncarnation,Source source,
            UUID carrier,long carrierIncarnation,int destinationChunkX,int destinationChunkZ,long destinationColumnIncarnation) implements ExactEquipmentChange {
        public Prepared {
            Objects.requireNonNull(target);Objects.requireNonNull(operation);Objects.requireNonNull(expectedItem);
            Objects.requireNonNull(player);Objects.requireNonNull(carrier);Objects.requireNonNull(source);
            if(target.kind()!=CanonicalOwnerId.Kind.EXACT_CUSTODY || !target.subject().equals(expectedItem.id())
                    || !operation.producer().equals(publisher(target)) || operation.kind()!=OwnerOperationId.Kind.EQUIPMENT_TOSS_PREPARE
                    || expectedRevision<0 || expectedRevision==Long.MAX_VALUE || operation.sequence()!=expectedRevision+1
                    || !expectedItem.custody().equals(new InventoryCustody.Player(player)) || expectedItem.count()!=1
                    || playerIncarnation<1 || carrierIncarnation<1 || destinationColumnIncarnation<1)
                throw new IllegalArgumentException("exact toss lost its owner, revision, player source or ground birth");
        }
        public ExactItemStack successor(){return expectedItem.withCustody(new InventoryCustody.WorldCarrier(carrier));}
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
            if(!operation.producer().equals(publisher(request.target())) || operation.kind()!=OwnerOperationId.Kind.EQUIPMENT_TOSS_OUTCOME
                    || !nativeFingerprint.matches("[a-f0-9]{64}"))throw new IllegalArgumentException("foreign exact toss observation");
        }
        @Override public CanonicalOwnerId target(){return request.target();}
    }
    public record Closed(EquipmentPlayerToss.Observed observed,OwnerOperationId operation) implements ExactEquipmentChange {
        public Closed {
            Objects.requireNonNull(observed);Objects.requireNonNull(operation);
            if(observed.outcome()==ExactEquipmentChange.Outcome.AMBIGUOUS || !operation.producer().equals(observed.operation().producer())
                    || operation.kind()!=OwnerOperationId.Kind.EQUIPMENT_TOSS_CLOSED || operation.sequence()!=observed.operation().sequence())
                throw new IllegalArgumentException("unresolved or foreign exact toss closure");
        }
        @Override public CanonicalOwnerId target(){return observed.target();}
    }
    public record Pending(Prepared request,Optional<Observed> observed) {
        public Pending {
            Objects.requireNonNull(request);Objects.requireNonNull(observed);
            if(observed.filter(value->!value.request().equals(request)).isPresent())throw new IllegalArgumentException("foreign exact toss outcome");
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
                    .map(ignored->request.successor()).orElse(request.expectedItem());
            if(!request.target().equals(owner) || request.expectedRevision()>=revision || !expected.equals(item)
                    || reservation.isPresent() || transfer.isPresent() || melee.pending().isPresent() || ranged.pending().isPresent() || death.pending().isPresent())
                throw new IllegalArgumentException("pending exact toss lost its exclusive source");
        });
        state.lastClosed().ifPresent(closed->{
            if(!closed.target().equals(owner) || closed.observed().request().expectedRevision()>=revision)
                throw new IllegalArgumentException("foreign or future exact toss receipt");
        });
    }
    public static ExactEquipmentState apply(ExactEquipmentState state,ExactEquipmentChange change) {
        if(state.playerToss().accepted(change))return state;
        if(!change.target().equals(state.owner()) || state.revision()==Long.MAX_VALUE)throw new IllegalArgumentException("foreign exact toss owner");
        State next;var item=state.item();
        if(change instanceof Prepared request) {
            if(!request.matches(state))throw new IllegalArgumentException("stale or busy exact toss source");
            next=new State(Optional.of(new Pending(request,Optional.empty())),state.playerToss().lastClosed());
        }else if(change instanceof Observed observed) {
            var pending=state.playerToss().pending().orElseThrow(()->new IllegalArgumentException("exact toss outcome lacks its retained intention"));
            if(!pending.accepts(observed))throw new IllegalArgumentException("exact toss replaced its native outcome");
            if(observed.outcome()==ExactEquipmentChange.Outcome.APPLIED)item=observed.request().successor();
            next=new State(Optional.of(new Pending(pending.request(),Optional.of(observed))),state.playerToss().lastClosed());
        }else if(change instanceof Closed closed) {
            if(state.playerToss().pending().flatMap(Pending::observed).filter(closed.observed()::equals).isEmpty())
                throw new IllegalArgumentException("exact toss closed without its resolved native outcome");
            next=new State(Optional.empty(),Optional.of(closed));
        }else throw new IllegalArgumentException("not an exact toss transition");
        return new ExactEquipmentState(state.owner(),item,Math.incrementExact(state.revision()),state.permittedUses(),state.acceptedSequences(),
                state.reservation(),Optional.of(change),state.transfer(),state.lastSettled(),state.meleeUse(),state.death(),state.rangedUse(),state.groundPickup(),next,state.groundLoss(),state.containerMove(),state.actorDrop(),
                        state.coldUse(), state.lastWork());
    }
}
