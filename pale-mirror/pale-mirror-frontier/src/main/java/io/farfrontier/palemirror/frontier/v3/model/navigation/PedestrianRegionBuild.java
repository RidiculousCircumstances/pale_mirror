package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import java.util.*;

/** Resumable construction: a dense layered chunk cannot monopolize a planning turn. */
final class PedestrianRegionBuild implements AutoCloseable {
    static final int MAX_LEVELS = 64, MAX_SURFACES = 4_096, MAX_EDGES = 32_768;
    private final PedestrianRouteGeometry geometry;
    private final PedestrianRegion.Tile tile;
    private final OptionalInt uniform;
    private final List<SurfaceAnchor> surfaces = new ArrayList<>();
    private final List<Integer>[] columns;
    private List<Integer>[] edges;
    private int[] parents, components, penalties;
    private PedestrianColumnScan pending;
    private int column, node, direction, neighbour, edgeCount, componentNode;
    private boolean unknown, limited;
    private PedestrianRegion result;
    private final Optional<NativePedestrianGeometryBatch.Session> nativeSession;
    private final ArrayList<NativePedestrianGeometryBatch.Probe> staged = new ArrayList<>();
    private record Pair(int from, int to) { }
    private final ArrayList<Pair> stagedPairs = new ArrayList<>();
    private List<Pair> activePairs = List.of();
    private NativePedestrianGeometryBatch batch;
    private int batchCursor;
    private boolean supportBatch, closed;
    private final Map<Integer, Integer> componentIds = new LinkedHashMap<>();
    @SuppressWarnings("unchecked")
    PedestrianRegionBuild(PedestrianRouteGeometry geometry, PedestrianRegion.Tile tile) {
        this(geometry, tile, uniformSupport(geometry, tile));
    }
    /** A cached layered builder already received a negative immutable certificate. */
    @SuppressWarnings("unchecked")
    PedestrianRegionBuild(PedestrianRouteGeometry geometry, PedestrianRegion.Tile tile, OptionalInt uniform) {
        this.geometry = geometry; this.tile = tile; this.uniform = uniform;
        nativeSession = uniform.isPresent() ? Optional.empty() : NativePedestrianGeometryBatch.input(geometry).map(NativePedestrianGeometryBatch.Session::new);
        int initial = uniform.isPresent() ? 0 : PedestrianRegion.CELLS;
        parents = new int[initial]; components = new int[initial]; penalties = new int[initial];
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
        while (work < budget && result == null && !limited && !closed && mayContinue.getAsBoolean()) {
            if (batch != null && !batch.finished()) {
                work += batch.advance(budget - work, mayContinue);
                if (!batch.finished()) break;
                continue;
            }
            work++;
            if (batch != null) { consumeBatch(); continue; }
            if (uniform.isPresent()) { result = PedestrianRegion.certifiedPlane(tile, uniform.orElseThrow()); continue; }
            if (column < PedestrianRegion.CELLS) { survey(); continue; }
            if (node < surfaces.size()) { connect(); continue; }
            if (!staged.isEmpty()) { beginBatch(false); continue; }
            if (componentNode < surfaces.size()) {
                int root = root(componentNode);
                components[componentNode] = componentIds.computeIfAbsent(root, ignored -> componentIds.size());
                componentNode++; continue;
            }
            for (int i = 0; i < columns.length; i++) columns[i] = List.copyOf(columns[i]);
            for (int i = 0; i < surfaces.size(); i++) edges[i] = List.copyOf(edges[i]);
            result = new PedestrianRegion(tile, surfaces, columns, Arrays.copyOf(edges, surfaces.size()),
                    Arrays.copyOf(components, surfaces.size()), Arrays.copyOf(penalties, surfaces.size()), unknown);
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
        if (nativeSession.isPresent()) {
            staged.add(NativePedestrianGeometryBatch.Probe.support(pending.take()));
            if (staged.size() == 64 || pending.finished()) beginBatch(true);
            return;
        }
        var surface = pending.step(geometry, this::observeClearance);
        if (pending.limited()) { limited = true; return; }
        if (surface == null) return;
        add(surface);
    }
    private void add(SurfaceAnchor surface) {
        if (surfaces.size() >= MAX_SURFACES) { limited = true; return; }
        if (surfaces.size() == parents.length) {
            int capacity = Math.min(MAX_SURFACES, parents.length * 2);
            parents = Arrays.copyOf(parents, capacity); components = Arrays.copyOf(components, capacity); edges = Arrays.copyOf(edges, capacity);
            penalties = Arrays.copyOf(penalties, capacity);
        }
        int index = surfaces.size(); surfaces.add(surface); columns[column].add(index); parents[index] = index; edges[index] = new ArrayList<>();
        penalties[index] = geometry.traversalPenalty(surface);
    }
    private void observeClearance(SurfaceAnchor surface) {
        // Incomplete raw catalogue is only a reuse hint. Exact missing reads are
        // collected lazily on transitions incident to a reached component.
        if (!geometry.clearanceKnown(surface)) unknown = true;
    }
    private void connect() {
        if (direction == 2) { node++; direction = 0; neighbour = 0; return; }
        var from = surfaces.get(node);
        int x = Math.floorMod(from.x(), PedestrianRegion.SIDE), z = Math.floorMod(from.z(), PedestrianRegion.SIDE);
        int nextX = x + (direction == 0 ? 1 : 0);
        int nextZ = z + (direction == 1 ? 1 : 0);
        if (nextX < 0 || nextX >= PedestrianRegion.SIDE || nextZ < 0 || nextZ >= PedestrianRegion.SIDE
                || neighbour >= columns[nextZ * PedestrianRegion.SIDE + nextX].size()) {
            direction++; neighbour = 0; return;
        }
        int next = columns[nextZ * PedestrianRegion.SIDE + nextX].get(neighbour++);
        if (nativeSession.isPresent()) {
            staged.add(NativePedestrianGeometryBatch.Probe.edge(from, surfaces.get(next)));
            staged.add(NativePedestrianGeometryBatch.Probe.edge(surfaces.get(next), from));
            stagedPairs.add(new Pair(node, next));
            if (staged.size() == 128) beginBatch(false);
            return;
        }
        connect(node, next, geometry.transitionKnowledge(from, surfaces.get(next)).state() == PedestrianTransitionKnowledge.State.OPEN,
                geometry.transitionKnowledge(surfaces.get(next), from).state() == PedestrianTransitionKnowledge.State.OPEN);
    }
    private void connect(int node, int next, boolean forward, boolean backward) {
        edgeCount += (forward ? 1 : 0) + (backward ? 1 : 0);
        if (edgeCount > MAX_EDGES) { limited = true; return; }
        if (forward) edges[node].add(next);
        if (backward) edges[next].add(node);
        if (forward && backward) {
            int left = root(node), right = root(next);
            if (left != right) parents[Math.max(left, right)] = Math.min(left, right);
        }
    }
    private void beginBatch(boolean supports) {
        batch = new NativePedestrianGeometryBatch(nativeSession.orElseThrow(), staged);
        supportBatch = supports; batchCursor = 0; staged.clear();
        activePairs = List.copyOf(stagedPairs); stagedPairs.clear();
    }
    private void consumeBatch() {
        if (supportBatch) {
            var answer = batch.answer(batchCursor); var surface = batch.probe(batchCursor++).from();
            if (!answer.known()) unknown = true;
            if (geometry.bounds().contains(surface.support()) && answer.known() && answer.open()) {
                if (!pending.admit()) limited = true;
                else add(surface);
            }
        } else {
            var pair = activePairs.get(batchCursor / 2);
            connect(pair.from(), pair.to(), batch.answer(batchCursor).open(), batch.answer(batchCursor + 1).open());
            batchCursor += 2;
        }
        if (batchCursor == batch.size() || limited) { batch.close(); batch = null; activePairs = List.of(); }
    }
    @Override public void close() {
        closed = true;
        nativeSession.ifPresent(NativePedestrianGeometryBatch.Session::close);
        if (batch != null) { batch.close(); batch = null; }
        staged.clear(); stagedPairs.clear(); activePairs = List.of();
    }
    private int root(int index) {
        while (parents[index] != index) { parents[index] = parents[parents[index]]; index = parents[index]; }
        return index;
    }
    PedestrianRegion result() { return result; }
    boolean limited() { return limited; }
    int surfaceCapacity() { return parents.length; }
}
