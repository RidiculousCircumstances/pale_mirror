package io.farfrontier.palemirror.frontier.v3.model.ownership;

import java.util.*;

/** Loads already promised to a receiver by the published jobs of one home. */
public final class ProductionMaterialTransits {
    private ProductionMaterialTransits() { }

    public static List<ProductionMaterialTransit> read(Optional<CultivationOwnerState> field, Optional<ForestryOwnerState> forest,
            Optional<ExtractionOwnerState> mine, Optional<LogisticsOwnerState> couriers) {
        var result = new ArrayList<ProductionMaterialTransit>();
        field.ifPresent(state -> state.jobs().values().stream()
                .filter(job -> job.phase() == CultivationJob.Phase.TO_STORE || job.phase() == CultivationJob.Phase.DEPOSIT)
                .forEach(job -> job.delivery().ifPresent(order -> result.add(new ProductionMaterialTransit(job.admission().successor(), order)))));
        forest.ifPresent(state -> state.jobs().values().stream()
                .filter(job -> job.phase() == ForestryJob.Phase.TO_STORE || job.phase() == ForestryJob.Phase.DEPOSIT)
                .forEach(job -> job.delivery().ifPresent(order -> result.add(new ProductionMaterialTransit(job.admission().successor(), order)))));
        mine.ifPresent(state -> state.jobs().values().stream()
                .filter(job -> job.phase() == MiningJob.Phase.TO_STORE || job.phase() == MiningJob.Phase.DEPOSIT)
                .forEach(job -> job.delivery().ifPresent(order -> result.add(new ProductionMaterialTransit(job.admission().successor(), order)))));
        couriers.ifPresent(state -> state.jobs().values().stream()
                .filter(job -> job.phase() == LogisticsJob.Phase.TO_SOURCE || job.phase() == LogisticsJob.Phase.TAKE
                        || job.phase() == LogisticsJob.Phase.TO_DESTINATION || job.phase() == LogisticsJob.Phase.PLACE)
                .filter(job -> job.cargo() instanceof LogisticsJob.Materials).forEach(job -> result.add(new ProductionMaterialTransit(
                        job.admission().successor(), ((LogisticsJob.Materials) job.cargo()).trip().place()))));
        return result.stream().distinct().sorted(Comparator.comparing(ProductionMaterialTransit::continuationKey)).toList();
    }
}
