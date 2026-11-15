package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.io.*;
import java.util.*;

final class ResourceExtractionCodec {
    private ResourceExtractionCodec() { }
    static void write(DataOutputStream out, ResourceExtractionAccrued value) throws IOException {
        ResidentAuthorityCodec.owner(out, value.target()); ResidentAuthorityCodec.operation(out, value.operation()); ResourceStockCodec.borrow(out, value.access());
        OwnedWorkEffectCodec.write(out, value.effect()); out.writeUTF(value.output().itemKind()); out.writeInt(value.output().quantity());
        var part = value.part(); out.writeUTF(part.id().value()); out.writeUTF(part.economicOwnerId().value()); out.writeUTF(part.itemKind()); out.writeInt(part.quantity()); out.writeUTF(part.provenance());
        out.writeInt(part.lineage().size()); for (var id : part.lineage()) out.writeUTF(id.value());
        out.writeUTF(value.account().value()); ActorItemSlotCodec.write(out, value.slot()); PhysicalObservationStackCodec.writeStacks(out, value.observed().stream().toList());
    }
    static ResourceExtractionAccrued read(DataInputStream in) throws IOException {
        var owner = ResidentAuthorityCodec.owner(in); var operation = ResidentAuthorityCodec.operation(in); var access = ResourceStockCodec.borrow(in); var effect = OwnedWorkEffectCodec.read(in);
        var output = new BlockExtraction.Output(in.readUTF(), in.readInt());
        var id = new SubjectId(in.readUTF()); var home = new SubjectId(in.readUTF()); var kind = in.readUTF(); int quantity = in.readInt(); String provenance = in.readUTF();
        int count = in.readInt(); if (count < 0 || count > ResourceLot.MAX_LINEAGE) throw new IOException("extraction lineage bound");
        var lineage = new ArrayList<SubjectId>(); for (int i = 0; i < count; i++) lineage.add(new SubjectId(in.readUTF()));
        var part = new ResourceLot(id, home, kind, quantity, provenance, lineage); var account = new SubjectId(in.readUTF()); var slot = ActorItemSlotCodec.read(in);
        var observed = PhysicalObservationStackCodec.readStacks(in); if (observed.size() > 1) throw new IOException("extraction personal stack bound");
        return new ResourceExtractionAccrued(owner, operation, access, effect, output, part, account, slot, observed.stream().findFirst());
    }
}
