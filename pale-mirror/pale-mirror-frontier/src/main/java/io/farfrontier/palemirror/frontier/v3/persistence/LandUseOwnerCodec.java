package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain;
import java.io.*;
import java.util.*;

/** Reuses the declared geography codec; events contain only one bounded admission. */
public final class LandUseOwnerCodec {
    private static final int FORMAT = 1, DISCOVERY_FORMAT = 2, ATLAS_SNAPSHOT = 3;
    private static final int MAX_BYTES = 16 * 1024 * 1024;
    static final int MAX_TERRAIN_TILE_BYTES = 48 * 1024;
    private LandUseOwnerCodec() { }
    public static byte[] snapshot(LandUseOwnerState state) {
        return write(out -> {
            ResidentAuthorityCodec.owner(out, state.owner()); SiteUseStateCodec.write(out, state.rights());
            if (!state.surveys().isEmpty()) {
                out.writeInt(state.surveys().size());
                for (var region : state.surveys().keySet().stream().sorted(Comparator.comparingInt(Region::x).thenComparingInt(Region::z)).toList())
                    writeTerrain(out, state.surveys().get(region));
            }
        });
    }
    public static LandUseOwnerState snapshot(byte[] bytes) {
        return read(bytes, in -> {
            var owner = ResidentAuthorityCodec.owner(in);
            var rights = SiteUseStateCodec.read(in);
            int count = in.available() == 0 ? 0 : UnitGroupStateCodec.count(in, SurveyedTerrain.MAX_TILES);
            var surveys = new HashMap<Region, SurveyedTerrain>();
            for (int i = 0; i < count; i++) {
                var tile = readTerrain(in);
                if (tile.tiles().size() != 1 || surveys.putIfAbsent(tile.tiles().keySet().iterator().next(), tile) != null)
                    throw new IOException("duplicate surveyed tile");
            }
            return new LandUseOwnerState(owner, rights, surveys);
        });
    }
    /** The world checkpoint captures immutable terrain files and the PostgreSQL snapshot together. */
    public static byte[] snapshot(LandUseOwnerState state, LandSurveyArchive archive) {
        return write(ATLAS_SNAPSHOT, out -> {
            ResidentAuthorityCodec.owner(out, state.owner());
            SiteUseStateCodec.write(out, state.rights());
            out.writeInt(state.surveys().size());
            for (var entry : state.surveys().entrySet().stream().sorted(Map.Entry.comparingByKey(
                    Comparator.comparingInt(Region::x).thenComparingInt(Region::z))).toList()) {
                var tile = entry.getValue();
                archive.store(tile);
                out.writeInt(entry.getKey().x());
                out.writeInt(entry.getKey().z());
                out.write(HexFormat.of().parseHex(tile.sha256()));
            }
        });
    }
    public static LandUseOwnerState snapshot(byte[] bytes, LandSurveyArchive archive) {
        if (bytes.length > 0 && bytes[0] == FORMAT) return snapshot(bytes);
        return readPayload(bytes, in -> {
            if (in.readUnsignedByte() != ATLAS_SNAPSHOT) throw new IOException("unknown land snapshot format");
            var owner = ResidentAuthorityCodec.owner(in);
            var rights = SiteUseStateCodec.read(in);
            int count = UnitGroupStateCodec.count(in, SurveyedTerrain.MAX_TILES);
            if (in.available() != count * 40) throw new IOException("invalid surveyed terrain index");
            var surveys = new HashMap<Region, SurveyedTerrain>();
            for (int i = 0; i < count; i++) {
                var region = new Region(in.readInt(), in.readInt());
                String hash = HexFormat.of().formatHex(in.readNBytes(32));
                var tile = archive.load(hash);
                if (!tile.tiles().containsKey(region) || surveys.putIfAbsent(region, tile) != null)
                    throw new IOException("duplicate or misplaced surveyed terrain");
            }
            return new LandUseOwnerState(owner, rights, surveys);
        });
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
        return read(bytes, in -> readAdmission(in, CombatWire.id(in)));
    }
    private static LandUseOwnerState.Admit readAdmission(DataInputStream in, SubjectId home) throws IOException {
        int count = UnitGroupStateCodec.count(in, 16);
        var values = new LinkedHashMap<SiteUseState.Operation, Set<SubjectId>>();
        for (int i = 0; i < count; i++) {
            var operation = new SiteUseState.Operation(SiteUseState.Kind.require(in.readUnsignedByte()), CombatWire.id(in));
            int size = UnitGroupStateCodec.count(in, SiteUseState.MAX_AREAS); var areas = new HashSet<SubjectId>();
            for (int j = 0; j < size; j++) if (!areas.add(CombatWire.id(in))) throw new IOException("duplicate land area");
            if (values.putIfAbsent(operation, areas) != null) throw new IOException("duplicate land operation");
        }
        return new LandUseOwnerState.Admit(home, values);
    }
    public static byte[] discovery(LandUseOwnerState.Discover event) {
        return write(DISCOVERY_FORMAT, out -> {
            CombatWire.id(out, event.home());
            CombatWire.id(out, event.area().id());
            out.writeByte(event.area().kind().wireTag());
            FrontierWorldStateCodec.writePosition(out, event.area().extent().min());
            FrontierWorldStateCodec.writePosition(out, event.area().extent().max());
            if (event.terrain().isPresent()) writeTerrain(out, event.terrain().orElseThrow());
        });
    }
    public static LandUseOwnerState.Discover discovery(byte[] bytes) {
        var decoded = change(bytes);
        if (decoded instanceof LandUseOwnerState.Discover event) return event;
        throw new IllegalArgumentException("expected land discovery");
    }
    public static LandUseOwnerState.Change change(byte[] bytes) {
        return readPayload(bytes, in -> {
            int format = in.readUnsignedByte();
            if (format != FORMAT && format != DISCOVERY_FORMAT) throw new IOException("land event format");
            var home = CombatWire.id(in);
            if (format == DISCOVERY_FORMAT) return readDiscovery(in, home);
            // R2DBC omitted the adapter manifest on discovery rows written by the first release.
            // A bounded admission count starts with zero; a nonempty UTF area id starts with its length.
            in.mark(Short.BYTES);
            int prefix = in.readUnsignedShort();
            in.reset();
            return prefix == 0 ? readAdmission(in, home) : readDiscovery(in, home);
        });
    }
    private static LandUseOwnerState.Discover readDiscovery(DataInputStream in, SubjectId home) throws IOException {
        var id = CombatWire.id(in);
        var kind = SiteUseState.Kind.require(in.readUnsignedByte());
        var extent = new io.farfrontier.palemirror.frontier.v3.model.geometry.BlockVolume(
                FrontierWorldStateCodec.readPosition(in), FrontierWorldStateCodec.readPosition(in));
        var terrain = in.available() == 0 ? Optional.<SurveyedTerrain>empty() : Optional.of(readTerrain(in));
        return new LandUseOwnerState.Discover(home, new SiteUseState.Area(id, kind, extent, Set.of(home)), terrain);
    }
    public static boolean fitsTerrainBudget(LandUseOwnerState.Discover discovery) {
        return discovery.terrain().map(tile -> SurveyedTerrainCodec.encode(tile).length <= MAX_TERRAIN_TILE_BYTES).orElse(true);
    }
    private static void writeTerrain(DataOutputStream out, SurveyedTerrain tile) throws IOException {
        byte[] encoded = SurveyedTerrainCodec.encode(tile);
        if (encoded.length > MAX_TERRAIN_TILE_BYTES) throw new IOException("surveyed tile payload bound");
        out.writeInt(encoded.length);
        out.write(encoded);
    }
    private static SurveyedTerrain readTerrain(DataInputStream in) throws IOException {
        int length = UnitGroupStateCodec.count(in, MAX_TERRAIN_TILE_BYTES);
        if (length > in.available()) throw new EOFException("truncated surveyed tile");
        return SurveyedTerrainCodec.decode(in.readNBytes(length));
    }
    private interface Writer { void write(DataOutputStream out) throws IOException; }
    private interface Reader<T> { T read(DataInputStream in) throws IOException; }
    private static byte[] write(Writer writer) {
        return write(FORMAT, writer);
    }
    private static byte[] write(int format, Writer writer) {
        try { var bytes = new ByteArrayOutputStream(); try (var out = new DataOutputStream(bytes)) { out.writeByte(format); writer.write(out); }
            if (bytes.size() > MAX_BYTES) throw new IOException("land payload bound"); return bytes.toByteArray(); }
        catch (IOException invalid) { throw new IllegalArgumentException("cannot encode land", invalid); }
    }
    private static <T> T read(byte[] bytes, Reader<T> reader) {
        return readPayload(bytes, in -> {
            if (in.readUnsignedByte() != FORMAT) throw new IOException("land format");
            return reader.read(in);
        });
    }
    private static <T> T readPayload(byte[] bytes, Reader<T> reader) {
        if (bytes.length < 1 || bytes.length > MAX_BYTES) throw new IllegalArgumentException("land payload bound");
        try (var in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            var value = reader.read(in);
            if (in.available() != 0) throw new IOException("trailing land bytes"); return value;
        } catch (IOException invalid) { throw new IllegalArgumentException("cannot decode land", invalid); }
    }
}
