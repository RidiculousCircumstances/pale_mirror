package io.farfrontier.palemirror.frontier.v3.model.navigation.travel;

import java.util.*;
import java.util.function.*;
import org.jgrapht.alg.shortestpath.AStarShortestPath;
import org.jgrapht.graph.*;

/** Bounded generator-only refinement of one coarse transition. A failed straight
 * ray is not absence of a curved corridor. These points never grant native contact. */
public final class GeographicPassageDetour {
    private static final int STEP = 16, HALO = 32, MAX_VERTICES = 1024;
    private record Position(double x, double z) { }
    private final TravelCorridor.Point from, to;
    private final double width;
    private final SimpleWeightedGraph<Integer, DefaultWeightedEdge> graph = new SimpleWeightedGraph<>(DefaultWeightedEdge.class);
    private final List<Position> points = new ArrayList<>();
    private final Map<Long, Integer> lattice = new HashMap<>();
    private final Map<Integer, TravelCorridor.Point> elevated = new HashMap<>();
    private final Set<Integer> dryVertices = new HashSet<>();
    private final Set<DefaultWeightedEdge> validated = new HashSet<>();
    private final List<TravelCorridor.Point> accepted = new ArrayList<>();
    private final int minX, minZ, columns, rows;
    private final int step;
    private int vertex, edgeVertex, direction, connectorVertex, connectorEnd, probe, segment, height;
    private List<Integer> candidate;
    private GeographicSurfacePassage checking;
    private DefaultWeightedEdge checkedEdge;
    private Optional<TravelCorridor> result;
    private String outcome = "PENDING";
    public record ConnectorFailure(TravelCorridor.Point from, TravelCorridor.Point to, GeographicSurfacePassage.Column column) { }
    private final List<ConnectorFailure> connectorFailures = new ArrayList<>();
    private int rejectedCentres, rejectedEdges;
    public List<ConnectorFailure> connectorFailures() { return List.copyOf(connectorFailures); }
    /** Coarse graph diagnostics only; no physical connectivity conclusion. */
    public Map<String,Object> diagnostic() {
        return Map.of("outcome", outcome, "step", step, "vertices", graph.vertexSet().size(),
                "edges", graph.edgeSet().size(), "sourceDegree", graph.degreeOf(0), "targetDegree", graph.degreeOf(1),
                "rejectedCentres", rejectedCentres, "rejectedEdges", rejectedEdges, "from", from, "to", to);
    }

    public GeographicPassageDetour(TravelCorridor.Point from, TravelCorridor.Point to, double width) {
        this(from, to, width, HALO);
    }
    public static GeographicPassageDetour forFundedCrossing(TravelCorridor.Point from, TravelCorridor.Point to, double width) {
        return new GeographicPassageDetour(from, to, width, 2 * HALO);
    }
    private GeographicPassageDetour(TravelCorridor.Point from, TravelCorridor.Point to, double width, int halo) {
        this(from, to, width, halo, STEP);
    }
    /** Advisory regional search order only. Keep the existing finite graph
     * allowance while covering a wider river detour at lower resolution. */
    public static GeographicPassageDetour forNavigationHint(TravelCorridor.Point from, TravelCorridor.Point to) {
        Objects.requireNonNull(from); Objects.requireNonNull(to);
        if (!Double.isFinite(from.x()) || !Double.isFinite(from.z())
                || !Double.isFinite(to.x()) || !Double.isFinite(to.z())
                || Math.abs(from.x()) > Integer.MAX_VALUE-385L || Math.abs(from.z()) > Integer.MAX_VALUE-385L
                || Math.abs(to.x()) > Integer.MAX_VALUE-385L || Math.abs(to.z()) > Integer.MAX_VALUE-385L
                || Math.hypot(from.x()-to.x(), from.z()-to.z()) > 2048)
            throw new IllegalArgumentException("hint is outside one bounded coarse transition");
        int step = 32, halo = 384;
        while ((Math.ceil((Math.abs(from.x()-to.x())+2*halo)/step)+2)
                * (Math.ceil((Math.abs(from.z()-to.z())+2*halo)/step)+2) + 2 > MAX_VERTICES) step *= 2;
        return new GeographicPassageDetour(from, to, 1, halo, step);
    }
    private GeographicPassageDetour(TravelCorridor.Point from, TravelCorridor.Point to, double width, int halo, int step) {
        this.from = Objects.requireNonNull(from); this.to = Objects.requireNonNull(to); this.width = width;
        this.step = step;
        if (Math.hypot(from.x() - to.x(), from.z() - to.z()) > 2048 || width <= 0 || width > 8)
            throw new IllegalArgumentException("detour is outside one bounded coarse transition");
        minX = Math.floorDiv((int)Math.floor(Math.min(from.x(), to.x())) - halo, step);
        minZ = Math.floorDiv((int)Math.floor(Math.min(from.z(), to.z())) - halo, step);
        columns = Math.floorDiv((int)Math.floor(Math.max(from.x(), to.x())) + halo, step) - minX + 1;
        rows = Math.floorDiv((int)Math.floor(Math.max(from.z(), to.z())) + halo, step) - minZ + 1;
        if ((long)columns * rows + 2 > MAX_VERTICES) { result = Optional.empty(); outcome = "GRID_LIMIT"; }
        add(new Position(from.x(), from.z())); add(new Position(to.x(), to.z()));
        elevated.put(0, from); elevated.put(1, to);
    }
    private void add(Position point) { graph.addVertex(points.size()); points.add(point); }
    private static long key(int x, int z) { return (long)x << 32 | (z & 0xffffffffL); }
    private TravelCorridor.Point flat(int id) { var p = points.get(id); return new TravelCorridor.Point(p.x(), 0, p.z()); }
    private void link(int a, int b) {
        if (a == b || graph.containsEdge(a,b)) return;
        double distance = flat(a).distance(flat(b));
        if (distance < 1e-7) return;
        graph.setEdgeWeight(graph.addEdge(a,b), distance);
    }
    /** Null outer value means a CPU/column yield; present empty is bounded
     * exhaustion, never a global physical impossibility. */
    public Optional<Optional<TravelCorridor>> advance(Predicate<GeographicSurfacePassage.Column> dry,
            ToIntFunction<GeographicSurfacePassage.Column> firstAir, BooleanSupplier allowance) {
        while (result == null) {
            if (vertex < columns * rows) {
                if (!allowance.getAsBoolean()) return Optional.empty();
                int x = minX + vertex % columns, z = minZ + vertex / columns; vertex++;
                var p = new Position(x * step + .5, z * step + .5);
                if (p.equals(points.get(0))) lattice.put(key(x,z),0);
                else if (p.equals(points.get(1))) lattice.put(key(x,z),1);
                else { lattice.put(key(x,z),points.size()); add(p); }
                continue;
            }
            if (edgeVertex < columns * rows) {
                if (!allowance.getAsBoolean()) return Optional.empty();
                int x = minX + edgeVertex % columns, z = minZ + edgeVertex / columns;
                int dx = switch(direction) { case 0, 1 -> 1; case 3 -> -1; default -> 0; };
                int dz = direction == 0 ? 0 : 1;
                var next = lattice.get(key(x+dx,z+dz));
                if (next != null) link(lattice.get(key(x,z)),next);
                if (++direction == 4) { direction = 0; edgeVertex++; }
                continue;
            }
            if (connectorEnd < 2) {
                if (!allowance.getAsBoolean()) return Optional.empty();
                if (connectorVertex < points.size()) {
                    int index = connectorVertex++;
                    if (index != connectorEnd && flat(index).distance(flat(connectorEnd)) <= step * Math.sqrt(2) + 1e-7)
                        link(connectorEnd,index);
                } else { connectorEnd++; connectorVertex = 0; }
                continue;
            }
            if (candidate == null) {
                if (!allowance.getAsBoolean()) return Optional.empty();
                var path = new AStarShortestPath<>(graph, (Integer a, Integer b) -> flat(a).distance(flat(b))).getPath(0,1);
                if (path == null) { result = Optional.empty(); outcome = "GRAPH_EXHAUSTED"; continue; }
                candidate = path.getVertexList(); probe = segment = height = 0; accepted.clear();
            }
            // Every incident footprint contains its vertex's centre column. One wet
            // centre therefore rejects all of those edges before we survey a strip.
            if (probe < candidate.size()) {
                if (!allowance.getAsBoolean()) return Optional.empty();
                // Check the far endpoint first. A wet destination defeats every detour.
                int id = candidate.get(candidate.size() - 1 - probe++);
                if (dryVertices.contains(id)) continue;
                var point = points.get(id);
                if (dry.test(new GeographicSurfacePassage.Column((int) Math.floor(point.x()), (int) Math.floor(point.z())))) {
                    dryVertices.add(id);
                } else if (id == 0 || id == 1) {
                    result = Optional.empty(); outcome = id == 0 ? "SOURCE_COLUMN_REFUSED" : "TARGET_COLUMN_REFUSED";
                } else {
                    rejectedCentres++; graph.removeVertex(id);
                    candidate = null;
                }
                continue;
            }
            if (segment < candidate.size() - 1) {
                int a = candidate.get(segment), b = candidate.get(segment+1);
                if (checking == null && validated.contains(graph.getEdge(a,b))) { segment++; continue; }
                if (checking == null) { checkedEdge = graph.getEdge(a,b); checking = new GeographicSurfacePassage(flat(a),flat(b),width); }
                var answer = checking.advance(dry, allowance);
                if (answer.isEmpty()) return Optional.empty();
                if (!answer.orElseThrow()) {
                    rejectedEdges++;
                    if ((a < 2 || b < 2) && connectorFailures.size() < 32)
                        checking.refusedColumn().ifPresent(at -> connectorFailures.add(new ConnectorFailure(flat(a),flat(b),at)));
                    graph.removeEdge(checkedEdge); candidate = null;
                }
                else { validated.add(checkedEdge); segment++; }
                checking = null;
                continue;
            }
            if (height < candidate.size()) {
                if (!allowance.getAsBoolean()) return Optional.empty();
                int id = candidate.get(height++);
                var point = elevated.get(id);
                if (point == null) {
                    var p = points.get(id);
                    point = new TravelCorridor.Point(p.x(), firstAir.applyAsInt(new GeographicSurfacePassage.Column((int)Math.floor(p.x()),(int)Math.floor(p.z()))),p.z());
                    elevated.put(id,point);
                }
                accepted.add(point); continue;
            }
            if (!allowance.getAsBoolean()) return Optional.empty();
            var costs = new ArrayList<Double>();
            for (int i = 1; i < accepted.size(); i++) {
                var a = accepted.get(i-1); var b = accepted.get(i); double rise = b.y()-a.y();
                costs.add(a.distance(b) + Math.max(0,rise)*2 + Math.max(0,-rise)*.5);
            }
            result = Optional.of(new TravelCorridor("generator-detour", accepted,costs)); outcome = "READY";
        }
        return Optional.ofNullable(result);
    }
}
