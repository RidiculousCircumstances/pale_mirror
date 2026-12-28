package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;
import org.jgrapht.alg.flow.DinicMFImpl;
import org.jgrapht.graph.DefaultDirectedWeightedGraph;
import org.jgrapht.graph.DefaultWeightedEdge;
import org.pcollections.TreePMap;

/** Immutable hypothetical allocation over overlapping eligible resource pools.
 * Contested assignments use an exact integral matching: a small one over crews here, Dinic for bounded edges. */
public final class SharedCapacityAllocation {
    /** The same integral matching with a finite cap on each selected
     * resource-to-consumer edge. Used when only part of a programme remains. */
    public static long boundedDeficit(Map<String, Long> capacity, Map<String, Map<String, Long>> eligibility, Map<String, Long> demand) {
        boolean bounded = demand.entrySet().stream().anyMatch(consumer -> eligibility.getOrDefault(consumer.getKey(), Map.of()).entrySet().stream()
                .anyMatch(edge -> edge.getValue() < Math.min(consumer.getValue(), capacity.getOrDefault(edge.getKey(), 0L))));
        if (!bounded) {
            var edges = new HashMap<String, Set<String>>();
            eligibility.forEach((consumer, resources) -> edges.put(consumer, resources.keySet()));
            return deficit(capacity, edges, demand);
        }
        record Resource(String id) { }
        record Consumer(String id) { }
        var graph = new DefaultDirectedWeightedGraph<Object, DefaultWeightedEdge>(DefaultWeightedEdge.class);
        Object source = new Object(), sink = new Object(); graph.addVertex(source); graph.addVertex(sink);
        long total = 0;
        for (var entry : demand.entrySet()) {
            long wanted = entry.getValue();
            if (wanted < 0) throw new IllegalArgumentException("negative shared capacity demand");
            total = Math.addExact(total, wanted);
            if (wanted == 0) continue;
            var consumer = new Consumer(entry.getKey()); graph.addVertex(consumer);
            graph.setEdgeWeight(graph.addEdge(consumer, sink), wanted);
            for (var eligible : eligibility.getOrDefault(entry.getKey(), Map.of()).entrySet()) {
                long held = capacity.getOrDefault(eligible.getKey(), 0L), limit = eligible.getValue();
                if (held < 0 || limit < 0) throw new IllegalArgumentException("negative shared capacity edge");
                if (held == 0 || limit == 0) continue;
                var resource = new Resource(eligible.getKey());
                if (graph.addVertex(resource)) graph.setEdgeWeight(graph.addEdge(source, resource), Math.min(held, 1L << 53));
                graph.setEdgeWeight(graph.addEdge(resource, consumer), Math.min(held, Math.min(wanted, limit)));
            }
        }
        if (total > (1L << 53)) throw new ArithmeticException("pooled forecast exceeds exact integral flow range");
        return total == 0 ? 0 : total - Math.round(new DinicMFImpl<>(graph).getMaximumFlow(source, sink).getValue());
    }
    /** Uncovered shared units after maximum integral matching. This is a pure
     * capacity fact, not a reservation or a second resource ledger. */
    public static long deficit(Map<String, Long> capacity, Map<String, Set<String>> eligibility, Map<String, Long> demand) {
        var actual = new HashMap<>(capacity);
        eligibility.values().forEach(ids -> ids.forEach(id -> actual.putIfAbsent(id, 0L)));
        var allocation = new SharedCapacityAllocation(eligibility, actual);
        long missing = 0;
        for (var id : new TreeSet<>(demand.keySet())) {
            long wanted = demand.get(id), supplied = Math.min(wanted, allocation.available(id));
            if (wanted < 0) throw new IllegalArgumentException("negative shared capacity demand");
            allocation = allocation.allocate(id, supplied).orElseThrow();
            missing = Math.addExact(missing, wanted - supplied);
        }
        return missing;
    }
    private record Crew(int id, List<String> people) { }
    private final Map<String, Crew> jobs;
    private final List<Crew> crews;
    private final Map<String, Long> capacity;
    private final TreePMap<String, Long> free;
    private final TreePMap<Integer, Long> assigned;
    private final long remaining;

    SharedCapacityAllocation(Map<String, Set<String>> eligibility, Map<String, Long> capacity) {
        this.capacity = Map.copyOf(capacity);
        remaining = capacity.values().stream().reduce(0L, Math::addExact);
        var byPeople = new LinkedHashMap<Set<String>, Crew>();
        var byJob = new HashMap<String, Crew>();
        for (var entry : eligibility.entrySet()) {
            var people = entry.getValue();
            if (!capacity.keySet().containsAll(people)) throw new IllegalArgumentException("unknown capacity resource");
            var crew = byPeople.computeIfAbsent(people, key -> new Crew(byPeople.size(), key.stream().sorted().toList()));
            byJob.put(entry.getKey(), crew);
        }
        jobs = Map.copyOf(byJob);
        crews = List.copyOf(byPeople.values());
        free = TreePMap.from(capacity);
        assigned = TreePMap.empty();
    }
    private SharedCapacityAllocation(SharedCapacityAllocation from, Crew crew, long ticks, TreePMap<String, Long> free) {
        this.jobs = from.jobs; this.crews = from.crews; this.capacity = from.capacity;
        this.free = free; this.remaining = from.remaining - ticks;
        this.assigned = from.assigned.plus(crew.id(), Math.addExact(from.assigned.getOrDefault(crew.id(), 0L), ticks));
    }
    private long sum(Crew crew, Map<String, Long> values) {
        long total = 0;
        for (var worker : crew.people()) total = Math.addExact(total, values.getOrDefault(worker, 0L));
        return total;
    }
    private long upper(Crew crew) {
        return Math.min(remaining, sum(crew, capacity) - assigned.getOrDefault(crew.id(), 0L));
    }
    long available(String id) {
        var crew = jobs.get(id);
        long direct = sum(crew, free), upper = upper(crew);
        if (direct == upper) return direct;
        return maximum(crew, upper, null);
    }
    /** Empty means insufficient capacity across this and every preceding grant. */
    public Optional<SharedCapacityAllocation> allocate(String id, long ticks) {
        if (ticks == 0 || jobs.get(id).people().isEmpty()) return Optional.of(this);
        var crew = jobs.get(id);
        if (ticks > remaining || ticks > upper(crew)) return Optional.empty();
        long missing = ticks; var next = free;
        for (var worker : crew.people()) {
            long held = free.getOrDefault(worker, 0L), used = Math.min(held, missing);
            if (used > 0) next = next.plus(worker, held - used);
            missing -= used;
            if (missing == 0) return Optional.of(new SharedCapacityAllocation(this, crew, ticks, next));
        }
        var residual = new HashMap<String, Long>();
        return maximum(crew, ticks, residual) == ticks
                ? Optional.of(new SharedCapacityAllocation(this, crew, ticks, TreePMap.from(residual))) : Optional.empty();
    }
    // Only a contested allocation searches. Prior work is feasible, so every other crew is filled first and the target
    // last; moving a worker's time between crews never empties a filled one. The amount found is the unique maximum.
    private long maximum(Crew target, long extra, Map<String, Long> residual) {
        var index = new HashMap<String, Integer>(); var members = new int[crews.size()][];
        for (var crew : crews) {
            if (crew != target && assigned.getOrDefault(crew.id(), 0L) == 0) continue;
            var row = new int[crew.people().size()]; int at = 0;
            for (var worker : crew.people()) row[at++] = index.computeIfAbsent(worker, key -> index.size());
            members[crew.id()] = row;
        }
        var spare = new long[index.size()];
        index.forEach((worker, at) -> spare[at] = capacity.getOrDefault(worker, 0L));
        var given = new long[crews.size()][index.size()];
        for (var crew : crews) if (crew != target && members[crew.id()] != null)
            fill(crew.id(), assigned.get(crew.id()), members, spare, given);
        long booked = assigned.getOrDefault(target.id(), 0L);
        long added = fill(target.id(), Math.addExact(booked, extra), members, spare, given) - booked;
        if (residual != null && added == extra) {
            residual.putAll(capacity); index.forEach((worker, at) -> residual.put(worker, spare[at]));
        }
        return added;
    }
    /** Shortest chains of crews that pass one worker's time on to the crew in need. */
    private static long fill(int target, long wanted, int[][] members, long[] spare, long[][] given) {
        long filled = 0;
        var from = new int[members.length]; var through = new int[members.length]; var queue = new int[members.length];
        var seen = new boolean[spare.length];
        while (filled < wanted) {
            Arrays.fill(from, -2); Arrays.fill(seen, false); from[target] = -1; queue[0] = target;
            int free = -1, last = -1;
            search: for (int head = 0, tail = 1; head < tail; head++) for (int worker : members[queue[head]]) {
                if (seen[worker]) continue;
                seen[worker] = true;
                if (spare[worker] > 0) { free = worker; last = queue[head]; break search; }
                for (int other = 0; other < members.length; other++) if (from[other] == -2 && given[other][worker] > 0) {
                    from[other] = queue[head]; through[other] = worker; queue[tail++] = other;
                }
            }
            if (free < 0) return filled;
            long moved = Math.min(wanted - filled, spare[free]);
            for (int crew = last; crew != target; crew = from[crew]) moved = Math.min(moved, given[crew][through[crew]]);
            spare[free] -= moved; given[last][free] += moved;
            for (int crew = last; crew != target; crew = from[crew]) {
                given[crew][through[crew]] -= moved; given[from[crew]][through[crew]] += moved;
            }
            filled += moved;
        }
        return filled;
    }
}
