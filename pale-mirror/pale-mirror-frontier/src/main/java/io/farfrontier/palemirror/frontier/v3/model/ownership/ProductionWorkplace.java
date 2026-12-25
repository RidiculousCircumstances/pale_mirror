package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.*;

/** Selected production inputs and operation boundary at one real workplace.
 * A repair names its exact target; neither this witness nor its dates grant stock. */
public record ProductionWorkplace(SubjectId station, String recipe, long batches,
        Map<String, Long> materials, Map<String, Long> fuels, List<Release> releases,
        long operationBatches, Optional<SubjectId> maintenanceTarget) {
    public record Key(SubjectId station, String recipe, Optional<SubjectId> maintenanceTarget) { }
    public record Release(long batches, long startsAtTick, long releasedAtTick,
            Map<String, Long> materials, Map<String, Long> fuels) {
        public Release {
            materials = Map.copyOf(materials); fuels = Map.copyOf(fuels);
            if (batches < 1 || startsAtTick < 0 || releasedAtTick < startsAtTick)
                throw new IllegalArgumentException("invalid workplace release");
        }
    }
    public ProductionWorkplace(SubjectId station, String recipe, long batches,
            Map<String, Long> materials, Map<String, Long> fuels) {
        this(station, recipe, batches, materials, fuels, List.of());
    }
    public ProductionWorkplace(SubjectId station, String recipe, long batches,
            Map<String, Long> materials, Map<String, Long> fuels, List<Release> releases) {
        this(station, recipe, batches, materials, fuels, releases,
                releases.stream().min(Comparator.comparingLong(Release::releasedAtTick).thenComparingLong(Release::startsAtTick))
                        .map(Release::batches).orElse(batches), Optional.empty());
    }
    public ProductionWorkplace {
        Objects.requireNonNull(station); Objects.requireNonNull(recipe); Objects.requireNonNull(maintenanceTarget);
        materials = Map.copyOf(materials); fuels = Map.copyOf(fuels); releases = List.copyOf(releases);
        if (batches < 1 || operationBatches < 1 || maintenanceTarget.isPresent() && batches != 1)
            throw new IllegalArgumentException("invalid selected production operation");
    }
    public Key key() { return new Key(station, recipe, maintenanceTarget); }
    public static Optional<ProductionWorkplace> find(Collection<ProductionWorkplace> selected, SubjectId station,
            String recipe, Optional<SubjectId> target) {
        var key = new Key(station, recipe, target);
        return selected.stream().filter(value -> value.key().equals(key)).findFirst();
    }
    /** A release estimate never postpones an otherwise executable operation. */
    public long nextOperationBatches() { return Math.min(batches, operationBatches); }
    public ProductionWorkplace withoutDates(long limit) {
        return new ProductionWorkplace(station, recipe, batches, materials, fuels, List.of(), limit, maintenanceTarget);
    }
    public Map<String, Integer> restrictMaterials(Map<String, Integer> available, int count) {
        var result = new TreeMap<String, Integer>();
        materials.forEach((item, quantity) -> {
            long perBatch = unitsPerBatch(quantity);
            result.put(item, Math.toIntExact(Math.min(Math.multiplyExact(perBatch, count), available.getOrDefault(item, 0))));
        });
        return Map.copyOf(result);
    }
    public long availableBatches(Map<String, Integer> available, long maximum) {
        long result = Math.min(batches, maximum);
        for (var entry : materials.entrySet()) result = Math.min(result,
                available.getOrDefault(entry.getKey(), 0) / unitsPerBatch(entry.getValue()));
        return result;
    }
    private long unitsPerBatch(long quantity) {
        if (quantity < 1 || quantity % batches != 0) throw new IllegalArgumentException("nonintegral selected recipe materials");
        return quantity / batches;
    }
}
