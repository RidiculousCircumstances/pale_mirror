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
        ExactEquipmentChange.Transfer, ExactEquipmentChange.Observed, ExactEquipmentChange.Closed, ExactEquipmentChange.WorkUsed,
        MeleeEquipmentUse.Prepared, MeleeEquipmentUse.Observed, MeleeEquipmentUse.Closed,
        EquipmentDeath.Prepared, EquipmentDeath.Observed, EquipmentDeath.Closed,
        RangedEquipmentUse.Prepared, RangedEquipmentUse.Observed, RangedEquipmentUse.Closed,
        EquipmentGroundPickup.Prepared, EquipmentGroundPickup.Observed, EquipmentGroundPickup.Closed,
        EquipmentPlayerToss.Prepared, EquipmentPlayerToss.Observed, EquipmentPlayerToss.Closed,
        EquipmentGroundLoss.Prepared, EquipmentGroundLoss.Observed, EquipmentGroundLoss.Closed,
        ColdEquipmentUse.Prepared, ColdEquipmentUse.Applied, ColdEquipmentUse.Closed,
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

    /** This intent grants neither a body nor storage access. The physical executor checks their current owners at application. */
    record Transfer(CanonicalOwnerId target, OwnerOperationId operation, OwnerOperationId reservation, long expectedRevision,
            ExactItemStack expectedItem, ActorActuationId actuation, PhysicalIntent intent,
            ShipmentEndpoint endpoint, InventoryCustody.ContainerSlot slot, PhysicalCustodyLease containerCustody) implements ExactEquipmentChange {
        public Transfer {
            Objects.requireNonNull(target); Objects.requireNonNull(operation); Objects.requireNonNull(reservation); Objects.requireNonNull(expectedItem);
            Objects.requireNonNull(actuation); Objects.requireNonNull(intent); Objects.requireNonNull(endpoint); Objects.requireNonNull(slot); Objects.requireNonNull(containerCustody);
            var capability = EquipmentServiceBoundary.capability(intent);
            if (target.kind() != CanonicalOwnerId.Kind.EXACT_CUSTODY || !target.subject().equals(expectedItem.id()) || expectedRevision < 0
                    || !target.world().equals(operation.producer().world()) || operation.kind() != OwnerOperationId.Kind.EQUIPMENT_TRANSFER
                    || reservation.kind() != OwnerOperationId.Kind.EQUIPMENT_RESERVE || !reservation.producer().equals(operation.producer())
                    || operation.sequence() <= reservation.sequence() || intent.status() != PhysicalIntentStatus.PREPARED
                    || !containerCustody.objectId().equals(slot.containerId()) || !containerCustody.scopeId().equals(ReferenceContainerCustody.scopeId(slot.containerId()))
                    || !containerCustody.providerId().equals(ReferenceContainerCustody.PROVIDER_ID) || containerCustody.status() != PhysicalCustodyLeaseStatus.ACQUIRED
                    || !intent.roles().require(PhysicalIntentSubjectRole.EQUIPMENT).equals(expectedItem.id())
                    || !capability.actorId(intent).equals(actuation.body().actorId())
                    || !capability.ownerId(intent).equals(actuation.execution().activityOwnerId())
                    || !EquipmentPhysicalAuthority.container(intent).equals(slot.containerId()) || !endpoint.containerId().equals(slot.containerId())
                    || !endpoint.settlementId().equals(expectedItem.economicOwnerId())
                    || !(intent.kind() == PhysicalIntentKind.EQUIPMENT_ISSUE ? expectedItem.custody().equals(slot)
                        : expectedItem.custody().equals(new InventoryCustody.Actor(actuation.body().actorId()))
                            && EquipmentServiceBoundary.targetSlot(intent).equals(slot)))
                throw new IllegalArgumentException("equipment transfer lost its exact item, borrower, physical intent or storage epoch");
        }
        public InventoryCustody successor() {
            return intent.kind() == PhysicalIntentKind.EQUIPMENT_ISSUE ? new InventoryCustody.Actor(actuation.body().actorId()) : slot;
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
    record Observed(Transfer transfer, OwnerOperationId operation, Outcome outcome, UUID nativeTicket, String nativeFingerprint)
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
    record Closed(Observed observed, OwnerOperationId operation) implements ExactEquipmentChange {
        public Closed {
            Objects.requireNonNull(observed); Objects.requireNonNull(operation);
            if (observed.outcome() == Outcome.AMBIGUOUS || operation.kind() != OwnerOperationId.Kind.EQUIPMENT_NATIVE_CLOSED
                    || !operation.producer().equals(observed.operation().producer()) || operation.sequence() != observed.operation().sequence())
                throw new IllegalArgumentException("equipment closure lacks its exact resolved native outcome");
        }
        @Override public CanonicalOwnerId target() { return observed.target(); }
    }
    private static boolean physicalPublisher(Transfer transfer, CanonicalOwnerId publisher) {
        return publisher.kind() == CanonicalOwnerId.Kind.PHYSICAL_EXECUTION && publisher.world().equals(transfer.target().world())
                && publisher.subject().equals(transfer.actuation().body().actorId());
    }
}
