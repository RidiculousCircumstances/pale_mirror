package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.FrontierPayload;
import io.farfrontier.palemirror.frontier.v3.api.SceneLeaseId;
import io.farfrontier.palemirror.frontier.v3.kernel.PayloadCodec;
import io.farfrontier.palemirror.frontier.v3.model.BakeryHotHandMaterialized;
import io.farfrontier.palemirror.frontier.v3.model.FungiblePhysicalObservation;
import io.farfrontier.palemirror.frontier.v3.model.PhysicalStackAddress;

import java.util.UUID;

final class BakeryHotHandMaterializedCodec implements PayloadCodec {
    @Override public String type() { return "frontier.bakery_hot_hand_materialized"; }
    @Override public byte[] encode(FrontierPayload payload) {
        BakeryHotHandMaterialized value = (BakeryHotHandMaterialized) payload;
        PhysicalStackAddress.ActorHand hand = (PhysicalStackAddress.ActorHand) value.observedHand().address();
        return FrontierPayloadIO.encodePayload(output -> {
            FrontierValueCodec.writeSubject(output, value.jobId());
            FrontierValueCodec.writeString(output, value.leaseId().value());
            FrontierValueCodec.writeSubject(output, value.actorAccountId());
            output.writeLong(value.actorEpoch());
            FrontierValueCodec.writeSubject(output, hand.actorId());
            FrontierValueCodec.writeString(output, hand.entityId().toString());
            FrontierValueCodec.writeString(output, value.observedHand().itemKind());
            output.writeByte(value.observedHand().quantity());
        });
    }
    @Override public FrontierPayload decode(byte[] bytes) {
        return FrontierPayloadIO.decodePayload(bytes, input -> new BakeryHotHandMaterialized(
                FrontierValueCodec.readSubject(input).value(),
                new SceneLeaseId(FrontierValueCodec.readString(input)),
                FrontierValueCodec.readSubject(input).value(), input.readLong(),
                new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ActorHand(
                        FrontierValueCodec.readSubject(input).value(),
                        UUID.fromString(FrontierValueCodec.readString(input)),
                        io.farfrontier.palemirror.frontier.v3.model.ActorContainerItemOrder.Hand.MAIN),
                        FrontierValueCodec.readString(input), input.readUnsignedByte())));
    }
}
