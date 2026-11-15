package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.io.*;
import java.util.*;

/** Reuses the declared geography codec; events contain only one bounded admission. */
public final class LandUseOwnerCodec {
    private static final int FORMAT = 1, MAX_BYTES = 8 * 1024 * 1024;
    private LandUseOwnerCodec() { }
    public static byte[] snapshot(LandUseOwnerState state) {
        return write(out -> { ResidentAuthorityCodec.owner(out, state.owner()); SiteUseStateCodec.write(out, state.rights()); });
    }
    public static LandUseOwnerState snapshot(byte[] bytes) {
        return read(bytes, in -> new LandUseOwnerState(ResidentAuthorityCodec.owner(in), SiteUseStateCodec.read(in)));
    }
    public static byte[] event(LandUseOwnerState.Admit event) {
        return write(out -> { CombatWire.id(out, event.home()); out.writeInt(event.areas().size());
            for (var entry : event.areas().entrySet().stream().sorted(Comparator.comparingInt((Map.Entry<SiteUseState.Operation, Set<SubjectId>> value) -> value.getKey().kind().wireTag()).thenComparing(value -> value.getKey().id())).toList()) {
                out.writeByte(entry.getKey().kind().wireTag()); CombatWire.id(out, entry.getKey().id()); out.writeInt(entry.getValue().size());
                for (var area : entry.getValue().stream().sorted().toList()) CombatWire.id(out, area);
            }
        });
    }
    public static LandUseOwnerState.Admit event(byte[] bytes) {
        return read(bytes, in -> { var home = CombatWire.id(in); int count = UnitGroupStateCodec.count(in, 16);
            var values = new LinkedHashMap<SiteUseState.Operation, Set<SubjectId>>();
            for (int i = 0; i < count; i++) {
                var operation = new SiteUseState.Operation(SiteUseState.Kind.require(in.readUnsignedByte()), CombatWire.id(in));
                int size = UnitGroupStateCodec.count(in, SiteUseState.MAX_AREAS); var areas = new HashSet<SubjectId>();
                for (int j = 0; j < size; j++) if (!areas.add(CombatWire.id(in))) throw new IOException("duplicate land area");
                if (values.putIfAbsent(operation, areas) != null) throw new IOException("duplicate land operation");
            }
            return new LandUseOwnerState.Admit(home, values);
        });
    }
    private interface Writer { void write(DataOutputStream out) throws IOException; }
    private interface Reader<T> { T read(DataInputStream in) throws IOException; }
    private static byte[] write(Writer writer) {
        try { var bytes = new ByteArrayOutputStream(); try (var out = new DataOutputStream(bytes)) { out.writeByte(FORMAT); writer.write(out); }
            if (bytes.size() > MAX_BYTES) throw new IOException("land payload bound"); return bytes.toByteArray(); }
        catch (IOException invalid) { throw new IllegalArgumentException("cannot encode land", invalid); }
    }
    private static <T> T read(byte[] bytes, Reader<T> reader) {
        if (bytes.length < 1 || bytes.length > MAX_BYTES) throw new IllegalArgumentException("land payload bound");
        try (var in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            if (in.readUnsignedByte() != FORMAT) throw new IOException("land format"); var value = reader.read(in);
            if (in.available() != 0) throw new IOException("trailing land bytes"); return value;
        } catch (IOException invalid) { throw new IllegalArgumentException("cannot decode land", invalid); }
    }
}
