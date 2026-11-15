package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.io.*;
import java.util.*;

/** Land changes use the retained field grammar; work portions will carry only their own cell/job delta. */
public final class CultivationOwnerCodec {
    private static final int FORMAT = 2, MAX_BYTES = 16 * 1024 * 1024;
    private CultivationOwnerCodec() { }
    public static byte[] snapshot(CultivationOwnerState state) {
        return write(out -> { ResidentAuthorityCodec.owner(out, state.owner()); out.writeLong(state.revision()); out.writeLong(state.landRevision()); content(out, state.fields(), state.grants(), state.pending(), state.nextReviewTick()); });
    }
    public static CultivationOwnerState snapshot(byte[] bytes) {
        return read(bytes, in -> { var owner = ResidentAuthorityCodec.owner(in); long revision = in.readLong(); long land = in.readLong(); var value = content(in);
            return new CultivationOwnerState(owner, revision, land, value.fields(), value.grants(), value.pending(), value.next()); });
    }
    public static byte[] event(CultivationOwnerState.Changed event) {
        return write(out -> { out.writeLong(event.expectedRevision()); content(out, event.fields(), event.grants(), event.pending(), event.nextReviewTick()); });
    }
    public static CultivationOwnerState.Changed event(byte[] bytes) {
        return read(bytes, in -> { long revision = in.readLong(); var value = content(in); return new CultivationOwnerState.Changed(revision, value.fields(), value.grants(), value.pending(), value.next()); });
    }
    private record Content(ResourceSiteState fields, Map<SiteUseState.Operation, Set<SiteUseState.Grant>> grants, Optional<CultivationOwnerState.PendingLand> pending, long next) { }
    private static void content(DataOutputStream out, ResourceSiteState fields, Map<SiteUseState.Operation, Set<SiteUseState.Grant>> grants,
            Optional<CultivationOwnerState.PendingLand> pending, long next) throws IOException {
        ResourceSiteStateCodec.write(out, fields); out.writeInt(grants.size());
        for (var entry : grants.entrySet().stream().sorted(Comparator.comparing(value -> value.getKey().id())).toList()) {
            out.writeByte(entry.getKey().kind().wireTag()); CombatWire.id(out, entry.getKey().id()); out.writeInt(entry.getValue().size());
            for (var grant : entry.getValue().stream().sorted(Comparator.comparing(SiteUseState.Grant::area)).toList()) {
                CombatWire.id(out, grant.area()); out.writeByte(grant.kind().wireTag()); CombatWire.id(out, grant.holder()); out.writeLong(grant.generation());
            }
        }
        out.writeBoolean(pending.isPresent());
        if (pending.isPresent()) { ResourceSiteStateCodec.write(out, pending.orElseThrow().proposed()); var request = LandUseOwnerCodec.event(pending.orElseThrow().request()); out.writeInt(request.length); out.write(request); }
        out.writeLong(next);
    }
    private static Content content(DataInputStream in) throws IOException {
        var fields = ResourceSiteStateCodec.read(in); int size = UnitGroupStateCodec.count(in, ResourceSiteState.MAX_SITES);
        var grants = new HashMap<SiteUseState.Operation, Set<SiteUseState.Grant>>();
        for (int i = 0; i < size; i++) {
            var operation = new SiteUseState.Operation(SiteUseState.Kind.require(in.readUnsignedByte()), CombatWire.id(in));
            int count = UnitGroupStateCodec.count(in, SiteUseState.MAX_AREAS); var values = new HashSet<SiteUseState.Grant>();
            for (int j = 0; j < count; j++) if (!values.add(new SiteUseState.Grant(CombatWire.id(in), SiteUseState.Kind.require(in.readUnsignedByte()), CombatWire.id(in), in.readLong()))) throw new IOException("duplicate cultivation grant");
            if (grants.putIfAbsent(operation, Set.copyOf(values)) != null) throw new IOException("duplicate cultivation operation");
        }
        var pending = Optional.<CultivationOwnerState.PendingLand>empty();
        if (in.readBoolean()) { var proposed = ResourceSiteStateCodec.read(in); int count = UnitGroupStateCodec.count(in, MAX_BYTES); byte[] request = in.readNBytes(count);
            if (request.length != count) throw new EOFException(); pending = Optional.of(new CultivationOwnerState.PendingLand(proposed, LandUseOwnerCodec.event(request))); }
        return new Content(fields, grants, pending, in.readLong());
    }
    private interface Writer { void write(DataOutputStream out) throws IOException; }
    private interface Reader<T> { T read(DataInputStream in) throws IOException; }
    private static byte[] write(Writer writer) {
        try { var bytes = new ByteArrayOutputStream(); try (var out = new DataOutputStream(bytes)) { out.writeByte(FORMAT); writer.write(out); }
            if (bytes.size() > MAX_BYTES) throw new IOException("cultivation payload bound"); return bytes.toByteArray(); }
        catch (IOException invalid) { throw new IllegalArgumentException("cannot encode cultivation", invalid); }
    }
    private static <T> T read(byte[] bytes, Reader<T> reader) {
        if (bytes.length < 1 || bytes.length > MAX_BYTES) throw new IllegalArgumentException("cultivation payload bound");
        try (var in = new DataInputStream(new ByteArrayInputStream(bytes))) { if (in.readUnsignedByte() != FORMAT) throw new IOException("cultivation format");
            var value = reader.read(in); if (in.available() != 0) throw new IOException("trailing cultivation bytes"); return value; }
        catch (IOException invalid) { throw new IllegalArgumentException("cannot decode cultivation", invalid); }
    }
}
