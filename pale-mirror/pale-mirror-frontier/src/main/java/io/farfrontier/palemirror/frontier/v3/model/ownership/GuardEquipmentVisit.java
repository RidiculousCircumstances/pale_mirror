package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId;
import java.util.Objects;
import java.util.Optional;

/** Addressed local input to security. Item/body/service owners retain authority; this is no grant or duplicated inventory. */
public record GuardEquipmentVisit(CanonicalOwnerId target, SubjectId duty, long dutyRevision, PhysicalIntentKind kind,
        CanonicalOwnerId equipmentOwner, ExactItemStack expectedItem, long equipmentRevision, OwnerOperationId reservation,
        ActorActuationId actuation, ShipmentEndpoint endpoint, InventoryCustody.ContainerSlot slot,
        PhysicalCustodyLease custody, FixedPosition actorPosition, long tick) {
    public GuardEquipmentVisit {
        Objects.requireNonNull(target); Objects.requireNonNull(duty); Objects.requireNonNull(kind); Objects.requireNonNull(equipmentOwner);
        Objects.requireNonNull(expectedItem); Objects.requireNonNull(reservation); Objects.requireNonNull(actuation); Objects.requireNonNull(endpoint);
        Objects.requireNonNull(slot); Objects.requireNonNull(custody); Objects.requireNonNull(actorPosition);
        if (target.kind() != CanonicalOwnerId.Kind.SETTLEMENT_SECURITY || !equipmentOwner.world().equals(target.world())
                || equipmentOwner.kind() != CanonicalOwnerId.Kind.EXACT_CUSTODY || !equipmentOwner.subject().equals(expectedItem.id())
                || !target.subject().equals(expectedItem.economicOwnerId()) || !reservation.producer().equals(target)
                || reservation.kind() != OwnerOperationId.Kind.EQUIPMENT_RESERVE || dutyRevision < 1 || equipmentRevision < 0 || tick < 0
                || kind != PhysicalIntentKind.EQUIPMENT_ISSUE && kind != PhysicalIntentKind.EQUIPMENT_RETURN
                || !actuation.execution().activityOwnerId().equals(duty)
                || actuation.execution().activityKind() != io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.GUARD)
            throw new IllegalArgumentException("equipment visit lacks its declared security, item, activity or time");
    }
    public ExactEquipmentChange.Transfer prepare(GuardDuty current, long sequence) {
        if (!current.id().equals(duty) || current.revision() != dutyRevision || !current.execution().equals(actuation.execution())
                || !current.weapon().equals(expectedItem.id()) || !current.home().equals(target.subject()))
            throw new IllegalArgumentException("equipment visit lost its exact current appointment");
        var next = kind == PhysicalIntentKind.EQUIPMENT_RETURN ? current.returning(endpoint) : current;
        var roles = kind == PhysicalIntentKind.EQUIPMENT_ISSUE
                ? PhysicalIntentRoleBinding.guardEquipmentIssue(duty, current.execution().actorId(), current.weapon(), endpoint.containerId())
                : PhysicalIntentRoleBinding.guardEquipmentReturn(duty, current.execution().actorId(), current.weapon(), endpoint.containerId());
        var intent = new PhysicalIntent(GuardEquipmentStateSupport.transferId(next), kind, PhysicalIntentStatus.PREPARED,
                target.subject(), roles, actorPosition, 0,
                kind == PhysicalIntentKind.EQUIPMENT_ISSUE ? PhysicalPostcondition.EQUIPMENT_ISSUED_OBSERVED : PhysicalPostcondition.EQUIPMENT_RETURNED_OBSERVED,
                Optional.empty(), kind == PhysicalIntentKind.EQUIPMENT_RETURN ? Optional.of(new PhysicalContainerSlot(slot.containerId(), slot.slot())) : Optional.empty(),
                Optional.empty(), PhysicalIntentLifecycleOwner.GUARD_DUTY, Optional.empty(),
                Optional.of(new EquipmentServiceRequest(new ServiceAccessDemand.Identity(ServiceAccessDemand.Kind.GUARD_EQUIPMENT,
                        duty, current.execution().actorId(), endpoint.containerId()), tick)));
        return new ExactEquipmentChange.Transfer(equipmentOwner, new OwnerOperationId(target, OwnerOperationId.Kind.EQUIPMENT_TRANSFER, sequence),
                reservation, equipmentRevision, expectedItem, actuation, intent, endpoint, slot, custody);
    }
    public static GuardEquipmentVisit of(GuardRecruitmentState.EquipmentAttempt attempt) {
        var request = attempt.request(); var intent = request.intent();
        return new GuardEquipmentVisit(request.operation().producer(), intent.roles().require(PhysicalIntentSubjectRole.GUARD_DUTY), attempt.dutyRevision(), intent.kind(),
                request.target(), request.expectedItem(), request.expectedRevision(), request.reservation(), request.actuation(), request.endpoint(), request.slot(),
                request.containerCustody(), intent.origin(), intent.equipmentServiceRequest().orElseThrow().requestedAtTick());
    }
}
