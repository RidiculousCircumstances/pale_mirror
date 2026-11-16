package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Retained native moves across a declared storage boundary, independent of work permission. */
public final class EquipmentContainerMove {
    private EquipmentContainerMove() { }
    public enum Direction { TAKE, RETURN }
    /** Declared by admission; absence from another owner's inventory never selects this authority. */
    public enum CapacityAuthority { KERNEL_PROVIDER,INDEPENDENT_RESOURCE_OWNERS }
    public sealed interface Request extends ExactEquipmentChange permits Prepared, DropPrepared {
        long expectedRevision();
        ExactItemStack expectedItem();
        Source storage();
        long storageIncarnation();
        ExactItemStack successor();
        boolean matches(ExactEquipmentState state);
        default Optional<ExactEquipmentChange.Reserve> expectedReservation(){return Optional.empty();}
    }
    /** Immutable declared storage input; current native presence remains a separate requirement. */
    public sealed interface Source permits Storage,StationOutput {
        ContainerRecord container();ContainerSurface surface();PhysicalCustodyLease custody();CapacityAuthority capacityAuthority();
    }
    public record StationOutput(ContainerRecord container,ContainerSurface surface,PhysicalCustodyLease custody) implements Source {
        @Override public CapacityAuthority capacityAuthority(){return CapacityAuthority.INDEPENDENT_RESOURCE_OWNERS;}
        public StationOutput {
            container=Objects.requireNonNull(container).declaration();Objects.requireNonNull(surface);Objects.requireNonNull(custody);
            if(container.productionStation().isEmpty() || !surface.containerId().equals(container.id()) || !surface.fixed() || surface.status()!=ContainerSurfaceStatus.ACTIVE
                    || !custody.objectId().equals(container.id()) || !custody.scopeId().equals(ReferenceContainerCustody.scopeId(container.id()))
                    || !custody.providerId().equals(ReferenceContainerCustody.PROVIDER_ID) || custody.status()!=PhysicalCustodyLeaseStatus.ACQUIRED)
                throw new IllegalArgumentException("station output source lost its explicit production provider and native authority");
        }
    }
    public record Storage(ContainerRecord container,ContainerSurface surface,PhysicalCustodyLease custody,CapacityAuthority capacityAuthority) implements Source {
        public Storage {
            Objects.requireNonNull(capacityAuthority);
            container=Objects.requireNonNull(container).declaration();Objects.requireNonNull(surface);Objects.requireNonNull(custody);
            if(!surface.containerId().equals(container.id()) || !surface.fixed() || surface.status()!=ContainerSurfaceStatus.ACTIVE
                    || !custody.objectId().equals(container.id()) || !custody.scopeId().equals(ReferenceContainerCustody.scopeId(container.id()))
                    || custody.status()!=PhysicalCustodyLeaseStatus.ACQUIRED || container.storage().isEmpty())
                throw new IllegalArgumentException("exact menu move lacks its declared active storage");
        }
    }
    public record PlayerSlot(int menuSlot,int inventorySlot) {
        public PlayerSlot {if(menuSlot<0 || menuSlot>89 || inventorySlot<0 || inventorySlot>=36)throw new IllegalArgumentException("invalid player menu slot");}
    }
    public record ContainerSlot(int menuSlot,int inventorySlot) {
        public ContainerSlot {if(menuSlot<0 || menuSlot>=54 || inventorySlot<0 || inventorySlot>=54)throw new IllegalArgumentException("invalid storage menu slot");}
    }
    public record Prepared(CanonicalOwnerId target,OwnerOperationId operation,long expectedRevision,ExactItemStack expectedItem,
            Direction direction,Source storage,long storageIncarnation,UUID player,long playerIncarnation,
            int menuId,long menuIncarnation,PlayerSlot playerSlot,ContainerSlot containerSlot,int button) implements Request {
        public Prepared {
            Objects.requireNonNull(target);Objects.requireNonNull(operation);Objects.requireNonNull(expectedItem);Objects.requireNonNull(direction);
            Objects.requireNonNull(storage);Objects.requireNonNull(player);Objects.requireNonNull(playerSlot);Objects.requireNonNull(containerSlot);
            if(storage instanceof StationOutput && (direction!=Direction.TAKE
                    || containerSlot.inventorySlot()!=storage.container().productionStation().orElseThrow().outputSlot()))
                throw new IllegalArgumentException("station exact menu source must be the declared output port");
            if(target.kind()!=CanonicalOwnerId.Kind.EXACT_CUSTODY || !target.subject().equals(expectedItem.id())
                    || !operation.producer().equals(EquipmentGroundPickup.publisher(target)) || operation.kind()!=OwnerOperationId.Kind.EQUIPMENT_MENU_MOVE_PREPARE
                    || expectedRevision<0 || expectedRevision==Long.MAX_VALUE || operation.sequence()!=expectedRevision+1 || expectedItem.count()!=1
                    || !storage.container().ownerId().equals(expectedItem.economicOwnerId()) || containerSlot.inventorySlot()>=storage.container().slotCount()
                    || storageIncarnation<1 || playerIncarnation<1 || menuId<1 || menuId>100 || menuIncarnation<1 || button<0 || button>1
                    || !expectedItem.custody().equals(switch(direction) {
                        case TAKE -> new InventoryCustody.ContainerSlot(storage.container().id(),containerSlot.inventorySlot());
                        case RETURN -> new InventoryCustody.Player(player);
                    }))throw new IllegalArgumentException("exact menu move lost its owner, source, storage or native menu");
        }
        public int sourceMenuSlot(){return direction==Direction.TAKE?containerSlot.menuSlot():playerSlot.menuSlot();}
        public int destinationMenuSlot(){return direction==Direction.TAKE?playerSlot.menuSlot():containerSlot.menuSlot();}
        public ExactItemStack successor() {
            return expectedItem.withCustody(switch(direction) {
                case TAKE -> new InventoryCustody.Player(player);
                case RETURN -> new InventoryCustody.ContainerSlot(storage.container().id(),containerSlot.inventorySlot());
            });
        }
        public boolean matches(ExactEquipmentState state) {
            return target.equals(state.owner()) && expectedRevision==state.revision() && state.currentItem().filter(expectedItem::equals).isPresent()
                    && state.reservation().isEmpty() && state.transfer().isEmpty() && !state.combatPending() && state.death().pending().isEmpty()
                    && state.groundPickup().pending().isEmpty() && state.playerToss().pending().isEmpty() && !state.groundLoss().active()
                    && state.containerMove().pending().isEmpty();
        }
    }
    /** Slot egress retains the existing claim for its controller's release after a positive applied receipt.
     * A transfer already in flight must settle first; its native attempt is never stolen. */
    public record ProviderRemoval(CapacityAuthority authority,UUID ticket,long sequence,long chunkIncarnation) {
        public ProviderRemoval {
            Objects.requireNonNull(authority);Objects.requireNonNull(ticket);
            if(sequence<1 || chunkIncarnation<1)throw new IllegalArgumentException("provider departure requires its complete durable native parent");
        }
    }
    public record DropPrepared(CanonicalOwnerId target,OwnerOperationId operation,long expectedRevision,ExactItemStack expectedItem,
            Source storage,long storageIncarnation,Optional<ExactEquipmentChange.Reserve> expectedReservation,
            UUID carrier,long carrierIncarnation,BlockPosition position,ProviderRemoval removal) implements Request {
        public DropPrepared {
            Objects.requireNonNull(target);Objects.requireNonNull(operation);Objects.requireNonNull(expectedItem);
            Objects.requireNonNull(storage);Objects.requireNonNull(expectedReservation);Objects.requireNonNull(carrier);Objects.requireNonNull(position);
            Objects.requireNonNull(removal);
            if(target.kind()!=CanonicalOwnerId.Kind.EXACT_CUSTODY || !target.subject().equals(expectedItem.id())
                    || !operation.producer().equals(EquipmentGroundPickup.publisher(target)) || operation.kind()!=OwnerOperationId.Kind.EQUIPMENT_CONTAINER_DROP_PREPARE
                    || expectedRevision<0 || expectedRevision==Long.MAX_VALUE || operation.sequence()!=expectedRevision+1 || expectedItem.count()!=1
                    || !storage.container().ownerId().equals(expectedItem.economicOwnerId())
                    || !(expectedItem.custody() instanceof InventoryCustody.ContainerSlot slot)
                    || !slot.containerId().equals(storage.container().id()) || slot.slot()>=storage.container().slotCount()
                    || storageIncarnation<1 || carrierIncarnation<1 || removal.authority()!=storage.capacityAuthority()
                    || expectedReservation.filter(claim->!claim.target().equals(target) || !claim.expectedItem().id().equals(expectedItem.id())
                        || !claim.source().containerId().equals(storage.container().id()) || claim.expectedRevision()>=expectedRevision).isPresent())
                throw new IllegalArgumentException("exact storage drop lost its current source, claim or native birth");
        }
        public InventoryCustody.ContainerSlot slot(){return (InventoryCustody.ContainerSlot)expectedItem.custody();}
        @Override public ExactItemStack successor(){return expectedItem.withCustody(new InventoryCustody.WorldCarrier(carrier));}
        @Override public boolean matches(ExactEquipmentState state) {
            return target.equals(state.owner()) && expectedRevision==state.revision() && state.currentItem().filter(expectedItem::equals).isPresent()
                    && expectedReservation.equals(state.reservation()) && state.transfer().isEmpty() && !state.combatPending() && state.death().pending().isEmpty()
                    && state.groundPickup().pending().isEmpty() && state.playerToss().pending().isEmpty() && !state.groundLoss().active()
                    && state.containerMove().pending().isEmpty();
        }
    }
    public record Observed(Request request,OwnerOperationId operation,ExactEquipmentChange.Outcome outcome,
            UUID nativeTicket,String nativeFingerprint) implements ExactEquipmentChange {
        public Observed {
            Objects.requireNonNull(request);Objects.requireNonNull(operation);Objects.requireNonNull(outcome);
            Objects.requireNonNull(nativeTicket);Objects.requireNonNull(nativeFingerprint);
            if(!operation.producer().equals(EquipmentGroundPickup.publisher(request.target())) || operation.kind()!=OwnerOperationId.Kind.EQUIPMENT_MENU_MOVE_OUTCOME
                    || !nativeFingerprint.matches("[a-f0-9]{64}"))throw new IllegalArgumentException("foreign exact menu move observation");
        }
        @Override public CanonicalOwnerId target(){return request.target();}
    }
    public record Closed(EquipmentContainerMove.Observed observed,OwnerOperationId operation) implements ExactEquipmentChange {
        public Closed {
            Objects.requireNonNull(observed);Objects.requireNonNull(operation);
            if(observed.outcome()==ExactEquipmentChange.Outcome.AMBIGUOUS || !operation.producer().equals(observed.operation().producer())
                    || operation.kind()!=OwnerOperationId.Kind.EQUIPMENT_MENU_MOVE_CLOSED || operation.sequence()!=observed.operation().sequence())
                throw new IllegalArgumentException("unresolved or foreign exact menu move closure");
        }
        @Override public CanonicalOwnerId target(){return observed.target();}
    }
    public record Pending(Request request,Optional<Observed> observed) {
        public Pending {
            Objects.requireNonNull(request);Objects.requireNonNull(observed);
            if(observed.filter(value->!value.request().equals(request)).isPresent())throw new IllegalArgumentException("foreign exact menu move result");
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
            if(change instanceof Request request)return pending.map(Pending::request).filter(request::equals).isPresent()
                    || lastClosed.map(value->value.observed().request()).filter(request::equals).isPresent();
            if(change instanceof Observed observed)return pending.flatMap(Pending::observed).filter(observed::equals).isPresent()
                    || lastClosed.map(Closed::observed).filter(observed::equals).isPresent();
            return change instanceof Closed closed && lastClosed.equals(Optional.of(closed));
        }
    }
    public static ExactEquipmentState apply(ExactEquipmentState state,ExactEquipmentChange change) {
        if(state.containerMove().accepted(change))return state;
        if(!change.target().equals(state.owner()) || state.revision()==Long.MAX_VALUE)throw new IllegalArgumentException("foreign exact menu move owner");
        State next;var item=state.item();var reservation=state.reservation();
        if(change instanceof Request request) {
            if(!request.matches(state))throw new IllegalArgumentException("stale or busy exact menu move source");
            next=new State(Optional.of(new Pending(request,Optional.empty())),state.containerMove().lastClosed());
        }else if(change instanceof Observed observed) {
            var pending=state.containerMove().pending().orElseThrow(()->new IllegalArgumentException("exact menu move lost its retained preparation"));
            if(!pending.accepts(observed))throw new IllegalArgumentException("exact menu move replaced its native result");
            if(observed.outcome()==ExactEquipmentChange.Outcome.APPLIED) {
                item=observed.request().successor();
                // The reserving controller retires its own claim after this receipt.
                // Native execution cannot impersonate that controller's Release.
            }
            next=new State(Optional.of(new Pending(pending.request(),Optional.of(observed))),state.containerMove().lastClosed());
        }else if(change instanceof Closed closed) {
            if(state.containerMove().pending().flatMap(Pending::observed).filter(closed.observed()::equals).isEmpty())
                throw new IllegalArgumentException("exact menu move closed without its resolved result");
            next=new State(Optional.empty(),Optional.of(closed));
        }else throw new IllegalArgumentException("not an exact menu move transition");
        return new ExactEquipmentState(state.owner(),item,Math.incrementExact(state.revision()),state.permittedUses(),state.acceptedSequences(),
                reservation,Optional.of(change),state.transfer(),state.lastSettled(),state.meleeUse(),state.death(),state.rangedUse(),
                state.groundPickup(),state.playerToss(),state.groundLoss(),next,state.actorDrop(), state.coldUse(), state.lastWork());
    }
}
