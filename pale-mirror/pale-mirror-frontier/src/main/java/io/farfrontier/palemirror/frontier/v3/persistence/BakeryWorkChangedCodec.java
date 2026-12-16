package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.PayloadCodec;
import io.farfrontier.palemirror.frontier.v3.model.BakeryWorkChanged;

final class BakeryWorkChangedCodec implements PayloadCodec {
    @Override public String type() { return "frontier.bakery_work_changed"; }
    @Override public byte[] encode(FrontierPayload payload) {
        var value = (BakeryWorkChanged) payload;
        return FrontierPayloadIO.encodePayload(out -> {
            FrontierValueCodec.writeSubject(out, value.jobId());
            FrontierValueCodec.writeString(out, value.leaseId().value());
            ActorExecutionStateCodec.writeId(out, value.executionId());
            ActorLocationCodec.writeBody(out, value.observedWorker());
            BakeryLabourChangeCodec.write(out, value.change());
        });
    }
    @Override public FrontierPayload decode(byte[] bytes) {
        return FrontierPayloadIO.decodePayload(bytes, in -> new BakeryWorkChanged(
                FrontierValueCodec.readSubject(in).value(),
                new SceneLeaseId(FrontierValueCodec.readString(in)), ActorExecutionStateCodec.readId(in),
                ActorLocationCodec.readBody(in), BakeryLabourChangeCodec.read(in)));
    }
}
