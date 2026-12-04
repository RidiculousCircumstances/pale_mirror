package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Individual outward connector over shared profile/access connectivity.
 * Only the real first edges read pose geometry. The original origin can never
 * become an incoming path through which two incompatible contacts are joined. */
final class PedestrianDepartureTopology implements PedestrianRegion.Topology {
    private final PedestrianRegion base;
    private final SurfaceAnchor origin;
    private final int originIndex, size;
    private final boolean available;
    private final int[] firstEdges, components;
    private int[][] transitions, incomingTransitions;
    private int[] boundaryMasks;
    private PedestrianDepartureTopology(PedestrianRegion base, SurfaceAnchor origin, boolean available, int[] firstEdges) {
        this.base = base; this.origin = origin; this.available = available; this.firstEdges = firstEdges;
        int existing = base.topologyIndex(origin);
        originIndex = existing < 0 ? base.size() : existing;
        size = base.size() + (available && existing < 0 ? 1 : 0);
        components = new int[size]; Arrays.fill(components, -1);
    }
    public int size() { return size; }
    public SurfaceAnchor surface(int index) { return index == base.size() ? origin : base.surface(index); }
    public int index(SurfaceAnchor at) { return at.equals(origin) ? available ? originIndex : -1 : base.topologyIndex(at); }
    public int component(int index) { return components[index]; }
    public int componentCount() { return transitions.length; }
    public int boundaryMask(int component) { return boundaryMasks[component]; }
    private static List<Integer> without(List<Integer> source, int excluded, int extra) {
        int found = source.indexOf(excluded);
        int count = source.size() - (found >= 0 ? 1 : 0) + (extra >= 0 ? 1 : 0);
        if (count == 0) return List.of();
        return new AbstractList<>() {
            public int size() { return count; }
            public Integer get(int index) {
                Objects.checkIndex(index, count);
                int original = count - (extra >= 0 ? 1 : 0);
                if (index == original) return extra;
                return source.get(index + (found >= 0 && index >= found ? 1 : 0));
            }
        };
    }
    public List<Integer> outgoing(int index) {
        return index == originIndex ? available ? com.google.common.primitives.Ints.asList(firstEdges) : List.of()
                : without(base.outgoing(index), originIndex, -1);
    }
    public List<Integer> incoming(int index) {
        if (index == originIndex) return List.of();
        boolean first = false;
        for (int next : firstEdges) if (next == index) { first = true; break; }
        return without(base.incoming(index), originIndex, first ? originIndex : -1);
    }
    public List<SurfaceAnchor> surfaces(int x, int z) {
        var column = base.surfaces(x, z);
        if (origin.x() != base.tile.x() * PedestrianRegion.SIDE + x || origin.z() != base.tile.z() * PedestrianRegion.SIDE + z)
            return column;
        var filtered = new ArrayList<>(column); filtered.remove(origin);
        if (available) { filtered.add(origin); filtered.sort(Comparator.comparingInt(SurfaceAnchor::y)); }
        return List.copyOf(filtered);
    }
    public List<PedestrianRegion.Transition> transitions(int component) {
        return transitionView(transitions[component]);
    }
    public List<PedestrianRegion.Transition> incomingTransitions(int component) {
        return transitionView(incomingTransitions[component]);
    }
    private static List<PedestrianRegion.Transition> transitionView(int[] links) {
        if (links == null) return List.of();
        return new AbstractList<>() {
            public int size() { return links.length; }
            public PedestrianRegion.Transition get(int index) {
                int pair = links[Objects.checkIndex(index, size())];
                return new PedestrianRegion.Transition(pair >>> 16, pair & 0xffff);
            }
        };
    }
    long retainedBytes() {
        long bytes = base.routingSummaryBytes() + 4L * (firstEdges.length + components.length + boundaryMasks.length) + 16L * transitions.length + 256;
        for (var links : transitions) if (links != null) bytes += 16L + 4L * links.length;
        bytes += 16L * incomingTransitions.length;
        for (var links : incomingTransitions) if (links != null) bytes += 16L + 4L * links.length;
        return bytes;
    }

    static final class Build {
        private final PedestrianRegionCache cache;
        private final PedestrianRouteGeometry geometry;
        private final PedestrianRegion.Tile tile;
        private final SurfaceAnchor origin;
        private PedestrianRegion base, result;
        private PedestrianDepartureTopology topology;
        private final List<Integer> firstEdges = new ArrayList<>();
        private final Map<Integer, Integer> ids = new HashMap<>();
        private List<Integer>[] componentLinks, componentIncomingLinks;
        private int[] parents, penalties;
        private List<SurfaceAnchor> column;
        private boolean limited, available;
        private int phase, direction, level, cursor, edge, edges;
        Build(PedestrianRegionCache cache, PedestrianRouteGeometry geometry, PedestrianRegion.Tile tile) {
            this.cache = cache; this.geometry = geometry; this.tile = tile;
            origin = geometry.departureSupport().orElseThrow();
        }
        @SuppressWarnings("unchecked")
        int advance(int budget, BooleanSupplier mayContinue) {
            int work = 0;
            while (work < budget && result == null && !limited && mayContinue.getAsBoolean()) {
                if (base == null) {
                    var lookup = cache.topology(geometry.sharedGeometry(), tile, budget - work, mayContinue);
                    work += lookup.work(); limited = lookup.limited(); base = lookup.region();
                    if (base == null || limited || work >= budget) break;
                }
                work++;
                if (phase == 0) {
                    available = geometry.knowsSupport(origin) && geometry.clearanceKnown(origin)
                            && !geometry.supportExcluded(origin) && !geometry.blocked(origin);
                    phase = 1;
                } else if (phase == 1) {
                    if (!available || direction == 4) {
                        topology = new PedestrianDepartureTopology(base, origin, available, com.google.common.primitives.Ints.toArray(firstEdges));
                        if (topology.size() > PedestrianRegionBuild.MAX_SURFACES) { limited = true; continue; }
                        parents = new int[topology.size()]; penalties = new int[topology.size()]; phase = 2; continue;
                    }
                    if (column == null) {
                        int x = origin.x() + (direction == 0 ? 1 : direction == 2 ? -1 : 0);
                        int z = origin.z() + (direction == 1 ? 1 : direction == 3 ? -1 : 0);
                        if (Math.floorDiv(x, PedestrianRegion.SIDE) != tile.x() || Math.floorDiv(z, PedestrianRegion.SIDE) != tile.z()) {
                            direction++; continue;
                        }
                        column = base.surfaces(Math.floorMod(x, PedestrianRegion.SIDE), Math.floorMod(z, PedestrianRegion.SIDE)); level = 0;
                    } else if (level == column.size()) { column = null; direction++; }
                    else {
                        var next = column.get(level++);
                        if (geometry.canTraverse(origin, next)) firstEdges.add(base.topologyIndex(next));
                    }
                } else if (phase == 2) {
                    if (cursor == parents.length) { cursor = 0; phase = 3; continue; }
                    parents[cursor] = cursor;
                    penalties[cursor] = cursor == base.size() ? geometry.traversalPenalty(origin) : base.cost(cursor, cursor) - 1;
                    cursor++;
                } else if (phase == 3) {
                    if (cursor == parents.length) { cursor = edge = 0; phase = 4; continue; }
                    var outgoing = topology.outgoing(cursor);
                    if (edge == outgoing.size()) { cursor++; edge = 0; continue; }
                    int next = outgoing.get(edge++);
                    if (++edges > PedestrianRegionBuild.MAX_EDGES) { limited = true; continue; }
                    if (topology.outgoing(next).contains(cursor)) parents[root(next)] = root(cursor);
                } else if (phase == 4) {
                    if (cursor == parents.length) {
                        topology.transitions = new int[ids.size()][]; topology.incomingTransitions = new int[ids.size()][];
                        topology.boundaryMasks = new int[ids.size()];
                        componentLinks = (List<Integer>[]) new List<?>[ids.size()];
                        componentIncomingLinks = (List<Integer>[]) new List<?>[ids.size()]; cursor = edge = 0; phase = 5; continue;
                    }
                    if (available || cursor != topology.originIndex)
                        topology.components[cursor] = ids.computeIfAbsent(root(cursor), ignored -> ids.size());
                    cursor++;
                } else if (phase == 5) {
                    if (cursor == parents.length) { cursor = edge = 0; phase = 6; continue; }
                    if (edge == 0 && topology.components[cursor] >= 0)
                        topology.boundaryMasks[topology.components[cursor]] |= PedestrianRegion.boundaryMask(base.tile, topology.surface(cursor));
                    var outgoing = topology.outgoing(cursor);
                    if (edge == outgoing.size()) { cursor++; edge = 0; continue; }
                    int next = outgoing.get(edge++), component = topology.components[cursor];
                    if (topology.components[next] != component) {
                        if (componentLinks[component] == null) componentLinks[component] = new ArrayList<>();
                        componentLinks[component].add((cursor << 16) | next);
                        int targetComponent = topology.components[next];
                        if (componentIncomingLinks[targetComponent] == null) componentIncomingLinks[targetComponent] = new ArrayList<>();
                        componentIncomingLinks[targetComponent].add((cursor << 16) | next);
                    }
                } else if (phase == 6) {
                    if (cursor == componentLinks.length) { cursor = edge = 0; phase = 7; continue; }
                    var links = componentLinks[cursor];
                    if (links == null) { cursor++; continue; }
                    if (topology.transitions[cursor] == null) topology.transitions[cursor] = new int[links.size()];
                    if (edge < links.size()) topology.transitions[cursor][edge] = links.get(edge++);
                    else { cursor++; edge = 0; }
                } else if (phase == 7) {
                    if (cursor == componentIncomingLinks.length) { phase = 8; continue; }
                    var links = componentIncomingLinks[cursor];
                    if (links == null) { cursor++; continue; }
                    if (topology.incomingTransitions[cursor] == null) topology.incomingTransitions[cursor] = new int[links.size()];
                    if (edge < links.size()) topology.incomingTransitions[cursor][edge] = links.get(edge++);
                    else { cursor++; edge = 0; }
                } else {
                    var missing = geometry.clearanceKnown(origin) && geometry.knowsSupport(origin) ? Set.<io.farfrontier.palemirror.frontier.v3.model.BlockPosition>of()
                            : geometry.missingGeometry(origin);
                    if (missing.isEmpty() && (!geometry.clearanceKnown(origin) || !geometry.knowsSupport(origin))) missing = Set.of(origin.support());
                    result = PedestrianRegion.departure(base, topology, penalties, missing);
                }
            }
            return work;
        }
        private int root(int index) {
            while (parents[index] != index) { parents[index] = parents[parents[index]]; index = parents[index]; }
            return index;
        }
        int surfaceCapacity() { return topology == null ? PedestrianRegion.CELLS : topology.size(); }
        PedestrianRegion result() { return result; }
        boolean limited() { return limited; }
    }
}
