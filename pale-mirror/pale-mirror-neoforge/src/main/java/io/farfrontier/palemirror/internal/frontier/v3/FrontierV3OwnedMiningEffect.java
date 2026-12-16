package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtractionPort;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.MiningJobCodec;
import java.security.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;

/** Mining's block contact/output adapter. Actual loot, tool
 * mutation and the operation protocol are existing domain-neutral ports. */
final class FrontierV3OwnedMiningEffect {
    record Outcome(Optional<MiningJob.Completion> completed, boolean unused, Optional<UUID> ticket) { }
    private FrontierV3OwnedMiningEffect() { }
    static boolean supportAvailable(ServerLevel level, BlockPosition source, CanonicalOwnerId producer, Runnable ready) {
        var bodies = FrontierV3PersistentHosts.bodies(level);
        return bodies != null && !bodies.supportUnavailable(level, source, level.getGameTime(), producer, ready);
    }

    static Optional<MiningJob.Execution> prepare(ServerLevel level, FrontierRuleset rules, ExtractionOwnerState state, MiningJob job,
            ResidentAuthorityState.Grant grant, ActorActuationId hot, ExactEquipmentState tool, ResourceStockState stock,
            Villager body, FrontierV3OwnedActivityNavigation navigation, Runnable ready) {
        var work = job.work().orElseThrow(); var source = state.sources().get(work.site());
        if (!supportAvailable(level, work.extraction().target(), state.owner(), ready)) return Optional.empty();
        if (source == null || source.surface().filter(value -> value.cold() || !value.loading().isEmpty()).isPresent()
                || work.execution().isPresent() || !work.progress().complete()) return Optional.empty();
        if (!work.matchesCurrent(source)) return Optional.empty();
        var port = new FrontierV3MinecraftBlockExtraction(level, body, new FrontierV3ActorActuation(hot, navigation::read), rules.tools());
        io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction extraction;
        try { extraction = port.prepare(work.extraction().operationId(), work.extraction().execution(), work.extraction().target(), work.extraction().definition()); }
        catch (IllegalArgumentException noCurrentContact) { return Optional.empty(); }
        var prepared = OwnedMiningWork.plan(rules, job, grant, tool, stock, stock.resources(), extraction, Optional.empty(), Optional.of(hot), 0);
        return prepared.filter(value -> FrontierV3ToolUse.before(body.getMainHandItem(), value.tool())
                && cargoReady(stock, body, hot, value)
                && cargoMatches(body, value, false));
    }
    static Outcome apply(ServerLevel level, FrontierRuleset rules, ExtractionOwnerState state, MiningJob job,
            FrontierV3ResidentOwners.ResidentHandle person, ExactEquipmentState tool, ResourceStockState stock, FrontierV3OwnedActivityNavigation navigation, Runnable ready) {
        var work = job.work().orElseThrow(); var execution = work.execution().orElseThrow(); var journal = FrontierV3OperationLedger.get(level);
        var fingerprint = fingerprint(execution);
        var retained = journal.find(FrontierV3OperationReceipt.Protocol.EXTRACTION_BLOCK, job.id(), execution.intent().toString()).orElse(null);
        if (retained != null) {
            if (!retained.declaration().fingerprint().equals(fingerprint)) throw new IllegalStateException("mining changed its retained child operation");
            if (retained.cancelled()) return new Outcome(Optional.empty(), true, Optional.of(retained.ticket()));
            if (retained.applied().equals(retained.declaration().participants())) return completed(job, tool, stock, retained);
        }
        if (!supportAvailable(level, work.extraction().target(), state.owner(), ready)) return cancel(level, job);
        var entity = level.getEntity(ActorBodyId.entityId(state.owner().world(), job.actor())); var hot = execution.hot().orElseThrow();
        var facts = person.actuationFacts().orElse(null);
        boolean current = entity instanceof Villager body && facts != null && FrontierV3ActorActuation.current(facts, hot, body)
                && person.authorityView().filter(value -> value.state().current().equals(Optional.of(execution.worker()))).isPresent()
                && FrontierV3SemanticMovement.arrived(level, body, work.station());
        if (!current) return cancel(level, job);
        var body = (Villager) entity; var extraction = execution.extraction(); var target = new BlockPos(extraction.target().x(), extraction.target().y(), extraction.target().z());
        if (!FrontierV3LoadedWorld.ready(level, target)) return new Outcome(Optional.empty(), false, Optional.empty());
        var after = FrontierV3MinecraftBlockExtraction.block(extraction.definition().after());
        var port = new FrontierV3MinecraftBlockExtraction(level, body, new FrontierV3ActorActuation(hot, navigation::read), rules.tools());
        var participants = List.of(FrontierV3OperationChunks.current(level, target), FrontierV3OperationEntityParticipant.current(body, hot.body().physicalEpoch()));
        var declaration = new FrontierV3OperationReceipt.Declaration(FrontierV3OperationReceipt.Protocol.EXTRACTION_BLOCK, job.id(), execution.intent().toString(), fingerprint,
                participants.stream().map(FrontierV3MinecraftOperation.Participant::identity).collect(java.util.stream.Collectors.toSet()));
        var result = FrontierV3MinecraftOperation.apply(level, declaration, participants, () -> {
            var live = person.actuationFacts().orElse(null);
            if (!supportAvailable(level, work.extraction().target(), state.owner(), ready)
                    || live == null || !FrontierV3ActorActuation.current(live, hot, body) || !FrontierV3SemanticMovement.arrived(level, body, work.station())
                    || tool.nativePending() || !tool.lastItem().equals(execution.tool().before()) || !tool.reservation().equals(Optional.of(job.toolClaim()))
                    || !FrontierV3ToolUse.before(body.getMainHandItem(), execution.tool()) || !execution.access().equals(stock.access().get(state.owner()))
                    || !cargoReady(stock, body, hot, execution)
                    || !cargoMatches(body, execution, false)) return false;
            try { return port.prepare(work.extraction().operationId(), work.extraction().execution(), work.extraction().target(), work.extraction().definition()).equals(extraction); }
            catch (IllegalArgumentException changed) { return false; }
        }, FrontierV3ManagedBlockWrites.effect(level, List.of(new FrontierV3ManagedBlockWrites.PlannedWrite(target, after)), () -> {
            // The actual block and loot must still match this retained source.
            if (port.apply(extraction) != BlockExtractionPort.Result.APPLIED) return false;
            if (!FrontierV3ToolUse.apply(body.getMainHandItem(), execution.tool())) throw new IllegalStateException("mining tool changed after its admitted block mutation");
            execution.cargo().ifPresent(cargo -> FrontierV3ActorResourceSlots.set(body, cargo.slot(), FrontierV3FungibleItemStacks.stack(cargo.part().itemKind(), cargo.part().quantity())));
            return true;
        }), () -> level.getBlockState(target).equals(after) && FrontierV3ToolUse.after(body.getMainHandItem(), execution.tool())
                && cargoMatches(body, execution, true));
        if (result.pending()) return new Outcome(Optional.empty(), false, Optional.empty());
        retained = journal.require(result.ticket());
        if (result.complete()) return completed(job, tool, stock, retained);
        if (retained.cancelled()) return new Outcome(Optional.empty(), true, Optional.of(retained.ticket()));
        throw new IllegalStateException("mining child has an ambiguous native outcome: " + result.status());
    }
    private static Outcome completed(MiningJob job, ExactEquipmentState tool, ResourceStockState stock, FrontierV3OperationReceipt receipt) {
        var prepared = job.work().orElseThrow().execution().orElseThrow();
        var result = new OwnedWorkEffect.NativeResult(prepared.worker().controller(), receipt.ticket(), receipt.declaration().fingerprint(), receipt.sequence());
        return new Outcome(Optional.of(OwnedMiningWork.completion(job, prepared, tool, stock, Optional.of(result))), false, Optional.of(receipt.ticket()));
    }
    private static Outcome cancel(ServerLevel level, MiningJob job) {
        var execution = job.work().orElseThrow().execution().orElseThrow();
        return FrontierV3MinecraftOperation.cancelUnusedOperation(level, FrontierV3OperationReceipt.Protocol.EXTRACTION_BLOCK, job.id(), execution.intent().toString())
                .map(value -> new Outcome(Optional.empty(), true, value.cancelledTicket())).orElseGet(() -> new Outcome(Optional.empty(), false, Optional.empty()));
    }
    static void acknowledge(ServerLevel level, UUID ticket) {
        FrontierV3OperationLedger.get(level).acknowledgeOwner(ticket);
    }
    private static boolean cargoReady(ResourceStockState stock, Villager body, ActorActuationId hot, MiningJob.Execution execution) {
        return execution.cargo().map(cargo -> FrontierV3ActorResourceSlots.extractionCargoReady(stock.resources(), body,
                hot.body(), cargo.account(), cargo.slot(), cargo.part(), execution.extraction().output().getFirst())).orElse(true);
    }
    private static boolean cargoMatches(Villager body, MiningJob.Execution execution, boolean applied) {
        return execution.cargo().map(cargo -> plain(FrontierV3ActorResourceSlots.get(body, cargo.slot()), cargo.part().itemKind(),
                cargo.part().quantity() - (applied ? 0 : execution.extraction().output().getFirst().quantity()))).orElse(true);
    }
    private static boolean plain(ItemStack stack, String kind, int count) {
        return count == 0 ? stack.isEmpty() : stack.getCount() == count && BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().equals(kind)
                && ItemStack.isSameItemSameComponents(stack, new ItemStack(stack.getItem(), count));
    }
    private static String fingerprint(MiningJob.Execution execution) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(MiningJobCodec.effect(execution))); }
        catch (NoSuchAlgorithmException failure) { throw new IllegalStateException(failure); }
    }
}
