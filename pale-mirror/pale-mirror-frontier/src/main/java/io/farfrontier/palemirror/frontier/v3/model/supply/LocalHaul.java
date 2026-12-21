package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;

/** Detached geometry and handling limits. Quantities here only partition the authoritative stock. */
public record LocalHaul(Point depot, Map<String, Point> stations, Map<String, List<Lot>> stores,
        Map<String, Courier> couriers, Map<String, Integer> loads) {
    public LocalHaul {
        Objects.requireNonNull(depot);
        stations = Map.copyOf(stations);
        var lots = new TreeMap<String, List<Lot>>();
        stores.forEach((item, sources) -> lots.put(item, List.copyOf(sources)));
        stores = Map.copyOf(lots);
        couriers = Collections.unmodifiableMap(new TreeMap<>(couriers));
        loads = Map.copyOf(loads);
        if (loads.values().stream().anyMatch(n -> n < 1)) throw new IllegalArgumentException("empty load");
    }
    public record Point(int x, int y, int z) {
        long distance(Point other) {
            return Math.abs((long)x - other.x) + Math.abs((long)y - other.y) + Math.abs((long)z - other.z);
        }
    }
    public record Lot(String account, Point point, long quantity) {
        public Lot {
            Objects.requireNonNull(point);
            if (account.isBlank() || quantity <= 0) throw new IllegalArgumentException("invalid haul lot");
        }
    }
    public record Courier(Point position, long freeAt, double blocksPerTick, long budget) {
        public Courier {
            Objects.requireNonNull(position);
            if (freeAt < 0 || !Double.isFinite(blocksPerTick) || blocksPerTick <= 0 || budget < 0)
                throw new IllegalArgumentException("invalid courier");
        }
        long travel(Point from, Point to) {
            return (long)Math.ceil(from.distance(to) / blocksPerTick);
        }
    }
}
