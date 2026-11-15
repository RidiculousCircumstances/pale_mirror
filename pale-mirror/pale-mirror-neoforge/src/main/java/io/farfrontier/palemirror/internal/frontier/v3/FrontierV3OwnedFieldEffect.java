package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.tooling.ToolUse;
import io.farfrontier.palemirror.frontier.v3.persistence.CultivationJobCodec;
import java.security.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.registries.BuiltInRegistries;

/** One retained cell operation on the existing native boundary. No labour,
 * inventory ownership, route search or persistence framework lives here. */
final class FrontierV3OwnedFieldEffect {
    record Outcome(Optional<CultivationJob.Completion> completed, boolean unused, Optional<UUID> ticket) { }
    private FrontierV3OwnedFieldEffect() { }
    static Optional<CultivationJob.Execution> prepare(ServerLevel level, FrontierBootstrap bootstrap, CultivationOwnerState fields, CultivationJob job,
            ResidentAuthorityState.Grant grant, ActorActuationId hot, ExactEquipmentState tool, ResourceStockState stock, Villager body) {
        var work = job.work().orElseThrow();
        if (work.execution().isPresent() || !work.progress().complete() || tool.retired() || tool.nativePending()) return Optional.empty();
        var required = FieldEquipment.requirement(fields.fields().declarations().get(job.site()).kind(), fields.fields().cycle(job.site()), work.target().cellId());
        if (required.filter(value -> !bootstrap.ruleset().tools().serviceable(tool.item(), value)).isPresent()) return Optional.empty();
        var use = required.map(value -> new CultivationJob.Tool(tool.owner(), job.toolClaim().operation(), ToolUse.prepare(tool.item(), bootstrap.ruleset().tools(), value)));
        var output = Optional.<CultivationJob.Output>empty();
        if (work.outcome() == ResourceFieldCycle.WorkOutcome.HARVESTED) {
            var loan = job.stock().filter(value -> value.request() instanceof ResourceStockChange.Borrow).map(CultivationJob.Stock::access).orElse(null);
            if (loan == null || !stock.accepted(loan) || !loan.activity().equals(grant) || use.isEmpty()
                    || !FrontierV3ToolUse.before(body.getMainHandItem(), use.orElseThrow().use())) return Optional.empty();
            var target = position(work.cell().crop());
            if (!FrontierV3LoadedWorld.ready(level, target) || body.getEyePosition().distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(target))
                    > Math.pow(io.farfrontier.palemirror.frontier.v3.model.geometry.BlockInteractionReach.VANILLA_ADULT_PEDESTRIAN.radiusMilli() / 1000.0, 2)) return Optional.empty();
            var kind = fields.fields().declarations().get(job.site()).kind();
            var definition = FieldHarvestExtraction.definition(kind, FieldAgronomy.yield(bootstrap, kind, work.cell().crop()));
            var extraction = FrontierV3BlockLoot.prepare(level, body, work.intent().toString(), grant.execution(), target, level.getBlockState(target), body.getMainHandItem(), definition);
            if (extraction.output().size() != 1 || !extraction.output().getFirst().itemKind().equals(kind.resourceKind())) throw new IllegalStateException("field loot has an undeclared crop output");
            var ledger = stock.resources(); var cargo = ledger.accounts().get(job.cargoAccount());
            Optional<ActorItemSlot.Pocket> slot;
            ResourceLot part;
            if (cargo == null) {
                slot = ActorConsumables.freePocket(ledger, job.actor()).filter(value -> FrontierV3ActorResourceSlots.get(body, value).isEmpty());
                if (slot.isEmpty()) return Optional.empty();
                part = new ResourceLot(new io.farfrontier.palemirror.frontier.v3.api.SubjectId("lot:crop-" + work.intent()), fields.owner().subject(), kind.resourceKind(),
                        extraction.output().getFirst().quantity(), "field-harvest", List.of());
            } else {
                if (cargo.lotQuantities().size() != 1 || !cargo.claimQuantities().isEmpty() || !(cargo.actorPresentation().orElse(null) instanceof ActorItemSlot.Pocket pocket)) return Optional.empty();
                slot = Optional.of(pocket); var prior = ledger.lots().get(cargo.lotQuantities().keySet().iterator().next());
                if (prior.quantity() + extraction.output().getFirst().quantity() > 64) return Optional.empty();
                part = prior.withQuantity(prior.quantity() + extraction.output().getFirst().quantity());
                if (!plain(FrontierV3ActorResourceSlots.get(body, pocket), part.itemKind(), prior.quantity())) return Optional.empty();
            }
            // Pure capacity/conservation preview. Only the actual post-write read
            // below is delivered as an observed extraction consequence.
            ledger.accrueObservedActorExtractionPart(extraction.output().getFirst(), part, job.cargoAccount(), job.actor(), hot.body().physicalEpoch(),
                    new FungiblePhysicalObservation.Stack(FrontierV3ActorResourceSlots.address(job.actor(), body, slot.orElseThrow()), part.itemKind(), part.quantity()));
            output = Optional.of(new CultivationJob.Output(loan, part, job.cargoAccount(), slot.orElseThrow(), extraction));
        }
        return Optional.of(new CultivationJob.Execution(grant, Optional.of(hot), Optional.empty(), use, output, Optional.empty()));
    }
    static Outcome apply(ServerLevel level, CultivationOwnerState fields, CultivationJob job,
            FrontierV3ResidentOwners.ResidentHandle resident, ExactEquipmentState tool, ResourceStockState stock) {
        var work = job.work().orElseThrow(); var execution = work.execution().orElseThrow();
        var journal = FrontierV3OperationLedger.get(level); String fingerprint = fingerprint(work);
        var retained = journal.find(FrontierV3OperationReceipt.Protocol.FIELD_WORK, job.id(), work.intent().toString()).orElse(null);
        if (retained != null) {
            if (!retained.declaration().fingerprint().equals(fingerprint)) throw new IllegalStateException("cell operation changed its retained native effect");
            if (retained.cancelled()) return new Outcome(Optional.empty(), true, Optional.of(retained.ticket()));
            if (retained.applied().equals(retained.declaration().participants())) return completed(work, tool, stock, retained);
        }
        var entity = level.getEntity(ActorBodyId.entityId(fields.owner().world(), job.actor()));
        var facts = resident.actuationFacts().orElse(null); var hot = execution.hot().orElseThrow();
        var authority = resident.authorityView().map(view -> view.state()).orElse(null);
        boolean current = entity instanceof Villager body && facts != null && FrontierV3ActorActuation.current(facts, hot, body)
                && authority != null && authority.current().equals(Optional.of(execution.worker()))
                && FrontierV3SemanticMovement.arrived(level, body, work.cell().workstation());
        if (!current) return cancel(level, job, work);
        var body = (Villager) entity; var kind = fields.fields().declarations().get(job.site()).kind();
        var soil = position(work.cell().soil().support()); var crop = position(work.cell().crop());
        var target = work.outcome() == ResourceFieldCycle.WorkOutcome.TILLED ? soil : crop;
        var chunk = FrontierV3LoadedWorld.chunk(level, target);
        if (chunk == null || FrontierV3LoadedWorld.chunk(level, soil) == null || FrontierV3LoadedWorld.chunk(level, crop) == null)
            return new Outcome(Optional.empty(), false, Optional.empty());
        var after = work.outcome() == ResourceFieldCycle.WorkOutcome.TILLED
                ? FrontierV3FieldBlocks.soil(ResourceFieldCycle.Soil.catalog().step(work.before().soil()).after()) : work.outcome() == ResourceFieldCycle.WorkOutcome.PLANTED ? FrontierV3FieldBlocks.crop(kind, 0)
                    : FrontierV3MinecraftBlockExtraction.block(execution.output().orElseThrow().extraction().definition().after());
        var participants = List.of(FrontierV3OperationChunks.current(level, target), FrontierV3OperationEntityParticipant.current(body, hot.body().physicalEpoch()));
        var declaration = new FrontierV3OperationReceipt.Declaration(FrontierV3OperationReceipt.Protocol.FIELD_WORK, job.id(), work.intent().toString(), fingerprint,
                participants.stream().map(FrontierV3MinecraftOperation.Participant::identity).collect(java.util.stream.Collectors.toSet()));
        var writes = List.of(new FrontierV3ManagedBlockWrites.PlannedWrite(target, after));
        var result = FrontierV3MinecraftOperation.apply(level, declaration, participants, () -> {
            var liveFacts = resident.actuationFacts().orElse(null);
            return liveFacts != null && FrontierV3ActorActuation.current(liveFacts, hot, body)
                    && FrontierV3SemanticMovement.arrived(level, body, work.cell().workstation())
                    && !tool.nativePending() && execution.tool().map(value -> value.use().before().equals(tool.lastItem())
                        && tool.reservation().filter(loan -> loan.operation().equals(value.reservation())).isPresent()
                        && FrontierV3ToolUse.before(body.getMainHandItem(), value.use())).orElse(true)
                    && (work.outcome() != ResourceFieldCycle.WorkOutcome.PLANTED || level.getBlockState(crop).is(Blocks.AIR))
                    && FrontierV3FieldBlocks.soil(level.getBlockState(soil)) == work.before().soil()
                    && (work.outcome() != ResourceFieldCycle.WorkOutcome.TILLED
                        || level.getBlockState(crop).is(Blocks.AIR) && FrontierV3SoilPreparation.result(level, body.getMainHandItem(), soil,
                            ResourceFieldCycle.Soil.catalog().step(work.before().soil())).equals(Optional.of(after)))
                    && (work.outcome() != ResourceFieldCycle.WorkOutcome.PLANTED || after.canSurvive(level, crop))
                    && execution.output().map(value -> value.access().equals(stock.access().get(fields.owner()))
                        && FrontierV3MinecraftBlockExtraction.describe(level.getBlockState(crop)).equals(value.extraction().definition().before())
                        && plain(FrontierV3ActorResourceSlots.get(body, value.slot()), value.part().itemKind(), value.part().quantity() - value.extraction().output().getFirst().quantity())).orElse(true);
        }, FrontierV3ManagedBlockWrites.effect(level, writes, () -> {
            if (!level.setBlock(target, after, 3)) return false;
            if (execution.tool().isPresent() && !FrontierV3ToolUse.apply(body.getMainHandItem(), execution.tool().orElseThrow().use()))
                throw new IllegalStateException("admitted field tool effect refused after its block write");
            execution.output().ifPresent(value -> FrontierV3ActorResourceSlots.set(body, value.slot(), FrontierV3FungibleItemStacks.stack(value.part().itemKind(), value.part().quantity())));
            return true;
        }), () -> level.getBlockState(target).equals(after)
                && execution.tool().map(value -> FrontierV3ToolUse.after(body.getMainHandItem(), value.use())).orElse(true)
                && execution.output().map(value -> plain(FrontierV3ActorResourceSlots.get(body, value.slot()), value.part().itemKind(), value.part().quantity())).orElse(true));
        if (result.pending()) return new Outcome(Optional.empty(), false, Optional.empty());
        retained = journal.require(result.ticket());
        if (result.complete()) return completed(work, tool, stock, retained);
        if (retained.cancelled()) return new Outcome(Optional.empty(), true, Optional.of(retained.ticket()));
        throw new IllegalStateException("field native operation has an ambiguous result: " + result.status());
    }
    private static Outcome cancel(ServerLevel level, CultivationJob job, CultivationJob.CellWork work) {
        var cancelled = FrontierV3MinecraftOperation.cancelUnusedOperation(level, FrontierV3OperationReceipt.Protocol.FIELD_WORK, job.id(), work.intent().toString());
        return cancelled.map(value -> new Outcome(Optional.empty(), true, value.cancelledTicket()))
                .orElseGet(() -> new Outcome(Optional.empty(), false, Optional.empty()));
    }
    private static Outcome completed(CultivationJob.CellWork work, ExactEquipmentState tool, ResourceStockState stock, FrontierV3OperationReceipt receipt) {
        var prepared = work.execution().orElseThrow();
        var effect = new OwnedWorkEffect(work.intent(), prepared.worker(), Optional.of(new OwnedWorkEffect.NativeResult(receipt.ticket(), receipt.declaration().fingerprint(), receipt.sequence(), prepared.hot().orElseThrow())), Optional.empty());
        var used = prepared.tool().map(value -> new ExactEquipmentChange.WorkUsed(value.owner(), new OwnerOperationId(effect.activity().controller(), OwnerOperationId.Kind.EQUIPMENT_WORK_USED,
                tool.acceptedSequences().getOrDefault(effect.activity().controller(), 0L) + 1), value.reservation(), value.use(), effect));
        var output = prepared.output().map(value -> {
            // The matching complete receipt proves the original after predicate,
            // including this exact pocket postimage. Present-day bodies and
            // inventories cannot replace a completed operation's observation.
            var actor = effect.activity().execution().actorId();
            return new ResourceExtractionAccrued(stock.owner(), new OwnerOperationId(effect.activity().controller(), OwnerOperationId.Kind.RESOURCE_EXTRACTION_ACCRUED,
                    stock.operationSequences().getOrDefault(new ResourceStockState.Requester(effect.activity().controller(), OwnerOperationId.Kind.RESOURCE_EXTRACTION_ACCRUED), 0L) + 1),
                    value.access(), effect, value.extraction().output().getFirst(), value.part(), value.account(), value.slot(),
                    Optional.of(new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ActorPocket(actor, ActorBodyId.entityId(stock.owner().world(), actor), value.slot().index()),
                        value.part().itemKind(), value.part().quantity())));
        });
        return new Outcome(Optional.of(new CultivationJob.Completion(effect, used, output)), false, Optional.of(receipt.ticket()));
    }
    private static boolean plain(ItemStack stack, String kind, int quantity) {
        return quantity == 0 ? stack.isEmpty() : stack.getCount() == quantity && BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().equals(kind)
                && ItemStack.isSameItemSameComponents(stack, new ItemStack(stack.getItem(), stack.getCount()));
    }
    static void acknowledge(ServerLevel level, UUID ticket) {
        var journal = FrontierV3OperationLedger.get(level);
        if (journal.find(ticket).isPresent()) { journal.closeOwner(ticket); journal.forgetCheckpoint(ticket); }
    }
    private static BlockPos position(BlockPosition value) { return new BlockPos(value.x(), value.y(), value.z()); }
    private static String fingerprint(CultivationJob.CellWork work) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(CultivationJobCodec.effect(work))); }
        catch (NoSuchAlgorithmException failure) { throw new IllegalStateException(failure); }
    }
}
