package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.io.*;
import java.util.*;

/** Typed output assignment and immutable creation request, shared by producer and resource journal codecs. */
final class ProductionOutputCodec {
    private ProductionOutputCodec() { }
    private static void bytes(DataOutputStream out,byte[] bytes)throws IOException {out.writeInt(bytes.length);out.write(bytes);}
    private static byte[] bytes(DataInputStream in)throws IOException {
        int size=in.readInt();if(size<1 || size>512*1024 || size>in.available())throw new IOException("production output member size bound");return in.readNBytes(size);
    }
    static void authority(DataOutputStream out,ProductionOutputAuthority value)throws IOException {
        switch(value) {
            case ProductionOutputAuthority.KernelInventory ignored->out.writeByte(1);
            case ProductionOutputAuthority.Independent independent->{out.writeByte(2);bytes(out,WorldRegistrationCodec.encode(independent.world()));ResidentAuthorityCodec.owner(out,independent.producer());}
        }
    }
    static ProductionOutputAuthority authority(DataInputStream in)throws IOException {
        return switch(in.readUnsignedByte()) {
            case 1->new ProductionOutputAuthority.KernelInventory();
            case 2->new ProductionOutputAuthority.Independent(WorldRegistrationCodec.decode(bytes(in)),ResidentAuthorityCodec.owner(in));
            default->throw new IOException("unknown station output authority");
        };
    }
    static void manufactured(DataOutputStream out,ManufacturedEquipmentOrigin value)throws IOException {
        authority(out,value.authority());ProductionOperationCodec.write(out,value.operation());
        bytes(out,new ProductionStationRecipeCodec().encode(value.completion()));
        ContainerRecordStateCodec.write(out,Map.of(value.container().id(),value.container()));
        FrontierWorldStateCodec.writePosition(out,value.surface().position());out.writeByte(value.surface().status().wireTag());
        out.writeBoolean(value.physicalCustody().isPresent());if(value.physicalCustody().isPresent())PhysicalReplicaCustodyPayloadCodecs.writeLease(out,value.physicalCustody().orElseThrow());
    }
    static ManufacturedEquipmentOrigin manufactured(DataInputStream in)throws IOException {
        var authority=authority(in);
        if(!(authority instanceof ProductionOutputAuthority.Independent independent))throw new IOException("manufactured item has no independent output authority");
        var operation=ProductionOperationCodec.read(in);var completion=(ProductionStationRecipeChanged)new ProductionStationRecipeCodec().decode(bytes(in));
        var containers=ContainerRecordStateCodec.read(in);if(containers.size()!=1)throw new IOException("manufactured item has no exact single provider");
        var provider=containers.values().iterator().next();var surface=new ContainerSurface(provider.id(),FrontierWorldStateCodec.readPosition(in),
                FrontierWireTags.require(ContainerSurfaceStatus.class,in.readUnsignedByte()));
        var custody=in.readBoolean()?Optional.of(PhysicalReplicaCustodyPayloadCodecs.readLease(in)):Optional.<PhysicalCustodyLease>empty();
        return new ManufacturedEquipmentOrigin(independent,operation,completion,provider,surface,custody);
    }
    static void station(DataOutputStream out, StationEquipmentOrigin value) throws IOException {
        authority(out, value.authority()); ProductionOperationCodec.write(out, value.operation()); StationStockCodec.use(out, value.completion());
        ContainerRecordStateCodec.write(out, Map.of(value.container().id(), value.container()));
        FrontierWorldStateCodec.writePosition(out, value.surface().position()); out.writeByte(value.surface().status().wireTag());
        out.writeBoolean(value.physicalCustody().isPresent());
        if (value.physicalCustody().isPresent()) PhysicalReplicaCustodyPayloadCodecs.writeLease(out, value.physicalCustody().orElseThrow());
    }
    static StationEquipmentOrigin station(DataInputStream in) throws IOException {
        var assignment = authority(in); var operation = ProductionOperationCodec.read(in); var consequence = StationStockCodec.use(in);
        if (!(assignment instanceof ProductionOutputAuthority.Independent independent) || !(consequence instanceof StationStockUse.Manufacture manufacture))
            throw new IOException("station equipment lacks its owned output assignment or exact manufacture");
        var containers = ContainerRecordStateCodec.read(in); if (containers.size() != 1) throw new IOException("station equipment provider count");
        var provider = containers.values().iterator().next();
        var surface = new ContainerSurface(provider.id(), FrontierWorldStateCodec.readPosition(in), FrontierWireTags.require(ContainerSurfaceStatus.class, in.readUnsignedByte()));
        var custody = in.readBoolean() ? Optional.of(PhysicalReplicaCustodyPayloadCodecs.readLease(in)) : Optional.<PhysicalCustodyLease>empty();
        return new StationEquipmentOrigin(independent, operation, manufacture, provider, surface, custody);
    }
    static void produced(DataOutputStream out, ProducedEquipmentOrigin value) throws IOException {
        switch (value) {
            case ManufacturedEquipmentOrigin legacy -> { out.writeByte(1); manufactured(out, legacy); }
            case StationEquipmentOrigin owned -> { out.writeByte(2); station(out, owned); }
        }
    }
    static ProducedEquipmentOrigin produced(DataInputStream in) throws IOException {
        return switch (in.readUnsignedByte()) {
            case 1 -> manufactured(in); case 2 -> station(in);
            default -> throw new IOException("unknown producer origin");
        };
    }
    static void admission(DataOutputStream out,Optional<ProductionOutputAdmission> value)throws IOException {
        out.writeBoolean(value.isPresent());if(value.isPresent()){produced(out,value.orElseThrow().request());out.writeBoolean(value.orElseThrow().acknowledged());}
    }
    static Optional<ProductionOutputAdmission> admission(DataInputStream in)throws IOException {
        return in.readBoolean()?Optional.of(new ProductionOutputAdmission(produced(in),in.readBoolean())):Optional.empty();
    }
}
