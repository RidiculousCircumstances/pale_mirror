package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.ownership.ExactEquipmentGenesis;
import java.io.*;
import java.util.*;

/** Stable registration bytes; no mutable item publication or inferred native custody. */
public final class ExactEquipmentGenesisCodec {
    private ExactEquipmentGenesisCodec() { }
    public static byte[] encode(List<ExactEquipmentGenesis> equipment) {
        try {
            var bytes = new ByteArrayOutputStream();
            try (var out = new DataOutputStream(bytes)) {
                out.writeByte(1); out.writeInt(equipment.size());
                for (var seed : equipment.stream().sorted(Comparator.comparing(value -> value.item().id())).toList()) {
                    ExactItemStateCodec.write(out, seed.item()); ContainerRecordStateCodec.write(out, Map.of(seed.container().id(), seed.container()));
                    FrontierWorldStateCodec.writePosition(out, seed.surface().position()); out.writeByte(seed.surface().status().wireTag());
                    var lease = seed.custody(); out.writeUTF(lease.scopeId().value()); out.writeUTF(lease.objectId().value()); out.writeUTF(lease.providerId().value());
                    out.writeLong(lease.authorityEpoch()); out.writeLong(lease.expectedCanonicalRevision()); out.writeLong(lease.expectedReplicaRevision());
                    out.writeByte(lease.status().wireTag());
                }
            }
            return bytes.toByteArray();
        } catch (IOException error) { throw new UncheckedIOException(error); }
    }
}
