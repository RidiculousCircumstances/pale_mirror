package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Crop source/result boundary. Jobs, custody, cells and output totals stay with their owners. */
public final class CultivationProductionRequests {
    private CultivationProductionRequests() { }
    static boolean credited(CultivationJob job, ResourceStockState stock) {
        return job.phase() == CultivationJob.Phase.EFFECT && job.work().flatMap(CultivationJob.CellWork::completed)
                .flatMap(CultivationJob.Completion::output).filter(value -> value.equals(stock.extractions().get(value.operation().producer()))).isPresent();
    }
    public static long output(CultivationOwnerState owner, ResourceStockState stock, ResourceSiteKind crop) {
        long total = owner.produced(crop);
        for (var job : owner.jobs().values()) if (owner.fields().declarations().get(job.site()).kind() == crop && credited(job, stock))
            total = Math.addExact(total, job.work().orElseThrow().completed().orElseThrow().output().orElseThrow().output().quantity());
        return total;
    }
    public static long harvests(CultivationOwnerState owner, ResourceStockState stock, ResourceSiteKind crop) {
        return owner.harvests(crop) + owner.jobs().values().stream().filter(job -> owner.fields().declarations().get(job.site()).kind() == crop && credited(job, stock)).count();
    }
    /** Pending stock-confirmed harvest is already output, not another mature crop.
     * Its next renewal remains a normal future source in this pure planning view. */
    public static ResourceSiteState forecastFields(CultivationOwnerState owner, ResourceStockState stock) {
        var fields = owner.fields();
        for (var job : owner.jobs().values()) if (credited(job, stock)) {
            var work = job.work().orElseThrow(); var cycle = fields.cycle(job.site());
            if (work.target().current(cycle) && work.before().equals(cycle.cell(work.target().cellId())))
                fields = fields.replace(fields.site(job.site()), cycle.worked(work.target().cellId(), work.outcome()));
        }
        return fields;
    }
    /** Confirmed physical work can tighten remaining wear before its tool-owner publication arrives. */
    public static List<ExactItemStack> forecastTools(CultivationOwnerState owner, List<ExactItemStack> actual) {
        var result = new LinkedHashMap<SubjectId, ExactItemStack>(); actual.forEach(item -> result.put(item.id(), item));
        for (var job : owner.jobs().values()) job.work().flatMap(CultivationJob.CellWork::completed).flatMap(CultivationJob.Completion::tool).ifPresent(work -> {
            var use = work.use();
            if (use.before().equals(result.get(use.before().id()))) result.put(use.before().id(), use.after());
        });
        return List.copyOf(result.values());
    }
    public static Map<String, ProductionSourceWitness> witnesses(CultivationOwnerState owner, ResourceStockState stock,
            FieldSupplyCapacity.Capacity capacity, long tick) {
        var result = new HashMap<String, ProductionSourceWitness>();
        capacity.quotes().forEach((crop, quote) -> {
            var process = quote.process();
            var continuing = owner.jobs().values().stream().filter(job -> owner.fields().declarations().get(job.site()).kind() == crop)
                    .flatMap(job -> job.work().stream()).flatMap(work -> work.sourceUse().stream()).distinct()
                    .sorted(Comparator.comparing(SourceProductionRequest.Use::id)).toList();
            result.put(process.id(), new CultivationProductionWitness(owner.owner(), crop, tick, output(owner, stock, crop), harvests(owner, stock, crop),
                    quote.layouts(), quote.minimumWorkerSpeed(), process.labourCapacity(), process.releases(), process.labourLimits(),
                    process.finite().orElseThrow(), quote.harvestWear(), continuing));
        });
        return Map.copyOf(result);
    }
    public static List<SourceProductionRequest> read(ResourceStockState stock, CultivationOwnerState owner) {
        return stock.allocations().plan().stream().flatMap(plan -> plan.sourceRequests().stream())
                .filter(request -> request.witness() instanceof CultivationProductionWitness && request.witness().producer().equals(owner.owner())).toList();
    }
    public static long remaining(SourceProductionRequest request, CultivationOwnerState owner, ResourceStockState stock) {
        var witness = (CultivationProductionWitness) request.witness();
        return Math.max(0, request.quantity() - Math.max(0, output(owner, stock, witness.crop()) - witness.producedBefore()));
    }
    private static boolean compatible(CultivationProductionWitness witness, CultivationOwnerState owner, SubjectId site,
            ResidentProfile worker, ExactItemStack tool, FrontierRuleset rules) {
        var declaration = owner.fields().declarations().get(site);
        if (declaration == null || declaration.kind() != witness.crop() || !worker.settlementId().equals(owner.owner().subject())
                || !Objects.equals(witness.layouts().get(site), owner.fields().cycle(site).layout().revision())
                || !witness.tools().available().containsKey(tool.id().value())
                || !FieldEquipment.requirements(witness.crop()).serviceable(rules.tools(), tool)) return false;
        var work = rules.workCatalog().require(witness.item(), WorkOperation.HARVEST);
        return worker.capability(work.capability()) > 0 && ResidentWorkStatistics.speedPermille(worker, work, rules.workCatalog()) >= witness.minimumWorkerSpeed();
    }
    public static Optional<SourceProductionRequest.Use> bind(ResourceStockState stock, CultivationOwnerState owner, SubjectId site,
            ResidentProfile worker, ExactItemStack tool, FrontierRuleset rules) {
        for (var request : read(stock, owner)) {
            var witness = (CultivationProductionWitness) request.witness();
            if (!compatible(witness, owner, site, worker, tool, rules)) continue;
            long pending = pendingOutput(owner, stock, witness.crop());
            if (remaining(request, owner, stock) > pending) return Optional.of(request.use());
        }
        return Optional.empty();
    }
    static long pendingOutput(CultivationOwnerState owner, ResourceStockState stock, ResourceSiteKind crop) {
        return owner.jobs().values().stream().filter(job -> owner.fields().declarations().get(job.site()).kind() == crop)
                    .filter(job -> job.phase() == CultivationJob.Phase.TO_CELL || job.phase() == CultivationJob.Phase.WORK || job.phase() == CultivationJob.Phase.EFFECT)
                    .filter(job -> !credited(job, stock)).flatMap(job -> job.work().stream())
                    .filter(work -> work.outcome() == ResourceFieldCycle.WorkOutcome.HARVESTED)
                    .filter(work -> work.sourceUse().isPresent())
                    .mapToLong(work -> work.execution().flatMap(CultivationJob.Execution::output)
                            .map(value -> (long) value.extraction().output().getFirst().quantity()).orElse((long) work.expectedOutput())).sum();
    }
    static long pendingHarvests(CultivationOwnerState owner, ResourceStockState stock, ResourceSiteKind crop) {
        return owner.jobs().values().stream().filter(job -> owner.fields().declarations().get(job.site()).kind() == crop)
                .filter(job -> job.phase() == CultivationJob.Phase.TO_CELL || job.phase() == CultivationJob.Phase.WORK || job.phase() == CultivationJob.Phase.EFFECT)
                .filter(job -> !credited(job, stock)).flatMap(job -> job.work().stream())
                .filter(work -> work.outcome() == ResourceFieldCycle.WorkOutcome.HARVESTED && work.sourceUse().isPresent()).count();
    }
    public static Map<String, Long> constrain(List<SourceProductionRequest> requests, ResourceStockState stock,
            CultivationOwnerState owner, Map<String, Long> allowances) {
        var result = new HashMap<>(allowances);
        for (var request : requests) if (request.witness() instanceof CultivationProductionWitness && request.witness().producer().equals(owner.owner()))
            result.computeIfPresent(request.witness().process(), (ignored, quantity) -> Math.min(quantity, remaining(request, owner, stock)));
        return Map.copyOf(result);
    }
    public static boolean needsRenewal(List<SourceProductionRequest> requests, ResourceStockState stock, CultivationOwnerState owner, Map<String, Long> needed,
            FrontierRuleset rules, List<ExactEquipmentState> equipment) {
        return supportChange(owner, stock, rules, equipment).isPresent() || requests.stream().filter(request -> request.witness() instanceof CultivationProductionWitness && request.witness().producer().equals(owner.owner())
                        && needed.getOrDefault(request.witness().item(), 0L) > 0)
                .anyMatch(request -> remaining(request, owner, stock) == 0 || owner.jobs().values().stream().anyMatch(job -> job.work()
                        .flatMap(CultivationJob.CellWork::sourceUse).filter(use -> use.id().equals(request.id())).isPresent()
                        && !((CultivationProductionWitness) request.witness()).labourCapacity().containsKey(job.actor().value())));
    }
    public enum SupportChange { FIELD_LAYOUT_CHANGED, TOOL_CAPACITY_LOST }
    public static Optional<SupportChange> supportChange(CultivationOwnerState owner, ResourceStockState stock, FrontierRuleset rules, List<ExactEquipmentState> equipment) {
        for (var request : read(stock, owner)) if (remaining(request, owner, stock) > 0) {
            var witness = (CultivationProductionWitness) request.witness();
            if (witness.layouts().entrySet().stream().anyMatch(entry -> !owner.fields().declarations().containsKey(entry.getKey())
                    || owner.fields().cycle(entry.getKey()).layout().revision() != entry.getValue())) return Optional.of(SupportChange.FIELD_LAYOUT_CHANGED);
        }
        return CultivationToolSupport.visiblyLost(owner, stock, rules, equipment) ? Optional.of(SupportChange.TOOL_CAPACITY_LOST) : Optional.empty();
    }
}
