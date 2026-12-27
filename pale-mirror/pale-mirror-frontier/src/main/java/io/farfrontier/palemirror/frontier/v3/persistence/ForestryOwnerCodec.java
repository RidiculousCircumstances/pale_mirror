package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction;
import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.BlockVolume;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.io.*;
import java.util.*;

/** Current independent forest schema; shares tree generation/mask codecs, never
 * imports the old whole-world forestry-work map or reconstructs missing logs. */
public final class ForestryOwnerCodec {
    private static final int FORMAT = 7, MAX_BYTES = 16 * 1024 * 1024;
    private ForestryOwnerCodec() { }
    public static byte[] snapshot(ForestryOwnerState state) {
        return write(out -> {
            ResidentAuthorityCodec.owner(out, state.owner()); out.writeLong(state.revision()); out.writeInt(state.sources().size());
            for (var source : state.sources().values().stream().sorted(Comparator.comparing(value -> value.tree().declaration().id())).toList()) source(out, source);
            out.writeBoolean(state.pending().isPresent()); if (state.pending().isPresent()) pending(out, state.pending().orElseThrow()); out.writeLong(state.nextReviewTick()); out.writeLong(state.workSequence());
            out.writeInt(state.jobs().size()); for (var job : state.jobs().values().stream().sorted(Comparator.comparing(ForestryJob::actor)).toList()) ForestryJobCodec.write(out, job);
        });
    }
    public static ForestryOwnerState snapshot(byte[] bytes) {
        return read(bytes, in -> {
            var owner = ResidentAuthorityCodec.owner(in); long revision = in.readLong(); var sources = new HashMap<TreeId, ForestryOwnerState.Source>();
            for (int i = 0, count = count(in, ForestState.MAX_REGIONS * ForestState.MAX_TREES_PER_REGION); i < count; i++) {
                var source = source(in); if (sources.putIfAbsent(source.tree().declaration().id(), source) != null) throw new IOException("duplicate owned tree");
            }
            var pending = in.readBoolean() ? Optional.of(pending(in)) : Optional.<ForestryOwnerState.Pending>empty();
            long review = in.readLong(), sequence = in.readLong(); var jobs = new HashMap<SubjectId, ForestryJob>();
            for (int i = 0, count = count(in, 8); i < count; i++) {
                var job = ForestryJobCodec.read(in); if (jobs.putIfAbsent(job.actor(), job) != null) throw new IOException("duplicate forestry worker");
            }
            return new ForestryOwnerState(owner, revision, sources, pending, review, sequence, jobs);
        });
    }
    public static byte[] event(ForestryOwnerState.Change event) {
        return write(out -> {
            switch (event) {
                case ForestryOwnerState.Offered value -> { out.writeByte(1); out.writeLong(value.expectedRevision()); pending(out, value.proposal()); out.writeLong(value.nextReviewTick()); }
                case ForestryOwnerState.LandAnswered value -> {
                    out.writeByte(2); pending(out, value.expected()); out.writeBoolean(value.admitted().isPresent()); if (value.admitted().isPresent()) grant(out, value.admitted().orElseThrow()); out.writeLong(value.nextReviewTick());
                }
                case ForestryOwnerState.SourceCaptured value -> { out.writeByte(3); source(out, value.expected()); image(out, value.observed()); out.writeInt(value.foreignFabric().size());
                    for (int log : value.foreignFabric().stream().sorted().toList()) out.writeInt(log); }
                case ForestryOwnerState.SourceLoading value -> { out.writeByte(4); source(out, value.expected()); column(out, value.column()); }
                case ForestryOwnerState.LogObserved value -> { out.writeByte(8); source(out, value.expected()); out.writeInt(value.log()); ExtractionSiteStateCodec.writeBlock(out, value.actual()); }
                case ForestryOwnerState.JobChanged value -> {
                    out.writeByte(6); CombatWire.id(out, value.actor()); ForestryJobCodec.optional(out, value.expected()); ForestryJobCodec.optional(out, value.next());
                }
                case ForestryOwnerState.ChildApplied value -> { out.writeByte(value.ripeAt().isPresent() ? 9 : 7); ForestryJobCodec.write(out, value.expected()); out.writeLong(value.tick());
                    if (value.ripeAt().isPresent()) out.writeLong(value.ripeAt().orElseThrow()); }
                case ForestryOwnerState.SaplingsShown value -> { out.writeByte(11); source(out, value.expected()); out.writeByte(value.roots().size());
                    for (int root : value.roots().stream().sorted().toList()) out.writeInt(root); }
                case ForestryOwnerState.SaplingLost value -> { out.writeByte(12); source(out, value.expected()); out.writeInt(value.root()); }
                case ForestryOwnerState.Fertilized value -> { out.writeByte(13); source(out, value.expected()); out.writeLong(value.tick()); }
                case ForestryOwnerState.Regrown value -> { out.writeByte(10); source(out, value.expected()); out.writeLong(value.tick()); }
                case ForestryOwnerState.SourcePresented value -> {
                    out.writeByte(5); source(out, value.expected()); column(out, value.column()); image(out, value.presented()); out.writeInt(value.conflicts().size());
                    for (int log : value.conflicts().stream().sorted().toList()) out.writeInt(log);
                }
            }
        });
    }
    public static ForestryOwnerState.Change event(byte[] bytes) {
        return read(bytes, in -> switch (in.readUnsignedByte()) {
            case 1 -> new ForestryOwnerState.Offered(in.readLong(), pending(in), in.readLong());
            case 2 -> new ForestryOwnerState.LandAnswered(pending(in), in.readBoolean() ? Optional.of(grant(in)) : Optional.empty(), in.readLong());
            case 3 -> {
                var source = source(in); var image = image(in); var foreign = new HashSet<Integer>();
                for (int i = 0, count = count(in, TreeBlocks.MAX_LOGS); i < count; i++) if (!foreign.add(in.readInt())) throw new IOException("duplicate foreign fabric log");
                yield new ForestryOwnerState.SourceCaptured(source, image, foreign);
            }
            case 4 -> new ForestryOwnerState.SourceLoading(source(in), column(in));
            case 5 -> {
                var expected = source(in); var column = column(in); var image = image(in); var conflicts = new HashSet<Integer>();
                for (int i = 0, count = count(in, TreeBlocks.MAX_LOGS); i < count; i++) if (!conflicts.add(in.readInt())) throw new IOException("duplicate tree conflict");
                yield new ForestryOwnerState.SourcePresented(expected, column, image, conflicts);
            }
            case 6 -> new ForestryOwnerState.JobChanged(CombatWire.id(in), ForestryJobCodec.optional(in), ForestryJobCodec.optional(in));
            case 7 -> new ForestryOwnerState.ChildApplied(ForestryJobCodec.read(in), in.readLong());
            case 8 -> new ForestryOwnerState.LogObserved(source(in), in.readInt(), ExtractionSiteStateCodec.readBlock(in));
            case 9 -> new ForestryOwnerState.ChildApplied(ForestryJobCodec.read(in), in.readLong(), Optional.of(in.readLong()));
            case 10 -> new ForestryOwnerState.Regrown(source(in), in.readLong());
            case 11 -> {
                var expected = source(in); var roots = new HashSet<Integer>(); int count = in.readUnsignedByte();
                if (count < 1 || count > 4) throw new IllegalArgumentException("invalid sapling count");
                for (int i = 0; i < count; i++) roots.add(in.readInt());
                yield new ForestryOwnerState.SaplingsShown(expected, roots);
            }
            case 12 -> new ForestryOwnerState.SaplingLost(source(in), in.readInt());
            case 13 -> new ForestryOwnerState.Fertilized(source(in), in.readLong());
            default -> throw new IOException("unknown independent forestry event");
        });
    }
    private static void pending(DataOutputStream out, ForestryOwnerState.Pending value) throws IOException {
        TreeDescriptorCodec.write(out, value.tree()); right(out, value.operation(), value.area());
    }
    private static ForestryOwnerState.Pending pending(DataInputStream in) throws IOException {
        var tree = TreeDescriptorCodec.read(in); var operation = operation(in); return new ForestryOwnerState.Pending(tree, operation, area(in));
    }
    private static void source(DataOutputStream out, ForestryOwnerState.Source value) throws IOException {
        ForestStateCodec.writeSource(out, value.tree()); right(out, value.operation(), value.area()); grant(out, value.grant());
        // Bit 0 alone is the earlier form of a tree without cleared foliage.
        out.writeByte((value.surface().isPresent() ? 1 : 0) | (value.tree().cleared().isEmpty() ? 0 : 2) | (value.ripeAt().isPresent() ? 4 : 0));
        if (!value.tree().cleared().isEmpty()) ForestStateCodec.writeCleared(out, value.tree());
        if (value.surface().isPresent()) {
            var surface = value.surface().orElseThrow(); out.writeLong(surface.generation()); image(out, surface.saved()); out.writeInt(surface.loading().size());
            for (var column : surface.loading().stream().sorted().toList()) column(out, column); out.writeBoolean(surface.cold());
        }
        if (value.ripeAt().isPresent()) out.writeLong(value.ripeAt().orElseThrow());
    }
    private static ForestryOwnerState.Source source(DataInputStream in) throws IOException {
        var tree = ForestStateCodec.readSource(in); var operation = operation(in); var area = area(in); var grant = grant(in); var surface = Optional.<ForestrySurface>empty();
        int form = in.readUnsignedByte(); if (form > 7) throw new IOException("unknown owned tree form");
        if ((form & 2) != 0) tree = ForestStateCodec.readCleared(in, tree);
        if ((form & 1) != 0) {
            long generation = in.readLong(); var image = image(in); var loading = new HashSet<ForestRegion>();
            for (int i = 0, count = count(in, TreeBlocks.MAX_LOGS); i < count; i++) if (!loading.add(column(in))) throw new IOException("duplicate tree load column");
            surface = Optional.of(new ForestrySurface(tree.reference(), generation, image, loading, in.readBoolean()));
        }
        return new ForestryOwnerState.Source(tree, operation, area, grant, surface, (form & 4) != 0 ? Optional.of(in.readLong()) : Optional.empty());
    }
    private static void right(DataOutputStream out, SiteUseState.Operation operation, SiteUseState.Area area) throws IOException {
        out.writeByte(operation.kind().wireTag()); out.writeUTF(operation.id().value()); out.writeUTF(area.id().value()); out.writeByte(area.kind().wireTag());
        FrontierValueCodec.writePosition(out, area.extent().min()); FrontierValueCodec.writePosition(out, area.extent().max()); out.writeInt(area.knownBy().size());
        for (var home : area.knownBy().stream().sorted().toList()) out.writeUTF(home.value());
    }
    private static SiteUseState.Operation operation(DataInputStream in) throws IOException { return new SiteUseState.Operation(SiteUseState.Kind.require(in.readUnsignedByte()), new SubjectId(in.readUTF())); }
    private static SiteUseState.Area area(DataInputStream in) throws IOException {
        var id = new SubjectId(in.readUTF()); var kind = SiteUseState.Kind.require(in.readUnsignedByte()); var extent = new BlockVolume(FrontierValueCodec.readPosition(in), FrontierValueCodec.readPosition(in));
        var known = new HashSet<SubjectId>();
        for (int i = 0, count = count(in, io.farfrontier.palemirror.frontier.v3.model.SimulationCapacity.MAX_SETTLEMENTS); i < count; i++) if (!known.add(new SubjectId(in.readUTF()))) throw new IOException("duplicate forest knowledge");
        return new SiteUseState.Area(id, kind, extent, known);
    }
    private static void grant(DataOutputStream out, SiteUseState.Grant grant) throws IOException { out.writeUTF(grant.area().value()); out.writeByte(grant.kind().wireTag()); out.writeUTF(grant.holder().value()); out.writeLong(grant.generation()); }
    private static SiteUseState.Grant grant(DataInputStream in) throws IOException { return new SiteUseState.Grant(new SubjectId(in.readUTF()), SiteUseState.Kind.require(in.readUnsignedByte()), new SubjectId(in.readUTF()), in.readLong()); }
    private static void column(DataOutputStream out, ForestRegion column) throws IOException { out.writeInt(column.x()); out.writeInt(column.z()); }
    private static ForestRegion column(DataInputStream in) throws IOException { return new ForestRegion(in.readInt(), in.readInt()); }
    private static void image(DataOutputStream out, Map<Integer, BlockExtraction.Block> image) throws IOException {
        out.writeInt(image.size()); for (var entry : new TreeMap<>(image).entrySet()) { out.writeInt(entry.getKey()); ExtractionSiteStateCodec.writeBlock(out, entry.getValue()); }
    }
    private static Map<Integer, BlockExtraction.Block> image(DataInputStream in) throws IOException {
        var image = new HashMap<Integer, BlockExtraction.Block>();
        for (int i = 0, count = count(in, TreeBlocks.MAX_LOGS); i < count; i++) if (image.putIfAbsent(in.readInt(), ExtractionSiteStateCodec.readBlock(in)) != null) throw new IOException("duplicate tree log image");
        return image;
    }
    private static int count(DataInputStream in, int maximum) throws IOException { return UnitGroupStateCodec.count(in, maximum); }
    private interface Writer { void write(DataOutputStream out) throws IOException; }
    private interface Reader<T> { T read(DataInputStream in) throws IOException; }
    private static byte[] write(Writer writer) {
        try {
            var bytes = new ByteArrayOutputStream(); try (var out = new DataOutputStream(bytes)) { out.writeByte(FORMAT); writer.write(out); }
            if (bytes.size() > MAX_BYTES) throw new IOException("forest owner payload too large"); return bytes.toByteArray();
        } catch (IOException error) { throw new UncheckedIOException(error); }
    }
    private static <T> T read(byte[] bytes, Reader<T> reader) {
        if (bytes.length > MAX_BYTES) throw new IllegalArgumentException("forest owner payload too large");
        try (var in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            if (in.readUnsignedByte() != FORMAT) throw new IOException("unsupported forest owner schema"); var value = reader.read(in);
            if (in.available() != 0) throw new IOException("trailing forest owner bytes"); return value;
        } catch (IOException error) { throw new UncheckedIOException(error); }
    }
}
