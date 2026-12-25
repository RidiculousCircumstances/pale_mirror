package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import java.util.*;

/** A fungible crop tranche over the quoted land, worker and exact-tool pools.
 * Future cells are chosen by cultivation, not assigned by the economic forecast. */
public record CultivationProductionWitness(CanonicalOwnerId producer, ResourceSiteKind crop, long capturedAtTick, long producedBefore, long harvestsBefore,
        Map<SubjectId, Long> layouts, int minimumWorkerSpeed, Map<String, Long> labourCapacity,
        List<SupplyPlanner.OutputRelease> releases, List<FiniteProductionCapacity.Limit> labourLimits,
        FiniteProductionCapacity tools, List<FiniteProductionCapacity.Limit> harvestWear, List<SourceProductionRequest.Use> continuations) implements ProductionSourceWitness {
    public CultivationProductionWitness {
        Objects.requireNonNull(producer); Objects.requireNonNull(crop); Objects.requireNonNull(tools);
        layouts = Map.copyOf(layouts); labourCapacity = Map.copyOf(labourCapacity); releases = List.copyOf(releases);
        labourLimits = List.copyOf(labourLimits); harvestWear = List.copyOf(harvestWear); continuations = List.copyOf(continuations);
        if (producer.kind() != CanonicalOwnerId.Kind.CULTIVATION || capturedAtTick < 0 || producedBefore < 0 || harvestsBefore < 0 || harvestsBefore > producedBefore || minimumWorkerSpeed < 1
                || layouts.isEmpty() || layouts.size() > 256 || layouts.values().stream().anyMatch(value -> value < 0)
                || labourCapacity.isEmpty() || labourCapacity.size() > 256 || labourCapacity.entrySet().stream().anyMatch(entry -> entry.getKey().isBlank() || entry.getValue() < 0)
                || releases.isEmpty() || releases.size() > 4096
                || labourLimits.size() > 4096 || continuations.size() > ResourceSiteLifecycle.MAX_HARVEST_WORKERS
                || continuations.stream().anyMatch(use -> !use.producer().equals(producer) || !use.process().equals(FieldSupplyCapacity.processId(producer.subject(), crop))))
            throw new IllegalArgumentException("invalid captured crop tranche");
        if (releases.getLast().recipes() != tools.maximumRecipes()) throw new IllegalArgumentException("crop output and wear prefixes differ");
        new FiniteProductionCapacity(tools.available(), harvestWear);
        if (harvestWear.getLast().recipes() != tools.maximumRecipes()) throw new IllegalArgumentException("crop harvest prefix differs");
        for (int i = 1; i < releases.size(); i++) if (releases.get(i).afterTicks() < releases.get(i - 1).afterTicks()
                || releases.get(i).recipes() <= releases.get(i - 1).recipes()) throw new IllegalArgumentException("crop release went backwards");
    }
    @Override public String process() { return FieldSupplyCapacity.processId(producer.subject(), crop); }
    @Override public String item() { return crop.resourceKind(); }
    @Override public long capacity() { return releases.getLast().recipes(); }
    @Override public String identity() {
        return List.of(producer, crop, capturedAtTick, semanticBasis(), releases).toString();
    }
    private List<Object> semanticBasis() {
        return List.of(producedBefore, harvestsBefore, new TreeMap<>(layouts), minimumWorkerSpeed, new TreeMap<>(labourCapacity), labourLimits,
                tools.requirements().stream().map(value -> List.of(new TreeMap<>(value.available()), value.cumulative())).toList(), harvestWear,
                continuations.stream().sorted(Comparator.comparing(SourceProductionRequest.Use::id)).toList());
    }
    public boolean sameWorkAs(CultivationProductionWitness other) {
        return producer.equals(other.producer) && crop == other.crop && capacity() == other.capacity() && semanticBasis().equals(other.semanticBasis());
    }
}
