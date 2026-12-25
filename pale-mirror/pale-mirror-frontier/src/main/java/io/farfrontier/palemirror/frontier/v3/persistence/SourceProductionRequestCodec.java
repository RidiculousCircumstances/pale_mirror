package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.ResourceSiteKind;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import java.io.*;
import java.util.*;

/** Accepted source metadata; executor phases and resource effects use their own codecs. */
final class SourceProductionRequestCodec {
    private SourceProductionRequestCodec() { }
    static void write(DataOutputStream out, SourceProductionRequest request) throws IOException {
        CombatWire.id(out, request.id()); out.writeLong(request.quantity());
        switch (request.witness()) {
            case MiningProductionWitness mining -> {
                out.writeByte(3); ResidentAuthorityCodec.owner(out, mining.producer()); out.writeUTF(mining.process()); out.writeUTF(mining.item());
                out.writeInt(mining.outputPerBatch()); out.writeLong(mining.capturedAtTick()); quantities(out, mining.labourCapacity());
                out.writeInt(mining.cuts().size());
                for (var entry : new TreeMap<>(mining.cuts()).entrySet()) {
                    key(out, entry.getKey()); var cut = entry.getValue(); out.writeLong(cut.sourceRevision());
                    ExtractionSiteStateCodec.writeDefinition(out, cut.material()); CombatWire.id(out, cut.tool()); out.writeInt(cut.minimumRate());
                    out.writeLong(cut.workTicks()); out.writeLong(cut.travelTicks()); out.writeBoolean(cut.continuation().isPresent());
                    if (cut.continuation().isPresent()) use(out, cut.continuation().orElseThrow());
                }
                out.writeInt(mining.targets().size());
                for (var target : mining.targets()) { key(out, target.key()); out.writeInt(target.required().size()); for (var cut : target.required()) key(out, cut); }
                out.writeInt(mining.releases().size()); for (var release : mining.releases()) { out.writeLong(release.afterTicks()); out.writeInt(release.recipes()); }
                out.writeInt(mining.finite().requirements().size());
                for (var requirement : mining.finite().requirements()) { quantities(out, requirement.available()); limits(out, requirement.cumulative()); }
                out.writeBoolean(mining.development().isPresent()); if (mining.development().isPresent()) out.writeUTF(mining.development().orElseThrow());
            }
            case CultivationProductionWitness crop -> {
                out.writeByte(2); ResidentAuthorityCodec.owner(out, crop.producer()); out.writeByte(crop.crop().wireTag());
                out.writeLong(crop.capturedAtTick()); out.writeLong(crop.producedBefore()); out.writeLong(crop.harvestsBefore()); out.writeInt(crop.minimumWorkerSpeed());
                out.writeInt(crop.layouts().size());
                for (var entry : new TreeMap<>(crop.layouts()).entrySet()) { CombatWire.id(out, entry.getKey()); out.writeLong(entry.getValue()); }
                quantities(out, crop.labourCapacity());
                out.writeInt(crop.releases().size()); for (var release : crop.releases()) { out.writeLong(release.afterTicks()); out.writeInt(release.recipes()); }
                limits(out, crop.labourLimits());
                out.writeInt(crop.tools().requirements().size());
                for (var requirement : crop.tools().requirements()) { quantities(out, requirement.available()); limits(out, requirement.cumulative()); }
                limits(out, crop.harvestWear());
                out.writeInt(crop.continuations().size()); for (var use : crop.continuations()) use(out, use);
            }
            case TimberProductionWitness timber -> {
                out.writeByte(1); ResidentAuthorityCodec.owner(out, timber.producer()); out.writeUTF(timber.process()); out.writeUTF(timber.item());
                out.writeLong(timber.capturedAtTick()); CombatWire.id(out, timber.worker()); CombatWire.id(out, timber.tool()); out.writeUTF(timber.workKind()); out.writeInt(timber.workSpeedPermille());
                out.writeInt(timber.visits().size());
                for (var visit : timber.visits()) {
                    ForestryWorkCodec.reference(out, visit.source()); out.writeInt(visit.producedBefore()); out.writeInt(visit.quantity());
                    out.writeLong(visit.workTicks()); out.writeLong(visit.releasedAtTick());
                    out.writeBoolean(visit.continuation().isPresent()); if (visit.continuation().isPresent()) use(out, visit.continuation().orElseThrow());
                }
            }
        }
    }
    static SourceProductionRequest read(DataInputStream in) throws IOException {
        var id = CombatWire.id(in); long quantity = in.readLong();
        int type = in.readUnsignedByte();
        if (type == 3) {
            var owner = ResidentAuthorityCodec.owner(in); var process = in.readUTF(); var item = in.readUTF(); int output = in.readInt(); long tick = in.readLong();
            var workers = quantities(in); int count = UnitGroupStateCodec.count(in, 4096); var cuts = new TreeMap<MiningProductionWitness.Key, MiningProductionWitness.Cut>();
            for (int i = 0; i < count; i++) {
                var key = key(in); long revision = in.readLong(); var material = ExtractionSiteStateCodec.readDefinition(in); var tool = CombatWire.id(in);
                int rate = in.readInt(); long work = in.readLong(), travel = in.readLong(); var continuation = in.readBoolean() ? Optional.of(use(in)) : Optional.<SourceProductionRequest.Use>empty();
                if (cuts.putIfAbsent(key, new MiningProductionWitness.Cut(revision, material, tool, rate, work, travel, continuation)) != null) throw new IOException("duplicate mining cut");
            }
            count = UnitGroupStateCodec.count(in, 4096); var targets = new ArrayList<MiningProductionWitness.Target>(count);
            for (int i = 0; i < count; i++) {
                var key = key(in); int size = UnitGroupStateCodec.count(in, 4096); var required = new ArrayList<MiningProductionWitness.Key>(size);
                for (int j = 0; j < size; j++) required.add(key(in)); targets.add(new MiningProductionWitness.Target(key, required));
            }
            count = UnitGroupStateCodec.count(in, 4096); var releases = new ArrayList<SupplyPlanner.OutputRelease>(count);
            for (int i = 0; i < count; i++) releases.add(new SupplyPlanner.OutputRelease(in.readLong(), in.readInt()));
            count = UnitGroupStateCodec.count(in, 256); var requirements = new ArrayList<FiniteProductionCapacity.Requirement>(count);
            for (int i = 0; i < count; i++) requirements.add(new FiniteProductionCapacity.Requirement(quantities(in), limits(in)));
            var development = in.readBoolean() ? Optional.of(in.readUTF()) : Optional.<String>empty();
            return new SourceProductionRequest(id, new MiningProductionWitness(owner, process, item, output, tick, workers, cuts, targets, releases, new FiniteProductionCapacity(requirements), development), quantity);
        }
        if (type == 2) {
            var owner = ResidentAuthorityCodec.owner(in); var kind = ResourceSiteKind.fromWireTag(in.readUnsignedByte());
            long tick = in.readLong(), before = in.readLong(), harvests = in.readLong(); int speed = in.readInt();
            int count = UnitGroupStateCodec.count(in, 256); var layouts = new TreeMap<io.farfrontier.palemirror.frontier.v3.api.SubjectId, Long>();
            for (int i = 0; i < count; i++) if (layouts.putIfAbsent(CombatWire.id(in), in.readLong()) != null) throw new IOException("duplicate crop layout");
            var workers = quantities(in); count = UnitGroupStateCodec.count(in, 4096); var releases = new ArrayList<SupplyPlanner.OutputRelease>(count);
            for (int i = 0; i < count; i++) releases.add(new SupplyPlanner.OutputRelease(in.readLong(), in.readInt()));
            var labour = limits(in); count = UnitGroupStateCodec.count(in, 256); var requirements = new ArrayList<FiniteProductionCapacity.Requirement>(count);
            for (int i = 0; i < count; i++) requirements.add(new FiniteProductionCapacity.Requirement(quantities(in), limits(in)));
            var harvestWear = limits(in);
            count = UnitGroupStateCodec.count(in, io.farfrontier.palemirror.frontier.v3.model.ResourceSiteLifecycle.MAX_HARVEST_WORKERS);
            var continuing = new ArrayList<SourceProductionRequest.Use>(count); for (int i = 0; i < count; i++) continuing.add(use(in));
            return new SourceProductionRequest(id, new CultivationProductionWitness(owner, kind, tick, before, harvests, layouts, speed,
                    workers, releases, labour, new FiniteProductionCapacity(requirements), harvestWear, continuing), quantity);
        }
        if (type != 1) throw new IOException("unknown accepted source witness");
        var owner = ResidentAuthorityCodec.owner(in); var process = in.readUTF(); var item = in.readUTF(); long tick = in.readLong();
        var worker = CombatWire.id(in); var tool = CombatWire.id(in); String workKind = in.readUTF(); int rate = in.readInt(); int count = in.readInt();
        if (count < 1 || count > 4096) throw new IOException("invalid source visit count");
        var visits = new ArrayList<TimberProductionWitness.Visit>(count);
        for (int i = 0; i < count; i++) {
            var source = ForestryWorkCodec.reference(in); int before = in.readInt(), units = in.readInt(); long work = in.readLong(), release = in.readLong();
            var continuation = in.readBoolean() ? Optional.of(use(in)) : Optional.<SourceProductionRequest.Use>empty();
            visits.add(new TimberProductionWitness.Visit(source, before, units, work, release, continuation));
        }
        return new SourceProductionRequest(id, new TimberProductionWitness(owner, process, item, tick, worker, tool, workKind, rate, visits), quantity);
    }
    static void use(DataOutputStream out, SourceProductionRequest.Use use) throws IOException {
        CombatWire.id(out, use.id()); ResidentAuthorityCodec.owner(out, use.producer()); out.writeUTF(use.process()); out.writeLong(use.capturedAtTick());
    }
    private static void key(DataOutputStream out, MiningProductionWitness.Key key) throws IOException { CombatWire.id(out, key.site()); out.writeLong(key.cell()); }
    private static MiningProductionWitness.Key key(DataInputStream in) throws IOException { return new MiningProductionWitness.Key(CombatWire.id(in), in.readLong()); }
    static SourceProductionRequest.Use use(DataInputStream in) throws IOException {
        return new SourceProductionRequest.Use(CombatWire.id(in), ResidentAuthorityCodec.owner(in), in.readUTF(), in.readLong());
    }
    private static void quantities(DataOutputStream out, Map<String, Long> values) throws IOException {
        out.writeInt(values.size()); for (var entry : new TreeMap<>(values).entrySet()) { out.writeUTF(entry.getKey()); out.writeLong(entry.getValue()); }
    }
    private static Map<String, Long> quantities(DataInputStream in) throws IOException {
        int count = UnitGroupStateCodec.count(in, 256); var result = new TreeMap<String, Long>();
        for (int i = 0; i < count; i++) if (result.putIfAbsent(in.readUTF(), in.readLong()) != null) throw new IOException("duplicate crop capacity binding");
        return Map.copyOf(result);
    }
    private static void limits(DataOutputStream out, List<FiniteProductionCapacity.Limit> limits) throws IOException {
        out.writeInt(limits.size()); for (var limit : limits) { out.writeInt(limit.recipes()); out.writeLong(limit.units()); }
    }
    private static List<FiniteProductionCapacity.Limit> limits(DataInputStream in) throws IOException {
        int count = UnitGroupStateCodec.count(in, 4096); var result = new ArrayList<FiniteProductionCapacity.Limit>(count);
        for (int i = 0; i < count; i++) result.add(new FiniteProductionCapacity.Limit(in.readInt(), in.readLong())); return List.copyOf(result);
    }
}
