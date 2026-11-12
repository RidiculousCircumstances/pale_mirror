package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.List;
import java.util.Optional;
import io.farfrontier.palemirror.frontier.v3.model.geometry.BlockInteractionReach;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.server.level.ServerLevel;

/** Shared physical station witness. The declared family supplies its semantic station. */
final class FrontierV3EquipmentServicePort {
    private static final double STATION_BODY_RADIUS_SQUARED = 0.5625D;
    private FrontierV3EquipmentServicePort() { }
    static void resumeConfirmations(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime) {
        var ledger = FrontierV3OperationLedger.get(level);
        // Reuse the common journal's fair cursor. A missing native participant or
        // one waiting owner cannot monopolize the other equipment operations.
        for (var operation : ledger.probe(FrontierV3OperationReceipt.Protocol.EQUIPMENT_TRANSFER, 8)) {
            var receipt = ledger.ownerCommand(operation.ticket()).orElse(null);
            if (receipt != null) FrontierV3OperationConfirmation.submitRecovery(level, runtime, operation.ticket(), receipt.consequence(), Optional.empty());
        }
    }
    static boolean awaitingConfirmation(ServerLevel level, PhysicalIntent intent) {
        var ledger = FrontierV3OperationLedger.get(level);
        return ledger.find(FrontierV3OperationReceipt.Protocol.EQUIPMENT_TRANSFER, intent.causeSubjectId(), intent.id().value())
                .filter(operation -> !operation.ownerClosed() && ledger.ownerCommand(operation.ticket()).isPresent()).isPresent();
    }

    /** Fatality retains this owner's exact outcome before loot; a missing item alone never proves an effect. */
    static List<FrontierV3OperationAftermath> deathEffects(ServerLevel level, FrontierWorldState state, Villager resident, SubjectId actor) {
        var effects = new java.util.ArrayList<FrontierV3OperationAftermath>();
        for (var intent : state.physicalIntents().values()) {
            if (!pendingFor(intent, actor)) continue;
            var item = state.inventory().items().get(intent.roles().require(PhysicalIntentSubjectRole.EQUIPMENT));
            var slot = intent.kind() == PhysicalIntentKind.EQUIPMENT_ISSUE
                    ? item.custody() instanceof InventoryCustody.ContainerSlot source ? source : null
                    : EquipmentServiceBoundary.targetSlot(intent);
            if (slot == null) continue;
            var physical = FrontierV3PhysicalContainer.loaded(level, state, slot.containerId()).orElse(null);
            var custody = state.replicaCustody().custodyByScope().get(ReferenceContainerCustody.scopeId(slot.containerId()));
            if (physical == null || custody == null) continue;
            var transfer = FrontierV3EquipmentTransferOperation.prepare(level, state.bootstrap().worldId(), intent, item, slot, physical, resident,
                    ActorBodyAuthority.current(state, actor).physicalEpoch(), custody.authorityEpoch());
            boolean applied = transfer.stacks().after();
            // The old canonical lifecycle can retire only PREPARED cancellation.
            // RUNNING/UNKNOWN without a positive outcome remains fenced; matching
            // inventory preimages cannot turn it into a successful cancellation.
            if (!applied && intent.status() != PhysicalIntentStatus.PREPARED) continue;
            PhysicalEffectObservation observation = intent.kind() == PhysicalIntentKind.EQUIPMENT_ISSUE
                    ? new EquipmentIssueObservation(observationId(intent), intent.id(), EquipmentServiceBoundary.capability(intent).ownerId(intent), actor, item.id(), slot)
                    : new EquipmentReturnObservation(observationId(intent), intent.id(), EquipmentServiceBoundary.capability(intent).ownerId(intent), actor, item.id(), slot);
            FrontierPayload consequence = applied ? FrontierV3EquipmentServicePort.storageReceipt(state, intent, observation, physical)
                    : new PhysicalIntentTransition(intent.id(), PhysicalIntentStatus.CONFLICTED, Optional.empty());
            FrontierV3OperationAftermath.capture(level, transfer.declaration(), transfer.participants(), consequence, applied,
                    applied ? transfer.stacks()::after : transfer.stacks()::before).ifPresent(effects::add);
        }
        return List.copyOf(effects);
    }
    static boolean pendingFor(PhysicalIntent intent, SubjectId actor) {
        return (intent.kind() == PhysicalIntentKind.EQUIPMENT_ISSUE || intent.kind() == PhysicalIntentKind.EQUIPMENT_RETURN)
                && (intent.status() == PhysicalIntentStatus.PREPARED || intent.status() == PhysicalIntentStatus.RUNNING
                    || intent.status() == PhysicalIntentStatus.UNKNOWN_AFTER_RESTART)
                && EquipmentServiceBoundary.capability(intent).actorId(intent).equals(actor);
    }
    static PhysicalObservationId observationId(PhysicalIntent intent) {
        return new PhysicalObservationId("observation:" + intent.id().value().replace(':', '-'));
    }

    /** The family owns the consequence; the common native journal owns its acknowledged delivery. */
    static io.farfrontier.palemirror.frontier.v3.model.PhysicalIntentStorageConfirmed storageReceipt(FrontierWorldState state,
            PhysicalIntent intent, io.farfrontier.palemirror.frontier.v3.model.PhysicalEffectObservation observation,
            FrontierV3PhysicalContainer physical) {
        var lease = state.replicaCustody().custodyByScope().get(
                io.farfrontier.palemirror.frontier.v3.model.ReferenceContainerCustody.scopeId(physical.containerId()));
        var image = FrontierV3ReferenceContainerCustodyExecutor.observedContainer(state, physical.containerId(), physical);
        return new io.farfrontier.palemirror.frontier.v3.model.PhysicalIntentStorageConfirmed(intent, observation,
                java.util.Objects.requireNonNull(lease), image.fingerprint(), image.provenance());
    }
    static boolean ready(FrontierWorldState state, PhysicalIntent intent, Villager resident) {
        return io.farfrontier.palemirror.frontier.v3.model.ReferenceContainerCustody.hasOperationalCustody(
                    state, EquipmentPhysicalAuthority.container(intent))
                && EquipmentServiceBoundary.serviceAvailable(state, intent) && EquipmentServiceBoundary.serviceStation(state, intent)
                .map(station -> bodyAtAssignedStation(resident, station.support())).orElse(false);
    }
    /** A positively unused retained attempt still needs real reach and storage custody. */
    static boolean readyForInspection(FrontierWorldState state, PhysicalIntent intent, Villager resident) {
        EquipmentServiceBoundary.validateInspection(state, intent);
        // Inspecting an already applied postimage needs no new effect. Retrying an
        // unchanged preimage does: RELEASED/CHECKPOINTED cannot authorize another write.
        if (!io.farfrontier.palemirror.frontier.v3.model.ReferenceContainerCustody.hasOperationalCustody(
                state, EquipmentPhysicalAuthority.container(intent))) return false;
        var surface = state.inventory().surfaces().get(EquipmentPhysicalAuthority.container(intent));
        if (surface == null || !surface.fixed()) return false;
        try {
            return EquipmentServiceBoundary.serviceStation(state, intent)
                    .filter(station -> BlockInteractionReach.VANILLA_ADULT_PEDESTRIAN.contains(station, surface.position())
                            && bodyAtAssignedStation(resident, station.support())).isPresent();
        } catch (IllegalArgumentException unavailableAccess) {
            // No current physical port means defer this retry; already observed results need no port.
            return false;
        }
    }
    static boolean bodyAtAssignedStation(Villager resident, BlockPosition support) {
        double dx = resident.getX() - (support.x() + 0.5D);
        double dy = resident.getY() - (support.y() + 1.0D);
        double dz = resident.getZ() - (support.z() + 0.5D);
        return dx * dx + dy * dy + dz * dz <= STATION_BODY_RADIUS_SQUARED;
    }
}
