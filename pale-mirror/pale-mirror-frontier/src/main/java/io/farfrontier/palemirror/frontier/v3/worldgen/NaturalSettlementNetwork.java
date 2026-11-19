package io.farfrontier.palemirror.frontier.v3.worldgen;

import io.farfrontier.palemirror.frontier.v3.model.SimulationCapacity;
import java.util.*;

/** Declared survey connections. These are neither constructed roads nor transport orders. */
public final class NaturalSettlementNetwork {
    public record Link(int from, int to) {
        public Link {
            if (from < 0 || to < 0 || from == to) throw new IllegalArgumentException("invalid settlement connection");
            if (from > to) { int swap = from; from = to; to = swap; }
        }
    }
    public static List<Link> validate(int count, List<Link> links) {
        if (count < 1 || count > SimulationCapacity.MAX_SETTLEMENTS || links.size() > count * 4)
            throw new IllegalArgumentException("unbounded natural settlement network");
        var unique = new HashSet<Link>();
        for (var link : links) {
            if (link.to() >= count || !unique.add(link)) throw new IllegalArgumentException("duplicate or absent settlement connection");
        }
        return unique.stream().sorted(Comparator.comparingInt(Link::from).thenComparingInt(Link::to)).toList();
    }
    private NaturalSettlementNetwork() { }
}
