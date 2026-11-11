package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.PayloadCodec;
import io.farfrontier.palemirror.frontier.v3.model.*;
import static io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec.*;

final class ProductionStationAutomaticCodec implements PayloadCodec {
    @Override public String type() { return ProductionStationAutomaticStarted.TYPE; }
    @Override public byte[] encode(FrontierPayload payload) {
        var event = (ProductionStationAutomaticStarted) payload;
        return FrontierWorldPayloadCodecs.encodeProduction(out -> {
            writeString(out, event.stationId().value()); out.writeLong(event.machineRevision());
            ProductionOperationCodec.write(out, event.selected().operation());
            out.writeLong(event.selected().epoch()); writeCount(out, event.selected().claims().size());
            for (var claim : event.selected().claims()) FungibleResourceStateCodec.writeClaim(out, claim);
            out.writeLong(event.atTick());
        });
    }
    @Override public FrontierPayload decode(byte[] bytes) {
        return FrontierWorldPayloadCodecs.decodeProduction(bytes, in -> {
            var station = new SubjectId(readString(in)); long revision = in.readLong();
            var operation = ProductionOperationCodec.read(in); long epoch = in.readLong();
            int count = readCount(in); if (count < 1 || count > 64) throw new IllegalArgumentException("automatic input allocation bound exceeded");
            var claims = new java.util.ArrayList<ClaimAllocation>(count);
            for (int index = 0; index < count; index++) claims.add(FungibleResourceStateCodec.readClaim(in));
            return new ProductionStationAutomaticStarted(station, revision,
                    new AutomaticStationProduction.Offer(operation, claims, epoch), in.readLong());
        });
    }
}
