package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.FrontierPayload;
import io.farfrontier.palemirror.frontier.v3.kernel.PayloadCodec;
import io.farfrontier.palemirror.frontier.v3.model.*;

final class BakeryStorageRetargetedCodec implements PayloadCodec {
    @Override public String type() { return "frontier.bakery_storage_retargeted"; }
    @Override public byte[] encode(FrontierPayload payload) {
        var value = (BakeryStorageRetargeted) payload;
        return FrontierPayloadIO.encodePayload(out -> {
            FrontierValueCodec.writeSubject(out, value.jobId()); out.writeInt(value.phase().wireTag());
            FrontierValueCodec.writeSubject(out, value.previousContainer());
            FrontierValueCodec.writeSubject(out, value.destinationContainer());
            ActorExecutionStateCodec.writeId(out, value.executionId());
            PedestrianRouteReceiptCodec.write(out, value.plannedRoute());
        });
    }
    @Override public FrontierPayload decode(byte[] bytes) {
        return FrontierPayloadIO.decodePayload(bytes, in -> new BakeryStorageRetargeted(
                FrontierValueCodec.readSubject(in).value(), StationWorkState.Phase.fromWireTag(in.readInt()),
                FrontierValueCodec.readSubject(in).value(), FrontierValueCodec.readSubject(in).value(),
                ActorExecutionStateCodec.readId(in), PedestrianRouteReceiptCodec.read(in)));
    }
}
