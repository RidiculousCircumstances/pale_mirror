package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;
import java.util.function.Predicate;

/** What a station should be loaded with when somebody comes to it. The plan cuts the output by the date it is due,
 * so the first part can be a single loaf while forty more are already planned at the same oven. */
public final class StationLoad {
    private StationLoad() { }

    /** The first part that is due. */
    public static Optional<ProductionChainAllocation.Release> first(Collection<ProductionChainAllocation.Release> parts) {
        return parts.stream().min(Comparator.comparingLong(ProductionChainAllocation.Release::releasedAt)
                .thenComparingLong(ProductionChainAllocation.Release::startsAt));
    }

    /** The first part and the ones that follow it at the station, until it is full or has other work to do.
     * @param atStation every part planned at this station, whatever it makes
     * @param same the parts of the product in question
     * @param capacity how many batches the station takes at once */
    public static Optional<ProductionChainAllocation.Release> full(Collection<ProductionChainAllocation.Release> atStation,
            Predicate<ProductionChainAllocation.Release> same, long capacity) {
        var start = first(atStation.stream().filter(same).toList()).orElse(null);
        if (start == null || start.batches() >= capacity) return Optional.ofNullable(start);
        var later = atStation.stream().filter(part -> part != start && part.startsAt() >= start.startsAt())
                .sorted(Comparator.comparingLong(ProductionChainAllocation.Release::startsAt)
                        .thenComparingLong(ProductionChainAllocation.Release::releasedAt)
                        .thenComparing(ProductionChainAllocation.Release::process)).toList();
        long batches = start.batches(), ends = start.releasedAt();
        var inputs = new TreeMap<>(start.inputs()); var fuels = new TreeMap<>(start.fuels());
        for (var part : later) {
            if (batches == capacity || !same.test(part)) break;
            long taken = Math.min(part.batches(), capacity - batches);
            part.inputs().forEach((item, count) -> inputs.merge(item, share(count, taken, part.batches()), Math::addExact));
            part.fuels().forEach((item, count) -> fuels.merge(item, share(count, taken, part.batches()), Math::addExact));
            batches += taken; ends = Math.max(ends, part.releasedAt());
        }
        return Optional.of(new ProductionChainAllocation.Release(start.process(), batches, start.startsAt(), ends, inputs, fuels));
    }

    private static long share(long count, long taken, long of) { return Math.ceilDiv(Math.multiplyExact(count, taken), of); }
}
