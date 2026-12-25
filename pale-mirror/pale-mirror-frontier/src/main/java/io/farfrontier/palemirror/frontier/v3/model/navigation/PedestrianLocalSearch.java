package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Bounded exact search. Only exhaustion of a fully known component proves no path. */
final class PedestrianLocalSearch implements AutoCloseable {
    private final NativePedestrianLocalSearch nativeSearch;
    private static final int MAX_NODES = 1_024;
    private record Candidate(SurfaceAnchor surface, int distance, long estimate) { }
    private PedestrianRouteGeometry geometry;
    private final Set<SurfaceAnchor> targets;
    private final GoalBounds goalBounds;
    private final Consumer<SurfaceAnchor> observed;
    private final boolean reverseEdges;
    private final long maximumWork;
    private final int maximumNodes;
    private long workUnits;
    private final Map<SurfaceAnchor, Integer> distances = new HashMap<>();
    private final Map<SurfaceAnchor, SurfaceAnchor> previous = new HashMap<>();
    private final PriorityQueue<Candidate> queue = new PriorityQueue<>(Comparator.comparingLong(Candidate::estimate)
            .thenComparingInt(candidate -> -candidate.distance()).thenComparingInt(candidate -> candidate.surface().x())
            .thenComparingInt(candidate -> candidate.surface().z()).thenComparingInt(candidate -> candidate.surface().y()));
    private SurfaceAnchor expanding;
    private int direction, level;
    private List<SurfaceAnchor> neighbours;
    private PedestrianColumnScan columnScan;
    private PedestrianRouteGeometry.SupportRange expansionRange;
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
        this(geometry, start, List.of(target), observed, reverseEdges, maximumWork);
    }
    PedestrianLocalSearch(PedestrianRouteGeometry geometry, SurfaceAnchor start, Collection<SurfaceAnchor> targets,
                          Consumer<SurfaceAnchor> observed, boolean reverseEdges, long maximumWork) {
        this(geometry, start, targets, observed, reverseEdges, maximumWork, MAX_NODES);
    }
    PedestrianLocalSearch(PedestrianRouteGeometry geometry, SurfaceAnchor start, Collection<SurfaceAnchor> targets,
                          Consumer<SurfaceAnchor> observed, boolean reverseEdges, long maximumWork, int maximumNodes) {
        if (maximumNodes < 1 || maximumNodes > 32_768) throw new IllegalArgumentException("local node bound exceeded");
        this.maximumNodes = maximumNodes;
        if (maximumWork < 1) throw new IllegalArgumentException("positive local probe work required");
        this.geometry = geometry; this.targets = Set.copyOf(targets); this.observed = observed;
        var nativeInput = "rust".equals(System.getProperty("pale_mirror.navigation.backend", "java"))
                ? geometry.nativeInput().filter(input -> input.profile().isPresent()) : Optional.<PedestrianGeometryExport>empty();
        nativeSearch = nativeInput.map(input -> new NativePedestrianLocalSearch(input, start, targets, observed,
                reverseEdges, maximumWork, maximumNodes)).orElse(null);
        goalBounds = GoalBounds.covering(targets);
        this.reverseEdges = reverseEdges; this.maximumWork = maximumWork;
        distances.put(start, 0); queue.add(new Candidate(start, 0, goalBounds.distance(start.x(), start.z())));
    }
    static boolean nearby(SurfaceAnchor start, SurfaceAnchor target) { return distance(start, target) <= 64; }
    /** Attempt the bounded cell search whenever a route could fit its node cap.
     * Distance is not CPU urgency; the fairness lanes keep their separate policy.
     * Exhausting this optimistic search still falls through to the regional graph. */
    static boolean canAttempt(SurfaceAnchor start, SurfaceAnchor target) { return distance(start, target) < MAX_NODES; }
    void rebase(PedestrianRouteGeometry geometry) { this.geometry = geometry; if (nativeSearch != null) nativeSearch.rebase(geometry); }
    int advance(int budget, BooleanSupplier mayContinue) {
        if (nativeSearch != null) return nativeSearch.advance(budget, mayContinue);
        int work = 0;
        while (work < budget && !finished && mayContinue.getAsBoolean()) {
            if (workUnits == maximumWork) { finished = true; break; }
            work++; workUnits++;
            if (expanding == null) {
                if (queue.isEmpty()) { exhausted = true; finished = true; break; }
                if (distances.size() >= maximumNodes) { finished = true; break; }
                var candidate = queue.remove();
                if (candidate.distance() != distances.get(candidate.surface())) continue;
                observed.accept(candidate.surface());
                var levels = geometry.surfacesAt(candidate.surface().x(), candidate.surface().z());
                if (!levels.contains(candidate.surface()) && !geometry.supportExcluded(candidate.surface())) unknown = true;
                if (!geometry.clearanceKnown(candidate.surface())) { recordUnknown(candidate.surface()); continue; }
                if (levels.size() > PedestrianRegionBuild.MAX_SURFACES) { finished = true; break; }
                if (levels.stream().distinct().count() != levels.size())
                    throw new IllegalArgumentException("local navigation column contains duplicate levels");
                if (!levels.contains(candidate.surface()) || geometry.blocked(candidate.surface())) continue;
                if (targets.contains(candidate.surface()) && geometry.clearanceKnown(candidate.surface())
                        && !geometry.supportExcluded(candidate.surface())) {
                    var reverse = new ArrayList<SurfaceAnchor>(); var cursor = candidate.surface();
                    while (cursor != null) { reverse.add(cursor); cursor = previous.get(cursor); }
                    if (!reverseEdges) Collections.reverse(reverse);
                    result = List.copyOf(reverse); finished = true; break;
                }
                expanding = candidate.surface(); expansionRange = geometry.potentialSupportRange(expanding, reverseEdges); direction = level = 0; neighbours = null;
                columnScan = null;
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
                columnScan = new PedestrianColumnScan(geometry, x, z);
                recordMissing(PedestrianTransitionKnowledge.missingColumn(geometry, expanding, x, z, reverseEdges));
                neighbours = new ArrayList<>(); level = 0;
                if (columnScan.limited()) { finished = true; break; }
                continue;
            }
            if (columnScan != null) {
                if (!columnScan.finished()) {
                    var surface = columnScan.step(geometry, candidate -> {
                        if (!geometry.clearanceKnown(candidate)) {
                            var edge = reverseEdges ? geometry.transitionKnowledge(candidate, expanding) : geometry.transitionKnowledge(expanding, candidate);
                            if (edge.state() == PedestrianTransitionKnowledge.State.UNKNOWN) recordMissing(edge.missing());
                        }
                    }, candidate -> expansionRange.contains(candidate.y()));
                    if (surface != null) neighbours.add(surface);
                    if (columnScan.limited()) { finished = true; break; }
                    continue;
                }
                neighbours.sort(Comparator.comparingInt(SurfaceAnchor::y)); columnScan = null;
            }
            if (level == neighbours.size()) { direction++; neighbours = null; continue; }
            var next = neighbours.get(level++);
            if (next.x() != x || next.z() != z) throw new IllegalArgumentException("local navigation returned a foreign column");
            if (!bounds.contains(next.support())) continue;
            var edge = reverseEdges ? geometry.transitionKnowledge(next, expanding) : geometry.transitionKnowledge(expanding, next);
            if (edge.state() == PedestrianTransitionKnowledge.State.UNKNOWN) { recordMissing(edge.missing()); continue; }
            if (edge.state() != PedestrianTransitionKnowledge.State.OPEN) continue;
            int cost = distances.get(expanding) + (reverseEdges
                    ? geometry.traversalCost(next, expanding) : geometry.traversalCost(expanding, next));
            if (cost >= distances.getOrDefault(next, Integer.MAX_VALUE)) continue;
            if (!distances.containsKey(next) && distances.size() == maximumNodes) { finished = true; break; }
            distances.put(next, cost); previous.put(next, expanding);
            queue.add(new Candidate(next, cost, cost + goalBounds.distance(next.x(), next.z())));
        }
        // A shortcut's cost bound is not exhaustion of its known component.
        // The full regional search remains responsible for the route outcome.
        if (workUnits == maximumWork) finished = true;
        return work;
    }
    long workUnits() { return nativeSearch == null ? workUnits : nativeSearch.workUnits(); }
    int nodeCount() { return nativeSearch == null ? distances.size() : nativeSearch.nodeCount(); }
    /** The bounding rectangle gives a constant-cost lower bound for A*. */
    record GoalBounds(int minX, int maxX, int minZ, int maxZ) {
        static GoalBounds covering(Collection<SurfaceAnchor> goals) {
            int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
            int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
            for (var goal : goals) {
                minX = Math.min(minX, goal.x());
                maxX = Math.max(maxX, goal.x());
                minZ = Math.min(minZ, goal.z());
                maxZ = Math.max(maxZ, goal.z());
            }
            return new GoalBounds(minX, maxX, minZ, maxZ);
        }
        GoalBounds tiles() {
            int side = PedestrianRegion.SIDE;
            return new GoalBounds(Math.floorDiv(minX, side), Math.floorDiv(maxX, side),
                    Math.floorDiv(minZ, side), Math.floorDiv(maxZ, side));
        }
        long distance(int x, int z) {
            return Math.max(0, Math.max((long) minX - x, (long) x - maxX))
                    + Math.max(0, Math.max((long) minZ - z, (long) z - maxZ));
        }
    }
    private static long distance(SurfaceAnchor from, SurfaceAnchor to) {
        return Math.abs((long) from.x() - to.x()) + Math.abs((long) from.z() - to.z());
    }
    boolean finished() { return nativeSearch == null ? finished : nativeSearch.finished(); }
    boolean disconnected() { return nativeSearch == null ? exhausted && !unknown : nativeSearch.disconnected(); }
    boolean reverseEdges() { return reverseEdges; }
    Set<SurfaceAnchor> reached() { return nativeSearch == null ? Set.copyOf(distances.keySet()) : nativeSearch.reached(); }
    boolean knowledgeBlocked() { return nativeSearch == null ? exhausted && unknown : nativeSearch.knowledgeBlocked(); }
    Set<io.farfrontier.palemirror.frontier.v3.model.BlockPosition> missingGeometry() { return nativeSearch == null ? Set.copyOf(missing) : nativeSearch.missingGeometry(); }
    private void recordUnknown(SurfaceAnchor surface) {
        var facts = geometry.missingGeometry(surface);
        if (facts.isEmpty()) facts = Set.of(surface.support());
        recordMissing(facts);
    }
    private void recordMissing(Set<io.farfrontier.palemirror.frontier.v3.model.BlockPosition> facts) {
        if (facts.isEmpty()) return;
        unknown = true;
        // A bounded observation window can be filled in successive publications.
        // A partial demand never becomes a claim that the remainder is known.
        for (var fact : facts.stream().sorted(Comparator.comparingInt(io.farfrontier.palemirror.frontier.v3.model.BlockPosition::x)
                .thenComparingInt(io.farfrontier.palemirror.frontier.v3.model.BlockPosition::y)
                .thenComparingInt(io.farfrontier.palemirror.frontier.v3.model.BlockPosition::z)).toList()) {
            if (missing.size() == 512) break;
            missing.add(fact); observed.accept(new SurfaceAnchor(fact));
        }
    }
    List<SurfaceAnchor> result() { return nativeSearch == null ? result : nativeSearch.result(); }
    @Override public void close() { if (nativeSearch != null) nativeSearch.close(); }
}
