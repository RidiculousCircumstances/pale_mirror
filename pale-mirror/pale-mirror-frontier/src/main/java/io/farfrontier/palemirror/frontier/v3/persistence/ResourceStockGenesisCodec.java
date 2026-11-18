package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.ownership.ResourceStockGenesis;
import java.io.*;
import java.util.*;

/** Immutable registration bytes for finite stock input; no runtime stock is copied back to the old world. */
public final class ResourceStockGenesisCodec {
    private ResourceStockGenesisCodec() { }
    public static byte[] encode(List<ResourceStockGenesis> stock) {
        try(var bytes=new ByteArrayOutputStream();var out=new DataOutputStream(bytes)) {
            out.writeByte(3);out.writeInt(stock.size());
            for(var seed:stock.stream().sorted(Comparator.comparing(ResourceStockGenesis::settlement)).toList()) {
                TransportFleetStateCodec.write(out, new io.farfrontier.palemirror.frontier.v3.model.expedition.TransportFleet(seed.mobile()));
                CombatWire.id(out,seed.settlement());FungibleResourceStateCodec.write(out,seed.resources());out.writeInt(seed.sources().size());
                for(var source:seed.sources().stream().sorted(Comparator.comparing(value->value.container().id())).toList()) {
                    ContainerRecordStateCodec.write(out,Map.of(source.container().id(),source.container()));
                    FrontierWorldStateCodec.writePosition(out,source.surface().position());out.writeByte(source.surface().status().wireTag());
                    PhysicalReplicaCustodyPayloadCodecs.writeLease(out,source.custody());
                }
            }
            out.flush();return bytes.toByteArray();
        }catch(IOException failure){throw new UncheckedIOException(failure);}
    }
}
