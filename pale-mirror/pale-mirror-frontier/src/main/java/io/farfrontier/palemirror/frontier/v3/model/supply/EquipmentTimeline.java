package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;

/** Time counterpart of the finite wear allocation. A quote is private to the
 * scheduler. A source owns eligibility and rates, a workshop owns service and
 * custody. Undated returns cannot release an old tool for further work. */
public final class EquipmentTimeline {
    public record Item(String id, String location, int speedPermille, long availableAt) {
        public Item {
            if (id.isBlank() || location.isBlank() || speedPermille < 1 || availableAt < 0)
                throw new IllegalArgumentException("invalid productive equipment");
        }
    }
    /** A quotation for one additional tool, or the incremental usable wear
     * of one serviced item. A quotation by itself grants no capacity. */
    public record Recovery(String product, long wear, int speedPermille, long delivery) {
        public Recovery {
            if (product.isBlank() || wear <= 0 || speedPermille <= 0 || delivery < 0)
                throw new IllegalArgumentException("invalid equipment recovery");
        }
    }
    /** Earliest original harvest touching a partition. A zero overlap means all cells were idle. */
    public record Partition(String original, int firstOverlap, List<RenewableWorkForecast.Source> sources, long horizon) {
        public Partition {
            sources = List.copyOf(sources);
            if (original.isBlank() || firstOverlap < 0 || sources.isEmpty() || sources.size() > 4096 || horizon <= 0)
                throw new IllegalArgumentException("invalid renewable partition");
        }
    }
    /** An extra worker with its own disjoint work. Each speed quotes a different
     * calendar for the same position. All rates spend the same first-use limit. */
    public record Expansion(String position, int speedPermille, SupplyPlanner.Process process, Optional<Partition> partition) {
        public Expansion(String position, int speedPermille, SupplyPlanner.Process process) {
            this(position, speedPermille, process, Optional.empty());
        }
        SupplyPlanner.Process fence(SupplyPlanner.Process original) {
            int overlap = partition.orElseThrow().firstOverlap();
            var curve = new ArrayList<FiniteProductionCapacity.Limit>();
            if (overlap > 1) curve.add(new FiniteProductionCapacity.Limit(overlap - 1, 0));
            curve.add(new FiniteProductionCapacity.Limit(original.maximumBatches(), 1));
            var fence = new FiniteProductionCapacity(Map.of(position + "/exclusive", 1L), curve);
            return new SupplyPlanner.Process(original.id(), original.product(), original.outputPerBatch(), original.inputs(),
                    original.burnTicksPerBatch(), original.fuels(), original.availableFuelTicks(), original.firstOutputDelayTicks(),
                    original.operationTicks(), original.maximumBatches(), original.labourTicksPerOperation(), original.labourCapacity(),
                    original.recipesPerOperation(), original.releases(), Optional.of(original.finite().orElseThrow().and(fence)),
                    original.labourLimits(), original.labourScopes());
        }
        public Expansion {
            if (position.isBlank() || speedPermille < 1 || process.labourCapacity().size() != 1
                    || process.releases().isEmpty() || process.finite().isEmpty()
                    || process.finite().get().equipment().isPresent()
                    || process.finite().get().requirements().size() != 1
                    || !process.finite().get().available().equals(Map.of(position, 0L)))
                throw new IllegalArgumentException("invalid additional production position");
        }
        SupplyPlanner.Process bind(List<Recovery> options) {
            var p = process;
            var exclusive = new FiniteProductionCapacity(Map.of(position + "/exclusive", 1L),
                    List.of(new FiniteProductionCapacity.Limit(p.maximumBatches(), 1)));
            var finite = p.finite().orElseThrow().and(exclusive)
                    .timed(new Use(List.of(), false, OptionalLong.empty(), options, partition));
            return new SupplyPlanner.Process(p.id(), p.product(), p.outputPerBatch(), p.inputs(),
                    p.burnTicksPerBatch(), p.fuels(), p.availableFuelTicks(), p.firstOutputDelayTicks(),
                    p.operationTicks(), p.maximumBatches(), p.labourTicksPerOperation(), p.labourCapacity(),
                    p.recipesPerOperation(), p.releases(), Optional.of(finite), p.labourLimits(), p.labourScopes());
        }
    }

    /** Terms of a captured service quote, apart from the exact separately
     * reserved target identity. Only matching terms can share a search probe. */
    public record ServiceTerms(String recipe, String itemKind, String owner, String location, int damage, int maximumDamage) {
        public ServiceTerms {
            if (recipe.isBlank() || itemKind.isBlank() || owner.isBlank() || location.isBlank()
                    || damage < 0 || maximumDamage < damage) throw new IllegalArgumentException("invalid service terms");
        }
    }
    public record Use(List<Item> items, boolean service, OptionalLong returnTravel, List<Recovery> options,
            Optional<Partition> partition, Optional<ServiceTerms> serviceTerms) {
        public Use(List<Item> items, boolean service, OptionalLong returnTravel, List<Recovery> options, Optional<Partition> partition) {
            this(items, service, returnTravel, options, partition, Optional.empty());
        }
        public Use(List<Item> items, boolean service, OptionalLong returnTravel, List<Recovery> options) {
            this(items, service, returnTravel, options, Optional.empty());
        }
        public Use(List<Item> items, boolean service, OptionalLong returnTravel) {
            this(items, service, returnTravel, List.of());
        }
        /** No owned item. Execution must wait for the supplying event and a fresh quote. */
        public boolean requiresDelivery() { return items.isEmpty(); }
        public Use {
            items = List.copyOf(items);
            if (partition == null) partition = Optional.empty();
            serviceTerms = serviceTerms == null ? Optional.empty() : serviceTerms;
            if (serviceTerms.isPresent() && !service) throw new IllegalArgumentException("non-service equipment has repair terms");
            options = options == null ? List.of() : List.copyOf(options);
            if (options.size() > 256 || service && !options.isEmpty())
                throw new IllegalArgumentException("invalid equipment alternatives");
            if ((items.isEmpty() && (options.isEmpty() || service || returnTravel.isPresent())) || items.size() > 256 || service && items.size() != 1
                    || items.stream().map(Item::id).distinct().count() != items.size()
                    || returnTravel.orElse(0) < 0)
                throw new IllegalArgumentException("invalid equipment assignment");
        }
        public static Use repair(String id) {
            return new Use(List.of(new Item(id, "maintenance", 1000, 0)), true, OptionalLong.empty());
        }
        public static Use repair(String id, ServiceTerms terms) {
            return new Use(List.of(new Item(id, terms.location(), 1000, 0)), true, OptionalLong.empty(),
                    List.of(), Optional.empty(), Optional.of(terms));
        }
    }

    private final Map<String, Long> free;
    EquipmentTimeline() { free = new HashMap<>(); }
    EquipmentTimeline(EquipmentTimeline source) { free = new HashMap<>(source.free); }
    long earliest(Use use, long start) {
        for (var item : use.items())
            start = Math.max(start, Math.max(item.availableAt(), free.getOrDefault(item.id(), 0L)));
        return start;
    }

    // The owner quote is a joint wave. Its flow allocation can reassign wear
    // within the eligible crew, so reserve that crew together through delivery.
    boolean occupy(Use use, long start, long end) {
        if (end < start || start == Long.MAX_VALUE || earliest(use, start) != start) return false;
        long next = use.service() && use.returnTravel().isEmpty() ? Long.MAX_VALUE
                : Math.addExact(end, use.returnTravel().orElse(0));
        for (var item : use.items()) free.put(item.id(), next);
        return true;
    }
}
