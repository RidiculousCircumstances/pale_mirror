package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.FixedScalar;
import io.farfrontier.palemirror.frontier.v3.api.FrontierPayload;
import io.farfrontier.palemirror.frontier.v3.api.SceneLeaseId;
import io.farfrontier.palemirror.frontier.v3.kernel.PayloadCodec;
import io.farfrontier.palemirror.frontier.v3.model.*;

import java.util.List;
import java.util.UUID;

final class BakeryHotHandReleaseCodec implements PayloadCodec {
    @Override public String type() { return "frontier.bakery_hot_hand_release"; }
    @Override public byte[] encode(FrontierPayload payload) {
        BakeryHotHandRelease value = (BakeryHotHandRelease) payload;
        PhysicalStackAddress.ActorHand address = (PhysicalStackAddress.ActorHand) value.observedHand().address();
        return FrontierPayloadIO.encodePayload(output -> {
            FrontierValueCodec.writeSubject(output, value.jobId());
            FrontierValueCodec.writeSubject(output, value.actorAccountId());
            output.writeLong(value.actorEpoch());
            FrontierValueCodec.writeSubject(output, address.actorId());
            FrontierValueCodec.writeString(output, address.entityId().toString());
            FrontierValueCodec.writeString(output, value.observedHand().itemKind());
            output.writeByte(value.observedHand().quantity());
            FrontierValueCodec.writeString(output, value.sceneRelease().leaseId().value());
            if (value.sceneRelease().members().size() != 1) throw new IllegalArgumentException("bakery release needs one observed baker");
            SceneMemberPosition member = value.sceneRelease().members().getFirst();
            FrontierValueCodec.writeSubject(output, member.actorId());
            output.writeInt(member.body().x()); output.writeInt(member.body().y()); output.writeInt(member.body().z());
            output.writeLong(member.health().raw());
        });
    }
    @Override public FrontierPayload decode(byte[] bytes) {
        return FrontierPayloadIO.decodePayload(bytes, input -> {
            var job = FrontierValueCodec.readSubject(input).value();
            var account = FrontierValueCodec.readSubject(input).value();
            long epoch = input.readLong();
            var hand = new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ActorHand(
                    FrontierValueCodec.readSubject(input).value(),
                    UUID.fromString(FrontierValueCodec.readString(input)), ActorContainerItemOrder.Hand.MAIN),
                    FrontierValueCodec.readString(input), input.readUnsignedByte());
            var scene = new SceneLeaseId(FrontierValueCodec.readString(input));
            var actor = FrontierValueCodec.readSubject(input).value();
            var body = new BodyPosition(input.readInt(), input.readInt(), input.readInt());
            var member = new SceneMemberPosition(actor, body, new FixedScalar(input.readLong()));
            return new BakeryHotHandRelease(job, account, epoch, hand, new SceneLeaseReleased(scene, List.of(member)));
        });
    }
}
