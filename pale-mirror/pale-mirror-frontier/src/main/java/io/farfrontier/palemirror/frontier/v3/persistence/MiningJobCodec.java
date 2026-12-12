package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId;
import io.farfrontier.palemirror.frontier.v3.model.tooling.ToolUse;
import java.io.*;
import java.util.*;

/** Mining's own continuation, using the existing shared resource grammars. */
public final class MiningJobCodec {
    private MiningJobCodec() { }
    public static byte[] effect(MiningJob.Execution value) {
        try {
            var bytes = new ByteArrayOutputStream(); var out = new DataOutputStream(bytes); execution(out, value); out.flush(); return bytes.toByteArray();
        } catch (IOException failure) { throw new UncheckedIOException(failure); }
    }
    static void optional(DataOutputStream out, Optional<MiningJob> job) throws IOException {
        out.writeBoolean(job.isPresent()); if (job.isPresent()) write(out, job.orElseThrow());
    }
    static Optional<MiningJob> optional(DataInputStream in) throws IOException { return in.readBoolean() ? Optional.of(read(in)) : Optional.empty(); }
    static void write(DataOutputStream out, MiningJob job) throws IOException {
        ResidentAuthorityCodec.change(out, job.admission()); out.writeByte(job.phase().wireTag()); ExactEquipmentCodec.change(out, job.toolClaim());
        ShipmentStateCodec.endpoint(out, job.toolReturn()); CombatWire.id(out, job.returnSlot().containerId()); out.writeInt(job.returnSlot().slot());
        out.writeBoolean(job.toolRequest().isPresent()); if (job.toolRequest().isPresent()) ExactEquipmentCodec.change(out, job.toolRequest().orElseThrow());
        out.writeBoolean(job.work().isPresent()); if (job.work().isPresent()) work(out, job.work().orElseThrow());
        out.writeBoolean(job.stock().isPresent()); if (job.stock().isPresent()) ResourceStockCodec.change(out, job.stock().orElseThrow());
        out.writeBoolean(job.delivery().isPresent()); if (job.delivery().isPresent()) ResourceItemOrderCodec.write(out, job.delivery().orElseThrow());
        FrontierWorldStateCodec.writePosition(out, job.returnTo().support()); out.writeBoolean(job.release().isPresent());
        if (job.release().isPresent()) ResidentAuthorityCodec.change(out, job.release().orElseThrow()); out.writeLong(job.movementRevision()); out.writeLong(job.changedAt());
    }
    static MiningJob read(DataInputStream in) throws IOException {
        if (!(ResidentAuthorityCodec.change(in) instanceof ResidentAuthorityChange.Acquire admission)) throw new IOException("mining lost its admission");
        var phase = MiningJob.Phase.require(in.readUnsignedByte());
        if (!(ExactEquipmentCodec.change(in) instanceof ExactEquipmentChange.Reserve claim)) throw new IOException("mining lost its tool claim");
        var endpoint = ShipmentStateCodec.endpoint(in); var slot = new InventoryCustody.ContainerSlot(CombatWire.id(in), in.readInt());
        var tool = in.readBoolean() ? Optional.of(ExactEquipmentCodec.change(in)) : Optional.<ExactEquipmentChange>empty();
        var work = in.readBoolean() ? Optional.of(work(in)) : Optional.<MiningJob.Work>empty();
        var stock = in.readBoolean() ? Optional.of(ResourceStockCodec.change(in, 0)) : Optional.<ResourceStockChange>empty();
        var delivery = Optional.<ActorContainerItemOrder>empty();
        if (in.readBoolean()) { if (!(ResourceItemOrderCodec.read(in) instanceof ActorContainerItemOrder order)) throw new IOException("mining lost its personal cargo order"); delivery = Optional.of(order); }
        var home = new SurfaceAnchor(FrontierWorldStateCodec.readPosition(in)); var release = Optional.<ResidentAuthorityChange.Release>empty();
        if (in.readBoolean()) { if (!(ResidentAuthorityCodec.change(in) instanceof ResidentAuthorityChange.Release value)) throw new IOException("mining lost its release"); release = Optional.of(value); }
        return new MiningJob(admission, phase, claim, endpoint, slot, tool, work, stock, delivery, home, release, in.readLong(), in.readLong());
    }
    private static void work(DataOutputStream out, MiningJob.Work value) throws IOException {
        CombatWire.id(out, value.site()); out.writeLong(value.cell()); out.writeLong(value.targetCell()); out.writeLong(value.sourceRevision());
        FrontierWorldStateCodec.writePosition(out, value.station().support()); BlockExtractionStateCodec.write(out, value.extraction()); WorkStateCodec.writeProgress(out, Optional.of(value.progress()));
        out.writeBoolean(value.execution().isPresent()); if (value.execution().isPresent()) execution(out, value.execution().orElseThrow());
        out.writeBoolean(value.completed().isPresent()); if (value.completed().isPresent()) {
            var completed = value.completed().orElseThrow(); OwnedWorkEffectCodec.write(out, completed.effect());
            ExactEquipmentCodec.change(out, completed.tool()); out.writeBoolean(completed.output().isPresent());
            if (completed.output().isPresent()) ResourceExtractionCodec.write(out, completed.output().orElseThrow());
        }
        out.writeBoolean(value.sourceUse().isPresent()); if (value.sourceUse().isPresent()) SourceProductionRequestCodec.use(out, value.sourceUse().orElseThrow());
    }
    private static MiningJob.Work work(DataInputStream in) throws IOException {
        var site = CombatWire.id(in); long cell = in.readLong(), target = in.readLong(), revision = in.readLong();
        var station = new SurfaceAnchor(FrontierWorldStateCodec.readPosition(in)); var extraction = BlockExtractionStateCodec.read(in); var progress = WorkStateCodec.readProgress(in).orElseThrow(() -> new IOException("mining lost its paid work"));
        var execution = in.readBoolean() ? Optional.of(execution(in)) : Optional.<MiningJob.Execution>empty();
        var completed = Optional.<MiningJob.Completion>empty();
        if (in.readBoolean()) {
            var effect = OwnedWorkEffectCodec.read(in);
            if (!(ExactEquipmentCodec.change(in) instanceof ExactEquipmentChange.WorkUsed tool)) throw new IOException("mining completion lost its exact tool consequence");
            completed = Optional.of(new MiningJob.Completion(effect, tool, in.readBoolean() ? Optional.of(ResourceExtractionCodec.read(in)) : Optional.empty()));
        }
        var sourceUse = in.readBoolean() ? Optional.of(SourceProductionRequestCodec.use(in)) : Optional.<SourceProductionRequest.Use>empty();
        return new MiningJob.Work(site, cell, target, revision, station, extraction, progress, execution, completed, sourceUse);
    }
    private static void execution(DataOutputStream out, MiningJob.Execution value) throws IOException {
        CombatWire.uuid(out, value.intent()); ResidentAuthorityCodec.grant(out, value.worker()); out.writeBoolean(value.hot().isPresent());
        if (value.hot().isPresent()) CombatWire.actuation(out, value.hot().orElseThrow()); else OwnedWorkEffectCodec.cold(out, value.cold().orElseThrow());
        out.writeLong(value.sourceGeneration()); ExactItemStateCodec.write(out, value.tool().before()); out.writeInt(value.tool().wear());
        ResourceStockCodec.borrow(out, value.access()); out.writeBoolean(value.cargo().isPresent());
        if (value.cargo().isPresent()) { var cargo = value.cargo().orElseThrow(); ResourceLotCodec.write(out, cargo.part()); CombatWire.id(out, cargo.account()); out.writeInt(cargo.slot().index()); }
        BlockExtractionStateCodec.write(out, value.extraction());
    }
    private static MiningJob.Execution execution(DataInputStream in) throws IOException {
        var intent = CombatWire.uuid(in); var grant = ResidentAuthorityCodec.grant(in); boolean nativeEffect = in.readBoolean();
        var hot = nativeEffect ? Optional.of(CombatWire.actuation(in)) : Optional.<ActorActuationId>empty();
        var cold = nativeEffect ? Optional.<OwnedWorkEffect.ColdResult>empty() : Optional.of(OwnedWorkEffectCodec.cold(in));
        long source = in.readLong(); var tool = new ToolUse(ExactItemStateCodec.read(in), in.readInt());
        var access = ResourceStockCodec.borrow(in);
        var cargo = in.readBoolean() ? Optional.of(new MiningJob.Cargo(ResourceLotCodec.read(in), CombatWire.id(in), new ActorItemSlot.Pocket(in.readInt()))) : Optional.<MiningJob.Cargo>empty();
        return new MiningJob.Execution(intent, grant, hot, cold, source, tool, access, cargo, BlockExtractionStateCodec.read(in));
    }
}
