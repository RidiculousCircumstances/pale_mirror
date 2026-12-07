package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.api.FrontierPayload;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import java.io.*;
import java.util.*;

public final class NavigationGeometryCodec {
    private NavigationGeometryCodec() { }
    static void write(DataOutputStream out, NavigationGeometryState value) throws IOException {
        out.writeLong(value.revision()); writeCells(out, value.cells()); writeDefinitions(out, value.definitions()); writePassages(out, value.passages());
    }
    static NavigationGeometryState read(DataInputStream in) throws IOException {
        return new NavigationGeometryState(in.readLong(), readCells(in, Integer.MAX_VALUE),
                readDefinitions(in, NavigationGeometryState.MAX_DEFINITIONS), NavigationGeometryState.empty().surveys(), readPassages(in));
    }
    /** The stopped-world cache retains native surveys as well as the overlays
     * fencing later edits. Leave the legacy world-state grammar unchanged. */
    public static void writeCheckpoint(DataOutputStream out, NavigationGeometryState geometry) throws IOException {
        write(out, geometry);
        out.writeInt(geometry.surveys().size());
        for (var survey : geometry.surveys().values()) SurveyedTerrainCodec.write(out, survey);
    }
    public static NavigationGeometryState readCheckpoint(DataInputStream in, WorldBounds bounds) throws IOException {
        long revision = in.readLong();
        // A decompressor only reports its buffered bytes. Build the overlay
        // from decoded entries without allocating against an unchecked count.
        var cells = readCells(in, Integer.MAX_VALUE, false);
        var definitions = readDefinitions(in, NavigationGeometryState.MAX_DEFINITIONS);
        var passages = readPassages(in);
        int size = in.readInt();
        if (size < 0 || size > NavigationGeometryState.Surveys.columnsWithin(bounds))
            throw new IllegalArgumentException("unbounded navigation survey checkpoint");
        var surveyed = NavigationGeometryState.empty();
        for (int i = 0; i < size; i++) {
            var survey = SurveyedTerrainCodec.read(in, 1);
            NavigationGeometryState.Surveys.requireColumnWithin(survey.tiles().keySet().iterator().next(), bounds);
            surveyed = surveyed.surveyed(survey);
        }
        if (surveyed.surveys().size() != size) throw new IllegalArgumentException("duplicate checkpoint survey column");
        return new NavigationGeometryState(revision, cells, definitions, surveyed.surveys(), passages);
    }
    private static void writePassages(DataOutputStream out, Set<io.farfrontier.palemirror.frontier.v3.model.navigation.travel.PassageRefinementArea> passages) throws IOException {
        out.writeInt(passages.size());
        for (var value : passages.stream().sorted(Comparator.comparing((io.farfrontier.palemirror.frontier.v3.model.navigation.travel.PassageRefinementArea p) -> p.geography())
                .thenComparingInt(p -> p.area().minX()).thenComparingInt(p -> p.area().minZ()).thenComparingInt(p -> p.observedProfile().widthMicros())).toList()) {
            out.writeUTF(value.geography()); var area = value.area(); out.writeInt(area.minX()); out.writeInt(area.minZ()); out.writeInt(area.width()); out.writeInt(area.depth());
            var profile = value.observedProfile(); out.writeInt(profile.widthMicros()); out.writeInt(profile.heightMicros());
            out.writeInt(profile.stepUpBlocks()); out.writeInt(profile.dropBlocks()); out.writeBoolean(profile.operatesPassages());
            out.writeInt(profile.capabilities().size()); for (var capability : profile.capabilities().stream().sorted().toList()) out.writeByte(FrontierWireTags.tag(capability));
            FrontierWorldStateCodec.writePosition(out, value.attemptedFrom().support()); FrontierWorldStateCodec.writePosition(out, value.attemptedTo().support()); out.writeLong(value.learnedAtTick());
        }
    }
    private static Set<io.farfrontier.palemirror.frontier.v3.model.navigation.travel.PassageRefinementArea> readPassages(DataInputStream in) throws IOException {
        int count = in.readInt();
        if (count < 0 || count > SimulationCapacity.MAX_SPATIAL_REGIONS) throw new IOException("unbounded passage refinement catalogue");
        var passages = new HashSet<io.farfrontier.palemirror.frontier.v3.model.navigation.travel.PassageRefinementArea>();
        for (int index = 0; index < count; index++) {
            var geography = in.readUTF(); var area = new WorldBounds(in.readInt(), in.readInt(), in.readInt(), in.readInt());
            int width = in.readInt(), height = in.readInt(), up = in.readInt(), down = in.readInt(); boolean doors = in.readBoolean(); int kinds = in.readInt();
            if (kinds < 1 || kinds > TraversalCapability.values().length) throw new IOException("invalid passage traversal profile");
            var capabilities = EnumSet.noneOf(TraversalCapability.class);
            for (int kind = 0; kind < kinds; kind++) if (!capabilities.add(FrontierWireTags.require(TraversalCapability.class, in.readUnsignedByte()))) throw new IOException("duplicate passage capability");
            var profile = new io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile(width, height, up, down, capabilities, doors);
            if (!passages.add(new io.farfrontier.palemirror.frontier.v3.model.navigation.travel.PassageRefinementArea(geography, area, profile,
                    new SurfaceAnchor(FrontierWorldStateCodec.readPosition(in)), new SurfaceAnchor(FrontierWorldStateCodec.readPosition(in)), in.readLong()))) throw new IOException("duplicate passage refinement");
        }
        return Set.copyOf(passages);
    }
    private static void writeCells(DataOutputStream out, Map<BlockPosition, NavigationObservation> cells) throws IOException {
        out.writeInt(cells.size());
        for (var position : cells.keySet().stream().sorted(Comparator.comparingInt(BlockPosition::x)
                .thenComparingInt(BlockPosition::y).thenComparingInt(BlockPosition::z)).toList()) {
            FrontierWorldStateCodec.writePosition(out, position);
            writeObservation(out, cells.get(position));
        }
    }
    static void writeObservation(DataOutputStream out, NavigationObservation value) throws IOException {
        out.writeInt(value.kind().wireTag()); writeCell(out, value.cell());
        out.writeInt(value.dependencies().size());
        for (var position : value.dependencies().keySet().stream().sorted(Comparator.comparingInt(BlockPosition::x)
                .thenComparingInt(BlockPosition::y).thenComparingInt(BlockPosition::z)).toList()) {
            FrontierWorldStateCodec.writePosition(out, position);
            var block = value.dependencies().get(position); out.writeBoolean(block.isPresent());
            if (block.isPresent()) writeBlock(out, block.orElseThrow());
        }
    }
    static NavigationObservation readObservation(DataInputStream in, Optional<BlockPosition> origin) throws IOException {
        var kind = NavigationObservation.Kind.requireWireTag(in.readInt()); var cell = readCell(in);
        int count = in.readInt();
        if (count < 0 || count > NavigationObservation.MAX_DEPENDENCIES || origin.isEmpty() && count != 0)
            throw new IllegalArgumentException("unbounded navigation dependencies");
        var dependencies = new HashMap<BlockPosition, Optional<NavigationBlockState>>();
        for (int i = 0; i < count; i++) {
            var position = FrontierWorldStateCodec.readPosition(in);
            var block = in.readBoolean() ? Optional.of(readBlock(in)) : Optional.<NavigationBlockState>empty();
            if (dependencies.put(position, block) != null) throw new IllegalArgumentException("duplicate navigation dependency");
        }
        var observation = new NavigationObservation(kind, cell, dependencies);
        origin.ifPresent(observation::requireAt); return observation;
    }
    private static void writeBlock(DataOutputStream out, NavigationBlockState block) throws IOException {
        out.writeUTF(block.kind()); out.writeInt(block.properties().size());
        for (var entry : new TreeMap<>(block.properties()).entrySet()) { out.writeUTF(entry.getKey()); out.writeUTF(entry.getValue()); }
    }
    private static NavigationBlockState readBlock(DataInputStream in) throws IOException {
        String kind = in.readUTF(); int count = in.readInt();
        if (count < 0 || count > 32) throw new IllegalArgumentException("unbounded navigation dependency properties");
        var properties = new TreeMap<String, String>();
        for (int i = 0; i < count; i++) if (properties.put(in.readUTF(), in.readUTF()) != null)
            throw new IllegalArgumentException("duplicate navigation dependency property");
        return new NavigationBlockState(kind, properties);
    }
    static void writeCell(DataOutputStream out, Optional<NavigationCell> value) throws IOException {
            out.writeBoolean(value.isPresent());
            if (value.isEmpty()) return;
            out.writeBoolean(value.orElseThrow().dry()); out.writeBoolean(value.orElseThrow().supportSafe()); var boxes = value.orElseThrow().shape().boxes();
            var state = value.orElseThrow().observedState(); out.writeBoolean(state.isPresent());
            if (state.isPresent()) {
                out.writeUTF(state.orElseThrow().kind()); out.writeInt(state.orElseThrow().properties().size());
                for (var property : new TreeMap<>(state.orElseThrow().properties()).entrySet()) {
                    out.writeUTF(property.getKey()); out.writeUTF(property.getValue());
                }
            }
            out.writeBoolean(value.orElseThrow().passageShape().isPresent());
            if (value.orElseThrow().passageShape().isPresent()) {
                var passage = value.orElseThrow().passageShape().orElseThrow().boxes();
                out.writeInt(passage.size());
                for (var box : passage) {
                    out.writeDouble(box.minX()); out.writeDouble(box.minY()); out.writeDouble(box.minZ());
                    out.writeDouble(box.maxX()); out.writeDouble(box.maxY()); out.writeDouble(box.maxZ());
                }
            }
            out.writeInt(boxes.size());
            for (var box : boxes) {
                out.writeDouble(box.minX()); out.writeDouble(box.minY()); out.writeDouble(box.minZ());
                out.writeDouble(box.maxX()); out.writeDouble(box.maxY()); out.writeDouble(box.maxZ());
            }
    }
    private static Map<BlockPosition, NavigationObservation> readCells(DataInputStream in, int bound) throws IOException {
        return readCells(in, bound, true);
    }
    private static Map<BlockPosition, NavigationObservation> readCells(DataInputStream in, int bound, boolean sizedInput) throws IOException {
        // Every entry needs at least position(12), kind(4), presence(1) and
        // dependency count(4). Bound allocation by this actual byte-array image,
        // independently of the smaller command batch limit supplied by callers.
        int count = in.readInt();
        if (count < 0 || count > bound || sizedInput && count > in.available() / 21)
            throw new IllegalArgumentException("unbounded geometry cells");
        var cells = new LinkedHashMap<BlockPosition, NavigationObservation>();
        for (int i = 0; i < count; i++) {
            var position = FrontierWorldStateCodec.readPosition(in);
            if (cells.put(position, readObservation(in, Optional.of(position))) != null) throw new IllegalArgumentException("duplicate navigation cell");
        }
        // Keep clustered coordinates in the existing spatial representation;
        // a flat MapN rebuild can turn a large checkpoint into a quadratic probe.
        return RegionalBlockMap.copyOf(cells);
    }
    static Optional<NavigationCell> readCell(DataInputStream in) throws IOException {
            Optional<NavigationCell> cell = Optional.empty();
            if (in.readBoolean()) {
                boolean dry = in.readBoolean(); boolean supportSafe = in.readBoolean(); Optional<NavigationBlockState> state = Optional.empty();
                if (in.readBoolean()) {
                    String kind = in.readUTF(); int properties = in.readInt();
                    if (properties < 0 || properties > 32) throw new IllegalArgumentException("unbounded state properties");
                    var values = new TreeMap<String, String>();
                    for (int p = 0; p < properties; p++) if (values.put(in.readUTF(), in.readUTF()) != null)
                        throw new IllegalArgumentException("duplicate state property");
                    state = Optional.of(new NavigationBlockState(kind, values));
                }
                Optional<NavigationShape> passage = Optional.empty();
                if (in.readBoolean()) {
                    int passageSize = in.readInt();
                    if (passageSize < 0 || passageSize > NavigationShape.MAX_BOXES) throw new IllegalArgumentException("unbounded passage shape");
                    var passageBoxes = new ArrayList<NavigationShape.Box>();
                    for (int j = 0; j < passageSize; j++) passageBoxes.add(new NavigationShape.Box(in.readDouble(), in.readDouble(), in.readDouble(),
                            in.readDouble(), in.readDouble(), in.readDouble()));
                    passage = Optional.of(new NavigationShape(passageBoxes));
                }
                int size = in.readInt();
                if (size < 0 || size > NavigationShape.MAX_BOXES) throw new IllegalArgumentException("unbounded geometry shape");
                var boxes = new ArrayList<NavigationShape.Box>();
                for (int j = 0; j < size; j++) boxes.add(new NavigationShape.Box(in.readDouble(), in.readDouble(), in.readDouble(),
                        in.readDouble(), in.readDouble(), in.readDouble()));
                cell = Optional.of(new NavigationCell(new NavigationShape(boxes), dry, state, passage, supportSafe));
            }
            return cell;
    }
    private static void writeDefinitions(DataOutputStream out, Map<NavigationBlockState, NavigationObservation> values) throws IOException {
        out.writeInt(values.size());
        for (var block : values.keySet().stream().sorted(Comparator.comparing(NavigationBlockState::kind)
                .thenComparing(value -> new TreeMap<>(value.properties()).toString())).toList()) {
            out.writeUTF(block.kind()); out.writeInt(block.properties().size());
            for (var entry : new TreeMap<>(block.properties()).entrySet()) { out.writeUTF(entry.getKey()); out.writeUTF(entry.getValue()); }
            writeObservation(out, values.get(block));
        }
    }
    private static Map<NavigationBlockState, NavigationObservation> readDefinitions(DataInputStream in, int bound) throws IOException {
        int count = in.readInt(); if (count < 0 || count > bound) throw new IllegalArgumentException("unbounded shape definitions");
        var result = new HashMap<NavigationBlockState, NavigationObservation>();
        for (int i = 0; i < count; i++) {
            String kind = in.readUTF(); int size = in.readInt();
            if (size < 0 || size > 32) throw new IllegalArgumentException("unbounded definition properties");
            var properties = new TreeMap<String, String>();
            for (int p = 0; p < size; p++) if (properties.put(in.readUTF(), in.readUTF()) != null)
                throw new IllegalArgumentException("duplicate definition property");
            if (result.put(new NavigationBlockState(kind, properties), readObservation(in, Optional.empty())) != null)
                throw new IllegalArgumentException("duplicate shape definition");
        }
        return Map.copyOf(result);
    }
    static PayloadCodecs payloads() {
        return new PayloadCodecs(List.of(new PayloadCodec() {
            @Override public String type() { return NavigationGeometryObserved.TYPE; }
            @Override public byte[] encode(FrontierPayload payload) {
                try {
                    var bytes = new ByteArrayOutputStream(); var out = new DataOutputStream(bytes);
                    var value = (NavigationGeometryObserved) payload;
                    out.writeLong(value.expectedRevision()); writeCells(out, value.cells()); writeDefinitions(out, value.definitions()); return bytes.toByteArray();
                } catch (IOException error) { throw new IllegalArgumentException("geometry encode", error); }
            }
            @Override public FrontierPayload decode(byte[] bytes) {
                try {
                    var in = new DataInputStream(new ByteArrayInputStream(bytes));
                    var value = new NavigationGeometryObserved(in.readLong(), readCells(in, NavigationGeometryState.MAX_CHANGE),
                            readDefinitions(in, NavigationGeometryState.MAX_CHANGE));
                    if (in.available() != 0) throw new IllegalArgumentException("trailing geometry payload");
                    return value;
                } catch (IOException error) { throw new IllegalArgumentException("truncated geometry payload", error); }
            }
        }));
    }
}
