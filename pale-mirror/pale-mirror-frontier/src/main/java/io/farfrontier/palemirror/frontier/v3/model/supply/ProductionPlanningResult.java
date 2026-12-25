package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;

/** Immutable advisory result; physical authority stays with resource and execution owners. */
record ProductionPlanningResult(
        long quantity,
        long existingStock,
        long requestReady,
        Map<String, Long> produced,
        List<ProductionChainAllocation.PlannedProcess> planned,
        boolean requestedCoverageComplete,
        Map<String, List<ProductionChainAllocation.Carry>> carry,
        long monetaryCost,
        List<ProductionChainAllocation.Release> releases,
        Optional<ProductionChainAllocation.Footprint> footprint,
        Optional<ProductionChainAllocation.Expenditure> expenditure,
        Optional<ProductionMaterialWitness> materialWitness,
        ProductionSearchStatus status,
        int workUnits) {
    ProductionPlanningResult withCoverage(boolean complete) {
        return new ProductionPlanningResult(
                quantity,
                existingStock,
                requestReady,
                produced,
                planned,
                requestedCoverageComplete && complete,
                carry,
                monetaryCost,
                releases,
                footprint,
                expenditure,
                materialWitness,
                !complete && status == ProductionSearchStatus.REQUEST_SATISFIED
                        ? ProductionSearchStatus.CHECKED_OPTIONS
                        : status,
                workUnits);
    }

    ProductionPlanningResult withStatus(ProductionSearchStatus nextStatus) {
        return new ProductionPlanningResult(
                quantity,
                existingStock,
                requestReady,
                produced,
                planned,
                requestedCoverageComplete,
                carry,
                monetaryCost,
                releases,
                footprint,
                expenditure,
                materialWitness,
                nextStatus,
                workUnits);
    }

    static final ProductionPlanningResult EMPTY =
            new ProductionPlanningResult(
                    0,
                    0,
                    0,
                    Map.of(),
                    List.of(),
                    true,
                    Map.of(),
                    0,
                    List.of(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    ProductionSearchStatus.REQUEST_SATISFIED,
                    0);

    ProductionPlanningResult {
        produced = Map.copyOf(produced);
        planned = List.copyOf(planned);
        carry = Map.copyOf(carry);
        releases = List.copyOf(releases);
    }
}
