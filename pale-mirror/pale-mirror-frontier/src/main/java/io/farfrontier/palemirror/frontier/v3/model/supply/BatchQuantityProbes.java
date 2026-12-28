package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;

/** Finite samples of a non-monotone scheduling problem. A failed sample is never a bound. */
final class BatchQuantityProbes {
    private static final int MAX_PROBES = 32;

    static List<Long> ascending(long maximum) {
        if (maximum <= 0) return List.of();
        var points = new LinkedHashSet<Long>();
        // Obtain cheap useful prefixes before expensive full-horizon inquiries.
        for (long n = 1; n <= Math.min(4, maximum); n++) points.add(n);
        for (long n = 8; n <= Math.min(16, maximum); n *= 2) points.add(n);
        points.add(maximum);
        if (maximum > 1) points.add(maximum - 1);
        // Refine the largest unsampled interval, without assuming monotone feasibility.
        var sorted = new ArrayList<>(points);
        Collections.sort(sorted);
        while (points.size() < MAX_PROBES) {
            long from = 0, left = 0, right = 0;
            for (long to : sorted) {
                if (to - from > right - left) { left = from; right = to; }
                from = to;
            }
            if (right - left <= 1) break;
            long middle = left + (right - left) / 2;
            points.add(middle);
            sorted.add(sorted.indexOf(right), middle);
        }
        return List.copyOf(points);
    }

    // Root probes share the same sample bound as nested production. Keep two
    // places for the physical ceiling and its neighbour even for very large goals.
    static List<Long> roots(long maximum) {
        if (maximum <= 8) return ascending(maximum);
        var points = new LinkedHashSet<Long>();
        for (long n = 1; n <= 4; n++) points.add(n);
        for (long n = 8; n <= maximum && points.size() < MAX_PROBES - 2; n *= 2) {
            points.add(n);
            if (n + n / 2 <= maximum) points.add(n + n / 2);
        }
        points.addAll(ascending(maximum));
        return points.stream().limit(MAX_PROBES).toList();
    }

    static List<Long> fullFirst(long maximum, long group) {
        var points = new LinkedHashSet<Long>();
        if (maximum > 0) points.add(maximum);
        if (group > 0 && group < maximum) {
            points.add(group);
            points.add(maximum - maximum % group);
        }
        points.addAll(ascending(maximum));
        points.remove(0L);
        return List.copyOf(points);
    }
}
