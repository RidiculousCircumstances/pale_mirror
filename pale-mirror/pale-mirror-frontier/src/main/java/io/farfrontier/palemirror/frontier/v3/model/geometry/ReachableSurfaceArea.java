package io.farfrontier.palemirror.frontier.v3.model.geometry;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteGeometry;
import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import java.util.*;
import java.util.function.Predicate;

/** Bounded multi-level area discovery through the same edges as walking. Unknown space is never admitted. */
public final class ReachableSurfaceArea {
    public record Result(List<SurfaceAnchor> selected, int examined, boolean exhausted) {
        public Result { selected = List.copyOf(selected); }
    }
    public static Result select(PedestrianRouteGeometry geometry, Collection<SurfaceAnchor> starts,
            SurfaceAnchor origin, int radius, int limit, int budget, Predicate<SurfaceAnchor> suitable) {
        if (radius < 1 || radius > 128 || limit < 1 || budget < 1 || budget > 65536)
            throw new IllegalArgumentException("unbounded surface discovery");
        var order = Comparator.comparingInt(SurfaceAnchor::x).thenComparingInt(SurfaceAnchor::z).thenComparingInt(SurfaceAnchor::y);
        var queue = new ArrayDeque<SurfaceAnchor>(); var seen = new HashSet<SurfaceAnchor>();
        starts.stream().sorted(order).filter(s -> geometry.knowsSupport(s) && geometry.clearanceKnown(s) && !geometry.blocked(s))
                .forEach(s -> { if (seen.add(s)) queue.addLast(s); });
        var selected = new ArrayList<SurfaceAnchor>(); int examined = 0;
        while (!queue.isEmpty() && selected.size() < limit && examined < budget) {
            var current = queue.removeFirst(); examined++;
            if (suitable.test(current)) selected.add(current);
            for (int[] offset : new int[][]{{-1, 0}, {0, -1}, {0, 1}, {1, 0}}) {
                int x = Math.addExact(current.x(), offset[0]), z = Math.addExact(current.z(), offset[1]);
                if (Math.abs((long) x - origin.x()) > radius || Math.abs((long) z - origin.z()) > radius) continue;
                for (var next : geometry.surfacesAt(x, z).stream().sorted(order).toList()) {
                    if (seen.contains(next) || !geometry.bounds().contains(next.support()) || !geometry.clearanceKnown(next)
                            || !geometry.canTraverse(current, next)) continue;
                    seen.add(next); queue.addLast(next);
                }
            }
        }
        return new Result(selected, examined, examined == budget && !queue.isEmpty());
    }
    /** Private CPU continuation over one immutable geometry. No partial result
     * is evidence of either reachability or absence. The work quantum includes
     * seeds, columns and individual neighbours, not just selected cells. */
    public static final class Search {
        private static final Comparator<SurfaceAnchor> ORDER = Comparator.comparingInt(SurfaceAnchor::x)
                .thenComparingInt(SurfaceAnchor::z).thenComparingInt(SurfaceAnchor::y);
        private static final int[][] OFFSETS = {{-1, 0}, {0, -1}, {0, 1}, {1, 0}};
        private final PedestrianRouteGeometry geometry;
        private final SurfaceAnchor origin;
        private final int radius, limit, budget;
        private final Predicate<SurfaceAnchor> suitable;
        private final Iterator<SurfaceAnchor> seeds;
        private final Queue<SurfaceAnchor> queue;
        private final Set<SurfaceAnchor> seen = new HashSet<>();
        private final List<SurfaceAnchor> selected = new ArrayList<>();
        private Iterator<SurfaceAnchor> neighbours = Collections.emptyIterator();
        private SurfaceAnchor current;
        private int examined, offset;
        private Result completed;
        public Search(PedestrianRouteGeometry geometry, Collection<SurfaceAnchor> starts,
                SurfaceAnchor origin, int radius, int limit, int budget, Predicate<SurfaceAnchor> suitable) {
            this(geometry, starts, origin, radius, limit, budget, suitable, null);
        }
        public Search(PedestrianRouteGeometry geometry, Collection<SurfaceAnchor> starts,
                SurfaceAnchor origin, int radius, int limit, int budget, Predicate<SurfaceAnchor> suitable,
                Comparator<SurfaceAnchor> guide) {
            if (radius < 1 || radius > (guide == null ? 128 : 512) || limit < 1 || budget < 1 || budget > 65536)
                throw new IllegalArgumentException("unbounded surface discovery");
            queue = guide == null ? new ArrayDeque<>() : new PriorityQueue<>(guide.thenComparing(ORDER));
            this.geometry = Objects.requireNonNull(geometry); this.origin = Objects.requireNonNull(origin);
            this.radius = radius; this.limit = limit; this.budget = budget; this.suitable = Objects.requireNonNull(suitable);
            seeds = starts.stream().sorted(ORDER).toList().iterator();
        }
        public Optional<Result> advance(int workBudget) {
            if (workBudget < 1) throw new IllegalArgumentException("empty surface search slice");
            return advance(PreparationSliceBudget.bounded(workBudget));
        }
        public Optional<Result> advance(PreparationSliceBudget workBudget) {
            if (completed != null) return Optional.of(completed);
            while (workBudget.tryAcquire()) {
                if (seeds.hasNext()) {
                    var seed = seeds.next();
                    if (geometry.knowsSupport(seed) && geometry.clearanceKnown(seed) && !geometry.blocked(seed) && seen.add(seed))
                        queue.add(seed);
                } else if (neighbours.hasNext()) {
                    var next = neighbours.next();
                    if (!seen.contains(next) && geometry.bounds().contains(next.support()) && geometry.clearanceKnown(next)
                            && geometry.canTraverse(current, next)) { seen.add(next); queue.add(next); }
                } else if (current != null && offset < OFFSETS.length) {
                    var step = OFFSETS[offset++];
                    int x = Math.addExact(current.x(), step[0]), z = Math.addExact(current.z(), step[1]);
                    if (Math.abs((long) x - origin.x()) <= radius && Math.abs((long) z - origin.z()) <= radius)
                        neighbours = geometry.surfacesAt(x, z).stream().sorted(ORDER).toList().iterator();
                } else {
                    current = null;
                    if (queue.isEmpty() || selected.size() >= limit || examined >= budget) {
                        completed = new Result(selected, examined, examined == budget && !queue.isEmpty());
                        return Optional.of(completed);
                    }
                    current = queue.remove(); examined++; offset = 0;
                    if (suitable.test(current)) selected.add(current);
                }
            }
            return Optional.empty();
        }
    }
    private ReachableSurfaceArea() { }
}
