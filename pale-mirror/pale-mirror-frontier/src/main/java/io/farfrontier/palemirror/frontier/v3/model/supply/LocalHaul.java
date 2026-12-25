package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;

/** Detached geometry and handling limits. Quantities here only partition the authoritative stock. */
public record LocalHaul(Point depot, Map<String, Point> stations, Map<String, List<Lot>> stores,
        Map<String, Courier> couriers, Map<String, Integer> loads, Map<String, Long> busyUntil, List<Inbound> inbound,
        Map<String, SourceOccupation> sourceOccupations) {
    public LocalHaul(Point depot, Map<String, Point> stations, Map<String, List<Lot>> stores,
            Map<String, Courier> couriers, Map<String, Integer> loads, Map<String, Long> busyUntil, List<Inbound> inbound) {
        this(depot, stations, stores, couriers, loads, busyUntil, inbound, Map.of());
    }
    /** The current owner retains its own paid work. Other duties must wait
     * for the captured handoff estimate, or for a subsequent observation. */
    public record SourceOccupation(String process, long availableAt, boolean estimatedHandoff) {
        public SourceOccupation {
            if (process.isBlank() || availableAt < 1) throw new IllegalArgumentException("invalid source occupation");
        }
    }
    public LocalHaul(Point depot, Map<String, Point> stations, Map<String, List<Lot>> stores,
            Map<String, Courier> couriers, Map<String, Integer> loads, Map<String, Long> busyUntil) {
        this(depot, stations, stores, couriers, loads, busyUntil, List.of());
    }
    public record Inbound(String account, String item, long quantity, String scope, boolean fuel, long ready) {
        public Inbound {
            if (account.isBlank() || item.isBlank() || scope.isBlank() || quantity < 1 || ready < 1)
                throw new IllegalArgumentException("invalid loaded station delivery");
        }
    }
    public LocalHaul withoutInbound() {
        return inbound.isEmpty() ? this : new LocalHaul(depot, stations, stores, couriers, loads, busyUntil, List.of(), sourceOccupations);
    }

    public LocalHaul(Point depot, Map<String, Point> stations, Map<String, List<Lot>> stores,
            Map<String, Courier> couriers, Map<String, Integer> loads) {
        this(depot, stations, stores, couriers, loads, Map.of());
    }
    public LocalHaul {
        Objects.requireNonNull(depot);
        if (inbound == null) inbound = List.of();
        inbound = List.copyOf(inbound);
        if (inbound.stream().map(Inbound::account).distinct().count() != inbound.size())
            throw new IllegalArgumentException("repeated loaded account");
        stations = Map.copyOf(stations);
        busyUntil = Map.copyOf(busyUntil);
        sourceOccupations = sourceOccupations == null ? Map.of() : Map.copyOf(sourceOccupations);
        if (busyUntil.values().stream().anyMatch(n -> n < 0)) throw new IllegalArgumentException("negative release");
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
    public static long walkTicks(long edges, double pace) {
        if (edges < 0 || !Double.isFinite(pace) || pace <= 0) throw new IllegalArgumentException("invalid delivery pace");
        return (long)Math.ceil(edges / pace);
    }
    public static long directTicks(long approach, long loaded, double pace) {
        return Math.addExact(2L, Math.addExact(walkTicks(approach, pace), walkTicks(loaded, pace)));
    }
    public static long gatheredTicks(long approach, long firstLeg, long lastLeg, long confirmedDistance, double pace) {
        long loaded = Math.max(walkTicks(confirmedDistance, pace), Math.addExact(walkTicks(firstLeg, pace), walkTicks(lastLeg, pace)));
        return Math.addExact(3L, Math.addExact(walkTicks(approach, pace), loaded));
    }

    public record Courier(Point position, long freeAt, double blocksPerTick, long budget) {
        public Courier {
            Objects.requireNonNull(position);
            if (freeAt < 0 || !Double.isFinite(blocksPerTick) || blocksPerTick <= 0 || budget < 0)
                throw new IllegalArgumentException("invalid courier");
        }
        long travel(Point from, Point to) {
            return walkTicks(from.distance(to), blocksPerTick);
        }
    }
}
