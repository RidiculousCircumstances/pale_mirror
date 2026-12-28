package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;
import org.jgrapht.alg.flow.DinicMFImpl;
import org.jgrapht.graph.DefaultDirectedWeightedGraph;
import org.jgrapht.graph.DefaultWeightedEdge;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SharedCapacityAllocationTest {
    /** Every answer of a long random booking sequence equals an independent library flow over the same bookings. */
    @Test void contestedCapacityEqualsAnIndependentMaximumFlow() {
        var random = new Random(20261228); int contested = 0, refused = 0;
        for (int round = 0; round < 300; round++) {
            var capacity = new HashMap<String, Long>();
            for (int i = 0, n = 1 + random.nextInt(12); i < n; i++) capacity.put("worker-" + i, (long) random.nextInt(random.nextBoolean() ? 4 : 12000));
            var eligible = new TreeMap<String, Set<String>>();
            for (int i = 0, n = 1 + random.nextInt(8); i < n; i++) {
                var people = new TreeSet<String>(); double share = random.nextDouble();
                for (var worker : capacity.keySet()) if (random.nextDouble() < share) people.add(worker);
                eligible.put("job-" + i, people);
            }
            var allocation = new SharedCapacityAllocation(eligible, capacity); var booked = new TreeMap<String, Long>();
            for (int step = 0; step < 14; step++) {
                var job = "job-" + random.nextInt(eligible.size());
                long most = flow(capacity, eligible, booked, job, 1L << 40) - booked.values().stream().mapToLong(Long::longValue).sum();
                assertEquals(most, allocation.available(job), () -> capacity + " " + eligible + " " + booked + " " + job);
                if (!eligible.get(job).isEmpty()) {
                    assertTrue(allocation.allocate(job, most + 1).isEmpty()); refused++;
                }
                if (most == 0) continue;
                contested++;
                long ticks = 1 + (long) (random.nextDouble() * most); ticks = Math.min(ticks, most);
                allocation = allocation.allocate(job, ticks).orElseThrow(); booked.merge(job, ticks, Long::sum);
            }
        }
        assertTrue(contested > 500 && refused > 500, contested + "/" + refused);
    }
    private static long flow(Map<String, Long> capacity, Map<String, Set<String>> eligible, Map<String, Long> booked, String target, long extra) {
        var graph = new DefaultDirectedWeightedGraph<String, DefaultWeightedEdge>(DefaultWeightedEdge.class);
        graph.addVertex("source"); graph.addVertex("sink");
        capacity.forEach((worker, ticks) -> { graph.addVertex(worker); graph.setEdgeWeight(graph.addEdge("source", worker), ticks); });
        eligible.forEach((job, people) -> {
            long wanted = booked.getOrDefault(job, 0L) + (job.equals(target) ? extra : 0);
            graph.addVertex(job); graph.setEdgeWeight(graph.addEdge(job, "sink"), wanted);
            for (var worker : people) graph.setEdgeWeight(graph.addEdge(worker, job), capacity.get(worker));
        });
        return Math.round(new DinicMFImpl<>(graph).getMaximumFlow("source", "sink").getValue());
    }
}
