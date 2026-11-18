package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.io.*;
import java.util.*;

final class ResourceStockColdCodec {
    private ResourceStockColdCodec() { }
    static void actor(DataOutputStream out, ResourceStockColdChange.Actor actor) throws IOException {
        var body = ActorBodyOwnerCodec.snapshot(actor.state()); out.writeInt(body.length); out.write(body);
        var vacancy = actor.vacancy(); ResidentAuthorityCodec.owner(out, vacancy.owner()); out.writeByte(vacancy.kind().wireTag());
        out.writeLong(vacancy.physicalEpoch()); out.writeLong(vacancy.admissionGeneration()); out.writeLong(vacancy.residenceGeneration());
    }
    static ResourceStockColdChange.Actor actor(DataInputStream in) throws IOException {
        int length = in.readInt(); if (length < 1 || length > 32 * 1024 * 1024) throw new IOException("COLD body witness bound");
        var bytes = in.readNBytes(length); if (bytes.length != length) throw new IOException("truncated COLD body witness");
        var body = ActorBodyOwnerCodec.snapshot(bytes);
        var vacancy = new ActorColdTravel.Vacancy(ResidentAuthorityCodec.owner(in), ActorColdTravel.Vacancy.Kind.require(in.readUnsignedByte()),
                in.readLong(), in.readLong(), in.readLong());
        return new ResourceStockColdChange.Actor(body, vacancy);
    }
    static void change(DataOutputStream out, ResourceStockColdChange value) throws IOException {
        ResidentAuthorityCodec.owner(out, value.target()); ResidentAuthorityCodec.operation(out, value.operation());
        ResourceStockCodec.borrow(out, value.access()); actor(out, value.actor());
        switch (value) {
            case ResourceStockColdChange.Transfer transfer -> {
                out.writeByte(1); ResourceStockCodec.order(out, transfer.access(), transfer.order());
                ResourceStockSourceCodec.source(out, transfer.source()); out.writeBoolean(transfer.capacity().isPresent());
                if (transfer.capacity().isPresent()) capacity(out, transfer.capacity().orElseThrow());
            }
            case ResourceStockColdChange.MobileTransfer transfer -> {
                out.writeByte(3); actor(out, transfer.donor());
                TransportFleetStateCodec.write(out, new io.farfrontier.palemirror.frontier.v3.model.expedition.TransportFleet(Map.of(transfer.asset().actorId(), transfer.asset())));
                ResidentAuthorityCodec.grant(out, transfer.donorGrant()); ResourceStockCodec.order(out, transfer.access(), transfer.order());
            }
            case ResourceStockColdChange.Consume consume -> {
                out.writeByte(2); FungibleResourceStateCodec.writeAccount(out, consume.expected()); ShipmentStateCodec.lots(out, consume.lots());
            }
        }
    }
    static ResourceStockColdChange change(DataInputStream in) throws IOException {
        var target = ResidentAuthorityCodec.owner(in); var operation = ResidentAuthorityCodec.operation(in); var access = ResourceStockCodec.borrow(in); var actor = actor(in);
        return switch (in.readUnsignedByte()) {
            case 1 -> {
                if (!(ResourceStockCodec.order(in, access)
                        instanceof ActorContainerItemOrder order)) throw new IOException("COLD material order has no fixed container");
                var source = ResourceStockSourceCodec.source(in);
                yield new ResourceStockColdChange.Transfer(target, operation, access, actor, order, source, in.readBoolean() ? Optional.of(capacity(in)) : Optional.empty());
            }
            case 3 -> {
                var donor = actor(in); var fleet = TransportFleetStateCodec.read(in);
                if (fleet.assets().size() != 1) throw new IOException("mobile source requires exactly one declared asset");
                var grant = ResidentAuthorityCodec.grant(in);
                if (!(ResourceStockCodec.order(in, access) instanceof ActorContainerItemOrder order)) throw new IOException("mobile transfer requires its declared container");
                yield new ResourceStockColdChange.MobileTransfer(target, operation, access, actor, donor, fleet.assets().values().iterator().next(), grant, order);
            }
            case 2 -> new ResourceStockColdChange.Consume(target, operation, access, actor, FungibleResourceStateCodec.readAccount(in), ShipmentStateCodec.lots(in));
            default -> throw new IOException("unknown COLD stock consequence");
        };
    }
    static void capacity(DataOutputStream out, ColdContainerCapacity value) throws IOException {
        ResidentAuthorityCodec.owner(out, value.publisher()); ResourceStockSourceCodec.source(out, value.source()); out.writeByte(value.layout().capacity()); out.writeByte(value.layout().sections().size());
        for (var entry : new TreeMap<>(value.layout().sections()).entrySet()) {
            out.writeUTF(entry.getKey().value()); out.writeByte(entry.getValue().size()); for (int slot : new TreeSet<>(entry.getValue())) out.writeByte(slot);
        }
        out.writeByte(value.individualSlots().size()); for (int slot : new TreeSet<>(value.individualSlots())) out.writeByte(slot);
    }
    static ColdContainerCapacity capacity(DataInputStream in) throws IOException {
        var publisher = ResidentAuthorityCodec.owner(in); var source = ResourceStockSourceCodec.source(in); int size = in.readUnsignedByte(), count = in.readUnsignedByte();
        if (size < 1 || size > ContainerRecord.MAX_SLOTS || count < 1 || count > size) throw new IOException("COLD capacity section bound");
        var sections = new TreeMap<ContainerSectionId,Set<Integer>>();
        for (int i = 0; i < count; i++) {
            var section = new ContainerSectionId(in.readUTF()); int slots = in.readUnsignedByte(); if (slots < 1 || slots > size) throw new IOException("COLD section slot bound");
            var indices = new HashSet<Integer>(); for (int j = 0; j < slots; j++) if (!indices.add(in.readUnsignedByte())) throw new IOException("duplicate COLD slot");
            if (sections.putIfAbsent(section, indices) != null) throw new IOException("duplicate COLD section");
        }
        int occupied = in.readUnsignedByte(); if (occupied > size) throw new IOException("COLD individual capacity bound");
        var individuals = new HashSet<Integer>(); for (int i = 0; i < occupied; i++) if (!individuals.add(in.readUnsignedByte())) throw new IOException("duplicate individual slot");
        return new ColdContainerCapacity(publisher, source, new ContainerCompartmentLayout(size, sections), individuals);
    }

}
