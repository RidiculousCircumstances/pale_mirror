package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import java.util.*;

/** Immutable layered chunk graph. Components contain mutually traversable edges only. */
final class PedestrianRegion {
    static final int SIDE = 16, CELLS = SIDE * SIDE;
    static final int BUILD_WORK = CELLS * 9; // Existing flat-world slice size, not a layered build estimate.
    private static final List<List<Integer>> FLAT_EDGES = flatEdges();
    private static List<List<Integer>> flatEdges() {
        var result = new ArrayList<List<Integer>>(CELLS);
        for (int z = 0; z < SIDE; z++) for (int x = 0; x < SIDE; x++) {
            var adjacent = new ArrayList<Integer>(); int at = z * SIDE + x;
            if (z > 0) adjacent.add(at - SIDE); if (x > 0) adjacent.add(at - 1);
            if (x + 1 < SIDE) adjacent.add(at + 1); if (z + 1 < SIDE) adjacent.add(at + SIDE);
            result.add(List.copyOf(adjacent));
        }
        return List.copyOf(result);
    }
    static List<Integer> flatOutgoing(int index) { return FLAT_EDGES.get(index); }
    record Tile(int x, int z) implements Comparable<Tile> {
        static Tile at(SurfaceAnchor surface) { return new Tile(Math.floorDiv(surface.x(), SIDE), Math.floorDiv(surface.z(), SIDE)); }
        @Override public int compareTo(Tile other) { int order = Integer.compare(x, other.x); return order != 0 ? order : Integer.compare(z, other.z); }
    }
    final Tile tile;
    sealed interface Topology permits Plane, Layered, PedestrianRegionTopology, PedestrianDepartureTopology {
        int size();
        SurfaceAnchor surface(int index);
        int index(SurfaceAnchor surface);
        int component(int index);
        int componentCount();
        /** Complete internal knowledge: outgoing E,S,W,N in bits0..3,
         * incoming in bits4..7. Zero means unproved, never blocked. */
        default int interiorKnowledge(int index) { return 0; }
        /** Next scan candidate, or -1. Compiled indices can skip nonmembers;
         * raw graphs leave each membership check charged to the caller's grant. */
        default int nextComponentCandidate(int previous, int component) {
            return previous + 1 < size() ? previous + 1 : -1;
        }
        List<Integer> outgoing(int index);
        default List<Integer> incoming(int index) { return null; }
        default List<Transition> transitions(int component) { return null; }
        default List<Transition> incomingTransitions(int component) { return null; }
        default int boundaryMask(int component) { return 15; }
        List<SurfaceAnchor> surfaces(int x, int z);
    }
    /** Constructed only from the provider's positive clear-plane certificate. */
    private record Plane(Tile tile, int y) implements Topology {
        public int size() { return CELLS; }
        public SurfaceAnchor surface(int index) {
            Objects.checkIndex(index, CELLS);
            return SurfaceAnchor.at(tile.x() * SIDE + index % SIDE, y, tile.z() * SIDE + index / SIDE);
        }
        public int index(SurfaceAnchor surface) {
            int x = surface.x() - tile.x() * SIDE, z = surface.z() - tile.z() * SIDE;
            return surface.y() == y && x >= 0 && x < SIDE && z >= 0 && z < SIDE ? z * SIDE + x : -1;
        }
        public int component(int index) { return 0; }
        public int componentCount() { return 1; }
        public int interiorKnowledge(int index) { return 255; }
        public List<Integer> outgoing(int index) { return flatOutgoing(index); }
        public List<Integer> incoming(int index) { return flatOutgoing(index); }
        public List<Transition> transitions(int component) { return List.of(); }
        public List<Transition> incomingTransitions(int component) { return List.of(); }
        public List<SurfaceAnchor> surfaces(int x, int z) { return List.of(surface(z * SIDE + x)); }
    }
    private static final class Layered implements Topology {
        private final List<SurfaceAnchor> surfaces;
        private final Map<SurfaceAnchor, Integer> indices;
        private final List<Integer>[] columns, edges;
        private final int[] components;
        private final int componentCount;
        private final byte[] interiorKnowledge;
        Layered(List<SurfaceAnchor> surfaces, List<Integer>[] columns, List<Integer>[] edges, int[] components, byte[] interiorKnowledge) {
            this.surfaces = List.copyOf(surfaces); this.columns = columns; this.edges = edges; this.components = components;
            var lookup = new HashMap<SurfaceAnchor, Integer>(); int maximum = -1;
            for (int i = 0; i < surfaces.size(); i++) { lookup.put(surfaces.get(i), i); maximum = Math.max(maximum, components[i]); }
            indices = Collections.unmodifiableMap(lookup); componentCount = maximum + 1;
            this.interiorKnowledge = interiorKnowledge;
        }
        public int size() { return surfaces.size(); }
        public SurfaceAnchor surface(int index) { return surfaces.get(index); }
        public int index(SurfaceAnchor surface) { return indices.getOrDefault(surface, -1); }
        public int component(int index) { return components[index]; }
        public int componentCount() { return componentCount; }
        public int interiorKnowledge(int index) { return Byte.toUnsignedInt(interiorKnowledge[index]); }
        public List<Integer> outgoing(int index) { return edges[index]; }
        public List<SurfaceAnchor> surfaces(int x, int z) { return columns[z * SIDE + x].stream().map(surfaces::get).toList(); }
    }
    private final Topology topology;
    private final boolean unknown;
    private final int[] penalties;
    private final boolean unitCosts;
    private volatile PedestrianRegionGraph goalGraph;
    PedestrianRegionGraph goalGraph() {
        var ready = goalGraph; if (ready != null) return ready;
        var prepared = new PedestrianRegionGraph(this);
        synchronized (this) { if (goalGraph == null) goalGraph = prepared; return goalGraph; }
    }

    PedestrianRegion(Tile tile, List<SurfaceAnchor> surfaces, List<Integer>[] columns,
                     List<Integer>[] edges, int[] components, int[] penalties, boolean unknown) {
        this(tile, surfaces, columns, edges, components, penalties, unknown, new byte[surfaces.size()]);
    }
    PedestrianRegion(Tile tile, List<SurfaceAnchor> surfaces, List<Integer>[] columns,
                     List<Integer>[] edges, int[] components, int[] penalties, boolean unknown, byte[] interiorKnowledge) {
        this(tile, new Layered(surfaces, columns, edges, components, interiorKnowledge), penalties, unknown);
    }
    private PedestrianRegion(Tile tile, Topology topology, int[] penalties, boolean unknown) {
        this.tile = tile; this.topology = topology; this.unknown = unknown; this.penalties = penalties.clone();
        this.unitCosts = Arrays.stream(penalties).allMatch(value -> value == 0);
    }
    static PedestrianRegion certifiedPlane(Tile tile, int y) {
        return new PedestrianRegion(tile, new Plane(tile, y), new int[0], false);
    }
    /** Incomplete raw catalogue, never a negative connectivity condition. */
    boolean unknown() { return unknown; }
    int size() { return topology.size(); }
    int componentAt(int index) { return topology.component(index); }
    int componentCount() { return topology.componentCount(); }
    int interiorKnowledge(int index) { return topology.interiorKnowledge(index); }
    boolean interiorKnown(int index, int direction, boolean reverse) {
        return (interiorKnowledge(index) & (1 << (direction + (reverse ? 4 : 0)))) != 0;
    }
    int nextComponentCandidate(int previous, int component) { return topology.nextComponentCandidate(previous, component); }
    boolean certifiedPlane() { return topology instanceof Plane; }
    boolean compiled() { return topology instanceof Plane || topology instanceof PedestrianRegionTopology || topology instanceof PedestrianDepartureTopology; }
    static PedestrianRegion departure(PedestrianRegion source, PedestrianDepartureTopology topology, int[] penalties,
            boolean unknownDeparture) {
        return new PedestrianRegion(source.tile, topology, penalties, source.unknown || unknownDeparture);
    }
    PedestrianRegion routingSummary(PedestrianRegionTopology summary) {
        return new PedestrianRegion(tile, summary, unitCosts ? new int[0] : penalties, unknown);
    }
    long routingSummaryBytes() {
        if (certifiedPlane()) return 128;
        if (topology instanceof PedestrianDepartureTopology departure)
            return departure.retainedBytes() + 4L * penalties.length + 512L;
        if (!(topology instanceof PedestrianRegionTopology summary)) throw new IllegalStateException("cell graph is not a routing summary");
        return summary.retainedBytes() + 4L * penalties.length + 512L;
    }
    SurfaceAnchor surface(int index) { return topology.surface(index); }
    int topologyIndex(SurfaceAnchor surface) { return topology.index(surface); }
    List<Integer> outgoing(int index) { return topology.outgoing(index); }
    List<Integer> incoming(int index) { return topology.incoming(index); }
    record Transition(int from, int to) { }
    int boundaryMask(int component) { return topology.boundaryMask(component); }
    /** Algorithms enumerate E,S,W,N; stored masks enumerate E,N,W,S. */
    static int boundaryBit(int direction) { return direction == 1 ? 8 : direction == 3 ? 2 : 1 << direction; }
    static int boundaryMask(Tile tile, SurfaceAnchor point) {
        int x = point.x() - tile.x() * SIDE, z = point.z() - tile.z() * SIDE;
        return (x == SIDE - 1 ? 1 : 0) | (z == 0 ? 2 : 0) | (x == 0 ? 4 : 0) | (z == SIDE - 1 ? 8 : 0);
    }
    List<Transition> transitions(int component) { return topology.transitions(component); }
    List<Transition> incomingTransitions(int component) { return topology.incomingTransitions(component); }
    int cost(int from, int to) { return 1 + (penalties.length == 0 ? 0 : penalties[to]); }
    boolean unitCosts() { return unitCosts; }
    int component(SurfaceAnchor surface) { int index = topology.index(surface); return index < 0 ? -1 : topology.component(index); }
    List<SurfaceAnchor> surfaces(int x, int z) { return topology.surfaces(x, z); }
    Refinement refine(SurfaceAnchor from, SurfaceAnchor to) { return new Refinement(from, to, null); }
    Refinement refine(SurfaceAnchor from, SurfaceAnchor to, PedestrianGoalFields.Entry field) { return new Refinement(from, to, field); }
    final class Refinement {
        private final int origin, target, component;
        private final int[] previous, distances;
        private record Candidate(int index, int distance) { }
        private final Queue<Candidate> queue;
        private final List<SurfaceAnchor> reverse = new ArrayList<>();
        private int current = -1, edge, rewind = -1, planeCursor;
        private List<SurfaceAnchor> result;
        private final PedestrianGoalFields.Cursor field;
        Refinement(SurfaceAnchor from, SurfaceAnchor to, PedestrianGoalFields.Entry field) {
            this.field = field == null ? null : field.cursor(from);
            queue = unitCosts ? new ArrayDeque<>() : new PriorityQueue<>(Comparator.comparingInt(Candidate::distance).thenComparingInt(Candidate::index));
            component = component(from);
            if (component < 0 || component(to) != component) throw new IllegalArgumentException("regional refinement lacks connected endpoints");
            origin = topology.index(from); target = topology.index(to); planeCursor = origin;
            if (topology instanceof Plane || field != null) { previous = new int[0]; distances = previous; }
            else {
                previous = new int[size()]; Arrays.fill(previous, -1); previous[origin] = origin;
                distances = new int[size()]; Arrays.fill(distances, Integer.MAX_VALUE); distances[origin] = 0;
                queue.add(new Candidate(origin, 0));
            }
        }
        int advance(int budget) { return advance(budget, () -> true); }
        int advance(int budget, java.util.function.BooleanSupplier mayContinue) {
            int work = 0;
            if (field != null) {
                work = field.advance(budget, mayContinue); result = field.result(); return work;
            }
            while (work < budget && result == null && mayContinue.getAsBoolean()) {
                work++;
                if (topology instanceof Plane) {
                    reverse.add(surface(planeCursor));
                    if (planeCursor == target) { result = List.copyOf(reverse); break; }
                    int dx = target % SIDE - planeCursor % SIDE;
                    planeCursor += dx != 0 ? Integer.signum(dx) : Integer.signum(target / SIDE - planeCursor / SIDE) * SIDE;
                    continue;
                }
                if (rewind >= 0) {
                    reverse.add(surface(rewind));
                    if (rewind == origin) { result = List.copyOf(reverse.reversed()); break; }
                    rewind = previous[rewind]; continue;
                }
                if (current < 0) {
                    if (queue.isEmpty()) throw new IllegalStateException("regional component lost its witnessed connection");
                    var next = queue.remove();
                    if (next.distance() != distances[next.index()]) continue;
                    current = next.index(); edge = 0;
                    if (current == target) { rewind = target; continue; }
                }
                if (edge == outgoing(current).size()) { current = -1; continue; }
                int next = outgoing(current).get(edge++);
                int distance = distances[current] + cost(current, next);
                if (distance < distances[next] && topology.component(next) == component) {
                    previous[next] = current; distances[next] = distance; queue.add(new Candidate(next, distance));
                }
            }
            return work;
        }
        List<SurfaceAnchor> result() { return result; }
    }
}
