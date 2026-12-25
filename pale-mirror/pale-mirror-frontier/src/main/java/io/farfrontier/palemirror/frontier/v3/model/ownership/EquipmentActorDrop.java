package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import java.util.*;

/** An explicit return disposition for a living borrower. It is neither a fatality
 * nor a release inferred from an empty hand: native custody moves before the loan closes. */
public final class EquipmentActorDrop {
    private EquipmentActorDrop() { }
    public record Prepared(CanonicalOwnerId target,OwnerOperationId operation,long expectedRevision,ExactItemStack expectedItem,
            OwnerOperationId reservation,ActorActuationId actuation,long sourceIncarnation,UUID carrier,long carrierIncarnation,
            BodyPosition position) implements ExactEquipmentChange {
        public Prepared {
            Objects.requireNonNull(target);Objects.requireNonNull(operation);Objects.requireNonNull(expectedItem);Objects.requireNonNull(reservation);
            Objects.requireNonNull(actuation);Objects.requireNonNull(carrier);Objects.requireNonNull(position);
            if(target.kind()!=CanonicalOwnerId.Kind.EXACT_CUSTODY || !target.subject().equals(expectedItem.id())
                    || !operation.producer().equals(reservation.producer()) || !target.world().equals(operation.producer().world())
                    || operation.kind()!=OwnerOperationId.Kind.EQUIPMENT_ACTOR_DROP_PREPARE || reservation.kind()!=OwnerOperationId.Kind.EQUIPMENT_RESERVE
                    || operation.sequence()<=reservation.sequence() || expectedRevision<0 || expectedRevision==Long.MAX_VALUE
                    || !expectedItem.custody().equals(new InventoryCustody.Actor(actuation.body().actorId())) || expectedItem.count()!=1
                    || !actuation.execution().actorId().equals(actuation.body().actorId()) || sourceIncarnation<1 || carrierIncarnation<1
                    || carrier.equals(ActorBodyId.entityId(target.world(),actuation.body().actorId())))
                throw new IllegalArgumentException("actor equipment drop lost its exact loan, actuation or native endpoints");
        }
        public ExactItemStack successor(){return expectedItem.withCustody(new InventoryCustody.WorldCarrier(carrier));}
        public boolean matches(ExactEquipmentState state) {
            return target.equals(state.owner()) && expectedRevision==state.revision() && state.currentItem().filter(expectedItem::equals).isPresent()
                    && operation.sequence()>state.acceptedSequences().getOrDefault(operation.producer(),Long.MAX_VALUE)
                    && state.reservation().filter(loan->loan.operation().equals(reservation)
                        && loan.activity().target().subject().equals(actuation.body().actorId())
                        && loan.activity().activity().kind()==actuation.execution().activityKind()
                        && loan.activity().activity().owner().equals(actuation.execution().activityOwnerId())).isPresent()
                    && state.transfer().isEmpty() && !state.combatPending() && state.death().pending().isEmpty()
                    && state.groundPickup().pending().isEmpty() && state.playerToss().pending().isEmpty() && !state.groundLoss().active()
                    && state.containerMove().pending().isEmpty() && state.actorDrop().pending().isEmpty();
        }
    }
    public record Observed(Prepared request,OwnerOperationId operation,ExactEquipmentChange.Outcome outcome,
            UUID nativeTicket,String nativeFingerprint) implements ExactEquipmentChange {
        public Observed {
            Objects.requireNonNull(request);Objects.requireNonNull(operation);Objects.requireNonNull(outcome);Objects.requireNonNull(nativeTicket);Objects.requireNonNull(nativeFingerprint);
            if(!operation.producer().equals(EquipmentGroundPickup.publisher(request.target())) || operation.kind()!=OwnerOperationId.Kind.EQUIPMENT_ACTOR_DROP_OUTCOME
                    || !nativeFingerprint.matches("[a-f0-9]{64}"))throw new IllegalArgumentException("foreign actor equipment drop outcome");
        }
        @Override public CanonicalOwnerId target(){return request.target();}
    }
    public record Closed(EquipmentActorDrop.Observed observed,OwnerOperationId operation) implements ExactEquipmentChange {
        public Closed {
            Objects.requireNonNull(observed);Objects.requireNonNull(operation);
            if(observed.outcome()==ExactEquipmentChange.Outcome.AMBIGUOUS || !operation.producer().equals(observed.operation().producer())
                    || operation.kind()!=OwnerOperationId.Kind.EQUIPMENT_ACTOR_DROP_CLOSED || operation.sequence()!=observed.operation().sequence())
                throw new IllegalArgumentException("unresolved or foreign actor equipment drop closure");
        }
        @Override public CanonicalOwnerId target(){return observed.target();}
    }
    public record Pending(Prepared request,Optional<Observed> observed) {
        public Pending {
            Objects.requireNonNull(request);Objects.requireNonNull(observed);
            if(observed.filter(value->!value.request().equals(request)).isPresent())throw new IllegalArgumentException("foreign actor equipment drop observation");
        }
        public boolean accepts(Observed next) {
            return request.equals(next.request()) && (observed.isEmpty() || observed.equals(Optional.of(next))
                    || observed.filter(prior->prior.outcome()==ExactEquipmentChange.Outcome.AMBIGUOUS && prior.operation().equals(next.operation())
                        && prior.nativeTicket().equals(next.nativeTicket()) && prior.nativeFingerprint().equals(next.nativeFingerprint())).isPresent());
        }
    }
    public record State(Optional<Pending> pending,Optional<Closed> lastClosed) {
        public State {Objects.requireNonNull(pending);Objects.requireNonNull(lastClosed);}
        public static State empty(){return new State(Optional.empty(),Optional.empty());}
        public boolean accepted(ExactEquipmentChange change) {
            if(change instanceof Prepared request)return pending.map(Pending::request).filter(request::equals).isPresent()
                    || lastClosed.map(value->value.observed().request()).filter(request::equals).isPresent();
            if(change instanceof Observed observed)return pending.flatMap(Pending::observed).filter(observed::equals).isPresent()
                    || lastClosed.map(Closed::observed).filter(observed::equals).isPresent();
            return change instanceof Closed closed && lastClosed.equals(Optional.of(closed));
        }
    }
    public static ExactEquipmentState apply(ExactEquipmentState state,ExactEquipmentChange change) {
        if(state.actorDrop().accepted(change))return state;
        if(!change.target().equals(state.owner()) || state.revision()==Long.MAX_VALUE)throw new IllegalArgumentException("foreign actor equipment drop owner");
        var item=state.item();State next;var sequences=state.acceptedSequences();
        if(change instanceof Prepared request) {
            if(!request.matches(state))throw new IllegalArgumentException("stale, foreign or busy actor equipment drop");
            var accepted=new HashMap<>(sequences);accepted.put(request.operation().producer(),request.operation().sequence());sequences=Map.copyOf(accepted);
            next=new State(Optional.of(new Pending(request,Optional.empty())),state.actorDrop().lastClosed());
        }else if(change instanceof Observed observed) {
            var pending=state.actorDrop().pending().orElseThrow(()->new IllegalArgumentException("actor equipment drop lost its preparation"));
            if(!pending.accepts(observed))throw new IllegalArgumentException("actor equipment drop changed its native receipt");
            if(observed.outcome()==ExactEquipmentChange.Outcome.APPLIED)item=observed.request().successor();
            next=new State(Optional.of(new Pending(pending.request(),Optional.of(observed))),state.actorDrop().lastClosed());
        }else if(change instanceof Closed closed) {
            if(state.actorDrop().pending().flatMap(Pending::observed).filter(closed.observed()::equals).isEmpty())
                throw new IllegalArgumentException("actor equipment drop closed without its resolved receipt");
            next=new State(Optional.empty(),Optional.of(closed));
        }else throw new IllegalArgumentException("not an actor equipment drop transition");
        return new ExactEquipmentState(state.owner(),item,state.revision()+1,state.permittedUses(),sequences,state.reservation(),Optional.of(change),
                state.transfer(),state.lastSettled(),state.meleeUse(),state.death(),state.rangedUse(),state.groundPickup(),state.playerToss(),state.groundLoss(),state.containerMove(),next, state.coldUse(), state.lastWork());
    }
}
