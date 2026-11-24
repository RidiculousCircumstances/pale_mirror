package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Bounded exact search. Only exhaustion of a fully known component proves no path. */
final class PedestrianLocalSearch {
    private static final int MAX_NODES = 1_024;
    private record Candidate(SurfaceAnchor surface, int distance, long estimate) { }
    private PedestrianRouteGeometry geometry;
    private final SurfaceAnchor target;
    private final Consumer<SurfaceAnchor> observed;
    private final boolean reverseEdges;
    private final long maximumWork;
    private long workUnits;
    private final Map<SurfaceAnchor, Integer> distances = new HashMap<>();
    private final Map<SurfaceAnchor, SurfaceAnchor> previous = new HashMap<>();
    private final PriorityQueue<Candidate> queue = new PriorityQueue<>(Comparator.comparingLong(Candidate::estimate)
            .thenComparingInt(candidate -> -candidate.distance()).thenComparingInt(candidate -> candidate.surface().x())
            .thenComparingInt(candidate -> candidate.surface().z()).thenComparingInt(candidate -> candidate.surface().y()));
    private SurfaceAnchor expanding;
    private int direction, level;
    private List<SurfaceAnchor> neighbours;
    private List<SurfaceAnchor> result;
    private boolean finished, unknown, exhausted;
    private final Set<io.farfrontier.palemirror.frontier.v3.model.BlockPosition> missing = new LinkedHashSet<>();
    PedestrianLocalSearch(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target, Consumer<SurfaceAnchor> observed) {
        this(geometry, start, target, observed, false);
    }
    PedestrianLocalSearch(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target,
                          Consumer<SurfaceAnchor> observed, boolean reverseEdges) {
        this(geometry, start, target, observed, reverseEdges, Long.MAX_VALUE);
    }
    PedestrianLocalSearch(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target,
                          Consumer<SurfaceAnchor> observed, boolean reverseEdges, long maximumWork) {
        if (maximumWork < 1) throw new IllegalArgumentException("positive local probe work required");
        this.geometry = geometry; this.target = target; this.observed = observed;
        this.reverseEdges = reverseEdges; this.maximumWork = maximumWork;
        distances.put(start, 0); queue.add(new Candidate(start, 0, distance(start, target)));
    }
    static boolean nearby(SurfaceAnchor start, SurfaceAnchor target) { return distance(start, target) <= 64; }
    /** Attempt the bounded cell search whenever a route could fit its node cap.
     * Distance is not CPU urgency; the fairness lanes keep their separate policy.
     * Exhausting this optimistic search still falls through to the regional graph. */
    static boolean canAttempt(SurfaceAnchor start, SurfaceAnchor target) { return distance(start, target) < MAX_NODES; }
    void rebase(PedestrianRouteGeometry geometry) { this.geometry = geometry; }
    int advance(int budget, BooleanSupplier mayContinue) {
        int work = 0;
        while (work < budget && !finished && mayContinue.getAsBoolean()) {
            if (workUnits == maximumWork) { finished = true; break; }
            work++; workUnits++;
            if (expanding == null) {
                if (queue.isEmpty()) { exhausted = true; finished = true; break; }
                if (distances.size() >= MAX_NODES) { finished = true; break; }
                var candidate = queue.remove();
                if (candidate.distance() != distances.get(candidate.surface())) continue;
                observed.accept(candidate.surface());
                var levels = geometry.surfacesAt(candidate.surface().x(), candidate.surface().z());
                if (!levels.contains(candidate.surface()) && !geometry.supportExcluded(candidate.surface())) unknown = true;
                if (!geometry.clearanceKnown(candidate.surface())) recordUnknown(candidate.surface());
                if (levels.size() > PedestrianRegionBuild.MAX_LEVELS) { finished = true; break; }
                if (levels.stream().distinct().count() != levels.size())
                    throw new IllegalArgumentException("local navigation column contains duplicate levels");
                if (!levels.contains(candidate.surface()) || geometry.blocked(candidate.surface())) continue;
                if (candidate.surface().equals(target)) {
                    var reverse = new ArrayList<SurfaceAnchor>(); var cursor = target;
                    while (cursor != null) { reverse.add(cursor); cursor = previous.get(cursor); }
                    if (!reverseEdges) Collections.reverse(reverse);
                    result = List.copyOf(reverse); finished = true; break;
                }
                expanding = candidate.surface(); direction = level = 0; neighbours = null;
                continue;
            }
            if (direction == 4) { expanding = null; continue; }
            int x = expanding.x() + (direction == 0 ? 1 : direction == 2 ? -1 : 0);
            int z = expanding.z() + (direction == 1 ? 1 : direction == 3 ? -1 : 0);
            var bounds = geometry.bounds();
            if (x < bounds.minX() || x >= bounds.maxXExclusive() || z < bounds.minZ() || z >= bounds.maxZExclusive()) {
                direction++; neighbours = null; continue;
            }
            if (neighbours == null) {
                observed.accept(SurfaceAnchor.at(x, expanding.y(), z));
                neighbours = geometry.surfacesAt(x, z);
                for (var surface : neighbours) if (!geometry.clearanceKnown(surface)) recordUnknown(surface);
                if (neighbours.isEmpty() && !geometry.supportColumnKnown(x,z)) recordUnknown(SurfaceAnchor.at(x, expanding.y(), z));
                if (neighbours.size() > PedestrianRegionBuild.MAX_LEVELS) { finished = true; break; }
                if (neighbours.stream().distinct().count() != neighbours.size())
                    throw new IllegalArgumentException("local navigation column contains duplicate levels");
                neighbours = neighbours.stream().sorted(Comparator.comparingInt(SurfaceAnchor::y)).toList(); level = 0;
                continue;
            }
            if (level == neighbours.size()) { direction++; neighbours = null; continue; }
            var next = neighbours.get(level++);
            if (next.x() != x || next.z() != z) throw new IllegalArgumentException("local navigation returned a foreign column");
            if (!bounds.contains(next.support()) || !(reverseEdges
                    ? geometry.canTraverse(next, expanding) : geometry.canTraverse(expanding, next))) continue;
            int cost = distances.get(expanding) + (reverseEdges
                    ? geometry.traversalCost(next, expanding) : geometry.traversalCost(expanding, next));
            if (cost >= distances.getOrDefault(next, Integer.MAX_VALUE)) continue;
            if (!distances.containsKey(next) && distances.size() == MAX_NODES) { finished = true; break; }
            distances.put(next, cost); previous.put(next, expanding);
            queue.add(new Candidate(next, cost, cost + distance(next, target)));
        }
        // A shortcut's cost bound is not exhaustion of its known component.
        // The full regional search remains responsible for the route outcome.
        if (workUnits == maximumWork) finished = true;
        return work;
    }
    long workUnits() { return workUnits; }
    int nodeCount() { return distances.size(); }
    private static long distance(SurfaceAnchor from, SurfaceAnchor to) {
        return Math.abs((long) from.x() - to.x()) + Math.abs((long) from.z() - to.z());
    }
    boolean finished() { return finished; }
    boolean disconnected() { return exhausted && !unknown; }
    boolean knowledgeBlocked() { return exhausted && unknown; }
    Set<io.farfrontier.palemirror.frontier.v3.model.BlockPosition> missingGeometry() { return Set.copyOf(missing); }
    private void recordUnknown(SurfaceAnchor surface) {
        unknown = true;
        var facts = geometry.missingGeometry(surface);
        if (facts.isEmpty()) facts = Set.of(surface.support());
        // A bounded observation window can be filled in successive publications.
        // A partial demand never becomes a claim that the remainder is known.
        for (var fact : facts.stream().sorted(Comparator.comparingInt(io.farfrontier.palemirror.frontier.v3.model.BlockPosition::x)
                .thenComparingInt(io.farfrontier.palemirror.frontier.v3.model.BlockPosition::y)
                .thenComparingInt(io.farfrontier.palemirror.frontier.v3.model.BlockPosition::z)).toList()) {
            if (missing.size() == 512) break;
            missing.add(fact); observed.accept(new SurfaceAnchor(fact));
        }
    }
    List<SurfaceAnchor> result() { return result; }
}
