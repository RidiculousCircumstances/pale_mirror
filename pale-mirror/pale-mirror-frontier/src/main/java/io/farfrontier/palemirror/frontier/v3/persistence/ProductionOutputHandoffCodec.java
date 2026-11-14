package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.FrontierPayload;
import io.farfrontier.palemirror.frontier.v3.kernel.PayloadCodec;
import io.farfrontier.palemirror.frontier.v3.model.ProductionOutputHandoffChanged;

final class ProductionOutputHandoffCodec implements PayloadCodec {
    @Override public String type(){return ProductionOutputHandoffChanged.TYPE;}
    @Override public byte[] encode(FrontierPayload payload) {
        var value=(ProductionOutputHandoffChanged)payload;
        return FrontierWorldPayloadCodecs.encodeProduction(out->{
            ProductionOutputCodec.manufactured(out,value.request());out.writeByte(switch(value.stage()){case ACKNOWLEDGED->1;case DEPARTED->2;});
            ResidentAuthorityCodec.owner(out,value.receiver());out.writeLong(value.equipmentRevision());
        });
    }
    @Override public FrontierPayload decode(byte[] bytes) {
        return FrontierWorldPayloadCodecs.decodeProduction(bytes,in->new ProductionOutputHandoffChanged(ProductionOutputCodec.manufactured(in),
                switch(in.readUnsignedByte()){case 1->ProductionOutputHandoffChanged.Stage.ACKNOWLEDGED;case 2->ProductionOutputHandoffChanged.Stage.DEPARTED;
                    default->throw new IllegalArgumentException("unknown production output handoff stage");},ResidentAuthorityCodec.owner(in),in.readLong()));
    }
}
