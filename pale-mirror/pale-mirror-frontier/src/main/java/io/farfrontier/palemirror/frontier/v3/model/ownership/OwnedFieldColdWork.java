package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.tooling.ToolUse;
import java.util.*;

/** An absent worker retains completed labour, exact equipment and finite cargo.
 * Source custody independently selects canonical or native execution. */
public final class OwnedFieldColdWork {
    private OwnedFieldColdWork() { }
    /** A prepared native consequence survives a later interruption. Before
     * preparation, source demand belongs only to current attended work. */
    public static boolean retainsNativeSource(CultivationOwnerState state, CultivationJob job,
            Optional<ResidentAuthorityState.Grant> currentGrant, Optional<ActorBodyOwnerState> body) {
        if (!job.equals(state.jobs().get(job.actor())) || job.work().isEmpty()) return false;
        var work = job.work().orElseThrow();
        if (work.execution().filter(value -> value.source().access() == CultivationJob.Source.Access.NATIVE).isPresent()) return true;
        if ((job.phase() != CultivationJob.Phase.WORK && job.phase() != CultivationJob.Phase.TO_CELL) || work.execution().isPresent()) return false;
        var cycle = state.fields().cycle(job.site()); var source = state.surfaces().get(job.site());
        var column = source == null ? null : source.columns().get(ResourceFieldPhysicalSurface.chunkOf(work.cell()));
        return source != null && work.target().current(cycle) && work.before().equals(cycle.cell(work.target().cellId()))
                // Arrival must be able to request the first real observation.
                // An unknown column grants no work/effect access by itself.
                && (source.permitsNative(cycle, work.target().cellId()) || column != null
                    && (column.residence() == CultivationSurface.Residence.LOADING || column.residence() == CultivationSurface.Residence.UNOBSERVED
                        || column.residence() == CultivationSurface.Residence.DETACHED && !source.saved().containsKey(work.target().cellId())))
                && currentGrant.filter(value -> value.controller().equals(state.owner()) && value.execution().equals(job.admission().successor())).isPresent()
                && body.filter(value -> value.body().owner().subject().equals(job.actor()) && value.travel().isEmpty()
                    && value.body().location().condition().status() == ActorLifeStatus.ALIVE
                    && value.body().location().supportingSurface().equals(work.cell().workstation())).isPresent();
    }
    public static Optional<CultivationJob.Execution> prepare(FrontierBootstrap bootstrap, CultivationOwnerState state, CultivationJob job,
            ResidentAuthorityState.Grant grant, ExactEquipmentState tool, ResourceStockState stock, OwnedWorkEffect.ColdResult actor,
            CultivationJob.Source.Access sourceAccess) {
        return prepare(bootstrap, state, job, grant, tool, stock, actor, sourceAccess, Map.of());
    }
    public static Optional<CultivationJob.Execution> prepare(FrontierBootstrap bootstrap, CultivationOwnerState state, CultivationJob job,
            ResidentAuthorityState.Grant grant, ExactEquipmentState tool, ResourceStockState stock, OwnedWorkEffect.ColdResult actor,
            CultivationJob.Source.Access sourceAccess, Map<Region, SurveyedTerrain> surveys) {
        var work = job.work().orElseThrow(); var cycle = state.fields().cycle(job.site()); var surface = state.surfaces().get(job.site());
        if (!grant.controller().equals(state.owner()) || !grant.execution().actorId().equals(job.actor()) || !grant.execution().activityOwnerId().equals(job.id())
                || work.execution().isPresent() || !work.progress().complete() || !work.target().current(cycle) || !work.before().equals(cycle.cell(work.target().cellId()))
                || surface == null || !(sourceAccess == CultivationJob.Source.Access.DETACHED ? surface.permitsCold(cycle, work.target().cellId()) : surface.permitsNative(cycle, work.target().cellId()))
                || !actor.actor().body().location().supportingSurface().equals(work.cell().workstation())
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
            var definition = FieldHarvestExtraction.definition(kind, FieldAgronomy.yield(bootstrap, kind, work.cell().crop(), surveys));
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
        return Optional.of(new CultivationJob.Execution(grant,actor,use,output,
                CultivationJob.Source.at(job.site(),cycle,surface,work.target().cellId(),sourceAccess)));
    }
    /** Called within the owning decision before its one durable completion.
     * Peers still exclusively adopt wear and output; their Root publications
     * gate CellApplied. This creates no native ticket or per-effect WAL. */
    public static CultivationJob.Completion completion(CultivationJob job, CultivationJob.Execution execution, ExactEquipmentState tool, ResourceStockState stock) {
        if (execution.cold().isEmpty() || execution.hot().isPresent() || execution.source().access()!=CultivationJob.Source.Access.DETACHED) throw new IllegalArgumentException("COLD completion cannot stand in for an actual HOT effect");
        return completion(job.work().orElseThrow(), execution, tool, stock, new OwnedWorkEffect.CanonicalResult(execution.worker().controller()));
    }
    public static CultivationJob.Completion completion(CultivationJob.CellWork work, CultivationJob.Execution execution, ExactEquipmentState tool, ResourceStockState stock,
            OwnedWorkEffect.SourceResult source) {
        if (execution.cold().isEmpty() || (execution.source().access()==CultivationJob.Source.Access.NATIVE) != (source instanceof OwnedWorkEffect.NativeResult))
            throw new IllegalArgumentException("absent worker completion has another source executor");
        var effect = new OwnedWorkEffect(work.intent(), execution.worker(), execution.actor(), source);
        var used = execution.tool().map(value -> new ExactEquipmentChange.WorkUsed(value.owner(), new OwnerOperationId(effect.activity().controller(), OwnerOperationId.Kind.EQUIPMENT_WORK_USED,
                tool.acceptedSequences().getOrDefault(effect.activity().controller(), 0L) + 1), value.reservation(), value.use(), effect));
        var output = execution.output().map(value -> new ResourceExtractionAccrued(stock.owner(), new OwnerOperationId(effect.activity().controller(), OwnerOperationId.Kind.RESOURCE_EXTRACTION_ACCRUED,
                stock.operationSequences().getOrDefault(new ResourceStockState.Requester(effect.activity().controller(), OwnerOperationId.Kind.RESOURCE_EXTRACTION_ACCRUED), 0L) + 1), value.access(), effect,
                value.extraction().output().getFirst(), value.part(), value.account(), value.slot(), Optional.empty(), work.sourceUse()));
        if (used.filter(value -> !value.current(tool)).isPresent() || output.filter(value -> !value.current(stock)).isPresent()) throw new IllegalArgumentException("COLD work lost its reserved current consequences");
        return new CultivationJob.Completion(effect, used, output);
    }
}
