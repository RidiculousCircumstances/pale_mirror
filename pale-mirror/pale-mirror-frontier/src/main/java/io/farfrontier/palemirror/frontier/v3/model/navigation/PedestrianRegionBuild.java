package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import java.util.*;

/** Resumable construction: a dense layered chunk cannot monopolize a planning turn. */
final class PedestrianRegionBuild {
    static final int MAX_LEVELS = 64, MAX_SURFACES = 4_096, MAX_EDGES = 32_768;
    private final PedestrianRouteGeometry geometry;
    private final PedestrianRegion.Tile tile;
    private final OptionalInt uniform;
    private final List<SurfaceAnchor> surfaces = new ArrayList<>();
    private final List<Integer>[] columns;
    private List<Integer>[] edges;
    private int[] parents, components, penalties;
    private byte[] interiorKnowledge;
    private final boolean[] columnClearanceKnown;
    private PedestrianColumnScan pending;
    private int column, node, direction, neighbour, edgeCount, componentNode, knowledgeDirection;
    private boolean unknown, limited;
    private PedestrianRegion result;
    private final Map<Integer, Integer> componentIds = new LinkedHashMap<>();
    @SuppressWarnings("unchecked")
    PedestrianRegionBuild(PedestrianRouteGeometry geometry, PedestrianRegion.Tile tile) {
        this(geometry, tile, uniformSupport(geometry, tile));
    }
    /** A cached layered builder already received a negative immutable certificate. */
    @SuppressWarnings("unchecked")
    PedestrianRegionBuild(PedestrianRouteGeometry geometry, PedestrianRegion.Tile tile, OptionalInt uniform) {
        this.geometry = geometry; this.tile = tile; this.uniform = uniform;
        int initial = uniform.isPresent() ? 0 : PedestrianRegion.CELLS;
        parents = new int[initial]; components = new int[initial]; penalties = new int[initial];
        interiorKnowledge = new byte[initial]; columnClearanceKnown = new boolean[initial]; Arrays.fill(columnClearanceKnown, true);
        columns = (List<Integer>[]) new List<?>[initial];
        edges = (List<Integer>[]) new List<?>[initial];
        for (int i = 0; i < columns.length; i++) columns[i] = new ArrayList<>();
    }
    static OptionalInt uniformSupport(PedestrianRouteGeometry geometry, PedestrianRegion.Tile tile) {
        var area = new io.farfrontier.palemirror.frontier.v3.model.WorldBounds(tile.x() * PedestrianRegion.SIDE,
                tile.z() * PedestrianRegion.SIDE, PedestrianRegion.SIDE, PedestrianRegion.SIDE);
        var bounds = geometry.bounds();
        return area.minX() >= bounds.minX() && area.minZ() >= bounds.minZ()
                && area.maxXExclusive() <= bounds.maxXExclusive() && area.maxZExclusive() <= bounds.maxZExclusive()
                ? geometry.uniformSupport(area) : OptionalInt.empty();
    }
    int advance(int budget) {
        return advance(budget, () -> true);
    }
    int advance(int budget, java.util.function.BooleanSupplier mayContinue) {
        int work = 0;
        while (work < budget && result == null && !limited && mayContinue.getAsBoolean()) {
            work++;
            if (uniform.isPresent()) { result = PedestrianRegion.certifiedPlane(tile, uniform.orElseThrow()); continue; }
            if (column < PedestrianRegion.CELLS) { survey(); continue; }
            if (node < surfaces.size()) { connect(); continue; }
            if (componentNode < surfaces.size()) {
                int root = root(componentNode);
                components[componentNode] = componentIds.computeIfAbsent(root, ignored -> componentIds.size());
                componentNode++; continue;
            }
            for (int i = 0; i < columns.length; i++) columns[i] = List.copyOf(columns[i]);
            for (int i = 0; i < surfaces.size(); i++) edges[i] = List.copyOf(edges[i]);
            result = new PedestrianRegion(tile, surfaces, columns, Arrays.copyOf(edges, surfaces.size()),
                    Arrays.copyOf(components, surfaces.size()), Arrays.copyOf(penalties, surfaces.size()), unknown,
                    Arrays.copyOf(interiorKnowledge, surfaces.size()));
        }
        return work;
    }
    private void survey() {
        int x = tile.x() * PedestrianRegion.SIDE + column % PedestrianRegion.SIDE;
        int z = tile.z() * PedestrianRegion.SIDE + column / PedestrianRegion.SIDE;
        var bounds = geometry.bounds();
        if (x < bounds.minX() || x >= bounds.maxXExclusive() || z < bounds.minZ() || z >= bounds.maxZExclusive()) {
            column++; return;
        }
        if (pending == null) {
            pending = new PedestrianColumnScan(geometry, x, z);
            if (pending.empty() && !geometry.supportColumnKnown(x,z)) unknown = true;
            if (pending.limited()) limited = true;
            return;
        }
        if (pending.finished()) { column++; pending = null; return; }
        var surface = pending.step(geometry, this::observeClearance);
        if (pending.limited()) { limited = true; return; }
        if (surface == null) return;
        if (surfaces.size() >= MAX_SURFACES) { limited = true; return; }
        if (surfaces.size() == parents.length) {
            int capacity = Math.min(MAX_SURFACES, parents.length * 2);
            parents = Arrays.copyOf(parents, capacity); components = Arrays.copyOf(components, capacity); edges = Arrays.copyOf(edges, capacity);
            penalties = Arrays.copyOf(penalties, capacity);
            interiorKnowledge = Arrays.copyOf(interiorKnowledge, capacity);
        }
        int index = surfaces.size(); surfaces.add(surface); columns[column].add(index); parents[index] = index; edges[index] = new ArrayList<>();
        interiorKnowledge[index] = (byte) 255;
        penalties[index] = geometry.traversalPenalty(surface);
    }
    private void observeClearance(SurfaceAnchor surface) {
        // Incomplete raw catalogue is only a reuse hint. Exact missing reads are
        // collected lazily on transitions incident to a reached component.
        if (!geometry.clearanceKnown(surface)) { unknown = true; columnClearanceKnown[column] = false; }
    }
    /** A nonempty column can still lack a reachable second level. Keep the
     * provider's asymmetric, partial-support envelope rather than assuming y±1. */
    private void classifyInteriorColumn() {
        var from = surfaces.get(node); int d = knowledgeDirection++;
        int x = from.x() + (d == 0 ? 1 : d == 2 ? -1 : 0);
        int z = from.z() + (d == 1 ? 1 : d == 3 ? -1 : 0);
        int localX = x - tile.x() * PedestrianRegion.SIDE, localZ = z - tile.z() * PedestrianRegion.SIDE;
        if (localX < 0 || localX >= PedestrianRegion.SIDE || localZ < 0 || localZ >= PedestrianRegion.SIDE) return;
        if (!columnClearanceKnown[localZ * PedestrianRegion.SIDE + localX]) {
            interiorKnowledge[node] &= (byte) ~(1 << d | 1 << (d + 4)); return;
        }
        if (!PedestrianTransitionKnowledge.missingColumn(geometry, from, x, z, false).isEmpty())
            interiorKnowledge[node] &= (byte) ~(1 << d);
        if (!PedestrianTransitionKnowledge.missingColumn(geometry, from, x, z, true).isEmpty())
            interiorKnowledge[node] &= (byte) ~(1 << (d + 4));
    }
    private void connect() {
        if (knowledgeDirection < 4) { classifyInteriorColumn(); return; }
        if (direction == 2) { node++; direction = 0; neighbour = 0; knowledgeDirection = 0; return; }
        var from = surfaces.get(node);
        int x = Math.floorMod(from.x(), PedestrianRegion.SIDE), z = Math.floorMod(from.z(), PedestrianRegion.SIDE);
        int nextX = x + (direction == 0 ? 1 : 0);
        int nextZ = z + (direction == 1 ? 1 : 0);
        if (nextX < 0 || nextX >= PedestrianRegion.SIDE || nextZ < 0 || nextZ >= PedestrianRegion.SIDE
                || neighbour >= columns[nextZ * PedestrianRegion.SIDE + nextX].size()) {
            direction++; neighbour = 0; return;
        }
        int next = columns[nextZ * PedestrianRegion.SIDE + nextX].get(neighbour++);
        var forwardState = geometry.transitionKnowledge(from, surfaces.get(next)).state();
        var backwardState = geometry.transitionKnowledge(surfaces.get(next), from).state();
        int opposite = direction + 2;
        if (forwardState == PedestrianTransitionKnowledge.State.UNKNOWN) {
            interiorKnowledge[node] &= (byte) ~(1 << direction); interiorKnowledge[next] &= (byte) ~(1 << (opposite + 4));
        }
        if (backwardState == PedestrianTransitionKnowledge.State.UNKNOWN) {
            interiorKnowledge[next] &= (byte) ~(1 << opposite); interiorKnowledge[node] &= (byte) ~(1 << (direction + 4));
        }
        boolean forward = forwardState == PedestrianTransitionKnowledge.State.OPEN;
        boolean backward = backwardState == PedestrianTransitionKnowledge.State.OPEN;
        edgeCount += (forward ? 1 : 0) + (backward ? 1 : 0);
        if (edgeCount > MAX_EDGES) { limited = true; return; }
        if (forward) edges[node].add(next);
        if (backward) edges[next].add(node);
        if (forward && backward) {
            int left = root(node), right = root(next);
            if (left != right) parents[Math.max(left, right)] = Math.min(left, right);
        }
    }
    private int root(int index) {
        while (parents[index] != index) { parents[index] = parents[parents[index]]; index = parents[index]; }
        return index;
    }
    PedestrianRegion result() { return result; }
    boolean limited() { return limited; }
    int surfaceCapacity() { return parents.length; }
}
