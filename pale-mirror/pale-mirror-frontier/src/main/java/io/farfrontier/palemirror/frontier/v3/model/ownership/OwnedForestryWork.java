package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.DecisionIdentifiers;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction;
import io.farfrontier.palemirror.frontier.v3.model.tooling.ToolUse;
import java.util.*;

/** Forestry supplies exact extraction data to the shared item/stock owners.
 * Planning credits nothing; the owning continuation retains actual completion. */
public final class OwnedForestryWork {
    private OwnedForestryWork() { }
    public static Optional<ForestryJob.Execution> cold(FrontierRuleset rules, ForestryOwnerState state, ForestryJob job,
            ResidentAuthorityState.Grant grant, ExactEquipmentState tool, ResourceStockState stock, OwnedWorkEffect.ColdResult actor) {
        var work = job.work().orElseThrow(); var source = state.sources().get(work.felling().tree().id());
        if (source == null || source.surface().filter(value -> value.permitsCold(source.tree())).isEmpty()
                || !actor.actor().body().location().supportingSurface().equals(work.felling().batch().workStation())
                || !actor.actor().body().owner().subject().equals(job.actor())) return Optional.empty();
        if (!work.felling().matchesProgress(source.tree(), work.applied(), rules.forestry())) return Optional.empty();
        var ledger = ActorCarriedResources.releaseSavedBindings(stock.resources(), job.cargoAccount(), actor.actor(), actor.vacancy());
        var prepared = plan(rules, job, grant, tool, stock, ledger, work.felling().batch().effects().get(work.applied()), Optional.of(actor), Optional.empty(), source.surface().orElseThrow().generation());
        prepared.ifPresent(value -> value.cargo().ifPresent(cargo -> ledger.accrueColdActorExtractionPart(value.extraction().output().getFirst(), cargo.part(), cargo.account(), job.actor(), Optional.of(cargo.slot()))));
        return prepared;
    }
    /** Actual HOT loot is supplied by the native batch port. Its pocket/tool
     * preimages are checked by that adapter before and during application. */
    public static Optional<ForestryJob.Execution> plan(FrontierRuleset rules, ForestryJob job, ResidentAuthorityState.Grant grant,
            ExactEquipmentState tool, ResourceStockState stock, FungibleResourceLedger ledger, BlockExtraction extraction,
            Optional<OwnedWorkEffect.ColdResult> cold, Optional<io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId> hot, long sourceGeneration) {
        var work = job.work().orElseThrow(); var access = job.stock().filter(value -> value instanceof ResourceStockChange.Borrow).map(value -> (ResourceStockChange.Borrow) value).orElse(null);
        if (work.execution().isPresent() || !work.progress().complete() || access == null || !stock.accepted(access) || !access.activity().equals(grant)
                || !grant.request().equals(job.admission()) || tool.retired() || tool.nativePending() || !tool.reservation().equals(Optional.of(job.toolClaim()))
                || !tool.item().custody().equals(new InventoryCustody.Actor(job.actor())) || !rules.tools().serviceable(tool.item(), rules.forestry().tool())
                || extraction.output().size() > 1) return Optional.empty();
        if (extraction.output().isEmpty()) return Optional.of(new ForestryJob.Execution(DecisionIdentifiers.next(), grant, hot, cold, sourceGeneration,
                ToolUse.prepare(tool.item(), rules.tools(), rules.forestry().tool()), access, Optional.empty(), extraction));
        var output = extraction.output().getFirst(); var cargo = ledger.accounts().get(job.cargoAccount()); ActorItemSlot.Pocket slot; ResourceLot part;
        if (cargo == null || cargo.lotQuantities().isEmpty()) {
            var free = ActorConsumables.freePocket(ledger, job.actor()); if (free.isEmpty()) return Optional.empty(); slot = free.orElseThrow();
            part = new ResourceLot(new SubjectId("lot:timber-" + UUID.nameUUIDFromBytes(extraction.operationId().getBytes(java.nio.charset.StandardCharsets.UTF_8))), grant.controller().subject(), output.itemKind(),
                output.quantity(), "forestry", List.of());
        } else {
            if (cargo.lotQuantities().size() != 1 || !cargo.claimQuantities().isEmpty() || !(cargo.actorPresentation().orElse(null) instanceof ActorItemSlot.Pocket pocket)) return Optional.empty();
            slot = pocket; var prior = ledger.lots().get(cargo.lotQuantities().keySet().iterator().next());
            if (!prior.itemKind().equals(output.itemKind()) || prior.quantity() + output.quantity() > rules.forestry().cargoItems()) return Optional.empty();
            part = prior.withQuantity(prior.quantity() + output.quantity());
        }
        return Optional.of(new ForestryJob.Execution(DecisionIdentifiers.next(), grant, hot, cold, sourceGeneration, ToolUse.prepare(tool.item(), rules.tools(), rules.forestry().tool()),
                access, Optional.of(new ForestryJob.Cargo(part, job.cargoAccount(), slot)), extraction));
    }
    public static ForestryJob.Completion completion(ForestryJob job, ForestryJob.Execution prepared, ExactEquipmentState tool, ResourceStockState stock,
            Optional<OwnedWorkEffect.NativeResult> nativeResult) {
        var effect = new OwnedWorkEffect(prepared.intent(), prepared.worker(), OwnedWorkEffect.actorWitness(prepared.hot(), prepared.cold()),
                nativeResult.<OwnedWorkEffect.SourceResult>map(value -> value).orElseGet(() -> new OwnedWorkEffect.CanonicalResult(prepared.worker().controller())));
        var used = new ExactEquipmentChange.WorkUsed(tool.owner(), new OwnerOperationId(effect.activity().controller(), OwnerOperationId.Kind.EQUIPMENT_WORK_USED,
                tool.acceptedSequences().getOrDefault(effect.activity().controller(), 0L) + 1), job.toolClaim().operation(), prepared.tool(), effect);
        if (prepared.cargo().isEmpty()) {
            if (nativeResult.isEmpty() && !used.current(tool)) throw new IllegalArgumentException("COLD clearing lost its current tool consequence");
            return new ForestryJob.Completion(effect, used, Optional.empty());
        }
        var cargo = prepared.cargo().orElseThrow();
        var observed = nativeResult.map(result -> new FungiblePhysicalObservation.Stack(
                new PhysicalStackAddress.ActorPocket(job.actor(), io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId.entityId(stock.owner().world(), job.actor()), cargo.slot().index()),
                cargo.part().itemKind(), cargo.part().quantity()));
        var output = new ResourceExtractionAccrued(stock.owner(), new OwnerOperationId(effect.activity().controller(), OwnerOperationId.Kind.RESOURCE_EXTRACTION_ACCRUED,
                stock.operationSequences().getOrDefault(new ResourceStockState.Requester(effect.activity().controller(), OwnerOperationId.Kind.RESOURCE_EXTRACTION_ACCRUED), 0L) + 1), prepared.access(), effect,
                prepared.extraction().output().getFirst(), cargo.part(), cargo.account(), cargo.slot(), observed, job.sourceUse());
        if (nativeResult.isEmpty() && (!used.current(tool) || !output.current(stock))) throw new IllegalArgumentException("COLD forestry lost its current resource consequences");
        return new ForestryJob.Completion(effect, used, Optional.of(output));
    }
}
