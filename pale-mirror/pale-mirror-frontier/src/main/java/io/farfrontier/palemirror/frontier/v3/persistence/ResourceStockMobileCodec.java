package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.io.*;
import static io.farfrontier.palemirror.frontier.v3.persistence.CombatWire.id;

/** Current mobile source evidence; the enclosing transfer retains its own grant and preimage. */
final class ResourceStockMobileCodec {
    private ResourceStockMobileCodec() { }
    static void write(DataOutputStream out, ResourceStockMobileAccess value) throws IOException {
        var source = value.source(); var body = ActorBodyOwnerCodec.snapshot(source.carrier().authority()); out.writeInt(body.length); out.write(body);
        out.writeLong(source.epoch()); id(out, source.custody().containerId()); out.writeInt(source.slots()); ResidentAuthorityCodec.grant(out, value.donor());
    }
    static ResourceStockMobileAccess read(DataInputStream in) throws IOException {
        int n = in.readInt(); if (n < 1 || n > 32 * 1024 * 1024) throw new IOException("mobile source body witness bound");
        var bytes = in.readNBytes(n); if (bytes.length != n) throw new IOException("truncated mobile source body witness");
        var body = ActorBodyOwnerCodec.snapshot(bytes); var actor = new ResourceStockLayout.Actor(new ActorBodyId(body.body().owner().subject(), in.readLong()), body);
        var attached = new ResourceStockLayout.Attached(actor, new ResourceCustody.Container(id(in)), in.readInt());
        return new ResourceStockMobileAccess(attached, ResidentAuthorityCodec.grant(in));
    }
}
