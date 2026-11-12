package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.Villager;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;

/** Exact equipment's native boundary. It accepts an already durable intent, never a world or a job selector. */
final class FrontierV3EquipmentTransferOperation {
    record Transfer(FrontierV3OperationReceipt.Declaration declaration,
            List<FrontierV3MinecraftOperation.Participant> participants, FrontierV3EquipmentItemTransfer stacks) {
        FrontierV3MinecraftOperation.Result apply(ServerLevel level, BooleanSupplier admitted) {
            return FrontierV3MinecraftOperation.applyDeferred(level, declaration, participants,
                    () -> admitted.getAsBoolean() && stacks.before(), FrontierV3NativeEffect.observed(stacks::apply), stacks::after);
        }
    }
    private FrontierV3EquipmentTransferOperation() { }

    static Transfer prepare(ServerLevel level, WorldId world, PhysicalIntent intent, ExactItemStack item,
            InventoryCustody.ContainerSlot slot, FrontierV3PhysicalContainer storage, Villager resident, long bodyEpoch, long storageEpoch) {
        var body = FrontierV3ActorCarrierComposition.declaredBy(resident).orElseThrow();
        var actor = EquipmentServiceBoundary.capability(intent).actorId(intent);
        if (intent.kind() != PhysicalIntentKind.EQUIPMENT_ISSUE && intent.kind() != PhysicalIntentKind.EQUIPMENT_RETURN
                || !storage.containerId().equals(slot.containerId()) || !storage.declared()
                || slot.slot() >= storage.inventory().getContainerSize()
                || !intent.roles().require(PhysicalIntentSubjectRole.EQUIPMENT).equals(item.id())
                || !EquipmentPhysicalAuthority.container(intent).equals(slot.containerId()) || bodyEpoch < 1 || storageEpoch < 1
                || resident.level() != level || !body.actorId().equals(actor) || body.epoch() != bodyEpoch
                || body.kind() != ActorKind.RESIDENT || body.owner() != FrontierV3ActorCarrierComposition.Owner.ACTOR_BODY
                || body.representation() != FrontierV3ActorCarrierComposition.Representation.LIVE_BODY
                || !(intent.kind() == PhysicalIntentKind.EQUIPMENT_ISSUE ? item.custody().equals(slot)
                    : item.custody().equals(new InventoryCustody.Actor(actor)))
                || !resident.getUUID().equals(io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId.entityId(world, actor)))
            throw new IllegalArgumentException("equipment operation lacks its exact native item, body and storage participants");
        var direction = intent.kind() == PhysicalIntentKind.EQUIPMENT_ISSUE ? ActorContainerItemOrder.Direction.TAKE : ActorContainerItemOrder.Direction.PLACE;
        var normalized = new PhysicalIntentPrepared(intent.withStatus(PhysicalIntentStatus.PREPARED, Optional.empty()));
        var fingerprint = new CompoundTag(); fingerprint.putString("intent", FrontierV3OperationConfirmation.fingerprint(normalized));
        fingerprint.put("item", FrontierV3ExactItemPresentation.materializedStack(item).save(level.registryAccess()));
        fingerprint.putInt("slot", slot.slot()); fingerprint.putLong("bodyEpoch", bodyEpoch); fingerprint.putLong("storageEpoch", storageEpoch);
        var participants = List.of(storage.persistence().get(), FrontierV3OperationEntityParticipant.current(resident, bodyEpoch));
        var declaration = new FrontierV3OperationReceipt.Declaration(FrontierV3OperationReceipt.Protocol.EQUIPMENT_TRANSFER,
                intent.causeSubjectId(), intent.id().value(), FrontierV3OperationFingerprint.of(fingerprint),
                participants.stream().map(FrontierV3MinecraftOperation.Participant::identity).collect(java.util.stream.Collectors.toSet()));
        return new Transfer(declaration, participants, new FrontierV3EquipmentItemTransfer(storage.inventory(), resident, item, slot, direction));
    }
}
