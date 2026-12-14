package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.tooling.ToolWorkRate;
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
    public static Set<SubjectId> activeWorkers(CultivationOwnerState owner, ResourceStockState stock) {
        return owner.jobs().values().stream().filter(job -> job.work().isPresent() || job.stock().isPresent()
                || Optional.ofNullable(stock.resources().accounts().get(job.cargoAccount()))
                    .filter(account -> !account.lotQuantities().isEmpty()).isPresent())
                .map(CultivationJob::actor).collect(java.util.stream.Collectors.toUnmodifiableSet());
    }
    /** Current finite harvest scope for staffing. Potential forecasts must not
     * use this filter: no current quota is not proof of no future capacity. */
    public static CultivationWorkload.ExecutionScope staffingScope(FrontierBootstrap bootstrap, CultivationOwnerState owner,
            ResourceStockState stock, Map<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region,
                    io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain> surveys) {
        var requests = read(stock, owner);
        var available = new HashMap<SubjectId, Long>();
        requests.forEach(request -> available.put(request.id(), Math.max(0, remaining(request, owner, stock)
                - pendingOutput(owner, stock, ((CultivationProductionWitness) request.witness()).crop()))));
        var cropAvailable = new EnumMap<ResourceSiteKind, Long>(ResourceSiteKind.class);
        requests.forEach(request -> cropAvailable.merge(((CultivationProductionWitness) request.witness()).crop(),
                available.get(request.id()), Math::max));
        var active = activeWorkers(owner, stock);
        var occupied = new HashMap<SubjectId, Set<ResourceFieldLayout.CellId>>();
        for (var job : owner.jobs().values()) {
            job.work().ifPresent(work -> {
                occupied.computeIfAbsent(job.site(), ignored -> new HashSet<>()).add(work.target().cellId());
            });
        }
        if (cropAvailable.values().stream().noneMatch(quota -> quota > 0))
            return new CultivationWorkload.ExecutionScope(Map.of(), active);
        var cells = new HashMap<SubjectId, Set<ResourceFieldLayout.CellId>>();
        for (var declaration : owner.fields().declarations().values().stream().sorted(Comparator.comparing(ResourceSiteDeclaration::id)).toList()) {
            var phase = owner.fields().site(declaration.id()).phase();
            if (phase == ResourceSitePhase.DESTROYED || phase == ResourceSitePhase.CONFLICT
                    || cropAvailable.getOrDefault(declaration.kind(), 0L) == 0) continue;
            var cycle = owner.fields().cycle(declaration.id());
            for (var cell : cycle.layout().cells()) {
                if (cropAvailable.getOrDefault(declaration.kind(), 0L) == 0) break;
                if (cycle.cell(cell.id()).crop() != ResourceFieldCycle.Crop.MATURE || !cycle.workAvailable(cell.id())
                        || occupied.getOrDefault(declaration.id(), Set.of()).contains(cell.id())) continue;
                int yield = FieldAgronomy.yield(bootstrap, declaration.kind(), cell.crop(), surveys);
                if (yield <= 0) continue;
                for (var request : requests) {
                    var witness = (CultivationProductionWitness) request.witness();
                    if (witness.crop() != declaration.kind() || cell.id().value() >= quotedCellLimit(cycle.layout(), witness.layouts().get(declaration.id()))
                            || available.getOrDefault(request.id(), 0L) <= 0 || cropAvailable.getOrDefault(witness.crop(), 0L) <= 0) continue;
                    // Match actual source admission: a positive remainder permits the
                    // final whole cell. Its full output can exceed that remainder.
                    // A cell is counted once, even if scopes overlap.
                    cells.computeIfAbsent(declaration.id(), ignored -> new HashSet<>()).add(cell.id());
                    available.compute(request.id(), (ignored, quota) -> Math.max(0, quota - yield));
                    cropAvailable.compute(witness.crop(), (ignored, quota) -> Math.max(0, quota - yield));
                    break;
                }
            }
        }
        return new CultivationWorkload.ExecutionScope(cells, active);
    }
    /** A boundary may wait/select only actual accepted harvest work. Existing
     * partial work and cargo have their own continuation before this check. */
    public static boolean harvestAvailable(CultivationOwnerState owner, ResourceStockState stock, SubjectId site) {
        var declaration = owner.fields().declarations().get(site);
        if (declaration == null) return false;
        var cycle = owner.fields().cycle(site);
        for (var request : read(stock, owner)) {
            var witness = (CultivationProductionWitness) request.witness();
            if (witness.crop() != declaration.kind() || remaining(request, owner, stock) <= pendingOutput(owner, stock, witness.crop())) continue;
            long limit = quotedCellLimit(cycle.layout(), witness.layouts().get(site));
            if (cycle.layout().cells().stream().anyMatch(cell -> cell.id().value() < limit
                    && cycle.cell(cell.id()).crop() == ResourceFieldCycle.Crop.MATURE && cycle.workAvailable(cell.id()))) return true;
        }
        return false;
    }
    public enum AdmissionReason { ADMITTED, NO_ACCEPTED_SOURCE, FIELD_CHANGED, TOOL_UNAVAILABLE,
        TOOL_UNSERVICEABLE, QUOTED_TOOL_FACTS_PENDING, WORKER_UNSKILLED, ADMITTED_WITH_RATE_DRIFT, QUOTA_PENDING, CELL_OUTSIDE_QUOTE }
    public record Admission(Optional<SourceProductionRequest.Use> use, AdmissionReason reason, int actualRate, int quotedRate, long cellIdLimit) {
        public Admission forCell(ResourceFieldLayout.CellId cell) {
            return use.isPresent() && cell.value() >= cellIdLimit
                    ? new Admission(Optional.empty(), AdmissionReason.CELL_OUTSIDE_QUOTE, actualRate, quotedRate, cellIdLimit) : this;
        }
    }
    /** Extension history is constructor-validated proof of preserved geometry
     * and monotonically allocated cell IDs. A destructive revision has no such
     * proof. This interprets an existing quote, not a new land authorization. */
    public static long quotedCellLimit(ResourceFieldLayout layout, Long quotedRevision) {
        if (quotedRevision == null) return 0;
        if (layout.revision() == quotedRevision) return layout.nextCellId();
        return layout.extensions().stream().filter(value -> value.predecessorRevision() == quotedRevision)
                .mapToLong(FieldLayoutExtension::predecessorNextCellId).findFirst().orElse(0);
    }
    /** A quote predicts rate; it does not prohibit slower, otherwise backed
     * physical work. The real work clock determines completion. Drift renews
     * the forecast; quota and original shared wear pools remain authoritative. */
    public static Admission admission(ResourceStockState stock, CultivationOwnerState owner, SubjectId site,
            ResidentProfile worker, ExactItemStack tool, FrontierRuleset rules, List<ExactEquipmentState> equipment) {
        var facts = new HashMap<SubjectId, ExactEquipmentState>(); equipment.forEach(value -> facts.put(value.owner().subject(), value));
        var actual = facts.get(tool.id());
        boolean available = actual != null && !actual.nativePending() && actual.currentItem().filter(tool::equals).isPresent()
                && tool.economicOwnerId().equals(owner.owner().subject()) && worker.settlementId().equals(owner.owner().subject())
                && actual.reservation().map(loan -> loan.operation().producer().equals(owner.owner())).orElse(true)
                && (tool.custody().equals(new InventoryCustody.Actor(worker.id()))
                    || tool.custody() instanceof InventoryCustody.ContainerSlot slot && stock.sources().containers().containsKey(slot.containerId()));
        var rejection = new Admission(Optional.empty(), AdmissionReason.NO_ACCEPTED_SOURCE, 0, 0, 0);
        for (var request : read(stock, owner)) {
            var witness = (CultivationProductionWitness) request.witness();
            var declaration = owner.fields().declarations().get(site);
            if (declaration == null || declaration.kind() != witness.crop()) continue;
            AdmissionReason reason; int rate = 0, quotedRate = 0;
            long cellLimit = quotedCellLimit(owner.fields().cycle(site).layout(), witness.layouts().get(site));
            if (cellLimit == 0) reason = AdmissionReason.FIELD_CHANGED;
            else if (!available) reason = AdmissionReason.TOOL_UNAVAILABLE;
            else if (!FieldEquipment.requirements(witness.crop()).serviceable(rules.tools(), tool)) reason = AdmissionReason.TOOL_UNSERVICEABLE;
            else {
                var work = rules.workCatalog().require(witness.item(), WorkOperation.HARVEST);
                if (worker.capability(work.capability()) <= 0) reason = AdmissionReason.WORKER_UNSKILLED;
                else {
                    rate = ToolWorkRate.speedPermille(
                            ResidentWorkStatistics.speedPermille(worker, work, rules.workCatalog()), rules.tools(), tool, witness.crop().crop().harvestTool());
                    // Exact equipment retains kind metadata even after its wear
                    // is exhausted. Missing facts cannot invent a faster quote.
                    var speeds = new ArrayList<Integer>();
                    for (var id : witness.tools().available().keySet()) {
                        var quoted = facts.get(new SubjectId(id));
                        if (quoted == null) break;
                        speeds.add(rules.tools().require(quoted.lastItem().itemKind()).speedPermille());
                    }
                    if (speeds.size() != witness.tools().available().size()) reason = AdmissionReason.QUOTED_TOOL_FACTS_PENDING;
                    else {
                        quotedRate = ToolWorkRate.combine(
                                witness.minimumWorkerSpeed(), speeds.stream().mapToInt(Integer::intValue).min().orElseThrow());
                        if (remaining(request, owner, stock) <= pendingOutput(owner, stock, witness.crop())) reason = AdmissionReason.QUOTA_PENDING;
                        else return new Admission(Optional.of(request.use()), rate < quotedRate
                                ? AdmissionReason.ADMITTED_WITH_RATE_DRIFT : AdmissionReason.ADMITTED, rate, quotedRate, cellLimit);
                    }
                }
            }
            rejection = new Admission(Optional.empty(), reason, rate, quotedRate, cellLimit);
        }
        return rejection;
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
        return supportChange(owner, stock, rules, equipment).isPresent() || quotaNeedsRenewal(requests, stock, owner, needed);
    }
    private static boolean quotaNeedsRenewal(List<SourceProductionRequest> requests, ResourceStockState stock,
            CultivationOwnerState owner, Map<String, Long> needed) {
        return requests.stream().filter(request -> request.witness() instanceof CultivationProductionWitness && request.witness().producer().equals(owner.owner())
                        && needed.getOrDefault(request.witness().item(), 0L) > 0)
                .anyMatch(request -> remaining(request, owner, stock) == 0 || owner.jobs().values().stream().anyMatch(job -> job.work()
                        .flatMap(CultivationJob.CellWork::sourceUse).filter(use -> use.id().equals(request.id())).isPresent()
                        && !((CultivationProductionWitness) request.witness()).labourCapacity().containsKey(job.actor().value())));
    }
    public static boolean needsRenewal(List<SourceProductionRequest> requests, ResourceStockState stock, CultivationOwnerState owner,
            Map<String, Long> needed, FrontierRuleset rules, List<ExactEquipmentState> equipment, Collection<ResidentProfile> workers) {
        return supportChange(owner, stock, rules, equipment, workers).isPresent()
                || quotaNeedsRenewal(requests, stock, owner, needed);
    }
    /** Biological review uses the same canonical clock in execution and its
     * published continuation. This is a review boundary, not a harvest date. */
    public static long nextGrowthReviewTick(CultivationOwnerState owner, FrontierRuleset rules) {
        long interval = rules.cadence().resourceGrowthStageInterval();
        return Math.multiplyExact(Math.addExact(Math.floorDiv(owner.plantTick(), interval), 1), interval);
    }
    /** Only actual plants in the accepted footprint can justify a biological
     * wait. Newly appended/bare cells are not evidence for the old quote. */
    public static boolean hasQuotedCrop(SourceProductionRequest request, CultivationOwnerState owner, ResourceFieldCycle.Crop condition) {
        if (!(request.witness() instanceof CultivationProductionWitness witness) || !witness.producer().equals(owner.owner())) return false;
        for (var entry : witness.layouts().entrySet()) {
            var declaration = owner.fields().declarations().get(entry.getKey());
            if (declaration == null || declaration.kind() != witness.crop()) continue;
            var cycle = owner.fields().cycle(entry.getKey());
            long limit = quotedCellLimit(cycle.layout(), entry.getValue());
            for (var cell : cycle.layout().cells()) if (cell.id().value() < limit) {
                var state = cycle.cell(cell.id());
                if (state.soil() == ResourceFieldCycle.Soil.FARMLAND && state.crop() == condition && !state.workAccessBlocked()
                        && (condition != ResourceFieldCycle.Crop.GROWING || CultivationGrowth.canGrowCell(owner, cycle.target(cell.id())))) return true;
            }
        }
        return false;
    }
    /** Producer reviews only; callers supply whether the real Grow request is
     * still retained. No second grow command, timer, reservation or grain. */
    public static Optional<SourceProductionPursuit> reviewPursuit(SourceProductionRequest request, CultivationOwnerState owner,
            ResourceStockState stock, FrontierRuleset rules, long tick, boolean growthApplying) {
        if (!(request.witness() instanceof CultivationProductionWitness witness) || !witness.producer().equals(owner.owner())
                || remaining(request, owner, stock) == 0) return Optional.empty();
        var versions = new OwnerVersionDependency(Map.of(owner.owner(), owner.revision()));
        var schedule = SettlementDailySchedule.from(rules.residentLife());
        OwnerWait wait; String phase;
        if (hasQuotedCrop(request, owner, ResourceFieldCycle.Crop.GROWING)) {
            if (growthApplying) {
                wait = new OwnerWait(versions, OwnerWait.ExpectedResult.PUBLICATION_CHANGE, "CROP_GROWTH_APPLYING", owner.plantTick());
                phase = "CROP_GROWTH_APPLYING";
            } else {
                long at = nextGrowthReviewTick(owner, rules);
                wait = new OwnerWait(new OwnerReviewDependency(versions, OptionalLong.of(at)), OwnerWait.ExpectedResult.PUBLICATION_OR_DEADLINE,
                        "CROP_GROWTH", owner.plantTick());
                phase = tick >= at ? "CROP_GROWTH_REVIEW_DUE" : "CROP_GROWTH";
            }
        } else if (schedule.windowAt(tick) != SettlementDailySchedule.Window.WORK
                && hasQuotedCrop(request, owner, ResourceFieldCycle.Crop.MATURE)) {
            long at = schedule.nextWindowBoundaryAfter(tick);
            long since = Math.addExact(schedule.calendar().at(tick).dayStart(), rules.residentLife().workTicks());
            wait = new OwnerWait(new OwnerReviewDependency(versions, OptionalLong.of(at)), OwnerWait.ExpectedResult.PUBLICATION_OR_DEADLINE,
                    "WORK_WINDOW", since);
            phase = "WORK_WINDOW";
        } else return Optional.empty();
        return Optional.of(new SourceProductionPursuit(request, Optional.empty(), Optional.empty(), Optional.of(wait), phase));
    }
    public enum SupportChange { FIELD_LAYOUT_CHANGED, TOOL_CAPACITY_LOST, PRODUCTIVE_RATE_CHANGED }
    public static Optional<SupportChange> supportChange(CultivationOwnerState owner, ResourceStockState stock, FrontierRuleset rules,
            List<ExactEquipmentState> equipment, Collection<ResidentProfile> workers) {
        var structural = supportChange(owner, stock, rules, equipment);
        if (structural.isPresent()) return structural;
        var profiles = new HashMap<SubjectId, ResidentProfile>(); workers.forEach(profile -> profiles.put(profile.id(), profile));
        var tools = new HashMap<SubjectId, ExactEquipmentState>(); equipment.forEach(item -> tools.put(item.owner().subject(), item));
        for (var job : owner.jobs().values()) {
            if (!job.retainsToolClaim()) continue;
            var profile = profiles.get(job.actor()); var tool = tools.get(job.toolClaim().target().subject());
            if (profile == null || tool == null || tool.nativePending() || tool.currentItem().isEmpty()) continue;
            if (admission(stock, owner, job.site(), profile, tool.item(), rules, equipment).reason() == AdmissionReason.ADMITTED_WITH_RATE_DRIFT)
                return Optional.of(SupportChange.PRODUCTIVE_RATE_CHANGED);
        }
        return Optional.empty();
    }
    public static Optional<SupportChange> supportChange(CultivationOwnerState owner, ResourceStockState stock, FrontierRuleset rules, List<ExactEquipmentState> equipment) {
        for (var request : read(stock, owner)) if (remaining(request, owner, stock) > 0) {
            var witness = (CultivationProductionWitness) request.witness();
            if (witness.layouts().entrySet().stream().anyMatch(entry -> !owner.fields().declarations().containsKey(entry.getKey())
                    || quotedCellLimit(owner.fields().cycle(entry.getKey()).layout(), entry.getValue()) == 0)) return Optional.of(SupportChange.FIELD_LAYOUT_CHANGED);
            // Extensions and extra serviceable crews can improve the next
            // ordinary forecast; neither destroys the accepted prefix/pools.
        }
        return CultivationToolSupport.visiblyLost(owner, stock, rules, equipment) ? Optional.of(SupportChange.TOOL_CAPACITY_LOST) : Optional.empty();
    }
}
