package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.io.*;
import java.util.Optional;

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
                out.writeByte(1); ActorSupplyVisitCodec.write(out, new ActorSupplyVisit(transfer.access().activity().execution(), transfer.target().subject(), transfer.order(), Optional.empty()));
                ResourceStockSourceCodec.source(out, transfer.source());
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
                var visit = ActorSupplyVisitCodec.read(in);
                if (!visit.economicOwner().equals(target.subject()) || !visit.execution().equals(access.activity().execution())
                        || visit.pending().isPresent() || !(visit.order() instanceof ActorContainerItemOrder order))
                    throw new IOException("COLD supply declaration changed its role or became physical");
                yield new ResourceStockColdChange.Transfer(target, operation, access, actor, order, ResourceStockSourceCodec.source(in));
            }
            case 2 -> new ResourceStockColdChange.Consume(target, operation, access, actor, FungibleResourceStateCodec.readAccount(in), ShipmentStateCodec.lots(in));
            default -> throw new IOException("unknown COLD stock consequence");
        };
    }
}
