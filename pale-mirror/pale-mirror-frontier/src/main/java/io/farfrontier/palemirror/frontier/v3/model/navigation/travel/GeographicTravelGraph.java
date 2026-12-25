package io.farfrontier.palemirror.frontier.v3.model.navigation.travel;

import java.util.*;
import java.util.function.BooleanSupplier;
import org.jgrapht.Graph;
import org.jgrapht.event.*;
import org.jgrapht.graph.*;
import org.jgrapht.traverse.BreadthFirstIterator;
import org.jgrapht.traverse.ClosestFirstIterator;

/** Immutable coarse geography. Exact collision, access, body and cargo authority are outside this graph. */
public final class GeographicTravelGraph {
    public static final int MAX_VERTICES = 65_536, MAX_DEGREE = 8, MAX_ARCS = MAX_VERTICES * MAX_DEGREE, MAX_GOALS = 256;
    private static final int GOALS = -1;
    public record Vertex(int id, TravelCorridor.Point point) {
        public Vertex { Objects.requireNonNull(point); if (id < 0) throw new IllegalArgumentException("negative geography vertex"); }
    }
    public record Arc(int from, int to, double cost) {
        public Arc {
            if (from < 0 || to < 0 || from == to || !Double.isFinite(cost) || cost <= 0)
                throw new IllegalArgumentException("invalid directed geographic transition");
        }
    }
    public enum Status { READY, NO_FORECAST_ROUTE, MISSING_GEOGRAPHY }
    public record Result(Status status, Optional<TravelCorridor> corridor) {
        public Result {
            Objects.requireNonNull(status); Objects.requireNonNull(corridor);
            if ((status == Status.READY) != corridor.isPresent()) throw new IllegalArgumentException("geographic result lost its corridor");
        }
    }
    private final String geography;
    private final Graph<Integer, DefaultWeightedEdge> graph;
    private final Map<Integer, TravelCorridor.Point> points;
    private final Map<Integer, Integer> components;
    private final boolean complete;
    private GeographicTravelGraph(Builder source) {
        geography = source.geography; complete = source.complete;
        // The builder has relinquished these maps/graph and cannot advance after
        // publication. No O(world-size) defensive copy hides in a completion turn.
        graph = new AsUnmodifiableGraph<>(source.graph);
        points = Collections.unmodifiableMap(source.points); components = Collections.unmodifiableMap(source.components);
    }
    /** One private preparation cursor; each node/arc visit can yield on the existing compute lane. */
    public static final class Builder {
        private final String geography;
        private final boolean complete;
        private final List<Vertex> vertices;
        private final List<Arc> arcs;
        private final Graph<Integer, DefaultWeightedEdge> graph = new SimpleDirectedWeightedGraph<>(DefaultWeightedEdge.class);
        private final Map<Integer, TravelCorridor.Point> points = new HashMap<>();
        private final Map<Integer, Integer> components = new HashMap<>();
        private BreadthFirstIterator<Integer, DefaultWeightedEdge> connectivity;
        private int vertex, arc, component = -1;
        private GeographicTravelGraph result;
        public Builder(String geography, List<Vertex> vertices, List<Arc> arcs, boolean complete) {
            this.geography = Objects.requireNonNull(geography); this.complete = complete;
            if (geography.isBlank() || vertices.size() > MAX_VERTICES || arcs.size() > MAX_ARCS)
                throw new IllegalArgumentException("geographic image exceeds its declared bounds");
            this.vertices = List.copyOf(vertices); this.arcs = List.copyOf(arcs);
        }
        public int advance(int budget, BooleanSupplier mayContinue) {
            if (budget < 0) throw new IllegalArgumentException("negative geography work grant");
            int work = 0;
            while (result == null && work < budget && mayContinue.getAsBoolean()) {
                work++;
                if (vertex < vertices.size()) {
                    var value = vertices.get(vertex++);
                    if (points.put(value.id(), value.point()) != null) throw new IllegalArgumentException("duplicate geography vertex");
                    graph.addVertex(value.id());
                } else if (arc < arcs.size()) {
                    var value = arcs.get(arc++);
                    if (!points.containsKey(value.from()) || !points.containsKey(value.to()))
                        throw new IllegalArgumentException("geographic transition has an absent endpoint");
                    if (graph.outDegreeOf(value.from()) >= MAX_DEGREE || graph.inDegreeOf(value.to()) >= MAX_DEGREE)
                        throw new IllegalArgumentException("geographic transition exceeds the bounded neighbour count");
                    var edge = graph.addEdge(value.from(), value.to());
                    if (edge == null) throw new IllegalArgumentException("duplicate geographic transition");
                    graph.setEdgeWeight(edge, value.cost());
                } else {
                    if (connectivity == null) {
                        connectivity = new BreadthFirstIterator<>(new AsUndirectedGraph<>(graph));
                        connectivity.addTraversalListener(new TraversalListenerAdapter<>() {
                            @Override public void connectedComponentStarted(ConnectedComponentTraversalEvent event) { component++; }
                        });
                    }
                    // Weak labels are a cheap negative only; equal labels do
                    // not prove the directed return journey exists.
                    if (connectivity.hasNext()) components.put(connectivity.next(), component);
                    else result = new GeographicTravelGraph(this);
                }
            }
            return work;
        }
        public boolean finished() { return result != null; }
        public GeographicTravelGraph result() { return Objects.requireNonNull(result, "geography preparation is incomplete"); }
    }
    public static long arcKey(int a, int b) { return ((long)Math.min(a,b)<<32) | (Math.max(a,b)&0xffffffffL); }
    public String geography() { return geography; }
    public int vertices() { return points.size(); }
    public int arcs() { return graph.edgeSet().size(); }
    public Optional<TravelCorridor.Point> point(int vertex) { return Optional.ofNullable(points.get(vertex)); }
    /** Local bypass evidence for prioritising a forecast crossing. A two-hop
     * bypass is directional and disappears if either physical transition failed. */
    public boolean hasLocalBypass(int from, int to, Set<Long> excluded) {
        for (var edge : graph.outgoingEdgesOf(from)) {
            int via = graph.getEdgeTarget(edge);
            if (via != to && graph.containsEdge(via, to) && !excluded.contains(arcKey(from, via))
                    && !excluded.contains(arcKey(via, to))) return true;
        }
        return false;
    }
    /** Diagnostic weak coarse component only; neither directed nor physical reachability. */
    public boolean sameCoarseComponent(int from, int to) {
        var component = components.get(from);
        return component != null && component.equals(components.get(to));
    }
    /** Build once per normalized goal set; starts share a directed distance field
     * and predecessor tree. No live-world reads or separate actor/body state. */
    public GoalPreparation prepareGoals(Collection<Integer> requested) { return prepareGoals(requested, Set.of()); }
    /** Advisory detour view. Absence here is never proof that the unmasked sector is disconnected. */
    public GoalPreparation prepareGoals(Collection<Integer> requested, Set<io.farfrontier.palemirror.frontier.v3.model.WorldBounds> avoided) {
        return prepareGoals(requested, avoided, Set.of());
    }
    public GoalPreparation prepareGoals(Collection<Integer> requested, Set<io.farfrontier.palemirror.frontier.v3.model.WorldBounds> avoided, Set<Long> excluded) {
        return new GoalPreparation(requested, Set.copyOf(avoided), Set.copyOf(excluded));
    }
    public final class GoalPreparation {
        private final Graph<Integer, DefaultWeightedEdge> reverse;
        private final ClosestFirstIterator<Integer, DefaultWeightedEdge> search;
        private final Map<Integer, Integer> onward = new HashMap<>();
        private final Set<Integer> goalComponents = new HashSet<>();
        private final boolean missingGoals;
        private GoalField result;
        private GoalPreparation(Collection<Integer> requested, Set<io.farfrontier.palemirror.frontier.v3.model.WorldBounds> avoided, Set<Long> excluded) {
            var goals = new TreeSet<>(requested);
            if (goals.isEmpty() || goals.size() > MAX_GOALS) throw new IllegalArgumentException("invalid geographic goals");
            missingGoals = goals.stream().anyMatch(goal -> !points.containsKey(goal));
            goals.removeIf(goal -> !points.containsKey(goal));
            var overlay = new SimpleDirectedWeightedGraph<Integer, DefaultWeightedEdge>(DefaultWeightedEdge.class);
            overlay.addVertex(GOALS);
            for (int goal : goals) {
                overlay.addVertex(goal); overlay.setEdgeWeight(overlay.addEdge(GOALS, goal), 0);
                goalComponents.add(components.get(goal));
            }
            Graph<Integer, DefaultWeightedEdge> selected = avoided.isEmpty() && excluded.isEmpty() ? graph : new org.jgrapht.graph.MaskSubgraph<>(graph,
                    vertex -> false, edge -> excluded.contains(arcKey(graph.getEdgeSource(edge), graph.getEdgeTarget(edge))) || avoided.stream().anyMatch(area -> PassageRefinementArea.intersects(area,
                            points.get(graph.getEdgeSource(edge)), points.get(graph.getEdgeTarget(edge)))));
            reverse = new AsGraphUnion<>(new EdgeReversedGraph<>(selected), overlay);
            search = new ClosestFirstIterator<>(reverse, GOALS); search.setCrossComponentTraversal(false);
        }
        public int advance(int budget, BooleanSupplier mayContinue) {
            if (budget < 0) throw new IllegalArgumentException("negative geography work grant");
            int work = 0;
            while (result == null && work < budget && mayContinue.getAsBoolean()) {
                work++;
                if (!search.hasNext()) result = new GoalField(this);
                else {
                    int vertex = search.next();
                    if (vertex != GOALS) onward.put(vertex, reverse.getEdgeSource(search.getSpanningTreeEdge(vertex)));
                }
            }
            return work;
        }
        public boolean finished() { return result != null; }
        public GoalField result() { return Objects.requireNonNull(result, "goal field is incomplete"); }
    }
    public final class GoalField {
        private final Set<Integer> goalComponents;
        private final Map<Integer, Integer> onward;
        private final boolean missingGoals;
        private GoalField(GoalPreparation source) {
            goalComponents = Collections.unmodifiableSet(source.goalComponents);
            onward = Collections.unmodifiableMap(source.onward); missingGoals = source.missingGoals;
        }
        public Result from(int start) {
            if (!points.containsKey(start)) return new Result(Status.MISSING_GEOGRAPHY, Optional.empty());
            if (!goalComponents.contains(components.get(start)) || !onward.containsKey(start)) return unavailable();
            var route = new ArrayList<TravelCorridor.Point>(); var costs = new ArrayList<Double>();
            int vertex = start;
            while (vertex != GOALS) {
                route.add(points.get(vertex)); int next = onward.get(vertex);
                if (next != GOALS) costs.add(graph.getEdgeWeight(graph.getEdge(vertex, next)));
                vertex = next;
            }
            return new Result(Status.READY, Optional.of(new TravelCorridor(geography, route, costs)));
        }
        private Result unavailable() {
            return new Result(complete && !missingGoals ? Status.NO_FORECAST_ROUTE : Status.MISSING_GEOGRAPHY, Optional.empty());
        }
    }
}
