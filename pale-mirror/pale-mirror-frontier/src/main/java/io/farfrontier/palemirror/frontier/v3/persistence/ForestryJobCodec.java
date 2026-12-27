package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId;
import io.farfrontier.palemirror.frontier.v3.model.tooling.ToolUse;
import java.io.*;
import java.util.*;

/** Forestry's own continuation, using the existing shared resource grammars. */
public final class ForestryJobCodec {
    private ForestryJobCodec() { }
    public static byte[] effect(ForestryJob.Execution value) {
        try {
            var bytes = new ByteArrayOutputStream(); var out = new DataOutputStream(bytes); execution(out, value); out.flush(); return bytes.toByteArray();
        } catch (IOException failure) { throw new UncheckedIOException(failure); }
    }
    static void optional(DataOutputStream out, Optional<ForestryJob> job) throws IOException {
        out.writeBoolean(job.isPresent()); if (job.isPresent()) write(out, job.orElseThrow());
    }
    static Optional<ForestryJob> optional(DataInputStream in) throws IOException { return in.readBoolean() ? Optional.of(read(in)) : Optional.empty(); }
    static void write(DataOutputStream out, ForestryJob job) throws IOException {
        ResidentAuthorityCodec.change(out, job.admission()); out.writeByte(job.phase().wireTag()); ExactEquipmentCodec.change(out, job.toolClaim());
        ShipmentStateCodec.endpoint(out, job.toolReturn()); CombatWire.id(out, job.returnSlot().containerId()); out.writeInt(job.returnSlot().slot());
        out.writeBoolean(job.toolRequest().isPresent()); if (job.toolRequest().isPresent()) ExactEquipmentCodec.change(out, job.toolRequest().orElseThrow());
        out.writeBoolean(job.work().isPresent()); if (job.work().isPresent()) work(out, job.work().orElseThrow());
        out.writeBoolean(job.stock().isPresent()); if (job.stock().isPresent()) ResourceStockCodec.change(out, job.stock().orElseThrow());
        out.writeBoolean(job.delivery().isPresent()); if (job.delivery().isPresent()) ResourceItemOrderCodec.write(out, job.delivery().orElseThrow());
        FrontierValueCodec.writePosition(out, job.returnTo().support()); out.writeBoolean(job.release().isPresent());
        if (job.release().isPresent()) ResidentAuthorityCodec.change(out, job.release().orElseThrow()); out.writeLong(job.movementRevision()); out.writeLong(job.changedAt());
        out.writeBoolean(job.sourceUse().isPresent()); if (job.sourceUse().isPresent()) SourceProductionRequestCodec.use(out, job.sourceUse().orElseThrow());
        // Only the two planting phases carry it, so jobs written before them keep their meaning.
        if (job.planting().isPresent()) {
            var planting = job.planting().orElseThrow(); out.writeByte(planting.trees().size()); for (var tree : planting.trees()) CombatWire.uuid(out, tree.value());
            FrontierValueCodec.writePosition(out, planting.station().support()); WorkStateCodec.writeProgress(out, Optional.of(planting.progress())); out.writeLong(planting.growthTicks());
        }
    }
    static ForestryJob read(DataInputStream in) throws IOException {
        if (!(ResidentAuthorityCodec.change(in) instanceof ResidentAuthorityChange.Acquire admission)) throw new IOException("forestry lost its admission");
        var phase = ForestryJob.Phase.require(in.readUnsignedByte());
        if (!(ExactEquipmentCodec.change(in) instanceof ExactEquipmentChange.Reserve claim)) throw new IOException("forestry lost its tool claim");
        var endpoint = ShipmentStateCodec.endpoint(in); var slot = new InventoryCustody.ContainerSlot(CombatWire.id(in), in.readInt());
        var tool = in.readBoolean() ? Optional.of(ExactEquipmentCodec.change(in)) : Optional.<ExactEquipmentChange>empty();
        var work = in.readBoolean() ? Optional.of(work(in)) : Optional.<ForestryJob.Work>empty();
        var stock = in.readBoolean() ? Optional.of(ResourceStockCodec.change(in, 0)) : Optional.<ResourceStockChange>empty();
        var delivery = Optional.<ActorContainerItemOrder>empty();
        if (in.readBoolean()) { if (!(ResourceItemOrderCodec.read(in) instanceof ActorContainerItemOrder order)) throw new IOException("forestry lost its personal cargo order"); delivery = Optional.of(order); }
        var home = new SurfaceAnchor(FrontierValueCodec.readPosition(in)); var release = Optional.<ResidentAuthorityChange.Release>empty();
        if (in.readBoolean()) { if (!(ResidentAuthorityCodec.change(in) instanceof ResidentAuthorityChange.Release value)) throw new IOException("forestry lost its release"); release = Optional.of(value); }
        long movement = in.readLong(), changedAt = in.readLong();
        var source = in.readBoolean() ? Optional.of(SourceProductionRequestCodec.use(in)) : Optional.<SourceProductionRequest.Use>empty();
        var planting = Optional.<ForestryJob.Planting>empty();
        if (phase.planting()) {
            var trees = new ArrayList<io.farfrontier.palemirror.frontier.v3.model.forestry.TreeId>();
            for (int i = 0, count = in.readUnsignedByte(); i < count; i++) trees.add(new io.farfrontier.palemirror.frontier.v3.model.forestry.TreeId(CombatWire.uuid(in)));
            planting = Optional.of(new ForestryJob.Planting(trees, new SurfaceAnchor(FrontierValueCodec.readPosition(in)),
                    WorkStateCodec.readProgress(in).orElseThrow(() -> new IOException("grove planting lost its labour")), in.readLong()));
        }
        return new ForestryJob(admission, phase, claim, endpoint, slot, tool, work, stock, delivery, home, release, movement, changedAt, source, planting);
    }
    private static void work(DataOutputStream out, ForestryJob.Work value) throws IOException {
        ForestryWorkCodec.writeFelling(out, value.felling()); out.writeInt(value.applied()); WorkStateCodec.writeProgress(out, Optional.of(value.progress()));
        out.writeBoolean(value.execution().isPresent()); if (value.execution().isPresent()) execution(out, value.execution().orElseThrow());
        out.writeBoolean(value.completed().isPresent()); if (value.completed().isPresent()) {
            var completed = value.completed().orElseThrow(); OwnedWorkEffectCodec.write(out, completed.effect());
            ExactEquipmentCodec.change(out, completed.tool()); if (completed.output().isPresent()) ResourceExtractionCodec.write(out, completed.output().orElseThrow());
        }
    }
    private static ForestryJob.Work work(DataInputStream in) throws IOException {
        var felling = ForestryWorkCodec.readFelling(in); int applied = in.readInt(); var progress = WorkStateCodec.readProgress(in).orElseThrow(() -> new IOException("forestry lost its paid work"));
        var execution = in.readBoolean() ? Optional.of(execution(in)) : Optional.<ForestryJob.Execution>empty();
        var completed = Optional.<ForestryJob.Completion>empty();
        if (in.readBoolean()) {
            var effect = OwnedWorkEffectCodec.read(in);
            if (!(ExactEquipmentCodec.change(in) instanceof ExactEquipmentChange.WorkUsed tool)) throw new IOException("forestry completion lost its exact tool consequence");
            var output = execution.orElseThrow(() -> new IOException("forestry completion lost its strike")).cargo().isEmpty()
                    ? Optional.<ResourceExtractionAccrued>empty() : Optional.of(ResourceExtractionCodec.read(in));
            completed = Optional.of(new ForestryJob.Completion(effect, tool, output));
        }
        return new ForestryJob.Work(felling, applied, progress, execution, completed);
    }
    private static void execution(DataOutputStream out, ForestryJob.Execution value) throws IOException {
        CombatWire.uuid(out, value.intent()); ResidentAuthorityCodec.grant(out, value.worker());
        // Bit 0 was the only content of this byte before a strike could yield nothing; earlier bytes keep their meaning.
        out.writeByte((value.hot().isPresent() ? 1 : 0) | (value.cargo().isEmpty() ? 2 : 0));
        if (value.hot().isPresent()) CombatWire.actuation(out, value.hot().orElseThrow()); else OwnedWorkEffectCodec.cold(out, value.cold().orElseThrow());
        out.writeLong(value.sourceGeneration()); ExactItemStateCodec.write(out, value.tool().before()); out.writeInt(value.tool().wear());
        ResourceStockCodec.borrow(out, value.access()); if (value.cargo().isPresent()) {
            var cargo = value.cargo().orElseThrow(); ResourceLotCodec.write(out, cargo.part()); CombatWire.id(out, cargo.account()); out.writeInt(cargo.slot().index());
        }
        BlockExtractionStateCodec.write(out, value.extraction());
    }
    private static ForestryJob.Execution execution(DataInputStream in) throws IOException {
        var intent = CombatWire.uuid(in); var grant = ResidentAuthorityCodec.grant(in); int form = in.readUnsignedByte();
        if (form > 3) throw new IOException("unknown forestry strike form"); boolean nativeEffect = (form & 1) != 0;
        var hot = nativeEffect ? Optional.of(CombatWire.actuation(in)) : Optional.<ActorActuationId>empty();
        var cold = nativeEffect ? Optional.<OwnedWorkEffect.ColdResult>empty() : Optional.of(OwnedWorkEffectCodec.cold(in));
        long source = in.readLong(); var tool = new ToolUse(ExactItemStateCodec.read(in), in.readInt());
        var access = ResourceStockCodec.borrow(in);
        var cargo = (form & 2) != 0 ? Optional.<ForestryJob.Cargo>empty()
                : Optional.of(new ForestryJob.Cargo(ResourceLotCodec.read(in), CombatWire.id(in), new ActorItemSlot.Pocket(in.readInt())));
        return new ForestryJob.Execution(intent, grant, hot, cold, source, tool, access, cargo, BlockExtractionStateCodec.read(in));
    }
}
