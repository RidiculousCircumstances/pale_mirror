package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Pure progress of admitted crop work from the current owner/stock publications.
 * No admission, tool allocation, forecast or additional state. */
final class CultivationProductionProgress {
    private CultivationProductionProgress() { }
    static boolean credited(CultivationJob job, ResourceStockState stock) {
        return job.phase() == CultivationJob.Phase.EFFECT && job.work().flatMap(CultivationJob.CellWork::completed)
                .flatMap(CultivationJob.Completion::output).filter(value -> value.equals(stock.extractions().get(value.operation().producer()))).isPresent();
    }
    static long output(CultivationOwnerState owner, ResourceStockState stock, ResourceSiteKind crop) {
        long total = owner.produced(crop);
        for (var job : owner.jobs().values()) if (owner.fields().declarations().get(job.site()).kind() == crop && credited(job, stock))
            total = Math.addExact(total, job.work().orElseThrow().completed().orElseThrow().output().orElseThrow().output().quantity());
        return total;
    }
    static long harvests(CultivationOwnerState owner, ResourceStockState stock, ResourceSiteKind crop) {
        return owner.harvests(crop) + owner.jobs().values().stream().filter(job -> owner.fields().declarations().get(job.site()).kind() == crop && credited(job, stock)).count();
    }
    static List<SourceProductionRequest> read(ResourceStockState stock, CultivationOwnerState owner) {
        return stock.allocations().plan().stream().flatMap(plan -> plan.sourceRequests().stream())
                .filter(request -> request.witness() instanceof CultivationProductionWitness && request.witness().producer().equals(owner.owner())).toList();
    }
    static long remaining(SourceProductionRequest request, CultivationOwnerState owner, ResourceStockState stock) {
        var witness = (CultivationProductionWitness) request.witness();
        return Math.max(0, request.quantity() - Math.max(0, output(owner, stock, witness.crop()) - witness.producedBefore()));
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
}
