package io.farfrontier.palemirror.internal.frontier.v3;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.pathfinder.BinaryHeap;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import java.util.*;

/** Discardable cursor over the native pedestrian graph, never a semantic route or mover.
 * Mirrors PathFinder's weighted cost, radius and partial-result semantics, with an explicit
 * expansion continuation. A slice supplies fresh native neighbours and retains no level/mob. */
final class FrontierV3NativePathSearch {
    enum Termination { REACHED, VISIT_LIMIT, RADIUS_LIMIT, CLOSED }
    /** Carries why this discardable native query stopped; never an arrival permission. */
    static final class EvidencePath extends Path {
        final Termination termination;
        final int visited, radiusPruned;
        EvidencePath(List<Node> nodes, BlockPos target, Termination termination, int visited, int radiusPruned) {
            super(nodes, target, termination == Termination.REACHED);
            this.termination = termination; this.visited = visited; this.radiusPruned = radiusPruned;
        }
    }
    static boolean boundedPartial(Path path) {
        return path instanceof EvidencePath evidence
                && (evidence.termination == Termination.VISIT_LIMIT || evidence.termination == Termination.RADIUS_LIMIT);
    }
    interface Graph { Node start(); List<Node> neighbours(Node from); }
    private final BlockPos target;
    private final int maximumVisited;
    private final float radius;
    private final BinaryHeap open = new BinaryHeap();
    private final Map<BlockPos, Node> nodes = new HashMap<>();
    private Node start, best;
    private int visited, radiusPruned;
    private boolean initialized, finished;
    private Path result;

    FrontierV3NativePathSearch(BlockPos target, int maximumVisited, float radius) {
        this.target = target.immutable();
        if (maximumVisited < 1 || radius <= 0 || !Float.isFinite(radius)) throw new IllegalArgumentException("invalid native search bounds");
        this.maximumVisited = maximumVisited; this.radius = radius;
    }
    boolean finished() { return finished; }
    int visited() { return visited; }
    Path result() { if (!finished) throw new IllegalStateException("native path is unfinished"); return result; }
    void advance(Graph graph, int budget) {
        if (budget < 1) throw new IllegalArgumentException("empty native expansion slice");
        if (finished) return;
        if (!initialized) {
            initialized = true;
            var observed = graph.start();
            if (observed == null) { finished = true; return; }
            start = copy(observed); best = start; nodes.put(start.asBlockPos(), start);
            start.g = 0; start.h = distance(start); start.f = start.h; open.insert(start);
        }
        for (int n = 0; n < budget && !open.isEmpty(); n++) {
            if (++visited >= maximumVisited) { finish(Termination.VISIT_LIMIT); return; }
            Node from = open.pop(); from.closed = true;
            if (from.asBlockPos().equals(target)) { best = from; finish(Termination.REACHED); return; }
            if (from.distanceTo(start) >= radius) { radiusPruned++; continue; }
            for (Node observed : graph.neighbours(from)) {
                Node next = nodes.computeIfAbsent(observed.asBlockPos(), ignored -> copy(observed));
                if (next.closed) continue;
                float edge = from.distanceTo(observed), walked = from.walkedDistance + edge;
                float cost = from.g + edge + observed.costMalus;
                if (walked >= radius) { radiusPruned++; continue; }
                if (next.inOpenSet() && cost >= next.g) continue;
                next.type = observed.type; next.costMalus = observed.costMalus;
                next.walkedDistance = walked; next.cameFrom = from; next.g = cost;
                float remaining = distance(next);
                if (remaining < distance(best)) best = next;
                next.h = remaining * 1.5F;
                if (next.inOpenSet()) open.changeCost(next, next.g + next.h);
                else { next.f = next.g + next.h; open.insert(next); }
            }
        }
        if (open.isEmpty()) finish(radiusPruned > 0 ? Termination.RADIUS_LIMIT : Termination.CLOSED);
    }
    private float distance(Node node) {
        return (float) Math.sqrt(target.distToCenterSqr(node.x + .5, node.y + .5, node.z + .5));
    }
    private void finish(Termination termination) {
        var path = new ArrayList<Node>();
        for (Node node = best; node != null; node = node.cameFrom) path.add(node);
        Collections.reverse(path); result = new EvidencePath(path, target, termination, visited, radiusPruned); finished = true;
        open.clear(); nodes.clear();
    }
    private static Node copy(Node value) {
        var copy = new Node(value.x, value.y, value.z); copy.type = value.type; copy.costMalus = value.costMalus; return copy;
    }
}
