package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** One available operation per departure. The field owner's job sequence is
 * authoritative even before a separate tool reservation has been published.
 * These are interchangeable openings, never a second set of cell claims. */
public final class CultivationStart {
    private CultivationStart() {}

    public static boolean preparing(CultivationJob job) {
        return job.work().isEmpty() && job.delivery().isEmpty() && switch (job.phase()) {
            case ADMITTING, RESERVING_TOOL, TO_TOOL, TAKE_TOOL, SELECT_CELL -> true;
            default -> false;
        };
    }

    // jobId appends the positive owner sequence in decimal. Compare without parsing
    // arbitrary user-visible identifiers, including old retained continuations.
    private static final Comparator<CultivationJob> ORDER = Comparator
            .comparingInt((CultivationJob j) -> j.id().value().length()).thenComparing(CultivationJob::id);

    /** Cap current openings only. A retained tool funds its departure, never
     * another worker. An active cell or cargo keeps its worker independently. */
    public static int staffable(CultivationOwnerState owner, ResourceStockState stock, FrontierRuleset rules, Collection<ExactEquipmentState> tools,
            Set<SubjectId> active, int desired, java.util.function.Predicate<ExactEquipmentState> availableSource) {
        int positions = active.size();
        if (positions >= desired) return desired;
        var claimed = new HashSet<CanonicalOwnerId>();
        int awaitingSowers = 0;
        for (var job : owner.jobs().values()) {
            if (job.equipment().isEmpty() && preparing(job) && !active.contains(job.actor())) {
                awaitingSowers++;
                if (++positions >= desired) return desired;
            }
            if (!job.retainsToolClaim() || !claimed.add(job.toolClaim().target())) continue;
            if (preparing(job) && !active.contains(job.actor()) && ++positions >= desired) return desired;
        }
        var requirements = owner.fields().declarations().values().stream().map(ResourceSiteDeclaration::kind)
                .distinct().map(FieldEquipment::requirements).toList();
        for (var tool : tools) {
            if (tool.retired() || tool.nativePending() || tool.reservation().isPresent() || claimed.contains(tool.owner())) continue;
            var item = tool.item();
            if (!(item.custody() instanceof InventoryCustody.ContainerSlot)
                    || !item.economicOwnerId().equals(owner.owner().subject())
                    || requirements.stream().noneMatch(req -> req.serviceable(rules.tools(), item))
                    || StationSupplyPlanning.maintenanceBacked(stock, tool) || !availableSource.test(tool)) continue;
            claimed.add(tool.owner());
            if (++positions >= desired) return desired;
        }
        // The remaining openings can perform sowing directly. They do not
        // provide harvesting capacity, and an existing cell claim is excluded.
        int sowing = 0;
        for (var site : owner.fields().declarations().keySet()) {
            sowing += sowingCells(owner, site, null, desired - positions + awaitingSowers - sowing).size();
            if (positions + sowing - awaitingSowers >= desired) return desired;
        }
        positions += Math.max(0, sowing - awaitingSowers);
        return positions;
    }

    /** Captured, currently unclaimed operations whose actual next step has no
     * equipment requirement. This does not grant the cell or the worker. */
    public static List<ResourceFieldLayout.Cell> sowingCells(CultivationOwnerState owner, SubjectId site, SubjectId actor, int limit) {
        var fields = owner.fields(); var declaration = fields.declarations().get(site);
        if (declaration == null || limit <= 0 || fields.site(site).phase() == ResourceSitePhase.CONFLICT
                || fields.site(site).phase() == ResourceSitePhase.DESTROYED) return List.of();
        var occupied = new HashSet<ResourceFieldLayout.CellId>();
        owner.jobs().values().stream().filter(job -> job.site().equals(site) && !job.actor().equals(actor))
                .flatMap(job -> job.work().stream()).forEach(work -> occupied.add(work.target().cellId()));
        var cycle = fields.cycle(site); var result = new ArrayList<ResourceFieldLayout.Cell>();
        for (var cell : cycle.layout().cells()) {
            if (occupied.contains(cell.id()) || !sowingAllowed(owner, site, cell.id())) continue;
            result.add(cell);
            if (result.size() >= limit) break;
        }
        return List.copyOf(result);
    }

    public static boolean sowingAllowed(CultivationOwnerState owner, SubjectId site, ResourceFieldLayout.CellId cell) {
        var fields = owner.fields(); var declaration = fields.declarations().get(site);
        if (declaration == null || fields.site(site).phase() == ResourceSitePhase.CONFLICT
                || fields.site(site).phase() == ResourceSitePhase.DESTROYED) return false;
        var cycle = fields.cycle(site);
        return !fields.hasPendingCellMutation(site, cell) && FieldWorkDemand.allowed(cycle, cell, false)
                && FieldEquipment.requirement(declaration.kind(), cycle, cell).isEmpty();
    }

    static boolean preparationAvailable(CultivationOwnerState owner, SubjectId site) {
        return preparations(owner, site, 1, false) > 0;
    }

    private static int preparations(CultivationOwnerState owner, SubjectId site, int limit, boolean equipmentRequired) {
        var cycle = owner.fields().cycle(site);
        int count = 0;
        for (var cell : cycle.layout().cells()) {
            if (!FieldWorkDemand.allowed(cycle, cell.id(), false) || owner.fields().hasPendingCellMutation(site, cell.id())
                    || equipmentRequired && FieldEquipment.requirement(owner.fields().declarations().get(site).kind(), cycle, cell.id()).isEmpty()) continue;
            if (owner.jobs().values().stream().anyMatch(job -> job.site().equals(site)
                    && job.work().filter(work -> work.target().cellId().equals(cell.id())).isPresent())) continue;
            if (++count >= limit) break;
        }
        return count;
    }

    public static boolean available(CultivationOwnerState owner, ResourceStockState stock, SubjectId site,
            SubjectId actor, boolean harvestDemand, CultivationProductionRequests.Admission admission) {
        var fields = owner.fields();
        var declaration = fields.declarations().get(site);
        if (declaration == null || fields.site(site).phase() == ResourceSitePhase.CONFLICT
                || fields.site(site).phase() == ResourceSitePhase.DESTROYED) return false;
        var current = owner.jobs().get(actor);
        int earlier = 0;
        var others = new HashMap<SubjectId, Integer>();
        var occupied = new HashSet<ResourceFieldLayout.CellId>();
        for (var job : owner.jobs().values()) {
            if (actor.equals(job.actor())) continue;
            if (job.site().equals(site)) job.work().ifPresent(work -> occupied.add(work.target().cellId()));
            if (!preparing(job) || current != null && ORDER.compare(job, current) >= 0) continue;
            if (job.site().equals(site)) earlier++;
            else if (fields.declarations().get(job.site()).kind() == declaration.kind()) others.merge(job.site(), 1, Integer::sum);
        }
        var cycle = fields.cycle(site);
        int harvests = 0, preparation = 0;
        boolean allowed = harvestDemand && admission != null && admission.use().isPresent();
        for (var cell : cycle.layout().cells()) {
            if (occupied.contains(cell.id()) || fields.hasPendingCellMutation(site, cell.id())
                    || !FieldWorkDemand.allowed(cycle, cell.id(), allowed)
                    || FieldEquipment.requirement(declaration.kind(), cycle, cell.id()).isEmpty()) continue;
            if (cycle.cell(cell.id()).crop() == ResourceFieldCycle.Crop.MATURE) {
                if (admission.forCell(cell.id()).use().isEmpty()) continue;
                if (earlier == 0 && others.isEmpty()) return true;
                harvests++;
            } else if (++preparation > earlier) return true;
        }
        if (harvests + preparation <= earlier) return false;
        if (earlier == preparation && others.isEmpty()) return true;
        // Already selected work has been removed from both the cell set and the
        // quota. Earlier departures without work only spend the remaining slots.
        for (var request : CultivationProductionRequests.read(stock, owner)) {
            if (!admission.use().orElseThrow().equals(request.use())) continue;
            var quote = (CultivationProductionWitness) request.witness();
            long left = CultivationProductionRequests.remaining(request, owner, stock)
                    - CultivationProductionProgress.pendingOutput(owner, stock, quote.crop());
            // A crop request can cover several sites. Count earlier departures
            // only to the extent that local preparation cannot absorb them.
            for (var entry : others.entrySet()) {
                var layout = fields.cycle(entry.getKey()).layout();
                if (CultivationProductionRequests.quotedCellLimit(layout, quote.layouts().get(entry.getKey())) > 0)
                    earlier += entry.getValue() - preparations(owner, entry.getKey(), entry.getValue(), true);
            }
            long consumed = request.quantity() - left;
            for (var harvest : quote.harvestWear()) {
                if (harvest.recipes() <= consumed) continue;
                if (consumed >= request.quantity()) break;
                if (++preparation > earlier) return true;
                consumed = harvest.recipes();
            }
        }
        return false;
    }
}
