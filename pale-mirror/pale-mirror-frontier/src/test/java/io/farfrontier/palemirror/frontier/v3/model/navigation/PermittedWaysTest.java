package io.farfrontier.palemirror.frontier.v3.model.navigation;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import org.jgrapht.Graph;
import org.jgrapht.graph.*;
import org.jgrapht.traverse.ClosestFirstIterator;
import org.junit.jupiter.api.Test;

class PermittedWaysTest {
    /** Many equally long ways make the order of visits, and so the chosen corridor, depend on every tie. */
    @Test void visitsTheSamePlacesInTheSameOrderAsAMaskedGraph() {
        for (int seed = 0; seed < 40; seed++) {
            var random = new Random(seed);
            var near = new DefaultDirectedWeightedGraph<Integer, DefaultWeightedEdge>(DefaultWeightedEdge.class);
            var attached = new DefaultDirectedWeightedGraph<Integer, DefaultWeightedEdge>(DefaultWeightedEdge.class);
            for (int place = 0; place < 150; place++) near.addVertex(place);
            for (int place = 140; place < 160; place++) attached.addVertex(place);
            for (int way = 0; way < 700; way++) connect(near, random.nextInt(150), random.nextInt(150), 1 + random.nextInt(3));
            for (int way = 0; way < 60; way++) connect(attached, 140 + random.nextInt(20), 140 + random.nextInt(20), 1 + random.nextInt(3));
            Graph<Integer, DefaultWeightedEdge> ways = new AsGraphUnion<>(near, attached);
            var refused = new HashSet<Integer>(); var excluded = new HashSet<DefaultWeightedEdge>();
            if (seed % 4 > 0) for (int i = 0; i < 12; i++) refused.add(1 + random.nextInt(159));
            if (seed % 4 > 1) near.edgeSet().stream().filter(way -> random.nextInt(9) == 0).forEach(excluded::add);
            var masked = new ClosestFirstIterator<>(new MaskSubgraph<>(ways, refused::contains, excluded::contains), 0);
            masked.setCrossComponentTraversal(false);
            var permitted = new PermittedWays<>(ways, 0, refused, excluded);
            int visited = 0;
            while (masked.hasNext()) {
                var expected = masked.next();
                assertEquals(expected, permitted.next(), "seed " + seed + " visit " + visited++);
                assertSame(masked.getSpanningTreeEdge(expected), permitted.getSpanningTreeEdge(expected));
            }
            assertFalse(permitted.hasNext());
            assertTrue(visited > 20, "the case must search a real part of the graph");
        }
    }
    private static void connect(Graph<Integer, DefaultWeightedEdge> graph, int from, int to, int length) {
        if (from == to) return;
        var way = graph.addEdge(from, to);
        if (way != null) graph.setEdgeWeight(way, length);
    }
}
