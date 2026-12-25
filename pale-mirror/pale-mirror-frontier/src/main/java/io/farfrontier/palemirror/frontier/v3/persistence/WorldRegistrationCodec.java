package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.ownership.WorldRegistration;
import java.io.*;
import java.util.UUID;

/** Closed current-format registration. No Java serialization, legacy save adoption or inferred owner. */
public final class WorldRegistrationCodec {
    private WorldRegistrationCodec() { }
    public static byte[] encode(WorldRegistration value) {
        try {
            var bytes = new ByteArrayOutputStream();
            try (var out = new DataOutputStream(bytes)) {
                out.writeByte(1); ResidentAuthorityCodec.owner(out, value.owner());
                out.writeLong(value.incarnation().getMostSignificantBits()); out.writeLong(value.incarnation().getLeastSignificantBits());
                out.writeLong(value.seed()); out.writeUTF(value.bootstrapSha256());
            }
            if (bytes.size() > 4096) throw new IllegalArgumentException("world registration size bound");
            return bytes.toByteArray();
        } catch (IOException failure) { throw new UncheckedIOException(failure); }
    }
    public static WorldRegistration decode(byte[] bytes) {
        if (bytes.length > 4096) throw new IllegalArgumentException("world registration size bound");
        try (var in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            if (in.readUnsignedByte() != 1) throw new IOException("unsupported world registration format; create a new world");
            var value = new WorldRegistration(ResidentAuthorityCodec.owner(in), new UUID(in.readLong(), in.readLong()), in.readLong(), in.readUTF());
            if (in.available() != 0) throw new IOException("trailing world registration bytes");
            return value;
        } catch (IOException failure) { throw new UncheckedIOException(failure); }
    }
}
