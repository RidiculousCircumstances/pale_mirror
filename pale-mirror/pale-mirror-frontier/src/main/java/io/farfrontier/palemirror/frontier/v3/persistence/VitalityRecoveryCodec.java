package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.VitalityRecovery;
import java.io.*;

/** Shared body recovery wire grammar, independent of the requesting activity. */
public final class VitalityRecoveryCodec {
    private VitalityRecoveryCodec() { }
    public static void readWrite(DataOutputStream out, VitalityRecovery value) throws IOException {
        ResidentAuthorityCodec.owner(out, value.source()); ResidentAuthorityCodec.owner(out, value.target());
        out.writeUTF(value.operation().value()); out.writeLong(value.before().raw()); out.writeLong(value.after().raw());
        out.writeLong(value.maximum().raw()); out.writeLong(value.throughTick());
    }
    public static VitalityRecovery readWrite(DataInputStream in) throws IOException {
        return new VitalityRecovery(ResidentAuthorityCodec.owner(in), ResidentAuthorityCodec.owner(in), new CommandId(in.readUTF()),
                new FixedScalar(in.readLong()), new FixedScalar(in.readLong()), new FixedScalar(in.readLong()), in.readLong());
    }
}
