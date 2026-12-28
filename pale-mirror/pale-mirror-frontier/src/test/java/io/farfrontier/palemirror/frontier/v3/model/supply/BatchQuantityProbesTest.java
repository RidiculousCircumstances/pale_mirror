package io.farfrontier.palemirror.frontier.v3.model.supply;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import org.junit.jupiter.api.Test;

class BatchQuantityProbesTest {
    /** The plain statement of the rule: halve the widest unsampled gap, the lowest of equals first. */
    private static List<Long> plain(long maximum) {
        var points = new LinkedHashSet<Long>();
        for (long n = 1; n <= Math.min(4, maximum); n++) points.add(n);
        for (long n = 8; n <= Math.min(16, maximum); n *= 2) points.add(n);
        points.add(maximum);
        if (maximum > 1) points.add(maximum - 1);
        while (points.size() < 32) {
            long from = 0, left = 0, right = 0;
            for (long to : new TreeSet<>(points)) {
                if (to - from > right - left) { left = from; right = to; }
                from = to;
            }
            if (right - left <= 1) break;
            points.add(left + (right - left) / 2);
        }
        return List.copyOf(points);
    }
    @Test void samplesTheSameQuantitiesInTheSameOrder() {
        for (long maximum = 1; maximum <= 600; maximum++) assertEquals(plain(maximum), BatchQuantityProbes.ascending(maximum), "maximum " + maximum);
        for (long maximum : new long[] {4_096, 65_537, 1_000_003}) assertEquals(plain(maximum), BatchQuantityProbes.ascending(maximum));
        assertEquals(List.of(), BatchQuantityProbes.ascending(0));
    }
}
