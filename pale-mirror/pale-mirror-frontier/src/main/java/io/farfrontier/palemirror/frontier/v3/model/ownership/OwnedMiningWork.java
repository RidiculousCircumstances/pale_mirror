package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner;
import io.farfrontier.palemirror.frontier.v3.model.supply.FiniteProductionCapacity;
import io.farfrontier.palemirror.frontier.v3.model.tooling.ToolRequirement;
import io.farfrontier.palemirror.frontier.v3.model.tooling.ToolUse;
import java.util.function.ToLongFunction;
import java.util.function.Predicate;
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
    /** A clearing exposes its immediate successors without creating a stack to haul. */
    public static Optional<ExtractionLayout.Cell> followingCut(FrontierRuleset rules, MiningJob.Work finished,
            ExtractionOwnerState.Source source, ExactItemStack tool, boolean freePocket) {
        var carried = finished.execution().orElseThrow().cargo().map(MiningJob.Cargo::part);
        for (var cell : source.deposit().available(Set.of())) {
            if (!rules.tools().serviceable(tool, cell.definition().toolRequirement())) continue;
            var output = cell.definition().coldOutput();
            if (carried.isEmpty()) {
                if (cell.prerequisites().contains(finished.cell())
                        && (output.isEmpty() || freePocket && output.size() == 1 && output.getFirst().quantity() <= 64))
                    return Optional.of(cell);
            } else if (output.size() == 1 && output.getFirst().itemKind().equals(carried.orElseThrow().itemKind())
                    && output.getFirst().quantity() <= 64 - carried.orElseThrow().quantity()) {
                return Optional.of(cell);
            }
        }
        return Optional.empty();
    }
    private record Prospect(SubjectId site, List<ExtractionLayout.Cell> cuts, long labour) { }

    public record Capacity(List<SupplyPlanner.Process> processes, Map<String, Long> wearExpenses) {
        public Capacity { processes = List.copyOf(processes); wearExpenses = Map.copyOf(wearExpenses); }
    }

    /** Outstanding prerequisite cuts are shared within a known lot at one site.
     * The first receipt still allows for all the work needed to reach its ore. */
    public static Capacity capacity(FrontierRuleset rules, ExtractionOwnerState state, Map<String, Long> labour,
            ToLongFunction<ExtractionLayout.Cell> travel, ToLongFunction<ToolRequirement> wearPrice,
            List<ExactItemStack> tools) {
        return capacity(rules, state.owner().subject(), state.sources().values().stream().map(ExtractionOwnerState.Source::deposit).toList(),
                labour, travel, wearPrice, tools, cell -> true);
    }
    public static Capacity opportunityCapacity(FrontierRuleset rules, ExtractionOwnerState state, MiningSourceOpportunity opportunity,
            Map<String, Long> labour, ToLongFunction<ExtractionLayout.Cell> travel, ToLongFunction<ToolRequirement> wearPrice,
            List<ExactItemStack> tools) {
        var outputs = opportunity.addedOutputCells();
        var value = capacity(rules, state.owner().subject(), List.of(opportunity.projected(state)), labour, travel, wearPrice,
                tools, cell -> outputs.contains(cell.id()));
        var processes = value.processes().stream().map(p -> new SupplyPlanner.Process(opportunity.processId(), p.product(),
                p.outputPerBatch(), p.inputs(), p.burnTicksPerBatch(), p.fuels(), p.availableFuelTicks(),
                p.firstOutputDelayTicks(), p.operationTicks(), p.maximumBatches(), p.labourTicksPerOperation(), p.labourCapacity(),
                p.recipesPerOperation(), p.releases(),
                Optional.of(p.finite().orElseThrow().and(new FiniteProductionCapacity(
                        Map.of("mineral-admission:" + state.owner().subject().value(), 1L),
                        List.of(new FiniteProductionCapacity.Limit(p.maximumBatches(), 1))))),
                p.labourLimits())).toList();
        long wear = value.wearExpenses().values().stream().mapToLong(Long::longValue).max().orElse(0);
        return new Capacity(processes, processes.isEmpty() ? Map.of() : Map.of(opportunity.processId(), wear));
    }
    private static Capacity capacity(FrontierRuleset rules, SubjectId home, List<ExtractionDeposit> deposits, Map<String, Long> labour,
            ToLongFunction<ExtractionLayout.Cell> travel, ToLongFunction<ToolRequirement> wearPrice,
            List<ExactItemStack> tools, Predicate<ExtractionLayout.Cell> outputAllowed) {
        if (labour.isEmpty()) return new Capacity(List.of(), Map.of());
        var planning = rules.goodsTrade().supplyPlanning();
        var durations = new HashMap<BlockExtraction.Definition, Long>();
        var exact = new TreeMap<String, ExactItemStack>();
        var usable = new TreeMap<String, Long>();
        for (var tool : tools) {
            if (!tool.economicOwnerId().equals(home)) continue;
            var definition = rules.tools().definitions().get(tool.itemKind());
            if (definition == null) continue;
            long left = Math.max(0, tool.condition().remaining() - definition.maintenanceReserve());
            if (left == 0) continue;
            if (exact.putIfAbsent(tool.id().value(), tool) != null) throw new IllegalArgumentException("duplicate mining tool");
            usable.put(tool.id().value(), left);
        }
        var toolAvailability = new HashMap<ToolRequirement, List<String>>();
        var work = new HashMap<BlockExtraction.Definition, List<Prospect>>();
        ToLongFunction<ExtractionLayout.Cell> cutLabour = cell -> Math.addExact(travel.applyAsLong(cell),
                durations.computeIfAbsent(cell.definition(), definition -> rules.workCatalog()
                        .require(definition.before().kind(), WorkOperation.EXTRACT).workUnits()));
        for (var deposit : deposits.stream().sorted(Comparator.comparing(value -> value.site().id())).toList()) {
            var layout = deposit.site().layout();
            for (var material : layout.materialCells().entrySet()) {
                var outputs = material.getKey().coldOutput();
                if (outputs.size() != 1 || !planning.commodities().containsKey(outputs.getFirst().itemKind())) continue;
                for (long cell : material.getValue().stream().sorted().toList()) {
                    if (!outputAllowed.test(layout.require(cell))) continue;
                    var cuts = deposit.remainingWork(cell).stream().map(layout::require).toList();
                    if (cuts.isEmpty() || cuts.stream().anyMatch(cut -> toolAvailability.computeIfAbsent(cut.definition().toolRequirement(), requirement ->
                            exact.entrySet().stream().filter(entry -> rules.tools().serviceable(entry.getValue(), requirement)
                                    && usable.get(entry.getKey()) >= requirement.wear()).map(Map.Entry::getKey).toList()).isEmpty())) continue;
                    work.computeIfAbsent(material.getKey(), ignored -> new ArrayList<>()).add(new Prospect(deposit.site().id(),
                            cuts, cuts.stream().mapToLong(cutLabour).sum()));
                }
            }
        }
        var versatility = new HashMap<String, Long>();
        toolAvailability.values().forEach(pool -> pool.forEach(id -> versatility.merge(id, 1L, Math::addExact)));
        var result = new ArrayList<SupplyPlanner.Process>();
        var expenses = new HashMap<String, Long>();
        for (var entry : work.entrySet().stream().sorted(Comparator.comparing(value -> value.getKey().id())).toList()) {
            var material = entry.getKey(); var output = material.coldOutput().getFirst();
            var ordered = entry.getValue().stream().sorted(Comparator.comparingLong(Prospect::labour))
                    .limit(planning.maximumOrderItems()).toList();
            var paidCuts = new HashMap<SubjectId, Set<Long>>();
            long labourCost = 0, wear = 0, lastVisit = 1;
            Map<String, Long> remaining = new HashMap<>(usable);
            var consumed = new TreeMap<String, Long>();
            var prefixes = new ArrayList<Map<String, Long>>();
            var releases = new ArrayList<SupplyPlanner.OutputRelease>();
            var labourLimits = new ArrayList<FiniteProductionCapacity.Limit>();
            int completed = 0;
            for (var prospect : ordered) {
                var previousCuts = paidCuts.getOrDefault(prospect.site(), Set.of());
                var newCuts = prospect.cuts().stream().filter(cut -> !previousCuts.contains(cut.id())).toList();
                var trial = new HashMap<>(remaining); var assigned = new HashMap<String, Long>();
                boolean feasible = true;
                // A whole cut fits one exact tool. Fractional fragments of two
                // worn picks cannot pay for one wear-2 operation. Prefer less
                // versatile tools, then the largest remaining usable prefix.
                for (var cut : newCuts) {
                    var requirement = cut.definition().toolRequirement();
                    var chosen = toolAvailability.get(requirement).stream().filter(id -> trial.get(id) >= requirement.wear())
                            .min(Comparator.<String>comparingLong(versatility::get)
                                    .thenComparing(Comparator.<String>comparingLong(trial::get).reversed()).thenComparing(Comparator.naturalOrder()));
                    if (chosen.isEmpty()) { feasible = false; break; }
                    String id = chosen.orElseThrow();
                    trial.merge(id, -(long) requirement.wear(), Math::addExact);
                    assigned.merge(id, (long) requirement.wear(), Math::addExact);
                }
                // A rejected prospect leaves both its opening and its tools
                // untouched for a later feasible prospect.
                if (!feasible) continue;
                remaining = trial;
                assigned.forEach((id, units) -> consumed.merge(id, units, Math::addExact));
                var siteCuts = paidCuts.computeIfAbsent(prospect.site(), ignored -> new HashSet<>());
                for (var cut : newCuts) {
                    siteCuts.add(cut.id());
                    labourCost = Math.addExact(labourCost, cutLabour.applyAsLong(cut));
                    var requirement = cut.definition().toolRequirement();
                    wear = Math.addExact(wear, Math.multiplyExact(wearPrice.applyAsLong(requirement), requirement.wear()));
                }
                lastVisit = prospect.labour();
                prefixes.add(Map.copyOf(consumed));
                // The opening is charged only on its first dependent output.
                // Publish the same cumulative work as dated output and labour
                // requirements, including quantities between release points.
                completed++;
                releases.add(new SupplyPlanner.OutputRelease(labourCost, completed));
                labourLimits.add(new FiniteProductionCapacity.Limit(completed, labourCost));
            }
            if (completed == 0) continue;
            var requirements = new ArrayList<FiniteProductionCapacity.Requirement>();
            for (var id : consumed.keySet()) {
                var curve = new ArrayList<FiniteProductionCapacity.Limit>();
                for (int i = 0; i < prefixes.size(); i++) curve.add(new FiniteProductionCapacity.Limit(i + 1, prefixes.get(i).getOrDefault(id, 0L)));
                requirements.add(new FiniteProductionCapacity.Requirement(Map.of(id, usable.get(id)), curve));
            }
            var finite = new FiniteProductionCapacity(requirements);
            long first = releases.getFirst().afterTicks();
            long labourPerBatch = Math.ceilDiv(labourCost, completed);
            long period = lastVisit;
            String id = "mining-capacity:" + home.value() + "/" + material.id();
            result.add(new SupplyPlanner.Process(id, output.itemKind(), output.quantity(), Map.of(), 0, Map.of(), 0,
                    first, period, completed, labourPerBatch, labour, 1, releases, Optional.of(finite), labourLimits));
            expenses.put(id, Math.ceilDiv(wear, completed));
        }
        return new Capacity(result, expenses);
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
