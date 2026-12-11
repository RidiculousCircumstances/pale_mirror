package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Shared compiled directed connectivity. Primitive witnesses serve regional
 * decisions and local travel without reopening terrain geometry. */
final class PedestrianRegionTopology implements PedestrianRegion.Topology {
    private final PedestrianRegion.Tile tile;
    private final byte[] cells;
    private final byte[] interiorKnowledge;
    private final int[] heights, boundaryMasks;
    private final short[] components, columnOffsets, columnIndices, edgeOffsets, edges, incomingOffsets, incoming;
    private final int[][] transitions, incomingTransitions;
    private final short[] componentHeads, componentNext;
    private PedestrianRegionTopology(Build source) {
        tile = source.source.tile; cells = source.cells; heights = source.heights;
        components = source.transitions.length <= 1 ? new short[0] : source.components;
        interiorKnowledge = source.interiorKnowledge;
        componentHeads = source.componentHeads; componentNext = source.componentNext;
        columnOffsets = source.columnOffsets; columnIndices = source.columnIndices; edgeOffsets = source.edgeOffsets;
        edges = source.edges; incomingOffsets = source.incomingOffsets; incoming = source.incoming;
        transitions = source.transitions; incomingTransitions = source.incomingTransitions; boundaryMasks = source.boundaryMasks;
    }
    long retainedBytes() {
        long bytes = cells.length + interiorKnowledge.length + 4L * (heights.length + boundaryMasks.length) + 2L * (components.length + columnOffsets.length
                + columnIndices.length + edgeOffsets.length + edges.length + incomingOffsets.length + incoming.length + componentHeads.length + componentNext.length)
                + 16L * transitions.length;
        for (var links : transitions) if (links != null) bytes += 16L + 4L * links.length;
        bytes += 16L * incomingTransitions.length;
        for (var links : incomingTransitions) if (links != null) bytes += 16L + 4L * links.length;
        return bytes;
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
        for (int n = unsigned(columnOffsets[cell]); n < unsigned(columnOffsets[cell + 1]); n++) {
            int index = unsigned(columnIndices[n]);
            if (heights[index] == surface.y()) return index;
        }
        return -1;
    }
    private static int unsigned(short value) { return Short.toUnsignedInt(value); }
    public int component(int index) { return components.length == 0 ? 0 : unsigned(components[index]); }
    public int componentCount() { return transitions.length; }
    public int interiorKnowledge(int index) { return Byte.toUnsignedInt(interiorKnowledge[index]); }
    public int nextComponentCandidate(int previous, int component) {
        if (componentHeads.length == 0) return previous + 1 < size() && component == 0 ? previous + 1 : -1;
        return unsigned(previous < 0 ? componentHeads[component] : componentNext[previous]) - 1;
    }
    public int boundaryMask(int component) { return boundaryMasks[component]; }
    private static List<Integer> slice(short[] values, short[] offsets, int index) {
        int begin = unsigned(offsets[index]), end = unsigned(offsets[index + 1]);
        if (begin == end) return List.of();
        return new AbstractList<>() {
            public int size() { return end - begin; }
            public Integer get(int at) { return unsigned(values[begin + Objects.checkIndex(at, size())]); }
        };
    }
    public List<Integer> outgoing(int index) { return slice(edges, edgeOffsets, index); }
    public List<Integer> incoming(int index) { return slice(incoming, incomingOffsets, index); }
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
    public List<SurfaceAnchor> surfaces(int x, int z) {
        int cell = z * PedestrianRegion.SIDE + x, begin = unsigned(columnOffsets[cell]), end = unsigned(columnOffsets[cell + 1]);
        if (begin == end) return List.of();
        return new AbstractList<>() {
            public int size() { return end - begin; }
            public SurfaceAnchor get(int index) { return surface(unsigned(columnIndices[begin + Objects.checkIndex(index, size())])); }
        };
    }

    /** Copies, reverse edges and component arcs yield under the same grant.
     * The source ceilings (4096 nodes/32768 edges) fit unsigned short offsets. */
    static final class Build {
        private PedestrianRegion source;
        private final byte[] cells;
        private final byte[] interiorKnowledge;
        private final int[] heights, incomingCounts, boundaryMasks;
        private final short[] components, columnOffsets, columnIndices, edgeOffsets, incomingOffsets;
        private final short[] componentHeads, componentNext, componentTails;
        private final ArrayList<Integer> links = new ArrayList<>();
        private final List<Integer>[] componentLinks, componentIncomingLinks;
        private final int[][] transitions, incomingTransitions;
        private int phase, cursor, edge, column, level, written, incomingCount;
        private List<SurfaceAnchor> levels;
        private short[] edges, incoming;
        private PedestrianRegion result;
        @SuppressWarnings("unchecked")
        Build(PedestrianRegion source) {
            this.source = source;
            int count = source.size(); cells = new byte[count]; heights = new int[count]; components = new short[count];
            interiorKnowledge = new byte[count];
            columnOffsets = new short[PedestrianRegion.CELLS + 1]; columnIndices = new short[count]; edgeOffsets = new short[count + 1];
            incomingOffsets = new short[count + 1]; incomingCounts = new int[count];
            componentLinks = (List<Integer>[]) new List<?>[source.componentCount()]; transitions = new int[componentLinks.length][];
            componentIncomingLinks = (List<Integer>[]) new List<?>[componentLinks.length]; incomingTransitions = new int[componentLinks.length][];
            boundaryMasks = new int[componentLinks.length];
            componentHeads = new short[componentLinks.length > 1 ? componentLinks.length : 0];
            componentNext = new short[componentHeads.length == 0 ? 0 : count];
            componentTails = new short[componentHeads.length];
        }
        int advance(int budget, BooleanSupplier mayContinue) {
            int work = 0;
            while (work < budget && result == null && mayContinue.getAsBoolean()) {
                work++;
                if (phase == 0) {
                    if (cursor == cells.length) { phase = 1; cursor = 0; continue; }
                    var point = source.surface(cursor);
                    cells[cursor] = (byte) ((point.z() - source.tile.z() * PedestrianRegion.SIDE) * PedestrianRegion.SIDE
                            + point.x() - source.tile.x() * PedestrianRegion.SIDE);
                    heights[cursor] = point.y(); components[cursor] = (short) source.component(point);
                    interiorKnowledge[cursor] = (byte) source.interiorKnowledge(cursor);
                    int component = unsigned(components[cursor]);
                    boundaryMasks[component] |= PedestrianRegion.boundaryMask(source.tile, point);
                    if (componentHeads.length != 0) {
                        int previous = unsigned(componentTails[component]) - 1;
                        if (previous < 0) componentHeads[component] = (short) (cursor + 1);
                        else componentNext[previous] = (short) (cursor + 1);
                        componentTails[component] = (short) (cursor + 1);
                    }
                    cursor++;
                } else if (phase == 1) {
                    if (cursor == cells.length) { edgeOffsets[cursor] = (short) links.size(); phase = 2; continue; }
                    if (edge == 0) edgeOffsets[cursor] = (short) links.size();
                    var outgoing = source.outgoing(cursor);
                    if (edge == outgoing.size()) { cursor++; edge = 0; continue; }
                    int next = outgoing.get(edge++); links.add(next); incomingCounts[next]++;
                    if (components[next] != components[cursor]) {
                        int component = unsigned(components[cursor]);
                        if (componentLinks[component] == null) componentLinks[component] = new ArrayList<>();
                        componentLinks[component].add((cursor << 16) | next);
                        int targetComponent = unsigned(components[next]);
                        if (componentIncomingLinks[targetComponent] == null) componentIncomingLinks[targetComponent] = new ArrayList<>();
                        componentIncomingLinks[targetComponent].add((cursor << 16) | next);
                    }
                } else if (phase == 2) {
                    if (column == PedestrianRegion.CELLS) {
                        columnOffsets[column] = (short) written; edges = new short[links.size()];
                        incoming = new short[links.size()]; cursor = 0; phase = 3; continue;
                    }
                    if (levels == null) {
                        columnOffsets[column] = (short) written;
                        levels = source.surfaces(column % PedestrianRegion.SIDE, column / PedestrianRegion.SIDE); level = 0;
                    } else if (level == levels.size()) { column++; levels = null; }
                    else {
                        int index = source.topologyIndex(levels.get(level++));
                        if (index < 0) throw new IllegalStateException("regional column lost its exact surface");
                        columnIndices[written++] = (short) index;
                    }
                } else if (phase == 3) {
                    if (cursor < edges.length) edges[cursor] = links.get(cursor++).shortValue();
                    else { cursor = 0; phase = 4; }
                } else if (phase == 4) {
                    if (cursor == cells.length) {
                        incomingOffsets[cursor] = (short) incomingCount; cursor = edge = 0; phase = 5; continue;
                    }
                    incomingOffsets[cursor] = (short) incomingCount;
                    int count = incomingCounts[cursor]; incomingCounts[cursor] = incomingCount; incomingCount += count; cursor++;
                } else if (phase == 5) {
                    if (cursor == cells.length) { cursor = edge = 0; phase = 6; continue; }
                    if (unsigned(edgeOffsets[cursor]) + edge == unsigned(edgeOffsets[cursor + 1])) { cursor++; edge = 0; continue; }
                    int target = unsigned(edges[unsigned(edgeOffsets[cursor]) + edge++]);
                    incoming[incomingCounts[target]++] = (short) cursor;
                } else if (phase == 6) {
                    if (cursor == transitions.length) { cursor = edge = 0; phase = 7; continue; }
                    var outgoing = componentLinks[cursor];
                    if (outgoing == null) { cursor++; continue; }
                    if (transitions[cursor] == null) transitions[cursor] = new int[outgoing.size()];
                    if (edge < outgoing.size()) transitions[cursor][edge] = outgoing.get(edge++);
                    else { cursor++; edge = 0; }
                } else if (phase == 7) {
                    if (cursor == incomingTransitions.length) { phase = 8; continue; }
                    var links = componentIncomingLinks[cursor];
                    if (links == null) { cursor++; continue; }
                    if (incomingTransitions[cursor] == null) incomingTransitions[cursor] = new int[links.size()];
                    if (edge < links.size()) incomingTransitions[cursor][edge] = links.get(edge++);
                    else { cursor++; edge = 0; }
                } else {
                    result = source.routingSummary(new PedestrianRegionTopology(this)); source = null; levels = null;
                }
            }
            return work;
        }
        PedestrianRegion result() { return result; }
    }
}
