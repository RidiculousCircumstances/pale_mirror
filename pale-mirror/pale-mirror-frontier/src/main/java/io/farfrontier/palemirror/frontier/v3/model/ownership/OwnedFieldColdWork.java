package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.tooling.ToolUse;
import java.util.*;

/** COLD field work has the same paid cell, exact hoe and finite personal cargo.
 * A saved source and vacant body authorize this atomic canonical consequence;
 * before-exposure projection later presents it, without issuing more stock. */
public final class OwnedFieldColdWork {
    private OwnedFieldColdWork() { }
    public static Optional<CultivationJob.Execution> prepare(FrontierBootstrap bootstrap, CultivationOwnerState state, CultivationJob job,
            ResidentAuthorityState.Grant grant, ExactEquipmentState tool, ResourceStockState stock, OwnedWorkEffect.ColdResult actor) {
        var work = job.work().orElseThrow(); var cycle = state.fields().cycle(job.site()); var surface = state.surfaces().get(job.site());
        if (!grant.controller().equals(state.owner()) || !grant.execution().actorId().equals(job.actor()) || !grant.execution().activityOwnerId().equals(job.id())
                || work.execution().isPresent() || !work.progress().complete() || !work.target().current(cycle) || !work.before().equals(cycle.cell(work.target().cellId()))
                || surface == null || !surface.permitsCold(cycle, work.target().cellId()) || !actor.actor().body().location().supportingSurface().equals(work.cell().workstation())
                || !actor.actor().body().owner().subject().equals(job.actor()) || tool.retired() || tool.nativePending()
                || !tool.reservation().equals(Optional.of(job.toolClaim())) || !tool.item().custody().equals(new InventoryCustody.Actor(job.actor()))) return Optional.empty();
        var kind = state.fields().declarations().get(job.site()).kind();
        var requirement = FieldEquipment.requirement(kind, cycle, work.target().cellId());
        if (requirement.filter(value -> !bootstrap.ruleset().tools().serviceable(tool.item(), value)).isPresent()) return Optional.empty();
        var use = requirement.map(required -> new CultivationJob.Tool(tool.owner(), job.toolClaim().operation(), ToolUse.prepare(tool.item(), bootstrap.ruleset().tools(), required)));
        var output = Optional.<CultivationJob.Output>empty();
        if (work.outcome() == ResourceFieldCycle.WorkOutcome.HARVESTED) {
            var access = job.stock().filter(value -> value.request() instanceof ResourceStockChange.Borrow).map(CultivationJob.Stock::access).orElse(null);
            if (access == null || !stock.accepted(access) || !access.activity().equals(grant) || use.isEmpty()) return Optional.empty();
            var definition = FieldHarvestExtraction.definition(kind, FieldAgronomy.yield(bootstrap, kind, work.cell().crop()));
            var extraction = FieldHarvestExtraction.prepareKnown(cycle, work.target().cellId(), work.intent().toString(), grant.execution(), definition);
            var ledger = ActorCarriedResources.releaseSavedBindings(stock.resources(), job.cargoAccount(), actor.actor(), actor.vacancy());
            var cargo = ledger.accounts().get(job.cargoAccount()); ActorItemSlot.Pocket slot; ResourceLot part;
            if (cargo == null) {
                var free = ActorConsumables.freePocket(ledger, job.actor()); if (free.isEmpty()) return Optional.empty(); slot = free.orElseThrow();
                part = new ResourceLot(new SubjectId("lot:crop-" + work.intent()), state.owner().subject(), kind.resourceKind(), extraction.output().getFirst().quantity(), "field-harvest", List.of());
            } else {
                if (cargo.lotQuantities().size() != 1 || !cargo.claimQuantities().isEmpty() || !(cargo.actorPresentation().orElse(null) instanceof ActorItemSlot.Pocket pocket)) return Optional.empty();
                slot = pocket; var prior = ledger.lots().get(cargo.lotQuantities().keySet().iterator().next());
                if (!prior.itemKind().equals(kind.resourceKind()) || prior.quantity() + extraction.output().getFirst().quantity() > 64) return Optional.empty();
                part = prior.withQuantity(prior.quantity() + extraction.output().getFirst().quantity());
            }
            ledger.accrueColdActorExtractionPart(extraction.output().getFirst(), part, job.cargoAccount(), job.actor(), Optional.of(slot));
            output = Optional.of(new CultivationJob.Output(access, part, job.cargoAccount(), slot, extraction));
        }
        return Optional.of(new CultivationJob.Execution(grant, Optional.empty(), Optional.of(actor), use, output,
                Optional.of(new CultivationJob.Source(job.site(), cycle.layout().revision(), surface.generation()))));
    }
    /** Called within the owning decision before its one durable completion.
     * Peers still exclusively adopt wear and output; their Root publications
     * gate CellApplied. This creates no native ticket or per-effect WAL. */
    public static CultivationJob.Completion completion(CultivationJob job, CultivationJob.Execution execution, ExactEquipmentState tool, ResourceStockState stock) {
        if (execution.cold().isEmpty() || execution.hot().isPresent()) throw new IllegalArgumentException("COLD completion cannot stand in for an actual HOT effect");
        var effect = new OwnedWorkEffect(job.work().orElseThrow().intent(), execution.worker(), Optional.empty(), execution.cold());
        var used = execution.tool().map(value -> new ExactEquipmentChange.WorkUsed(value.owner(), new OwnerOperationId(effect.activity().controller(), OwnerOperationId.Kind.EQUIPMENT_WORK_USED,
                tool.acceptedSequences().getOrDefault(effect.activity().controller(), 0L) + 1), value.reservation(), value.use(), effect));
        var output = execution.output().map(value -> new ResourceExtractionAccrued(stock.owner(), new OwnerOperationId(effect.activity().controller(), OwnerOperationId.Kind.RESOURCE_EXTRACTION_ACCRUED,
                stock.operationSequences().getOrDefault(new ResourceStockState.Requester(effect.activity().controller(), OwnerOperationId.Kind.RESOURCE_EXTRACTION_ACCRUED), 0L) + 1), value.access(), effect,
                value.extraction().output().getFirst(), value.part(), value.account(), value.slot(), Optional.empty()));
        if (used.filter(value -> !value.current(tool)).isPresent() || output.filter(value -> !value.current(stock)).isPresent()) throw new IllegalArgumentException("COLD work lost its reserved current consequences");
        return new CultivationJob.Completion(effect, used, output);
    }
}
