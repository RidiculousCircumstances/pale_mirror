package io.farfrontier.palemirror.frontier.v3.model.navigation;

import java.util.*;
import org.jgrapht.Graph;
import org.jgrapht.traverse.ClosestFirstIterator;

/** Nearest places first over a directed graph, without refused places and excluded ways. Visits the same places in the
 * same order as a search of a masked subgraph, but asks about each way once instead of streaming a view of it. */
final class PermittedWays<V, E> extends ClosestFirstIterator<V, E> {
    private final Set<V> refused;
    private final Set<E> excluded;

    PermittedWays(Graph<V, E> ways, V start, Set<V> refused, Set<E> excluded) {
        super(ways, start);
        this.refused = refused; this.excluded = excluded;
        setCrossComponentTraversal(false);
    }
    @Override protected Set<E> selectOutgoingEdges(V place) {
        var all = graph.outgoingEdgesOf(place);
        if (refused.isEmpty() && excluded.isEmpty()) return all;
        var permitted = new LinkedHashSet<E>();
        // Finding the end of a way in a union of graphs costs more than the rest; most searches refuse only ways.
        for (var way : all) if (!excluded.contains(way) && (refused.isEmpty() || !refused.contains(graph.getEdgeTarget(way)))) permitted.add(way);
        return permitted;
    }
}
