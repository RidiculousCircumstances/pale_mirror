package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.ExactItemStack;
import io.farfrontier.palemirror.frontier.v3.model.ShipmentEndpoint;
import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId;
import java.util.Objects;
import java.util.UUID;

/** Reserving an exact stack grants no native pickup, activity admission or change of custody. */
public sealed interface ExactEquipmentChange permits ExactEquipmentChange.Reserve, ExactEquipmentChange.Release,
        ExactEquipmentChange.TransferRequest, ExactEquipmentChange.TransferTerminal, ExactEquipmentChange.Observed, ExactEquipmentChange.WorkUsed,
        MeleeEquipmentUse.Prepared, MeleeEquipmentUse.Observed, MeleeEquipmentUse.Closed,
        EquipmentDeath.Prepared, EquipmentDeath.Observed, EquipmentDeath.Closed,
        RangedEquipmentUse.Prepared, RangedEquipmentUse.Observed, RangedEquipmentUse.Closed,
        EquipmentGroundPickup.Prepared, EquipmentGroundPickup.Observed, EquipmentGroundPickup.Closed,
        EquipmentPlayerToss.Prepared, EquipmentPlayerToss.Observed, EquipmentPlayerToss.Closed,
        EquipmentGroundLoss.Prepared, EquipmentGroundLoss.Observed, EquipmentGroundLoss.Closed,
        ColdEquipmentUse.Prepared, ColdEquipmentUse.Applied, ColdEquipmentUse.Closed,
        EquipmentMaintenance.Prepared, EquipmentMaintenance.Applied, EquipmentMaintenance.Cancelled,
        EquipmentActorDrop.Prepared, EquipmentActorDrop.Observed, EquipmentActorDrop.Closed,
        EquipmentContainerMove.Request, EquipmentContainerMove.Observed, EquipmentContainerMove.Closed {
    CanonicalOwnerId target();
    OwnerOperationId operation();

    record Reserve(CanonicalOwnerId target, OwnerOperationId operation, long expectedRevision, ExactItemStack expectedItem,
            ResidentAuthorityChange.Acquire activity, ShipmentEndpoint source) implements ExactEquipmentChange {
        public Reserve {
            Objects.requireNonNull(target); Objects.requireNonNull(operation); Objects.requireNonNull(expectedItem);
            Objects.requireNonNull(activity); Objects.requireNonNull(source);
            if (target.kind() != CanonicalOwnerId.Kind.EXACT_CUSTODY || !target.subject().equals(expectedItem.id())
                    || !target.world().equals(activity.target().world()) || expectedRevision < 0
                    || operation.kind() != OwnerOperationId.Kind.EQUIPMENT_RESERVE
                    || !operation.producer().equals(activity.operation().producer())
                    || !source.settlementId().equals(expectedItem.economicOwnerId()))
                throw new IllegalArgumentException("equipment reservation lacks its exact item, activity producer or source declaration");
        }
    }
    record Release(CanonicalOwnerId target, OwnerOperationId operation, OwnerOperationId reservation) implements ExactEquipmentChange {
        public Release {
            Objects.requireNonNull(target); Objects.requireNonNull(operation); Objects.requireNonNull(reservation);
            if (target.kind() != CanonicalOwnerId.Kind.EXACT_CUSTODY || operation.kind() != OwnerOperationId.Kind.EQUIPMENT_RELEASE
                    || reservation.kind() != OwnerOperationId.Kind.EQUIPMENT_RESERVE
                    || !operation.producer().equals(reservation.producer()) || operation.sequence() <= reservation.sequence())
                throw new IllegalArgumentException("equipment release lacks the reserving controller and exact earlier claim");
        }
    }

    /** One custody FSM; native and canonical actors provide distinct witnesses. */
    sealed interface TransferRequest extends ExactEquipmentChange permits Transfer, SourceTransfer {
        OwnerOperationId reservation(); long expectedRevision(); ExactItemStack expectedItem();
        io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId execution();
        EquipmentVisit visit(); ShipmentEndpoint endpoint(); InventoryCustody.ContainerSlot slot(); PhysicalCustodyLease containerCustody();
        default InventoryCustody successor() {
            return visit().direction() == ActorContainerItemOrder.Direction.TAKE ? new InventoryCustody.Actor(execution().actorId()) : slot();
        }
        default long containerEpoch() { return containerCustody().authorityEpoch(); }
    }
    /** Only the container is native. The actor's exact canonical body remains
     * absent throughout preparation and application; there is no fictitious hand. */
    record SourceTransfer(CanonicalOwnerId target, OwnerOperationId operation, OwnerOperationId reservation, long expectedRevision,
            ExactItemStack expectedItem, ResidentAuthorityState.Grant activity, ResourceStockColdChange.Actor actor,
            EquipmentVisit visit, ShipmentEndpoint endpoint, InventoryCustody.ContainerSlot slot, PhysicalCustodyLease containerCustody,
            ResourceStockSource source) implements TransferRequest {
        public SourceTransfer {
            Objects.requireNonNull(target); Objects.requireNonNull(operation); Objects.requireNonNull(reservation); Objects.requireNonNull(expectedItem);
            Objects.requireNonNull(activity); Objects.requireNonNull(actor); Objects.requireNonNull(visit); Objects.requireNonNull(endpoint);
            Objects.requireNonNull(slot); Objects.requireNonNull(containerCustody); Objects.requireNonNull(source);
            visit.require(operation.producer(), activity.execution());
            if (target.kind() != CanonicalOwnerId.Kind.EXACT_CUSTODY || !target.subject().equals(expectedItem.id()) || expectedRevision < 0
                    || !target.world().equals(operation.producer().world()) || !activity.controller().equals(operation.producer())
                    || operation.kind() != OwnerOperationId.Kind.EQUIPMENT_TRANSFER || reservation.kind() != OwnerOperationId.Kind.EQUIPMENT_RESERVE
                    || !reservation.producer().equals(operation.producer()) || operation.sequence() <= reservation.sequence()
                    || !actor.id().equals(activity.execution().actorId()) || !actor.state().body().owner().world().equals(target.world())
                    || actor.state().body().location().kind() != ActorKind.RESIDENT || actor.state().body().location().condition().status() != ActorLifeStatus.ALIVE
                    || !actor.state().body().location().supportingSurface().equals(endpoint.station())
                    || !source.owner().world().equals(target.world()) || !source.owner().subject().equals(expectedItem.economicOwnerId())
                    || source.phase() != ResourceStockSource.Phase.HOT || !source.container().equals(slot.containerId())
                    || !containerCustody.objectId().equals(slot.containerId()) || !containerCustody.scopeId().equals(ReferenceContainerCustody.scopeId(slot.containerId()))
                    || !containerCustody.providerId().equals(ReferenceContainerCustody.PROVIDER_ID) || containerCustody.status() != PhysicalCustodyLeaseStatus.ACQUIRED
                    || !visit.service().identity().pointId().equals(slot.containerId()) || !endpoint.containerId().equals(slot.containerId())
                    || !endpoint.settlementId().equals(expectedItem.economicOwnerId())
                    || !(visit.direction() == ActorContainerItemOrder.Direction.TAKE ? expectedItem.custody().equals(slot)
                        : expectedItem.custody().equals(new InventoryCustody.Actor(actor.id()))))
                throw new IllegalArgumentException("source-only equipment transfer lacks its exact absent actor, item, visit or native source");
        }
        @Override public io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId execution() { return activity.execution(); }
    }
    /** This intent grants neither a body nor storage access. The physical executor checks their current owners at application. */
    record Transfer(CanonicalOwnerId target, OwnerOperationId operation, OwnerOperationId reservation, long expectedRevision,
            ExactItemStack expectedItem, ActorActuationId actuation, EquipmentVisit visit,
            ShipmentEndpoint endpoint, InventoryCustody.ContainerSlot slot, PhysicalCustodyLease containerCustody) implements TransferRequest {
        public Transfer {
            Objects.requireNonNull(target); Objects.requireNonNull(operation); Objects.requireNonNull(reservation); Objects.requireNonNull(expectedItem);
            Objects.requireNonNull(actuation); Objects.requireNonNull(visit); Objects.requireNonNull(endpoint); Objects.requireNonNull(slot); Objects.requireNonNull(containerCustody);
            visit.require(operation.producer(), actuation.execution());
            if (target.kind() != CanonicalOwnerId.Kind.EXACT_CUSTODY || !target.subject().equals(expectedItem.id()) || expectedRevision < 0
                    || !target.world().equals(operation.producer().world()) || operation.kind() != OwnerOperationId.Kind.EQUIPMENT_TRANSFER
                    || reservation.kind() != OwnerOperationId.Kind.EQUIPMENT_RESERVE || !reservation.producer().equals(operation.producer())
                    || operation.sequence() <= reservation.sequence()
                    || !containerCustody.objectId().equals(slot.containerId()) || !containerCustody.scopeId().equals(ReferenceContainerCustody.scopeId(slot.containerId()))
                    || !containerCustody.providerId().equals(ReferenceContainerCustody.PROVIDER_ID) || containerCustody.status() != PhysicalCustodyLeaseStatus.ACQUIRED
                    || !visit.service().identity().pointId().equals(slot.containerId()) || !endpoint.containerId().equals(slot.containerId())
                    || !endpoint.settlementId().equals(expectedItem.economicOwnerId())
                    || !(visit.direction() == ActorContainerItemOrder.Direction.TAKE ? expectedItem.custody().equals(slot)
                        : expectedItem.custody().equals(new InventoryCustody.Actor(actuation.body().actorId()))))
                throw new IllegalArgumentException("equipment transfer lost its exact item, borrower, service visit or storage epoch");
        }
        @Override public io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId execution() { return actuation.execution(); }
        public InventoryCustody successor() {
            return visit.direction() == ActorContainerItemOrder.Direction.TAKE ? new InventoryCustody.Actor(actuation.body().actorId()) : slot;
        }
        public long containerEpoch() { return containerCustody.authorityEpoch(); }
    }
    /** Adoption of completed work, including a receipt delivered after the worker died.
     * Live contact and attendance are checked before the effect, never re-required here. */
    record WorkUsed(CanonicalOwnerId target, OwnerOperationId operation, OwnerOperationId reservation,
            io.farfrontier.palemirror.frontier.v3.model.tooling.ToolUse use, OwnedWorkEffect effect) implements ExactEquipmentChange {
        public WorkUsed {
            Objects.requireNonNull(target); Objects.requireNonNull(operation); Objects.requireNonNull(reservation); Objects.requireNonNull(use); Objects.requireNonNull(effect);
            if (target.kind() != CanonicalOwnerId.Kind.EXACT_CUSTODY || !target.subject().equals(use.before().id())
                    || !target.world().equals(operation.producer().world()) || operation.kind() != OwnerOperationId.Kind.EQUIPMENT_WORK_USED
                    || !operation.producer().equals(effect.activity().controller()) || !reservation.producer().equals(operation.producer())
                    || reservation.kind() != OwnerOperationId.Kind.EQUIPMENT_RESERVE || operation.sequence() <= reservation.sequence()
                    || !use.before().custody().equals(new InventoryCustody.Actor(effect.activity().execution().actorId())))
                throw new IllegalArgumentException("work wear lost its exact held item, completed operation or borrower");
        }
        public boolean current(ExactEquipmentState state) {
            return state.lastWork().filter(value -> value.effect().intent().equals(effect.intent())).isEmpty()
                    && target.equals(state.owner()) && !state.retired() && !state.nativePending() && use.before().equals(state.item())
                    && operation.sequence() > state.acceptedSequences().getOrDefault(operation.producer(), Long.MAX_VALUE)
                    && state.permittedUses().getOrDefault(operation.producer(), java.util.Set.of()).contains(effect.activity().execution().activityKind())
                    && state.reservation().filter(value -> value.operation().equals(reservation)
                        && ExactEquipmentState.borrowerMatches(value, effect.activity().execution())).isPresent();
        }
    }
    enum Outcome { APPLIED, UNUSED, AMBIGUOUS }
    /** UNUSED requires the native journal's positive cancellation. A timeout or matching preimage is AMBIGUOUS. */
    sealed interface TransferTerminal extends ExactEquipmentChange permits Unattempted, Closed {
        TransferRequest transfer();
    }
    /** The sole physical executor proves this exact source-only request never
     * started. No native participant, mutation or change of custody is implied. */
    record Unattempted(SourceTransfer transfer, CanonicalOwnerId publisher) implements TransferTerminal {
        public Unattempted {
            Objects.requireNonNull(transfer); Objects.requireNonNull(publisher);
            if (!physicalPublisher(transfer, publisher)) throw new IllegalArgumentException("foreign unused equipment publisher");
        }
        @Override public CanonicalOwnerId target() { return transfer.target(); }
        @Override public OwnerOperationId operation() {
            return new OwnerOperationId(publisher, OwnerOperationId.Kind.EQUIPMENT_NATIVE_OUTCOME, transfer.operation().sequence());
        }
    }
    record Observed(TransferRequest transfer, OwnerOperationId operation, Outcome outcome, UUID nativeTicket, String nativeFingerprint)
            implements ExactEquipmentChange {
        public Observed {
            Objects.requireNonNull(transfer); Objects.requireNonNull(operation); Objects.requireNonNull(outcome);
            Objects.requireNonNull(nativeTicket); Objects.requireNonNull(nativeFingerprint);
            if (operation.kind() != OwnerOperationId.Kind.EQUIPMENT_NATIVE_OUTCOME || !physicalPublisher(transfer, operation.producer())
                    || !nativeFingerprint.matches("[a-f0-9]{64}"))
                throw new IllegalArgumentException("equipment observation lacks the exact physical publisher and native operation");
        }
        @Override public CanonicalOwnerId target() { return transfer.target(); }
    }
    /** Only after the physical journal durably acknowledges the canonical outcome may its item intention close. */
    record Closed(Observed observed, OwnerOperationId operation) implements TransferTerminal {
        public Closed {
            Objects.requireNonNull(observed); Objects.requireNonNull(operation);
            if (observed.outcome() == Outcome.AMBIGUOUS || operation.kind() != OwnerOperationId.Kind.EQUIPMENT_NATIVE_CLOSED
                    || !operation.producer().equals(observed.operation().producer()) || operation.sequence() != observed.operation().sequence())
                throw new IllegalArgumentException("equipment closure lacks its exact resolved native outcome");
        }
        @Override public CanonicalOwnerId target() { return observed.target(); }
        @Override public TransferRequest transfer() { return observed.transfer(); }
    }
    private static boolean physicalPublisher(TransferRequest transfer, CanonicalOwnerId publisher) {
        return publisher.kind() == CanonicalOwnerId.Kind.PHYSICAL_EXECUTION && publisher.world().equals(transfer.target().world())
                && publisher.subject().equals(transfer.execution().actorId());
    }
}
