package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.PayloadCodec;
import io.farfrontier.palemirror.frontier.v3.model.*;

final class BakerySceneReconciledCodec implements PayloadCodec {
    @Override public String type() { return "frontier.bakery_scene_reconciled"; }
    @Override public byte[] encode(FrontierPayload payload) {
        var value = (BakerySceneReconciled) payload;
        var hand = (PhysicalStackAddress.ActorHand) value.observedHand().address();
        return FrontierPayloadIO.encodePayload(out -> {
            FrontierValueCodec.writeSubject(out, value.jobId());
            FrontierValueCodec.writeString(out, value.leaseId().value());
            out.writeLong(value.leaseRevision()); out.writeLong(value.recoveryEpoch());
            out.writeInt(value.observedBody().x()); out.writeInt(value.observedBody().y()); out.writeInt(value.observedBody().z());
            FrontierValueCodec.writeSubject(out, hand.actorId());
            FrontierValueCodec.writeString(out, hand.entityId().toString());
            FrontierValueCodec.writeString(out, value.observedHand().itemKind()); out.writeInt(value.observedHand().quantity());
        });
    }
    @Override public FrontierPayload decode(byte[] bytes) {
        return FrontierPayloadIO.decodePayload(bytes, in -> new BakerySceneReconciled(
                FrontierValueCodec.readSubject(in).value(), new SceneLeaseId(FrontierValueCodec.readString(in)),
                in.readLong(), in.readLong(), new BodyPosition(in.readInt(), in.readInt(), in.readInt()),
                new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ActorHand(
                        FrontierValueCodec.readSubject(in).value(), java.util.UUID.fromString(FrontierValueCodec.readString(in)),
                        ActorContainerItemOrder.Hand.MAIN), FrontierValueCodec.readString(in), in.readInt())));
    }
}
