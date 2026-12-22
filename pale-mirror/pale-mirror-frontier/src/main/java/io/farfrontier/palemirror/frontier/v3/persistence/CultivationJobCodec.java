package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.io.*;
import java.util.*;

/** Sparse farmer continuation. Existing grant, equipment, stock and extraction
 * codecs keep their own meanings; no historical field intent is synthesized. */
public final class CultivationJobCodec {
    private CultivationJobCodec() { }
    /** Stable physical identity excludes the later consumer acknowledgement. */
    public static byte[] effect(CultivationJob.CellWork value) {
        try {
            var bytes = new ByteArrayOutputStream(); var out = new DataOutputStream(bytes);
            work(out, new CultivationJob.CellWork(value.intent(), value.target(), value.cell(), value.before(), value.outcome(), value.progress(), value.execution(), Optional.empty(), value.sourceUse(), value.expectedOutput()));
            out.flush(); return bytes.toByteArray();
        } catch (IOException failure) { throw new UncheckedIOException(failure); }
    }
    static void optional(DataOutputStream out, Optional<CultivationJob> value) throws IOException {
        out.writeBoolean(value.isPresent()); if (value.isPresent()) write(out, value.orElseThrow());
    }
    static Optional<CultivationJob> optional(DataInputStream in) throws IOException { return in.readBoolean() ? Optional.of(read(in)) : Optional.empty(); }
    static void write(DataOutputStream out, CultivationJob job) throws IOException {
        ResidentAuthorityCodec.change(out, job.admission()); CombatWire.id(out, job.site());
        // Existing equipment-bearing records retain their original bytes. The
        // high bit of the phase denotes the new form without an equipment loan.
        out.writeByte(job.phase().wireTag() | (job.equipment().isEmpty() ? 0x80 : 0));
        if (job.equipment().isPresent()) {
            ExactEquipmentCodec.change(out, job.toolClaim()); ShipmentStateCodec.endpoint(out, job.toolReturn().endpoint()); slot(out, job.toolReturn().slot());
        }
        out.writeBoolean(job.toolRequest().isPresent()); if (job.toolRequest().isPresent()) ExactEquipmentCodec.change(out, job.toolRequest().orElseThrow());
        out.writeBoolean(job.work().isPresent()); if (job.work().isPresent()) work(out, job.work().orElseThrow());
        out.writeBoolean(job.stock().isPresent()); if (job.stock().isPresent()) ResourceStockCodec.change(out, job.stock().orElseThrow().request());
        out.writeBoolean(job.delivery().isPresent()); if (job.delivery().isPresent()) ResourceItemOrderCodec.write(out, job.delivery().orElseThrow());
        FrontierValueCodec.writePosition(out, job.returnTo().support()); out.writeBoolean(job.release().isPresent());
        if (job.release().isPresent()) ResidentAuthorityCodec.change(out, job.release().orElseThrow()); out.writeLong(job.changedAt());
    }
    static CultivationJob read(DataInputStream in) throws IOException {
        if (!(ResidentAuthorityCodec.change(in) instanceof ResidentAuthorityChange.Acquire admission)) throw new IOException("farmer lost its typed admission");
        var site = CombatWire.id(in); int phaseTag = in.readUnsignedByte(); var phase = CultivationJob.Phase.require(phaseTag & 0x7f);
        var equipment = Optional.<CultivationJob.Equipment>empty();
        if ((phaseTag & 0x80) == 0) {
            if (!(ExactEquipmentCodec.change(in) instanceof ExactEquipmentChange.Reserve claim)) throw new IOException("farmer lost its typed tool loan");
            var returning = new CultivationJob.ToolReturn(ShipmentStateCodec.endpoint(in), slot(in));
            equipment = Optional.of(new CultivationJob.Equipment(claim, returning));
        }
        var tool = in.readBoolean() ? Optional.of(ExactEquipmentCodec.change(in)) : Optional.<ExactEquipmentChange>empty();
        var work = in.readBoolean() ? Optional.of(work(in)) : Optional.<CultivationJob.CellWork>empty();
        var stock = in.readBoolean() ? Optional.of(new CultivationJob.Stock(ResourceStockCodec.change(in, 0))) : Optional.<CultivationJob.Stock>empty();
        var delivery = Optional.<ActorContainerItemOrder>empty();
        if (in.readBoolean()) { if (!(ResourceItemOrderCodec.read(in) instanceof ActorContainerItemOrder order)) throw new IOException("farmer lost its personal delivery order"); delivery = Optional.of(order); }
        var home = new SurfaceAnchor(FrontierValueCodec.readPosition(in)); var release = Optional.<ResidentAuthorityChange.Release>empty();
        if (in.readBoolean()) { if (!(ResidentAuthorityCodec.change(in) instanceof ResidentAuthorityChange.Release request)) throw new IOException("farmer lost its typed release"); release = Optional.of(request); }
        return new CultivationJob(admission, site, phase, equipment, tool, work, stock, delivery, home, release, in.readLong());
    }
    static void cell(DataOutputStream out, ResourceFieldCycle.CellState cell) throws IOException {
        out.writeByte(ResourceFieldCycleStateCodec.soilTag(cell.soil())); out.writeByte(ResourceFieldCycleStateCodec.cropTag(cell.crop())); out.writeInt(cell.growthStage());
        out.writeBoolean(cell.accounted()); out.writeBoolean(cell.yielded()); out.writeBoolean(cell.workAccessBlocked());
    }
    static ResourceFieldCycle.CellState cell(DataInputStream in) throws IOException {
        return new ResourceFieldCycle.CellState(ResourceFieldCycleStateCodec.soil(in.readUnsignedByte()), ResourceFieldCycleStateCodec.crop(in.readUnsignedByte()), in.readInt(), in.readBoolean(), in.readBoolean(), in.readBoolean());
    }
    private static void slot(DataOutputStream out, InventoryCustody.ContainerSlot slot) throws IOException { CombatWire.id(out, slot.containerId()); out.writeInt(slot.slot()); }
    private static InventoryCustody.ContainerSlot slot(DataInputStream in) throws IOException { return new InventoryCustody.ContainerSlot(CombatWire.id(in), in.readInt()); }
    private static void work(DataOutputStream out, CultivationJob.CellWork work) throws IOException {
        CombatWire.uuid(out, work.intent()); var target = work.target(); CombatWire.id(out, target.siteId()); out.writeLong(target.layoutRevision()); out.writeLong(target.cellId().value()); out.writeLong(target.generation());
        var cell = work.cell(); out.writeLong(cell.id().value()); FrontierValueCodec.writePosition(out, cell.crop());
        FrontierValueCodec.writePosition(out, cell.soil().support()); FrontierValueCodec.writePosition(out, cell.workstation().support());
        var before = work.before(); out.writeByte(ResourceFieldCycleStateCodec.soilTag(before.soil())); out.writeByte(ResourceFieldCycleStateCodec.cropTag(before.crop()));
        out.writeInt(before.growthStage()); out.writeBoolean(before.accounted()); out.writeBoolean(before.yielded()); out.writeBoolean(before.workAccessBlocked());
        out.writeUTF(work.outcome().name()); WorkStateCodec.writeProgress(out, Optional.of(work.progress()));
        out.writeBoolean(work.execution().isPresent()); if (work.execution().isPresent()) execution(out, work.execution().orElseThrow());
        out.writeBoolean(work.completed().isPresent()); if (work.completed().isPresent()) completion(out, work.completed().orElseThrow());
        out.writeBoolean(work.sourceUse().isPresent()); if (work.sourceUse().isPresent()) SourceProductionRequestCodec.use(out, work.sourceUse().orElseThrow());
        out.writeInt(work.expectedOutput());
    }
    private static CultivationJob.CellWork work(DataInputStream in) throws IOException {
        var intent = CombatWire.uuid(in); var target = new ResourceFieldWorkTarget(CombatWire.id(in), in.readLong(), new ResourceFieldLayout.CellId(in.readLong()), in.readLong());
        var cell = new ResourceFieldLayout.Cell(new ResourceFieldLayout.CellId(in.readLong()), FrontierValueCodec.readPosition(in),
                new SurfaceAnchor(FrontierValueCodec.readPosition(in)), new SurfaceAnchor(FrontierValueCodec.readPosition(in)));
        var before = new ResourceFieldCycle.CellState(ResourceFieldCycleStateCodec.soil(in.readUnsignedByte()), ResourceFieldCycleStateCodec.crop(in.readUnsignedByte()),
                in.readInt(), in.readBoolean(), in.readBoolean(), in.readBoolean());
        var outcome = ResourceFieldCycle.WorkOutcome.valueOf(in.readUTF()); var progress = WorkStateCodec.readProgress(in).orElseThrow(() -> new IOException("farmer lost its labour clock"));
        return new CultivationJob.CellWork(intent, target, cell, before, outcome, progress,
                in.readBoolean() ? Optional.of(execution(in)) : Optional.empty(), in.readBoolean() ? Optional.of(completion(in)) : Optional.empty(),
                in.readBoolean() ? Optional.of(SourceProductionRequestCodec.use(in)) : Optional.empty(), in.readInt());
    }
    private static void execution(DataOutputStream out, CultivationJob.Execution value) throws IOException {
        ResidentAuthorityCodec.grant(out,value.worker());out.writeBoolean(value.hot().isPresent());
        if(value.hot().isPresent())CombatWire.actuation(out,value.hot().orElseThrow());else OwnedWorkEffectCodec.cold(out,value.cold().orElseThrow());
        var source=value.source();CombatWire.id(out,source.site());out.writeLong(source.layoutRevision());CultivationSurfaceCodec.column(out,source.column());
        out.writeLong(source.savedGeneration());out.writeByte(source.access().wireTag());
        out.writeBoolean(value.tool().isPresent());
        if (value.tool().isPresent()) {
            var tool = value.tool().orElseThrow(); ResidentAuthorityCodec.owner(out, tool.owner()); ResidentAuthorityCodec.operation(out, tool.reservation());
            ExactItemStateCodec.write(out, tool.use().before()); out.writeInt(tool.use().wear());
        }
        out.writeBoolean(value.output().isPresent());
        if (value.output().isPresent()) {
            var output = value.output().orElseThrow(); ResourceStockCodec.borrow(out, output.access()); ResourceLotCodec.write(out, output.part());
            CombatWire.id(out, output.account()); out.writeInt(output.slot().index()); BlockExtractionStateCodec.write(out, output.extraction());
        }
    }
    private static CultivationJob.Execution execution(DataInputStream in) throws IOException {
        var worker = ResidentAuthorityCodec.grant(in); boolean hot = in.readBoolean();
        var body = hot ? Optional.of(CombatWire.actuation(in)) : Optional.<io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId>empty();
        var cold = hot ? Optional.<OwnedWorkEffect.ColdResult>empty() : Optional.of(OwnedWorkEffectCodec.cold(in));
        var source=new CultivationJob.Source(CombatWire.id(in),in.readLong(),CultivationSurfaceCodec.column(in),in.readLong(),CultivationJob.Source.Access.require(in.readUnsignedByte()));
        var tool = in.readBoolean() ? Optional.of(new CultivationJob.Tool(ResidentAuthorityCodec.owner(in), ResidentAuthorityCodec.operation(in),
                new io.farfrontier.palemirror.frontier.v3.model.tooling.ToolUse(ExactItemStateCodec.read(in), in.readInt()))) : Optional.<CultivationJob.Tool>empty();
        var output = in.readBoolean() ? Optional.of(new CultivationJob.Output(ResourceStockCodec.borrow(in), ResourceLotCodec.read(in), CombatWire.id(in),
                new ActorItemSlot.Pocket(in.readInt()), BlockExtractionStateCodec.read(in))) : Optional.<CultivationJob.Output>empty();
        return new CultivationJob.Execution(worker,OwnedWorkEffect.actorWitness(body,cold),tool,output,source);
    }
    private static void completion(DataOutputStream out, CultivationJob.Completion value) throws IOException {
        OwnedWorkEffectCodec.write(out, value.effect()); out.writeBoolean(value.tool().isPresent());
        if (value.tool().isPresent()) ExactEquipmentCodec.change(out, value.tool().orElseThrow());
        out.writeBoolean(value.output().isPresent()); if (value.output().isPresent()) ResourceExtractionCodec.write(out, value.output().orElseThrow());
    }
    private static CultivationJob.Completion completion(DataInputStream in) throws IOException {
        var effect = OwnedWorkEffectCodec.read(in); var tool = Optional.<ExactEquipmentChange.WorkUsed>empty();
        if (in.readBoolean()) { if (!(ExactEquipmentCodec.change(in) instanceof ExactEquipmentChange.WorkUsed use)) throw new IOException("farmer completion has another exact consequence"); tool = Optional.of(use); }
        return new CultivationJob.Completion(effect, tool, in.readBoolean() ? Optional.of(ResourceExtractionCodec.read(in)) : Optional.empty());
    }
}
