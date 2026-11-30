package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Component/border facts for regional search. Contains neither a cell graph,
 * geometry reader nor refinement state. Directed edges between components are
 * retained; edges inside a mutually reachable component are unnecessary here. */
final class PedestrianRegionTopology implements PedestrianRegion.Topology {
    private final PedestrianRegion.Tile tile;
    private final byte[] cells;
    private final int[] heights, components, columnOffsets, columnIndices, edgeOffsets, edges;
    private final int componentCount;
    private PedestrianRegionTopology(Build source, int[] edges) {
        tile = source.source.tile; cells = source.cells; heights = source.heights; components = source.components;
        columnOffsets = source.columnOffsets; columnIndices = source.columnIndices; edgeOffsets = source.edgeOffsets;
        this.edges = edges; componentCount = source.source.componentCount();
    }
    long retainedBytes() {
        return cells.length + 4L * (heights.length + components.length + columnOffsets.length
                + columnIndices.length + edgeOffsets.length + edges.length);
    }
    public int size() { return heights.length; }
    public SurfaceAnchor surface(int index) {
        int cell = Byte.toUnsignedInt(cells[index]);
        return SurfaceAnchor.at(tile.x() * PedestrianRegion.SIDE + cell % PedestrianRegion.SIDE,
                heights[index], tile.z() * PedestrianRegion.SIDE + cell / PedestrianRegion.SIDE);
    }
    public int index(SurfaceAnchor surface) {
        int x = surface.x() - tile.x() * PedestrianRegion.SIDE, z = surface.z() - tile.z() * PedestrianRegion.SIDE;
        if (x < 0 || x >= PedestrianRegion.SIDE || z < 0 || z >= PedestrianRegion.SIDE) return -1;
        int cell = z * PedestrianRegion.SIDE + x;
        for (int n = columnOffsets[cell]; n < columnOffsets[cell + 1]; n++) {
            int index = columnIndices[n];
            if (heights[index] == surface.y()) return index;
        }
        return -1;
    }
    public int component(int index) { return components[index]; }
    public int componentCount() { return componentCount; }
    public List<Integer> outgoing(int index) {
        int begin = edgeOffsets[index], end = edgeOffsets[index + 1];
        return begin == end ? List.of() : com.google.common.primitives.Ints.asList(edges).subList(begin, end);
    }
    public List<SurfaceAnchor> surfaces(int x, int z) {
        int cell = z * PedestrianRegion.SIDE + x, begin = columnOffsets[cell], end = columnOffsets[cell + 1];
        if (begin == end) return List.of();
        return new AbstractList<>() {
            public int size() { return end - begin; }
            public SurfaceAnchor get(int index) { return surface(columnIndices[begin + Objects.checkIndex(index, size())]); }
        };
    }

    /** Projection has its own cursor: a layered region cannot hide an
     * unbudgeted traversal of every cell/edge in its completion handler. */
    static final class Build {
        private PedestrianRegion source;
        private final byte[] cells;
        private final int[] heights, components, columnOffsets, columnIndices, edgeOffsets;
        private final ArrayList<Integer> links = new ArrayList<>();
        private int phase, cursor, edge, column, level, written;
        private List<SurfaceAnchor> levels;
        private int[] edges;
        private PedestrianRegion result;
        Build(PedestrianRegion source) {
            this.source = source;
            int count = source.size(); cells = new byte[count]; heights = new int[count]; components = new int[count];
            columnOffsets = new int[PedestrianRegion.CELLS + 1]; columnIndices = new int[count]; edgeOffsets = new int[count + 1];
        }
        int advance(int budget, BooleanSupplier mayContinue) {
            int work = 0;
            while (work < budget && result == null && mayContinue.getAsBoolean()) {
                work++;
                if (phase == 0) {
                    if (cursor == cells.length) { phase = source.componentCount() <= 1 ? 2 : 1; cursor = 0; continue; }
                    var point = source.surface(cursor);
                    cells[cursor] = (byte) ((point.z() - source.tile.z() * PedestrianRegion.SIDE) * PedestrianRegion.SIDE
                            + point.x() - source.tile.x() * PedestrianRegion.SIDE);
                    heights[cursor] = point.y(); components[cursor] = source.component(point); cursor++;
                } else if (phase == 1) {
                    if (cursor == cells.length) { edgeOffsets[cursor] = links.size(); phase = 2; continue; }
                    if (edge == 0) edgeOffsets[cursor] = links.size();
                    var outgoing = source.outgoing(cursor);
                    if (edge == outgoing.size()) { cursor++; edge = 0; continue; }
                    int next = outgoing.get(edge++);
                    if (components[next] != components[cursor]) links.add(next);
                } else if (phase == 2) {
                    if (column == PedestrianRegion.CELLS) {
                        columnOffsets[column] = written; edges = new int[links.size()]; cursor = 0; phase = 3; continue;
                    }
                    if (levels == null) {
                        columnOffsets[column] = written;
                        levels = source.surfaces(column % PedestrianRegion.SIDE, column / PedestrianRegion.SIDE); level = 0;
                    } else if (level == levels.size()) { column++; levels = null; }
                    else {
                        int index = source.topologyIndex(levels.get(level++));
                        if (index < 0) throw new IllegalStateException("regional column lost its exact surface");
                        columnIndices[written++] = index;
                    }
                } else if (cursor < edges.length) edges[cursor] = links.get(cursor++);
                else {
                    result = source.routingSummary(new PedestrianRegionTopology(this, edges)); source = null; levels = null;
                }
            }
            return work;
        }
        PedestrianRegion result() { return result; }
    }
}
