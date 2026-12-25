package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import java.util.*;

/** Derived backing of accepted crop harvests. Exact equipment and existing jobs
 * remain authoritative; this class retains no reservation or executor state. */
public final class CultivationToolSupport {
    private final CultivationOwnerState owner;
    private final ResourceStockState stock;
    private final List<SourceProductionRequest> requests;
    private final Map<String, Long> available;
    private final Map<String, Set<String>> eligible;
    private final Map<String, Long> demand;
    private final long deficit;

    public CultivationToolSupport(CultivationOwnerState owner, ResourceStockState stock, FrontierRuleset rules,
            List<ExactEquipmentState> equipment) {
        this(owner, stock, rules, equipment, true);
    }
    private CultivationToolSupport(CultivationOwnerState owner, ResourceStockState stock, FrontierRuleset rules,
            List<ExactEquipmentState> equipment, boolean match) {
        this.owner = owner; this.stock = stock;
        requests = CultivationProductionProgress.read(stock, owner);
        var items = new HashMap<SubjectId, ExactItemStack>();
        equipment.stream().filter(value -> !value.nativePending())
                .filter(value -> value.reservation().map(loan -> loan.operation().producer().equals(owner.owner())).orElse(true))
                .flatMap(value -> value.currentItem().stream()).filter(item -> item.economicOwnerId().equals(owner.owner().subject()))
                .filter(item -> rules.tools().find(item.itemKind()).isPresent())
                .filter(item -> item.custody() instanceof InventoryCustody.Actor || item.custody() instanceof InventoryCustody.ContainerSlot slot
                        && stock.sources().containers().containsKey(slot.containerId()))
                .forEach(item -> items.put(item.id(), item));
        // Prepared/confirmed wear can precede its equipment publication. An
        // unprepared admitted cell also occupies its future wear exactly once.
        var pendingWear = new HashMap<SubjectId, Long>();
        for (var job : owner.jobs().values()) job.work().ifPresent(work -> {
            var use = work.execution().flatMap(CultivationJob.Execution::tool).map(CultivationJob.Tool::use);
            if (use.isPresent()) {
                var value = use.orElseThrow();
                if (value.before().equals(items.get(value.before().id()))) items.put(value.before().id(), value.after());
            } else if (job.equipment().isPresent() && (job.phase() == CultivationJob.Phase.TO_CELL || job.phase() == CultivationJob.Phase.WORK)) {
                pendingWear.merge(job.toolClaim().target().subject(), wear(work.outcome(), work.before().soil(), owner.fields().declarations().get(job.site()).kind()), Math::addExact);
            }
        });
        var free = new HashMap<String, Long>();
        items.forEach((id, item) -> free.put(id.value(), Math.max(0, item.condition().remaining()
                - rules.tools().require(item.itemKind()).maintenanceReserve() - pendingWear.getOrDefault(id, 0L))));
        available = Map.copyOf(free);
        var pools = new HashMap<String, Set<String>>();
        for (var request : requests) {
            var witness = (CultivationProductionWitness) request.witness();
            pools.put(request.id().value(), witness.tools().available().keySet().stream()
                    .filter(id -> Optional.ofNullable(items.get(new SubjectId(id)))
                        .filter(item -> rules.tools().require(item.itemKind()).supports(witness.crop().crop().harvestTool())).isPresent())
                    .collect(java.util.stream.Collectors.toUnmodifiableSet()));
        }
        eligible = Map.copyOf(pools); demand = claims(null, 0);
        deficit = match ? SharedCapacityAllocation.deficit(available, eligible, demand) : 0;
    }
    private Map<String, Long> claims(ResourceSiteKind extraCrop, long extraOutput) {
        var result = new HashMap<String, Long>();
        for (var request : requests) {
            var witness = (CultivationProductionWitness) request.witness();
            long covered = request.quantity() - CultivationProductionProgress.remaining(request, owner, stock)
                    + CultivationProductionProgress.pendingOutput(owner, stock, witness.crop()) + (witness.crop() == extraCrop ? extraOutput : 0);
            long wear = 0;
            if (covered < request.quantity()) {
                long selected = 0, maximumOutput = 0, previous = 0;
                for (var limit : witness.harvestWear()) {
                    maximumOutput = Math.max(maximumOutput, limit.recipes() - previous); previous = limit.recipes();
                    selected = limit.units(); if (limit.recipes() >= request.quantity()) break;
                }
                long operations = Math.max(0, CultivationProductionProgress.harvests(owner, stock, witness.crop()) - witness.harvestsBefore())
                        + CultivationProductionProgress.pendingHarvests(owner, stock, witness.crop()) + (witness.crop() == extraCrop && extraOutput > 0 ? 1 : 0);
                long perHarvest = witness.crop().crop().harvestTool().wear();
                // Actual whole harvests can occur in another order. Keep both
                // the selected action budget and enough actions for remaining output.
                // Quantity cannot stand in for completed actions: one high-yield
                // cell can precede several one-item cells in the same quote.
                wear = Math.max(Math.max(0, selected - Math.multiplyExact(operations, perHarvest)),
                        Math.multiplyExact(Math.ceilDiv(request.quantity() - covered, maximumOutput), perHarvest));
            }
            result.put(request.id().value(), wear);
        }
        return Map.copyOf(result);
    }
    public long deficit() { return deficit; }
    /** A feasible promise stays feasible. If already impaired, independent
     * work may still proceed when it does not deepen the capacity shortage. */
    public boolean allows(SubjectId tool, ResourceSiteKind crop, ResourceFieldCycle.Soil soil,
            ResourceFieldCycle.WorkOutcome outcome, int output) {
        long spend = wear(outcome, soil, crop);
        if (spend == 0) return true;
        if (available.getOrDefault(tool.value(), 0L) < spend) return false;
        var after = new HashMap<>(available);
        after.computeIfPresent(tool.value(), (ignored, free) -> Math.max(0, free - spend));
        var claims = outcome == ResourceFieldCycle.WorkOutcome.HARVESTED ? claims(crop, output) : demand;
        // A shortage in another crop cannot pay for spending this crop's
        // backing. Preserve each pool as well as the joint matching deficit.
        for (var entry : eligible.entrySet()) {
            long beforeFree = entry.getValue().stream().mapToLong(id -> available.getOrDefault(id, 0L)).sum();
            long afterFree = entry.getValue().stream().mapToLong(id -> after.getOrDefault(id, 0L)).sum();
            if (Math.max(0, claims.get(entry.getKey()) - afterFree) > Math.max(0, demand.get(entry.getKey()) - beforeFree)) return false;
        }
        return SharedCapacityAllocation.deficit(after, eligible, claims) <= deficit;
    }
    private static long wear(ResourceFieldCycle.WorkOutcome outcome, ResourceFieldCycle.Soil soil, ResourceSiteKind crop) {
        return switch (outcome) {
            case TILLED -> ResourceFieldCycle.Soil.catalog().step(soil).tool().wear();
            case HARVESTED -> crop.crop().harvestTool().wear();
            default -> 0;
        };
    }
    /** Cheap necessary-capacity checks for the native renewal hint. Exact
     * matching/admission stays on the assigned preparation/owner lanes. */
    public static boolean visiblyLost(CultivationOwnerState owner, ResourceStockState stock, FrontierRuleset rules,
            List<ExactEquipmentState> equipment) {
        var support = new CultivationToolSupport(owner, stock, rules, equipment, false);
        long total = support.demand.values().stream().mapToLong(Long::longValue).sum();
        var union = new HashSet<String>(); support.eligible.values().forEach(union::addAll);
        if (total > union.stream().mapToLong(id -> support.available.getOrDefault(id, 0L)).sum()) return true;
        return support.demand.entrySet().stream().anyMatch(entry -> entry.getValue()
                > support.eligible.get(entry.getKey()).stream().mapToLong(id -> support.available.getOrDefault(id, 0L)).sum());
    }
}
