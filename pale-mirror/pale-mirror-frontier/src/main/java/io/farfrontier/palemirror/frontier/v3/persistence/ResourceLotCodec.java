package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.ResourceLot;
import java.io.*;
import java.util.ArrayList;

/** A retained lot value shared by work preparation and resource adoption. */
final class ResourceLotCodec {
    private ResourceLotCodec() { }
    static void write(DataOutputStream out, ResourceLot part) throws IOException {
        out.writeUTF(part.id().value()); out.writeUTF(part.economicOwnerId().value()); out.writeUTF(part.itemKind()); out.writeInt(part.quantity()); out.writeUTF(part.provenance());
        out.writeInt(part.lineage().size()); for (var id : part.lineage()) out.writeUTF(id.value());
    }
    static ResourceLot read(DataInputStream in) throws IOException {
        var id = new SubjectId(in.readUTF()); var home = new SubjectId(in.readUTF()); var kind = in.readUTF(); int quantity = in.readInt(); String provenance = in.readUTF();
        int count = in.readInt(); if (count < 0 || count > ResourceLot.MAX_LINEAGE) throw new IOException("retained lot lineage bound");
        var lineage = new ArrayList<SubjectId>(); for (int i = 0; i < count; i++) lineage.add(new SubjectId(in.readUTF()));
        return new ResourceLot(id, home, kind, quantity, provenance, lineage);
    }
}
