package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.FrontierPayload;
import io.farfrontier.palemirror.frontier.v3.kernel.PayloadCodec;
import io.farfrontier.palemirror.frontier.v3.model.ResidentMealColdSeatReselected;
import io.farfrontier.palemirror.frontier.v3.model.seating.SeatPlace;

final class ResidentMealColdSeatReselectionCodec implements PayloadCodec {
    @Override public String type() { return ResidentMealColdSeatReselected.TYPE; }

    @Override public byte[] encode(FrontierPayload payload) {
        var e = (ResidentMealColdSeatReselected) payload;
        return FrontierPayloadIO.encodePayload(out -> {
            ActorExecutionStateCodec.writeId(out, e.execution());
            out.writeLong(e.revision());
            ActorLocationCodec.writeBody(out, e.origin());
            FrontierValueCodec.writeSubject(out, e.previous().buildingId());
            out.writeUTF(e.previous().localId());
            out.writeUTF(e.destination().localId());
            PedestrianRouteReceiptCodec.write(out, e.route());
        });
    }

    @Override public FrontierPayload decode(byte[] bytes) {
        return FrontierPayloadIO.decodePayload(bytes, in -> {
            var execution = ActorExecutionStateCodec.readId(in);
            long revision = in.readLong();
            var origin = ActorLocationCodec.readBody(in);
            var building = FrontierValueCodec.readSubject(in).value();
            var previous = new SeatPlace.Id(building, in.readUTF());
            var next = new SeatPlace.Id(building, in.readUTF());
            return new ResidentMealColdSeatReselected(execution, revision, previous, origin, next,
                    PedestrianRouteReceiptCodec.read(in));
        });
    }
}
