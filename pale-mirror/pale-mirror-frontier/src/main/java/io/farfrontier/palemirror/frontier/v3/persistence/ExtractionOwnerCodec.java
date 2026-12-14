package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.io.*;
import java.util.*;

/** Independent surveyed-source state, reusing immutable source and land
 * grammars. No old extraction work, replica custody or whole-world journal. */
public final class ExtractionOwnerCodec {
    private static final int FORMAT = 10, MAX_BYTES = 16 * 1024 * 1024;
    private ExtractionOwnerCodec() { }
    public static byte[] snapshot(ExtractionOwnerState state) {
        return write(out -> {
            ResidentAuthorityCodec.owner(out, state.owner()); out.writeLong(state.revision()); out.writeInt(state.sources().size());
            for (var source : state.sources().values().stream().sorted(Comparator.comparing(value -> value.deposit().site().id())).toList()) source(out, source);
            out.writeBoolean(state.pending().isPresent()); if (state.pending().isPresent()) pending(out, state.pending().orElseThrow());
            out.writeLong(state.nextReviewTick()); out.writeLong(state.workSequence()); out.writeInt(state.jobs().size());
            for (var job : state.jobs().values().stream().sorted(Comparator.comparing(MiningJob::actor)).toList()) MiningJobCodec.write(out, job);
        });
    }
    public static ExtractionOwnerState snapshot(byte[] bytes) {
        return read(bytes, in -> {
            var owner = ResidentAuthorityCodec.owner(in); long revision = in.readLong(); var sources = new HashMap<SubjectId, ExtractionOwnerState.Source>();
            for (int i = 0, count = count(in, ExtractionOwnerState.MAX_SOURCES); i < count; i++) {
                var source = source(in); if (sources.putIfAbsent(source.deposit().site().id(), source) != null) throw new IOException("duplicate owned mine");
            }
            var pending = in.readBoolean() ? Optional.of(pending(in)) : Optional.<ExtractionOwnerState.Pending>empty();
            long review = in.readLong(), sequence = in.readLong(); var jobs = new HashMap<SubjectId, MiningJob>();
            for (int i = 0, count = count(in, ExtractionOwnerState.MAX_WORKERS); i < count; i++) {
                var job = MiningJobCodec.read(in); if (jobs.putIfAbsent(job.actor(), job) != null) throw new IOException("duplicate mining worker");
            }
            return new ExtractionOwnerState(owner, revision, sources, pending, review, sequence, jobs);
        });
    }
    public static byte[] event(ExtractionOwnerState.Change change) {
        return write(out -> {
            switch (change) {
                case ExtractionOwnerState.Offered value -> { out.writeByte(1); out.writeLong(value.expectedRevision()); pending(out, value.proposal()); out.writeLong(value.nextReviewTick()); }
                case ExtractionOwnerState.LandAnswered value -> { out.writeByte(2); pending(out, value.expected()); rights(out, value.expected().areas(), value.expected().operation(), value.admitted()); out.writeLong(value.nextReviewTick()); }
                case ExtractionOwnerState.SourceCaptured value -> { out.writeByte(3); source(out, value.expected()); image(out, value.observed()); positions(out, value.foreignFabric()); }
                case ExtractionOwnerState.SourceLoading value -> { out.writeByte(4); source(out, value.expected()); region(out, value.region()); }
                case ExtractionOwnerState.SourcePresented value -> { out.writeByte(5); source(out, value.expected()); region(out, value.region()); image(out, value.presented()); image(out, value.conflicts()); }
                case ExtractionOwnerState.BlockObserved value -> { out.writeByte(6); source(out, value.expected()); FrontierWorldStateCodec.writePosition(out, value.position()); ExtractionSiteStateCodec.writeBlock(out, value.actual()); }
                case ExtractionOwnerState.JobChanged value -> { out.writeByte(7); CombatWire.id(out, value.actor()); MiningJobCodec.optional(out, value.expected()); MiningJobCodec.optional(out, value.next()); }
                case ExtractionOwnerState.ChildApplied value -> { out.writeByte(8); MiningJobCodec.write(out, value.expected()); out.writeLong(value.tick()); }
                case ExtractionOwnerState.SoilReclassified value -> { out.writeByte(9); source(out, value.expected()); out.writeLong(value.cell()); ExtractionSiteStateCodec.writeDefinition(out, value.replacement()); }
            }
        });
    }
    public static ExtractionOwnerState.Change event(byte[] bytes) {
        return read(bytes, in -> switch (in.readUnsignedByte()) {
            case 1 -> new ExtractionOwnerState.Offered(in.readLong(), pending(in), in.readLong());
            case 2 -> {
                var expected = pending(in); var admitted = SiteUseStateCodec.read(in);
                if (!admitted.areas().equals(expected.areas()) || !admitted.operations().isEmpty() && !admitted.operations().keySet().equals(Set.of(expected.operation()))) throw new IOException("foreign mining land reply");
                yield new ExtractionOwnerState.LandAnswered(expected, Set.copyOf(admitted.grants().values()), in.readLong());
            }
            case 3 -> new ExtractionOwnerState.SourceCaptured(source(in), image(in), positions(in));
            case 4 -> new ExtractionOwnerState.SourceLoading(source(in), region(in));
            case 5 -> new ExtractionOwnerState.SourcePresented(source(in), region(in), image(in), image(in));
            case 6 -> new ExtractionOwnerState.BlockObserved(source(in), FrontierWorldStateCodec.readPosition(in), ExtractionSiteStateCodec.readBlock(in));
            case 7 -> new ExtractionOwnerState.JobChanged(CombatWire.id(in), MiningJobCodec.optional(in), MiningJobCodec.optional(in));
            case 8 -> new ExtractionOwnerState.ChildApplied(MiningJobCodec.read(in), in.readLong());
            case 9 -> new ExtractionOwnerState.SoilReclassified(source(in), in.readLong(), ExtractionSiteStateCodec.readDefinition(in));
            default -> throw new IOException("unknown extraction owner event");
        });
    }
    private static void pending(DataOutputStream out, ExtractionOwnerState.Pending value) throws IOException {
        var roots = value.site().layout().cells().stream().filter(cell -> cell.prerequisites().isEmpty()).map(ExtractionLayout.Cell::id).collect(java.util.stream.Collectors.toSet());
        ExtractionSiteStateCodec.writeDeposit(out, ExtractionDeposit.initial(value.site(), roots));
        operation(out, value.operation()); rights(out, value.areas(), value.operation(), Set.of());
        out.writeBoolean(value.predecessor().isPresent()); if (value.predecessor().isPresent()) source(out, value.predecessor().orElseThrow());
        out.writeBoolean(value.development().isPresent()); if (value.development().isPresent()) out.writeUTF(value.development().orElseThrow());
    }
    private static ExtractionOwnerState.Pending pending(DataInputStream in) throws IOException {
        var site = ExtractionSiteStateCodec.readDeposit(in); var operation = operation(in); var rights = SiteUseStateCodec.read(in);
        if (!rights.grants().isEmpty() || !rights.operations().isEmpty()) throw new IOException("unadmitted mining proposal contains rights");
        var predecessor = in.readBoolean() ? Optional.of(source(in)) : Optional.<ExtractionOwnerState.Source>empty();
        var development = in.readBoolean() ? Optional.of(in.readUTF()) : Optional.<String>empty();
        return new ExtractionOwnerState.Pending(site.site(), operation, rights.areas(), predecessor, development);
    }
    private static void source(DataOutputStream out, ExtractionOwnerState.Source value) throws IOException {
        ExtractionSiteStateCodec.writeDeposit(out, value.deposit()); operation(out, value.operation()); rights(out, value.areas(), value.operation(), value.grants());
        out.writeBoolean(value.surface().isPresent());
        if (value.surface().isPresent()) {
            var surface = value.surface().orElseThrow(); out.writeLong(surface.generation()); image(out, surface.saved()); positions(out, surface.blocked()); out.writeInt(surface.loading().size());
            for (var region : surface.loading().stream().sorted(Comparator.comparingInt(ExtractionRegion::chunkX).thenComparingInt(ExtractionRegion::chunkZ)).toList()) region(out, region);
            out.writeBoolean(surface.cold());
        }
    }
    private static ExtractionOwnerState.Source source(DataInputStream in) throws IOException {
        var deposit = ExtractionSiteStateCodec.readDeposit(in); var operation = operation(in); var rights = SiteUseStateCodec.read(in); var surface = Optional.<MiningSurface>empty();
        if (!rights.operations().keySet().equals(Set.of(operation))) throw new IOException("mine source lost its exact land relation");
        if (in.readBoolean()) {
            long generation = in.readLong(); var image = image(in); var blocked = positions(in); var loading = new HashSet<ExtractionRegion>();
            for (int i = 0, count = count(in, MiningSurface.MAX_POSITIONS); i < count; i++) if (!loading.add(region(in))) throw new IOException("duplicate mining load region");
            surface = Optional.of(new MiningSurface(deposit.site().id(), generation, image, blocked, loading, in.readBoolean()));
        }
        return new ExtractionOwnerState.Source(deposit, operation, rights.areas(), Set.copyOf(rights.grants().values()), surface);
    }
    private static void rights(DataOutputStream out, Map<SubjectId, SiteUseState.Area> areas, SiteUseState.Operation operation, Set<SiteUseState.Grant> grants) throws IOException {
        var byArea = grants.stream().collect(java.util.stream.Collectors.toMap(SiteUseState.Grant::area, value -> value));
        SiteUseStateCodec.write(out, new SiteUseState(0, areas, byArea, grants.isEmpty() ? Map.of() : Map.of(operation, grants)));
    }
    private static void operation(DataOutputStream out, SiteUseState.Operation operation) throws IOException { out.writeByte(operation.kind().wireTag()); CombatWire.id(out, operation.id()); }
    private static SiteUseState.Operation operation(DataInputStream in) throws IOException { return new SiteUseState.Operation(SiteUseState.Kind.require(in.readUnsignedByte()), CombatWire.id(in)); }
    private static void region(DataOutputStream out, ExtractionRegion region) throws IOException { CombatWire.id(out, region.siteId()); out.writeInt(region.chunkX()); out.writeInt(region.chunkZ()); }
    private static ExtractionRegion region(DataInputStream in) throws IOException { return new ExtractionRegion(CombatWire.id(in), in.readInt(), in.readInt()); }
    private static final Comparator<BlockPosition> ORDER = Comparator.comparingInt(BlockPosition::x).thenComparingInt(BlockPosition::y).thenComparingInt(BlockPosition::z);
    private static void positions(DataOutputStream out, Set<BlockPosition> points) throws IOException {
        out.writeInt(points.size()); for (var position : points.stream().sorted(ORDER).toList()) FrontierWorldStateCodec.writePosition(out, position);
    }
    private static Set<BlockPosition> positions(DataInputStream in) throws IOException {
        var result = new HashSet<BlockPosition>(); for (int i = 0, count = count(in, MiningSurface.MAX_POSITIONS); i < count; i++)
            if (!result.add(FrontierWorldStateCodec.readPosition(in))) throw new IOException("duplicate mining position"); return result;
    }
    private static void image(DataOutputStream out, Map<BlockPosition, BlockExtraction.Block> image) throws IOException {
        out.writeInt(image.size()); for (var entry : image.entrySet().stream().sorted(Map.Entry.comparingByKey(ORDER)).toList()) {
            FrontierWorldStateCodec.writePosition(out, entry.getKey()); ExtractionSiteStateCodec.writeBlock(out, entry.getValue());
        }
    }
    private static Map<BlockPosition, BlockExtraction.Block> image(DataInputStream in) throws IOException {
        var result = new HashMap<BlockPosition, BlockExtraction.Block>(); for (int i = 0, count = count(in, MiningSurface.MAX_POSITIONS); i < count; i++)
            if (result.putIfAbsent(FrontierWorldStateCodec.readPosition(in), ExtractionSiteStateCodec.readBlock(in)) != null) throw new IOException("duplicate mining image position"); return result;
    }
    private static int count(DataInputStream in, int maximum) throws IOException { return UnitGroupStateCodec.count(in, maximum); }
    private interface Writer { void write(DataOutputStream out) throws IOException; }
    private interface Reader<T> { T read(DataInputStream in) throws IOException; }
    private static byte[] write(Writer writer) {
        try { var bytes = new ByteArrayOutputStream(); try (var out = new DataOutputStream(bytes)) { out.writeByte(FORMAT); writer.write(out); }
            if (bytes.size() > MAX_BYTES) throw new IOException("extraction owner payload too large"); return bytes.toByteArray(); }
        catch (IOException failure) { throw new UncheckedIOException(failure); }
    }
    private static <T> T read(byte[] bytes, Reader<T> reader) {
        if (bytes.length > MAX_BYTES) throw new IllegalArgumentException("extraction owner payload too large");
        try (var in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            if (in.readUnsignedByte() != FORMAT) throw new IOException("unsupported extraction owner schema"); var result = reader.read(in);
            if (in.available() != 0) throw new IOException("trailing extraction owner bytes"); return result;
        } catch (IOException failure) { throw new UncheckedIOException(failure); }
    }
}
