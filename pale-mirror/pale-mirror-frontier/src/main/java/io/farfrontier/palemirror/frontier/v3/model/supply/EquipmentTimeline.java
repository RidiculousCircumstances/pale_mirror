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
    public record Use(List<Item> items, boolean service, OptionalLong returnTravel, List<Recovery> options) {
        public Use(List<Item> items, boolean service, OptionalLong returnTravel) {
            this(items, service, returnTravel, List.of());
        }
        public Use {
            items = List.copyOf(items);
            options = options == null ? List.of() : List.copyOf(options);
            if (options.size() > 256 || service && !options.isEmpty())
                throw new IllegalArgumentException("invalid equipment alternatives");
            if (items.isEmpty() || items.size() > 256 || service && items.size() != 1
                    || items.stream().map(Item::id).distinct().count() != items.size()
                    || returnTravel.orElse(0) < 0)
                throw new IllegalArgumentException("invalid equipment assignment");
        }
        public static Use repair(String id) {
            return new Use(List.of(new Item(id, "maintenance", 1000, 0)), true, OptionalLong.empty());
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
