package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.io.*;
import java.util.List;

final class ExtractionPayloadCodecs {
    private ExtractionPayloadCodecs() { }
    static PayloadCodecs create() {
        return new PayloadCodecs(List.of(codec("frontier.native_extraction_site_opened.v1", (out,payload) -> {
            var value=(NativeExtractionSiteOpened)payload;
            out.writeByte(value.operation().wireTag());out.writeLong(value.expectedSiteRevision());out.writeUTF(value.siteId().value());out.writeUTF(value.home().value());ExtractionOriginCodec.write(out,value.origin());
            out.writeLong(value.landRevision());out.writeUTF(value.planSha256());out.writeInt(value.areas().size());
            for(var area:value.areas().stream().sorted().toList())out.writeUTF(area.value());
            out.writeUTF(value.departureFacility().value());FrontierWorldStateCodec.writePosition(out,value.departure().support());PedestrianAccessReceiptCodec.write(out,value.access());
        },in -> {
            var operation=NativeExtractionSiteOpened.Operation.require(in.readUnsignedByte());long predecessor=in.readLong();
            var site=new SubjectId(in.readUTF());var home=new SubjectId(in.readUTF());var origin=ExtractionOriginCodec.read(in);
            if(!(origin instanceof io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionOrigin.Surveyed surveyed))throw new IllegalArgumentException("native event requires surveyed origin");
            long revision=in.readLong();String planSha=in.readUTF();int count=in.readInt();if(count<1 || count>16)throw new IllegalArgumentException("unbounded native mine land selection");
            var areas=new java.util.HashSet<SubjectId>();for(int i=0;i<count;i++)if(!areas.add(new SubjectId(in.readUTF())))throw new IllegalArgumentException("duplicate native mine area");
            return new NativeExtractionSiteOpened(operation,predecessor,site,home,surveyed,revision,planSha,areas,new SubjectId(in.readUTF()),new SurfaceAnchor(FrontierWorldStateCodec.readPosition(in)),PedestrianAccessReceiptCodec.read(in));
        }),codec("frontier.extraction_geology_invalidated.v2", (out, payload) -> {
            var value = (ExtractionGeologyInvalidated) payload;
            out.writeInt(value.observations().size());
            for (var observation : value.observations()) {
                FrontierWorldStateCodec.writePosition(out, observation.position()); out.writeLong(observation.stratumRevision());
            }
        }, in -> {
            int count = in.readInt();
            if (count < 1 || count > ExtractionGeologyInvalidated.MAX_OBSERVATIONS)
                throw new IllegalArgumentException("unbounded geological observation batch");
            var observations = new java.util.ArrayList<ExtractionGeologyInvalidated.Observation>(count);
            for (int i = 0; i < count; i++) observations.add(new ExtractionGeologyInvalidated.Observation(
                    FrontierWorldStateCodec.readPosition(in), in.readLong()));
            return new ExtractionGeologyInvalidated(observations);
        }),
        codec("frontier.extraction_area_extended.v3", (out, payload) -> {
            var value = (ExtractionAreaExtended) payload;
            out.writeUTF(value.siteId().value()); out.writeLong(value.expectedRevision()); out.writeInt(value.columns().size());
            for (var column : value.columns()) {
                FrontierWorldStateCodec.writePosition(out, column.station().support());
                FrontierWorldStateCodec.writePosition(out, column.floor().support());
                writeSample(out, column.support()); writeSample(out, column.upper()); writeSample(out, column.lower());
                out.writeByte(column.overburden().size());
                for (var sample : column.overburden()) writeSample(out, sample);
            }
            PedestrianAccessReceiptCodec.write(out, value.access());
        }, in -> {
            var site = new SubjectId(in.readUTF()); long revision = in.readLong(); int count = in.readInt();
            if (count < 1 || count > io.farfrontier.palemirror.frontier.v3.model.geometry.AdjacentExcavationPlanner.MAX_COLUMNS)
                throw new IllegalArgumentException("unbounded excavation extension");
            var columns = new java.util.ArrayList<io.farfrontier.palemirror.frontier.v3.model.geometry.AdjacentExcavationPlanner.Column<
                    io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction.Block>>();
            for (int i = 0; i < count; i++) {
                var station = new SurfaceAnchor(FrontierWorldStateCodec.readPosition(in));
                var floor = new SurfaceAnchor(FrontierWorldStateCodec.readPosition(in));
                var support = readSample(in); var upper = readSample(in); var lower = readSample(in);
                int overhead = in.readUnsignedByte();
                if (overhead > io.farfrontier.palemirror.frontier.v3.model.geometry.AdjacentExcavationPlanner.MAX_CLEARANCE_HEIGHT - 2)
                    throw new IllegalArgumentException("unbounded overburden payload");
                var samples = new java.util.ArrayList<io.farfrontier.palemirror.frontier.v3.model.geometry.KnownBlockGeometry.Sample<
                        io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction.Block>>();
                for (int j = 0; j < overhead; j++) samples.add(readSample(in));
                columns.add(new io.farfrontier.palemirror.frontier.v3.model.geometry.AdjacentExcavationPlanner.Column<>(
                        station, floor, support, upper, lower, samples));
            }
            return new ExtractionAreaExtended(site, revision, columns, PedestrianAccessReceiptCodec.read(in));
        }), codec("frontier.extraction_frontier_opened", (out, payload) -> {
            var value = (ExtractionFrontierOpened) payload;
            out.writeUTF(value.siteId().value()); out.writeLong(value.expectedRevision()); out.writeInt(value.cells().size());
            for (long cell : value.cells().stream().sorted().toList()) out.writeLong(cell);
            PedestrianAccessReceiptCodec.write(out, value.access());
        }, in -> {
            var site = new SubjectId(in.readUTF()); long revision = in.readLong(); int count = in.readInt();
            if (count < 1 || count > WorkAreaDevelopment.MAX_CELLS) throw new IllegalArgumentException("unbounded frontier opening");
            var cells = new java.util.HashSet<Long>();
            for (int index = 0; index < count; index++) if (!cells.add(in.readLong())) throw new IllegalArgumentException("duplicate developed cell");
            return new ExtractionFrontierOpened(site, revision, cells, PedestrianAccessReceiptCodec.read(in));
        }), codec("frontier.extraction_work_started", (out, payload) -> {
            var value = (ExtractionWorkStarted) payload;
            ExtractionWorkCodec.write(out, value.work()); out.writeLong(value.expectedOrdinal());
            PedestrianRouteReceiptCodec.write(out, value.toolRoute());
            PedestrianRouteReceiptCodec.write(out, value.sourceRoute());
            PedestrianRouteReceiptCodec.write(out, value.storageRoute());
        }, in -> new ExtractionWorkStarted(ExtractionWorkCodec.read(in), in.readLong(),
                PedestrianRouteReceiptCodec.read(in), PedestrianRouteReceiptCodec.read(in), PedestrianRouteReceiptCodec.read(in))),
        codec("frontier.extraction_work_progressed", (out, payload) -> {
            var value = (ExtractionWorkProgressed) payload;
            out.writeUTF(value.jobId().value()); out.writeLong(value.expectedRevision()); out.writeByte(value.operation().wireTag());
            writeDecision(out, value.decision());
        }, in -> new ExtractionWorkProgressed(new SubjectId(in.readUTF()), in.readLong(),
                ExtractionWorkProgressed.Operation.decode(in.readUnsignedByte()), readDecision(in))),
        codec("frontier.extraction_source_boundary", (out, payload) -> {
            var value = (ExtractionSourceBoundary) payload; out.writeUTF(value.region().siteId().value());
            out.writeInt(value.region().chunkX()); out.writeInt(value.region().chunkZ()); out.writeByte(value.operation().wireTag());
            out.writeLong(value.expectedEpoch()); out.writeLong(value.expectedReplicaRevision()); out.writeUTF(value.fingerprint());
        }, in -> new ExtractionSourceBoundary(new io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionRegion(
                new SubjectId(in.readUTF()), in.readInt(), in.readInt()), ExtractionSourceBoundary.Operation.decode(in.readUnsignedByte()),
                in.readLong(), in.readLong(), in.readUTF())),
        codec("frontier.extraction_geometry_changed", (out, payload) -> {
            var value = (ExtractionGeometryChanged) payload; var cell = value.predecessor();
            out.writeInt(cell.key().family().wireTag()); out.writeUTF(cell.key().owner().value());
            out.writeByte(cell.key().role().wireTag()); out.writeLong(cell.key().cell());
            FrontierWorldStateCodec.writePosition(out, cell.position()); out.writeLong(cell.revision());
            ExtractionSiteStateCodec.writeBlock(out, cell.block()); ExtractionSiteStateCodec.writeBlock(out, value.actual());
        }, in -> new ExtractionGeometryChanged(new WorksiteBlock(new WorksiteBlock.Key(CellMutationKey.OwnerFamily.decode(in.readInt()),
                new SubjectId(in.readUTF()), WorksiteBlock.Role.decode(in.readUnsignedByte()), in.readLong()),
                FrontierWorldStateCodec.readPosition(in), in.readLong(), ExtractionSiteStateCodec.readBlock(in)), ExtractionSiteStateCodec.readBlock(in))),
        codec("frontier.extraction_source_changed", (out, payload) -> {
            var value = (ExtractionSourceChanged) payload;
            out.writeInt(value.target().key().family().wireTag()); out.writeUTF(value.target().key().owner().value());
            out.writeLong(value.target().key().cell()); out.writeLong(value.target().revision());
            ExtractionSiteStateCodec.writeBlock(out, value.actual()); out.writeLong(value.sourceEpoch()); out.writeLong(value.sourceReplicaRevision());
            out.writeBoolean(value.unapplied().isPresent());
            if (value.unapplied().isPresent()) {
                var abort = value.unapplied().orElseThrow(); out.writeUTF(abort.jobId().value());
                ExtractionWorkCodec.writeStep(out, abort.step()); PhysicalObservationStackCodec.writeStacks(out, abort.unchangedHand());
            }
        }, in -> {
            var target = new io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionTarget(
                    new CellMutationKey(CellMutationKey.OwnerFamily.decode(in.readInt()), new SubjectId(in.readUTF()), in.readLong()), in.readLong());
            var actual = ExtractionSiteStateCodec.readBlock(in); long epoch = in.readLong(), replica = in.readLong();
            var abort = java.util.Optional.<ExtractionSourceChanged.UnappliedEffect>empty();
            if (in.readBoolean()) {
                var job = new SubjectId(in.readUTF()); var step = ExtractionWorkCodec.readStep(in);
                if (!(step instanceof io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionPhysicalStep.BlockWork block))
                    throw new IllegalArgumentException("external source abort requires a nominal block effect");
                abort = java.util.Optional.of(new ExtractionSourceChanged.UnappliedEffect(job, block, PhysicalObservationStackCodec.readStacks(in)));
            }
            return new ExtractionSourceChanged(target, actual, epoch, replica, abort);
        }),
        codec("frontier.extraction_hot_prepared", (out, payload) -> {
            var value = (ExtractionHotPrepared) payload; out.writeUTF(value.jobId().value()); ExtractionWorkCodec.writeStep(out, value.step());
        }, in -> new ExtractionHotPrepared(new SubjectId(in.readUTF()), ExtractionWorkCodec.readStep(in))),
        codec("frontier.extraction_hot_cancelled", (out, payload) -> {
            var value = (ExtractionHotCancelled) payload; out.writeUTF(value.jobId().value()); ExtractionWorkCodec.writeStep(out, value.step());
        }, in -> new ExtractionHotCancelled(new SubjectId(in.readUTF()), ExtractionWorkCodec.readStep(in))),
        codec("frontier.extraction_hot_observed", (out, payload) -> writeEffect(out, (ExtractionHotObserved) payload), ExtractionPayloadCodecs::readEffect),
        codec("frontier.extraction_retired_effect_observed", (out, payload) -> {
            var value = (ExtractionRetiredEffectObserved) payload; writeEffect(out, value.effect()); out.writeBoolean(value.applied());
        }, in -> new ExtractionRetiredEffectObserved(readEffect(in), in.readBoolean())),
        codec("frontier.extraction_death_settled", (out, payload) -> {
            var value = (ExtractionDeathSettled) payload;
            out.writeUTF(value.identity().body().actorId().value()); out.writeLong(value.identity().body().physicalEpoch());
            ActorExecutionStateCodec.writeId(out, value.identity().execution()); out.writeLong(value.expectedRevision());
        }, in -> new ExtractionDeathSettled(new io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId(
                new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId(new SubjectId(in.readUTF()), in.readLong()),
                ActorExecutionStateCodec.readId(in)), in.readLong())),
        codec("frontier.extraction_hand_custody_observed", (out, payload) -> {
            var value = (ExtractionHandCustodyObserved) payload; out.writeUTF(value.jobId().value());
            out.writeUTF(value.identity().body().actorId().value()); out.writeLong(value.identity().body().physicalEpoch());
            ActorExecutionStateCodec.writeId(out, value.identity().execution()); out.writeByte(value.boundary().wireTag());
            PhysicalObservationStackCodec.writeStacks(out, List.of(value.stack()));
        }, in -> {
            var id = new SubjectId(in.readUTF());
            var body = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId(new SubjectId(in.readUTF()), in.readLong());
            var identity = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId(body, ActorExecutionStateCodec.readId(in));
            var boundary = ExtractionHandCustodyObserved.Boundary.decode(in.readUnsignedByte()); var stacks = PhysicalObservationStackCodec.readStacks(in);
            if (stacks.size() != 1) throw new IllegalArgumentException("mining hand boundary needs its single observed stack");
            return new ExtractionHandCustodyObserved(id, identity, boundary, stacks.getFirst());
        })));
    }
    private static void writeEffect(DataOutputStream out, ExtractionHotObserved value) throws IOException {
        out.writeUTF(value.jobId().value()); ExtractionWorkCodec.writeStep(out, value.step());
        PhysicalObservationStackCodec.writeStacks(out, value.remainingSource()); PhysicalObservationStackCodec.writeStacks(out, value.destination());
        out.writeBoolean(value.externalSuccessor().isPresent());
        if (value.externalSuccessor().isPresent()) ExtractionSiteStateCodec.writeBlock(out, value.externalSuccessor().orElseThrow());
    }
    private static ExtractionHotObserved readEffect(DataInputStream in) throws IOException {
        return new ExtractionHotObserved(new SubjectId(in.readUTF()), ExtractionWorkCodec.readStep(in),
                PhysicalObservationStackCodec.readStacks(in), PhysicalObservationStackCodec.readStacks(in),
                in.readBoolean() ? java.util.Optional.of(ExtractionSiteStateCodec.readBlock(in)) : java.util.Optional.empty());
    }
    private static void writeSample(DataOutputStream out, io.farfrontier.palemirror.frontier.v3.model.geometry.KnownBlockGeometry.Sample<
            io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction.Block> sample) throws IOException {
        ExtractionSiteStateCodec.writeBlock(out, sample.block()); out.writeLong(sample.revision());
        if (sample.permission() != io.farfrontier.palemirror.frontier.v3.model.geometry.KnownBlockGeometry.Sample.Permission.PUBLIC)
            throw new IllegalArgumentException("protected sample cannot authorize excavation");
        out.writeByte(1); // Stable tag of the proposal's explicit PUBLIC declaration.
    }
    private static io.farfrontier.palemirror.frontier.v3.model.geometry.KnownBlockGeometry.Sample<
            io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction.Block> readSample(DataInputStream in) throws IOException {
        var block = ExtractionSiteStateCodec.readBlock(in); long revision = in.readLong();
        if (in.readUnsignedByte() != 1) throw new IllegalArgumentException("unsupported excavation geometry permission");
        return new io.farfrontier.palemirror.frontier.v3.model.geometry.KnownBlockGeometry.Sample<>(block, revision,
                io.farfrontier.palemirror.frontier.v3.model.geometry.KnownBlockGeometry.Sample.Permission.PUBLIC);
    }
    private interface Writer { void write(DataOutputStream out, FrontierPayload payload) throws IOException; }
    private static void writeDecision(DataOutputStream out,
            java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionWorkDecision> decision) throws IOException {
        if (decision.isEmpty()) { out.writeByte(0); return; }
        var value = decision.orElseThrow();
        switch (value) {
            case io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionWorkDecision.Source source -> {
                out.writeByte(1); writeSource(out, source);
            }
            case io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionWorkDecision.Storage storage -> {
                out.writeByte(2); ActorExecutionStateCodec.writeId(out, storage.execution());
                FrontierWorldStateCodec.writePosition(out, storage.origin().support());
                ShipmentStateCodec.endpoint(out, storage.destination()); PedestrianRouteReceiptCodec.write(out, storage.route());
            }
            case io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionWorkDecision.Finished finished -> {
                out.writeByte(3); ActorExecutionStateCodec.writeId(out, finished.execution());
            }
            case io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionWorkDecision.StorePart part -> {
                out.writeByte(4); ActorExecutionStateCodec.writeId(out, part.execution());
            }
            case io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionWorkDecision.Relocate relocation -> {
                out.writeByte(5); writeSource(out, relocation.source());
                ShipmentStateCodec.endpoint(out, relocation.destination()); PedestrianRouteReceiptCodec.write(out, relocation.storageRoute());
            }
        }
    }
    private static java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionWorkDecision> readDecision(DataInputStream in) throws IOException {
        return switch (in.readUnsignedByte()) {
            case 0 -> java.util.Optional.empty();
            case 1 -> java.util.Optional.of(readSource(in));
            case 2 -> java.util.Optional.of(new io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionWorkDecision.Storage(
                    ActorExecutionStateCodec.readId(in), new SurfaceAnchor(FrontierWorldStateCodec.readPosition(in)),
                    ShipmentStateCodec.endpoint(in), PedestrianRouteReceiptCodec.read(in)));
            case 3 -> java.util.Optional.of(new io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionWorkDecision.Finished(ActorExecutionStateCodec.readId(in)));
            case 4 -> java.util.Optional.of(new io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionWorkDecision.StorePart(ActorExecutionStateCodec.readId(in)));
            case 5 -> {
                var selected = readSource(in);
                yield java.util.Optional.of(new io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionWorkDecision.Relocate(
                        selected, ShipmentStateCodec.endpoint(in), PedestrianRouteReceiptCodec.read(in)));
            }
            default -> throw new IllegalArgumentException("unknown extraction selected-decision wire tag");
        };
    }
    private static void writeSource(DataOutputStream out,
            io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionWorkDecision.Source source) throws IOException {
        ActorExecutionStateCodec.writeId(out, source.execution());
        FrontierWorldStateCodec.writePosition(out, source.origin().support());
        var target = source.target(); out.writeByte(target.key().family().wireTag());
        out.writeUTF(target.key().owner().value()); out.writeLong(target.key().cell()); out.writeLong(target.revision());
        PedestrianRouteReceiptCodec.write(out, source.route());
    }
    private static io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionWorkDecision.Source readSource(DataInputStream in) throws IOException {
        var execution = ActorExecutionStateCodec.readId(in); var origin = new SurfaceAnchor(FrontierWorldStateCodec.readPosition(in));
        var target = new io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionTarget(new CellMutationKey(
                CellMutationKey.OwnerFamily.decode(in.readUnsignedByte()), new SubjectId(in.readUTF()), in.readLong()), in.readLong());
        return new io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionWorkDecision.Source(
                execution, origin, target, PedestrianRouteReceiptCodec.read(in));
    }
    private interface Reader { FrontierPayload read(DataInputStream in) throws IOException; }
    private static PayloadCodec codec(String type, Writer writer, Reader reader) {
        return new PayloadCodec() {
            public String type() { return type; }
            public byte[] encode(FrontierPayload payload) {
                try { var bytes = new ByteArrayOutputStream(); try (var out = new DataOutputStream(bytes)) { writer.write(out, payload); } return bytes.toByteArray(); }
                catch (IOException failure) { throw new IllegalStateException("in-memory extraction encode failed", failure); }
            }
            public FrontierPayload decode(byte[] bytes) {
                try (var in = new DataInputStream(new ByteArrayInputStream(bytes))) {
                    var payload = reader.read(in);
                    if (in.available() != 0) throw new IllegalArgumentException("trailing extraction payload bytes");
                    return payload;
                } catch (IOException failure) { throw new IllegalArgumentException("truncated extraction payload", failure); }
            }
        };
    }
}
