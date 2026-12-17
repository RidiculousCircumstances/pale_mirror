package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;

/** Immutable advisory result; physical authority stays with resource and execution owners. */
record ProductionPlanningResult(long quantity, long existingStock, long requestReady, Map<String, Long> produced,
            List<ProductionChainAllocation.PlannedProcess> planned, boolean coverageOptimal, Map<String, List<ProductionChainAllocation.Carry>> carry, Map<String, Integer> events,long monetaryCost,
                List<ProductionChainAllocation.Release> releases, Optional<ProductionChainAllocation.Footprint> footprint,
            Optional<ProductionChainAllocation.Expenditure> expenditure, Optional<ProductionMaterialWitness> materialWitness, ProductionSearchStatus status, int workUnits) {
        ProductionPlanningResult(long quantity, long existingStock, long requestReady, Map<String, Long> produced,
                List<ProductionChainAllocation.PlannedProcess> planned, boolean coverageOptimal, Map<String, List<ProductionChainAllocation.Carry>> carry,
                Map<String, Integer> events, long monetaryCost, List<ProductionChainAllocation.Release> releases,
                Optional<ProductionChainAllocation.Footprint> footprint, Optional<ProductionChainAllocation.Expenditure> expenditure,
                Optional<ProductionMaterialWitness> materialWitness) {
            this(quantity, existingStock, requestReady, produced, planned, coverageOptimal, carry, events, monetaryCost, releases, footprint, expenditure,
                    materialWitness, coverageOptimal ? ProductionSearchStatus.REQUEST_SATISFIED : ProductionSearchStatus.CHECKED_OPTIONS, 0);
        }
        static final ProductionPlanningResult EMPTY = new ProductionPlanningResult(0, 0, 0, Map.of(), List.of(), true, Map.of(), Map.of(),0, List.of(), Optional.empty(), Optional.empty(), Optional.empty());
        ProductionPlanningResult { produced = Map.copyOf(produced); planned = List.copyOf(planned); carry = Map.copyOf(carry); events = Map.copyOf(events); releases = List.copyOf(releases); }
    }
