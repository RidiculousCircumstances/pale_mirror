package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import java.util.*;

/** Thin goal-field adapter over compiled connectivity. It never expands a
 * retained primitive image back into a second set of object maps and edges. */
final class PedestrianRegionGraph implements IncrementalGoalField.Graph<SurfaceAnchor> {
    private final PedestrianRegion region;
    private final List<SurfaceAnchor> nodes;
    private final int[][] legacyIncoming;
    PedestrianRegionGraph(PedestrianRegion region) {
        this.region = region;
        nodes = new AbstractList<>() {
            public int size() { return region.size(); }
            public SurfaceAnchor get(int index) { return region.surface(Objects.checkIndex(index, size())); }
        };
        // Unversioned legacy providers have no compiled reverse adjacency.
        // The production compiled/plane path retains no extra edge arrays.
        if (region.size() == 0 || region.incoming(0) != null) legacyIncoming = null;
        else {
            int[] counts = new int[region.size()];
            for (int i = 0; i < region.size(); i++) for (int next : region.outgoing(i)) counts[next]++;
            legacyIncoming = new int[counts.length][];
            for (int i = 0; i < counts.length; i++) { legacyIncoming[i] = new int[counts[i]]; counts[i] = 0; }
            for (int i = 0; i < region.size(); i++) for (int next : region.outgoing(i)) legacyIncoming[next][counts[next]++] = i;
        }
    }
    public List<SurfaceAnchor> nodes() { return nodes; }
    public boolean contains(SurfaceAnchor node) { return region.topologyIndex(node) >= 0; }
    private List<SurfaceAnchor> adjacent(SurfaceAnchor node, boolean reverse) {
        int index = region.topologyIndex(node);
        if (index < 0) return List.of();
        var links = reverse ? legacyIncoming == null ? region.incoming(index)
                : com.google.common.primitives.Ints.asList(legacyIncoming[index]) : region.outgoing(index);
        int component = region.componentAt(index);
        return new AbstractList<>() {
            public int size() {
                int count = 0;
                for (int next : links) if (region.componentAt(next) == component) count++;
                return count;
            }
            public SurfaceAnchor get(int at) {
                if (at < 0) throw new IndexOutOfBoundsException(at);
                for (int next : links) if (region.componentAt(next) == component && at-- == 0) return region.surface(next);
                throw new IndexOutOfBoundsException(at);
            }
        };
    }
    public List<SurfaceAnchor> successors(SurfaceAnchor node) { return adjacent(node, false); }
    public List<SurfaceAnchor> predecessors(SurfaceAnchor node) { return adjacent(node, true); }
    public int cost(SurfaceAnchor from, SurfaceAnchor to) { int at = region.topologyIndex(to); return region.cost(at, at); }
    public boolean unitCosts() { return region.unitCosts(); }
}
