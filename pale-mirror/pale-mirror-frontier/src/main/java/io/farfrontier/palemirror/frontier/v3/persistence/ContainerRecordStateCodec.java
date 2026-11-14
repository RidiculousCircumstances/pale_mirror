package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.ContainerRecord;
import io.farfrontier.palemirror.frontier.v3.model.ContainerPurpose;
import io.farfrontier.palemirror.frontier.v3.model.FungibleContainerLayout;
import io.farfrontier.palemirror.frontier.v3.model.ProductionStationSpec;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import static io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec.*;

/** Versioned container identity and optional declared production-station capability. */
final class ContainerRecordStateCodec {
    private ContainerRecordStateCodec() { }

    static void write(DataOutputStream output, Map<SubjectId, ContainerRecord> containers) throws IOException {
        writeCount(output, containers.size());
        for (ContainerRecord value : containers.values().stream().sorted(Comparator.comparing(ContainerRecord::id)).toList()) {
            writeString(output, value.id().value());
            writeString(output, value.ownerId().value());
            output.writeByte(value.slotCount());
            output.writeByte(value.purpose().wireTag());
            output.writeBoolean(value.productionStation().isPresent());
            if (value.productionStation().isPresent()) {
                ProductionStationSpecCodec.write(output, value.productionStation().orElseThrow());
            }
            output.writeBoolean(value.storage().isPresent());
            if (value.storage().isPresent()) ResourceStoragePolicyCodec.write(output, value.storage().orElseThrow());
            output.writeBoolean(value.storageBlock().isPresent());
            if (value.storageBlock().isPresent()) output.writeByte(value.storageBlock().orElseThrow().wireTag());
            output.writeByte(value.fungibleLayout().slots().size());
            for (var entry : new java.util.TreeMap<>(value.fungibleLayout().slots()).entrySet()) {
                output.writeByte(entry.getKey());
                writeString(output, entry.getValue().itemKind());
                output.writeByte(entry.getValue().quantity());
            }
            output.writeByte(value.independentSlots().size());
            for(var grant:new java.util.TreeMap<>(value.independentSlots()).values())IndependentContainerSlotCodec.write(output,grant);
        }
    }

    static Map<SubjectId, ContainerRecord> read(DataInputStream input) throws IOException {
        Map<SubjectId, ContainerRecord> containers = new LinkedHashMap<>();
        for (int index = 0, count = readCount(input); index < count; index++) {
            SubjectId id = new SubjectId(readString(input));
            SubjectId owner = new SubjectId(readString(input));
            int slots = input.readUnsignedByte();
            ContainerPurpose purpose = ContainerPurpose.fromWireTag(input.readUnsignedByte());
            Optional<ProductionStationSpec> station = Optional.empty();
            if (input.readBoolean()) station = Optional.of(ProductionStationSpecCodec.read(input));
            var storage = input.readBoolean() ? Optional.of(ResourceStoragePolicyCodec.read(input))
                    : Optional.<io.farfrontier.palemirror.frontier.v3.model.ResourceStoragePolicy>empty();
            var provider = input.readBoolean() ? Optional.of(io.farfrontier.palemirror.frontier.v3.model.StorageBlockKind.decode(input.readUnsignedByte()))
                    : Optional.<io.farfrontier.palemirror.frontier.v3.model.StorageBlockKind>empty();
            var placement = new LinkedHashMap<Integer, FungibleContainerLayout.Stack>();
            int placementCount = input.readUnsignedByte();
            if (placementCount > slots) throw new IllegalArgumentException("container placement exceeds capacity");
            for (int entry = 0; entry < placementCount; entry++) {
                int slot = input.readUnsignedByte();
                var stack = new FungibleContainerLayout.Stack(readString(input), input.readUnsignedByte());
                if (placement.put(slot, stack) != null) throw new IllegalArgumentException("duplicate retained container slot");
            }
            var grants=new LinkedHashMap<Integer,io.farfrontier.palemirror.frontier.v3.model.IndependentContainerSlot>();
            int grantCount=input.readUnsignedByte();
            if(grantCount>slots)throw new IOException("delegated container capacity exceeds slots");
            for(int entry=0;entry<grantCount;entry++) {
                var grant=IndependentContainerSlotCodec.read(input);
                if(grants.put(grant.slot().slot(),grant)!=null)throw new IOException("duplicate independent container slot");
            }
            if (containers.put(id, new ContainerRecord(id, owner, slots, purpose, station, storage, provider,
                    new FungibleContainerLayout(placement),grants)) != null)
                throw new IllegalArgumentException("duplicate container id");
        }
        return containers;
    }
}
