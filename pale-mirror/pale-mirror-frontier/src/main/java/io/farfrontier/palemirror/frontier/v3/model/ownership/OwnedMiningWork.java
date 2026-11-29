package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner;
import io.farfrontier.palemirror.frontier.v3.model.tooling.ToolUse;
import java.util.*;

/** Mining supplies exact extraction data to the shared item/stock owners.
 * Planning credits nothing; the owning continuation retains actual completion. */
public final class OwnedMiningWork {
    private OwnedMiningWork() { }
    public record Candidate(ExtractionOwnerState.Source source, ExtractionLayout.Cell cell) { }
    public static boolean needed(ExtractionDeposit deposit, Map<String, Long> missing) {
        return !neededCuts(deposit, missing).isEmpty();
    }
    static Set<Long> neededCuts(ExtractionDeposit deposit, Map<String, Long> missing) {
        if (missing.isEmpty()) return Set.of();
        var layout = deposit.site().layout(); var required = new HashSet<Long>();
        for (var material : layout.materialCells().entrySet()) {
            if (material.getKey().coldOutput().stream().noneMatch(output -> missing.getOrDefault(output.itemKind(), 0L) > 0)) continue;
            for (long cell : material.getValue()) required.addAll(deposit.remainingCuts(cell));
        }
        return required;
    }
    /** Finish the ready cuts that advance an actual pending mineral need. */
    public static List<Candidate> candidates(ExtractionOwnerState state, Map<String, Long> missing) {
        var occupied = state.jobs().values().stream().flatMap(value -> value.work().stream()).map(MiningJob.Work::site).collect(java.util.stream.Collectors.toSet());
        return state.sources().values().stream().filter(source -> !occupied.contains(source.deposit().site().id()))
                .sorted(Comparator.comparing(source -> source.deposit().site().id())).flatMap(source -> {
                    var needed = neededCuts(source.deposit(), missing);
                    if (needed.isEmpty()) return java.util.stream.Stream.empty();
                    return source.deposit().available(Set.of()).stream().filter(cell -> needed.contains(cell.id())).map(cell -> new Candidate(source, cell));
                }).toList();
    }
    /** Conditional domestic capacity. Charge the full outstanding access work
     * for each output. Shared access can improve actual throughput. Stock and
     * pickaxe custody are confirmed separately by worker admission. */
    public static List<SupplyPlanner.Process> capacity(FrontierRuleset rules, ExtractionOwnerState state, Map<String, Long> labour) {
        if (labour.isEmpty()) return List.of();
        var planning = rules.goodsTrade().supplyPlanning(); var durations = new HashMap<BlockExtraction.Definition, Long>();
        var work = new HashMap<BlockExtraction.Definition, List<Long>>();
        for (var source : state.sources().values()) {
            var deposit = source.deposit(); var layout = deposit.site().layout();
            for (var material : layout.materialCells().entrySet()) {
                var outputs = material.getKey().coldOutput();
                if (outputs.size() != 1 || !planning.commodities().containsKey(outputs.getFirst().itemKind())) continue;
                for (long cell : material.getValue()) {
                    var cuts = deposit.remainingCuts(cell);
                    if (cuts.isEmpty()) continue;
                    long duration = cuts.stream().map(layout::require).map(ExtractionLayout.Cell::definition).mapToLong(definition ->
                            durations.computeIfAbsent(definition, value -> rules.workCatalog().require(value.before().kind(), WorkOperation.EXTRACT).workUnits())).sum();
                    work.computeIfAbsent(material.getKey(), ignored -> new ArrayList<>()).add(duration);
                }
            }
        }
        var result = new ArrayList<SupplyPlanner.Process>();
        for (var entry : work.entrySet().stream().sorted(Comparator.comparing(value -> value.getKey().id())).toList()) {
            var material = entry.getKey(); var output = material.coldOutput().getFirst();
            var ordered = entry.getValue().stream().sorted().limit(planning.maximumOrderItems()).toList();
            long first = ordered.getFirst(); long period = ordered.getLast();
            result.add(new SupplyPlanner.Process("mining-capacity:" + state.owner().subject().value() + "/" + material.id(),
                    output.itemKind(), output.quantity(), Map.of(), 0, Map.of(), 0, first, period, ordered.size(), period, labour));
        }
        return List.copyOf(result);
    }
    public static Optional<MiningJob.Execution> cold(FrontierRuleset rules, ExtractionOwnerState state, MiningJob job,
            ResidentAuthorityState.Grant grant, ExactEquipmentState tool, ResourceStockState stock, OwnedWorkEffect.ColdResult actor) {
        var work = job.work().orElseThrow(); var source = state.sources().get(work.site());
        if (source == null || source.surface().filter(value -> value.permitsCold(source.deposit())).isEmpty()
                || !actor.actor().body().location().supportingSurface().equals(work.station())
                || !actor.actor().body().owner().subject().equals(job.actor())) return Optional.empty();
        if (!work.matchesCurrent(source)) return Optional.empty();
        var ledger = ActorCarriedResources.releaseSavedBindings(stock.resources(), job.cargoAccount(), actor.actor(), actor.vacancy());
        var prepared = plan(rules, job, grant, tool, stock, ledger, work.extraction(), Optional.of(actor), Optional.empty(), source.surface().orElseThrow().generation());
        prepared.flatMap(MiningJob.Execution::cargo).ifPresent(value -> ledger.accrueColdActorExtractionPart(work.extraction().output().getFirst(), value.part(), value.account(), job.actor(), Optional.of(value.slot())));
        return prepared;
    }
    /** Actual HOT loot is supplied by the native batch port. Its pocket/tool
     * preimages are checked by that adapter before and during application. */
    public static Optional<MiningJob.Execution> plan(FrontierRuleset rules, MiningJob job, ResidentAuthorityState.Grant grant,
            ExactEquipmentState tool, ResourceStockState stock, FungibleResourceLedger ledger, BlockExtraction extraction,
            Optional<OwnedWorkEffect.ColdResult> cold, Optional<io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId> hot, long sourceGeneration) {
        var work = job.work().orElseThrow(); var access = job.stock().filter(value -> value instanceof ResourceStockChange.Borrow).map(value -> (ResourceStockChange.Borrow) value).orElse(null);
        if (work.execution().isPresent() || !work.progress().complete() || access == null || !stock.accepted(access) || !access.activity().equals(grant)
                || !grant.request().equals(job.admission()) || tool.retired() || tool.nativePending() || !tool.reservation().equals(Optional.of(job.toolClaim()))
                || !tool.item().custody().equals(new InventoryCustody.Actor(job.actor())) || !rules.tools().serviceable(tool.item(), work.extraction().definition().toolRequirement())
                || !extraction.equals(work.extraction()) || extraction.output().size() > 1) return Optional.empty();
        if (extraction.output().isEmpty()) return Optional.of(new MiningJob.Execution(UUID.randomUUID(), grant, hot, cold, sourceGeneration,
                ToolUse.prepare(tool.item(), rules.tools(), extraction.definition().toolRequirement()), access, Optional.empty(), extraction));
        var output = extraction.output().getFirst(); var cargo = ledger.accounts().get(job.cargoAccount()); ActorItemSlot.Pocket slot; ResourceLot part;
        if (cargo == null) {
            var free = ActorConsumables.freePocket(ledger, job.actor()); if (free.isEmpty()) return Optional.empty(); slot = free.orElseThrow();
            part = new ResourceLot(new SubjectId("lot:mineral-" + job.id().value().replace(':', '-') ), grant.controller().subject(), output.itemKind(), output.quantity(), "mining", List.of());
        } else {
            if (cargo.lotQuantities().size() != 1 || !cargo.claimQuantities().isEmpty() || !(cargo.actorPresentation().orElse(null) instanceof ActorItemSlot.Pocket pocket)) return Optional.empty();
            slot = pocket; var prior = ledger.lots().get(cargo.lotQuantities().keySet().iterator().next());
            if (!prior.itemKind().equals(output.itemKind()) || prior.quantity() + output.quantity() > 64) return Optional.empty();
            part = prior.withQuantity(prior.quantity() + output.quantity());
        }
        return Optional.of(new MiningJob.Execution(UUID.randomUUID(), grant, hot, cold, sourceGeneration, ToolUse.prepare(tool.item(), rules.tools(), work.extraction().definition().toolRequirement()),
                access, Optional.of(new MiningJob.Cargo(part, job.cargoAccount(), slot)), extraction));
    }
    public static MiningJob.Completion completion(MiningJob job, MiningJob.Execution prepared, ExactEquipmentState tool, ResourceStockState stock,
            Optional<OwnedWorkEffect.NativeResult> nativeResult) {
        var effect = new OwnedWorkEffect(prepared.intent(), prepared.worker(), OwnedWorkEffect.actorWitness(prepared.hot(), prepared.cold()),
                nativeResult.<OwnedWorkEffect.SourceResult>map(value -> value).orElseGet(() -> new OwnedWorkEffect.CanonicalResult(prepared.worker().controller())));
        var used = new ExactEquipmentChange.WorkUsed(tool.owner(), new OwnerOperationId(effect.activity().controller(), OwnerOperationId.Kind.EQUIPMENT_WORK_USED,
                tool.acceptedSequences().getOrDefault(effect.activity().controller(), 0L) + 1), job.toolClaim().operation(), prepared.tool(), effect);
        var output = prepared.cargo().map(cargo -> {
            var observed = nativeResult.map(result -> new FungiblePhysicalObservation.Stack(
                    new PhysicalStackAddress.ActorPocket(job.actor(), io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId.entityId(stock.owner().world(), job.actor()), cargo.slot().index()),
                    cargo.part().itemKind(), cargo.part().quantity()));
            return new ResourceExtractionAccrued(stock.owner(), new OwnerOperationId(effect.activity().controller(), OwnerOperationId.Kind.RESOURCE_EXTRACTION_ACCRUED,
                    stock.operationSequences().getOrDefault(new ResourceStockState.Requester(effect.activity().controller(), OwnerOperationId.Kind.RESOURCE_EXTRACTION_ACCRUED), 0L) + 1), prepared.access(), effect,
                    prepared.extraction().output().getFirst(), cargo.part(), cargo.account(), cargo.slot(), observed);
        });
        if (nativeResult.isEmpty() && (!used.current(tool) || output.filter(value -> !value.current(stock)).isPresent()))
            throw new IllegalArgumentException("COLD mining lost its current resource consequences");
        return new MiningJob.Completion(effect, used, output);
    }
}
