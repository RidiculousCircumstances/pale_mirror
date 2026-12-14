package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.io.*;
import java.util.*;

/** Land changes use the retained field grammar; work portions will carry only their own cell/job delta. */
public final class CultivationOwnerCodec {
    private static final int FORMAT = 14, MAX_BYTES = 16 * 1024 * 1024;
    private CultivationOwnerCodec() { }
    public static byte[] snapshot(CultivationOwnerState state) {
        return write(out -> { ResidentAuthorityCodec.owner(out, state.owner()); out.writeLong(state.revision()); out.writeLong(state.landRevision()); content(out, state.fields(), state.grants(), state.pending(), state.nextReviewTick());
            out.writeLong(state.workSequence()); out.writeInt(state.jobs().size());
            for (var entry : new TreeMap<>(state.jobs()).entrySet()) { CombatWire.id(out, entry.getKey()); CultivationJobCodec.write(out, entry.getValue()); }
            CultivationSurfaceCodec.surfaces(out, state.surfaces()); out.writeLong(state.plantTick());
            out.writeInt(state.produced().size());
            for (var entry : new TreeMap<>(state.produced()).entrySet()) { out.writeByte(entry.getKey().wireTag()); out.writeLong(entry.getValue()); out.writeLong(state.harvests(entry.getKey())); } });
    }
    public static CultivationOwnerState snapshot(byte[] bytes) {
        return read(bytes, in -> {
            var owner = ResidentAuthorityCodec.owner(in); long revision = in.readLong(); long land = in.readLong(); var value = content(in);
            long sequence = in.readLong(); int size = UnitGroupStateCodec.count(in, ResourceSiteLifecycle.MAX_HARVEST_WORKERS);
            var jobs = new HashMap<SubjectId, CultivationJob>();
            for (int i = 0; i < size; i++) if (jobs.putIfAbsent(CombatWire.id(in), CultivationJobCodec.read(in)) != null) throw new IOException("duplicate farmer");
            var surfaces = CultivationSurfaceCodec.surfaces(in); long plantTick = in.readLong();
            int totalCount = UnitGroupStateCodec.count(in, ResourceSiteKind.values().length);
            var totals = new EnumMap<ResourceSiteKind, Long>(ResourceSiteKind.class);
            var harvestCounts = new EnumMap<ResourceSiteKind, Long>(ResourceSiteKind.class);
            for (int i = 0; i < totalCount; i++) {
                var kind = ResourceSiteKind.fromWireTag(in.readUnsignedByte());
                if (totals.putIfAbsent(kind, in.readLong()) != null) throw new IOException("duplicate crop output total");
                harvestCounts.put(kind, in.readLong());
            }
            return new CultivationOwnerState(owner, revision, land, value.fields(), value.grants(), value.pending(), value.next(), sequence, jobs, surfaces, plantTick, totals, harvestCounts);
        });
    }
    private static void fieldCells(DataOutputStream out, Map<ResourceFieldLayout.CellId,ResourceFieldCycle.CellState> cells) throws IOException {
        out.writeInt(cells.size());
        for(var entry:cells.entrySet().stream().sorted(Comparator.comparingLong(entry->entry.getKey().value())).toList()) { out.writeLong(entry.getKey().value());CultivationJobCodec.cell(out,entry.getValue()); }
    }
    private static Map<ResourceFieldLayout.CellId,ResourceFieldCycle.CellState> fieldCells(DataInputStream in) throws IOException {
        int size=UnitGroupStateCodec.count(in,ResourceFieldLayout.MAX_CELLS);var cells=new HashMap<ResourceFieldLayout.CellId,ResourceFieldCycle.CellState>();
        for(int i=0;i<size;i++)if(cells.putIfAbsent(new ResourceFieldLayout.CellId(in.readLong()),CultivationJobCodec.cell(in))!=null)throw new IOException("duplicate captured field cell");
        return cells;
    }
    public static byte[] event(CultivationOwnerState.Change event) {
        return write(out -> {
            switch (event) {
                case CultivationGrowth.Advanced value -> {
                    out.writeByte(8); out.writeLong(value.expectedTick()); out.writeLong(value.tick()); out.writeInt(value.cells().size());
                    for (var cell : value.cells()) { target(out, cell.target()); CultivationJobCodec.cell(out, cell.before()); CultivationJobCodec.cell(out, cell.after()); }
                }
                case CultivationGrowth.Presented value -> { out.writeByte(9); target(out, value.target()); condition(out, value.predecessor()); condition(out, value.actual()); }
                case CultivationOwnerState.Changed value -> { out.writeByte(1); out.writeLong(value.expectedRevision()); content(out, value.fields(), value.grants(), value.pending(), value.nextReviewTick()); }
                case CultivationOwnerState.JobChanged value -> {
                    out.writeByte(2); CombatWire.id(out, value.actor()); CultivationJobCodec.optional(out, value.expected()); CultivationJobCodec.optional(out, value.next());
                }
                case CultivationOwnerState.CellObserved value -> {
                    out.writeByte(4); var target = value.target(); CombatWire.id(out, target.siteId()); out.writeLong(target.layoutRevision()); out.writeLong(target.cellId().value()); out.writeLong(target.generation());
                    CultivationJobCodec.cell(out, value.before()); CultivationJobCodec.cell(out, value.after());
                }
                case CultivationOwnerState.SurfaceCaptured value -> {
                    out.writeByte(5);CombatWire.id(out,value.site());out.writeLong(value.layoutRevision());CultivationSurfaceCodec.column(out,value.column());
                    out.writeLong(value.expected().generation());out.writeByte(value.expected().residence().wireTag());
                    out.writeByte(value.residence().wireTag());
                    fieldCells(out,value.predecessor());fieldCells(out,value.observed());
                }
                case CultivationOwnerState.SurfaceLoading value -> { out.writeByte(6); CombatWire.id(out, value.site()); CultivationSurfaceCodec.column(out, value.column()); }
                case CultivationOwnerState.SurfacePresented value -> {
                    out.writeByte(7); CombatWire.id(out, value.site()); CultivationSurfaceCodec.write(out, value.expected()); CultivationSurfaceCodec.column(out, value.column()); CultivationSurfaceCodec.image(out, value.presented());
                            out.writeInt(value.conflicts().size()); for (var cell : value.conflicts().stream().sorted(Comparator.comparingLong(ResourceFieldLayout.CellId::value)).toList()) out.writeLong(cell.value());
                }
                case CultivationOwnerState.CellApplied value -> { out.writeByte(3); CultivationJobCodec.write(out, value.expected()); out.writeLong(value.tick()); }
            }
        });
    }
    public static CultivationOwnerState.Change event(byte[] bytes) {
        return read(bytes, in -> switch (in.readUnsignedByte()) {
            case 8 -> {
                long expected = in.readLong(), tick = in.readLong(); int size = UnitGroupStateCodec.count(in, ResourceSiteState.MAX_SITES * ResourceFieldLayout.MAX_CELLS);
                var cells = new ArrayList<CultivationGrowth.Cell>();
                for (int i = 0; i < size; i++) cells.add(new CultivationGrowth.Cell(target(in), CultivationJobCodec.cell(in), CultivationJobCodec.cell(in)));
                yield new CultivationGrowth.Advanced(expected, tick, cells);
            }
            case 9 -> new CultivationGrowth.Presented(target(in), condition(in), condition(in));
            case 1 -> { long revision = in.readLong(); var value = content(in); yield new CultivationOwnerState.Changed(revision, value.fields(), value.grants(), value.pending(), value.next()); }
            case 2 -> new CultivationOwnerState.JobChanged(CombatWire.id(in), CultivationJobCodec.optional(in), CultivationJobCodec.optional(in));
            case 3 -> new CultivationOwnerState.CellApplied(CultivationJobCodec.read(in), in.readLong());
            case 4 -> new CultivationOwnerState.CellObserved(new ResourceFieldWorkTarget(CombatWire.id(in), in.readLong(), new ResourceFieldLayout.CellId(in.readLong()), in.readLong()),
                    CultivationJobCodec.cell(in), CultivationJobCodec.cell(in));
            case 5 -> {
                var site=CombatWire.id(in);long layout=in.readLong();var column=CultivationSurfaceCodec.column(in);
                var expected=new CultivationSurface.Column(in.readLong(),CultivationSurface.Residence.require(in.readUnsignedByte()));
                yield new CultivationOwnerState.SurfaceCaptured(site,layout,column,expected,CultivationSurface.Residence.require(in.readUnsignedByte()),fieldCells(in),fieldCells(in));
            }
            case 6 -> new CultivationOwnerState.SurfaceLoading(CombatWire.id(in), CultivationSurfaceCodec.column(in));
            case 7 -> {
                var site = CombatWire.id(in); var expected = CultivationSurfaceCodec.read(in); var column = CultivationSurfaceCodec.column(in); var image = CultivationSurfaceCodec.image(in);
                int size = UnitGroupStateCodec.count(in, ResourceFieldLayout.MAX_CELLS); var conflicts = new HashSet<ResourceFieldLayout.CellId>();
                for (int i = 0; i < size; i++) if (!conflicts.add(new ResourceFieldLayout.CellId(in.readLong()))) throw new IOException("duplicate field source conflict");
                yield new CultivationOwnerState.SurfacePresented(site, expected, column, image, conflicts);
            }
            default -> throw new IOException("unknown cultivation change");
        });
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
    private static void target(DataOutputStream out, ResourceFieldWorkTarget target) throws IOException {
        CombatWire.id(out, target.siteId()); out.writeLong(target.layoutRevision()); out.writeLong(target.cellId().value()); out.writeLong(target.generation());
    }
    private static ResourceFieldWorkTarget target(DataInputStream in) throws IOException { return new ResourceFieldWorkTarget(CombatWire.id(in), in.readLong(), new ResourceFieldLayout.CellId(in.readLong()), in.readLong()); }
    private static void condition(DataOutputStream out, ResourceFieldPhysicalSurface.Condition value) throws IOException {
        out.writeByte(ResourceFieldCycleStateCodec.soilTag(value.soil())); out.writeByte(ResourceFieldCycleStateCodec.cropTag(value.crop())); out.writeByte(value.growthStage());
    }
    private static ResourceFieldPhysicalSurface.Condition condition(DataInputStream in) throws IOException {
        return new ResourceFieldPhysicalSurface.Condition(ResourceFieldCycleStateCodec.soil(in.readUnsignedByte()), ResourceFieldCycleStateCodec.crop(in.readUnsignedByte()), in.readUnsignedByte());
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
