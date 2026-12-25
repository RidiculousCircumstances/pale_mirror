package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.FrontierPayload;
import io.farfrontier.palemirror.frontier.v3.kernel.PayloadCodec;
import io.farfrontier.palemirror.frontier.v3.model.BakeryInputReallocated;

final class BakeryInputReallocatedCodec implements PayloadCodec {
    @Override public String type() { return "frontier.bakery_input_reallocated"; }
    @Override public byte[] encode(FrontierPayload payload) {
        BakeryInputReallocated value = (BakeryInputReallocated) payload;
        return FrontierPayloadIO.encodePayload(output -> {
            FrontierValueCodec.writeSubject(output, value.jobId());
            FrontierValueCodec.writeSubject(output, value.sourceContainerId());
            FrontierValueCodec.writeSubject(output, value.replacement().itemId());
            ProductionJobStateCodec.writeHold(output, value.replacement());
            ActorExecutionStateCodec.writeId(output, value.executionId());
            PedestrianRouteReceiptCodec.write(output, value.plannedRoute());
        });
    }
    @Override public FrontierPayload decode(byte[] bytes) {
        return FrontierPayloadIO.decodePayload(bytes, input -> new BakeryInputReallocated(
                FrontierValueCodec.readSubject(input).value(),
                FrontierValueCodec.readSubject(input).value(),
                ProductionJobStateCodec.readHold(input, FrontierValueCodec.readSubject(input).value()),
                ActorExecutionStateCodec.readId(input), PedestrianRouteReceiptCodec.read(input)));
    }
}
