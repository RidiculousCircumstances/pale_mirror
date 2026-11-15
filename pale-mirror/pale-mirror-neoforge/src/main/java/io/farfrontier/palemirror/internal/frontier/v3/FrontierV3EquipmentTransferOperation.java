package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.ExactEquipmentChange;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.Villager;
import java.util.List;
import java.util.function.BooleanSupplier;

/** Exact equipment's native boundary. It accepts an already durable handoff, never a world or a job selector. */
final class FrontierV3EquipmentTransferOperation {
    record Transfer(FrontierV3OperationReceipt.Declaration declaration,
            List<FrontierV3MinecraftOperation.Participant> participants, FrontierV3EquipmentItemTransfer stacks) {
        FrontierV3MinecraftOperation.Result apply(ServerLevel level, BooleanSupplier admitted) {
            return FrontierV3MinecraftOperation.apply(level, declaration, participants,
                    () -> admitted.getAsBoolean() && stacks.before(), FrontierV3NativeEffect.observed(stacks::apply), stacks::after);
        }
    }
    private FrontierV3EquipmentTransferOperation() { }

    static Transfer prepare(ServerLevel level, ExactEquipmentChange.Transfer request, FrontierV3PhysicalContainer storage, Villager resident) {
        var item = request.expectedItem(); var slot = request.slot(); var direction = request.visit().direction();
        var actor = request.actuation().body().actorId(); long bodyEpoch = request.actuation().body().physicalEpoch();
        var body = FrontierV3ActorCarrierComposition.declaredBy(resident).orElseThrow();
        if (!storage.containerId().equals(slot.containerId()) || !storage.declared()
                || slot.slot() >= storage.inventory().getContainerSize()
                || resident.level() != level || !body.actorId().equals(actor) || body.epoch() != bodyEpoch
                || body.kind() != ActorKind.RESIDENT || body.owner() != FrontierV3ActorCarrierComposition.Owner.ACTOR_BODY
                || body.representation() != FrontierV3ActorCarrierComposition.Representation.LIVE_BODY
                || !(direction == ActorContainerItemOrder.Direction.TAKE ? item.custody().equals(slot)
                    : item.custody().equals(new InventoryCustody.Actor(actor)))
                || !resident.getUUID().equals(io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId.entityId(request.target().world(), actor)))
            throw new IllegalArgumentException("equipment operation lacks its exact native item, body and storage participants");
        var participants = List.of(storage.persistence().get(), FrontierV3OperationEntityParticipant.current(resident, bodyEpoch));
        var declaration = new FrontierV3OperationReceipt.Declaration(FrontierV3OperationReceipt.Protocol.OWNED_EQUIPMENT_TRANSFER,
                request.target().subject(), key(request), fingerprint(level, request),
                participants.stream().map(FrontierV3MinecraftOperation.Participant::identity).collect(java.util.stream.Collectors.toSet()));
        return new Transfer(declaration, participants, new FrontierV3EquipmentItemTransfer(storage.inventory(), resident, item, slot, direction));
    }
    static String key(ExactEquipmentChange.Transfer request) {
        var operation = request.operation(); var producer = operation.producer();
        return producer.world().value() + "|" + producer.kind().wireTag() + "|" + producer.subject().value() + "|" + operation.kind().wireTag() + "|" + operation.sequence();
    }
    static String fingerprint(ServerLevel level, ExactEquipmentChange.Transfer request) {
        var fingerprint = new CompoundTag();
        fingerprint.putByteArray("request", io.farfrontier.palemirror.frontier.v3.persistence.ExactEquipmentCodec.event(request));
        fingerprint.put("item", FrontierV3ExactItemPresentation.materializedStack(request.expectedItem()).save(level.registryAccess()));
        return FrontierV3OperationFingerprint.of(fingerprint);
    }
}
