package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import java.util.*;
import java.util.function.Predicate;

/** Exact unfinished owner's bounded CPU cursor, independent of shared cache
 * residency. Captures immutable geometry only; current predicates are passed
 * again on every slice. A terminal empty result proves no global disconnection. */
public final class PedestrianOpportunitySearch {
    // The shared optional shortcut keeps its 4096-edge call bound. An owner
    // continuation yields more often: retained progress makes small turns useful.
    private static final int WORK_PER_SLICE = 512;
    public enum Status { FOUND, CONTINUE, EXHAUSTED, CAPACITY, BLOCKED_OR_UNKNOWN }
    public record Slice(Optional<PedestrianRouteReceipt> result, Status status) {
        public Slice {
            Objects.requireNonNull(result); Objects.requireNonNull(status);
            if (result.isPresent() != (status == Status.FOUND)) throw new IllegalArgumentException("opportunity status differs from its proof");
        }
    }
    private final PedestrianRouteGeometry geometry;
    private final SurfaceAnchor start;
    private final int radius;
    private LocalOpportunitySearch.Frontier frontier;
    public PedestrianOpportunitySearch(PedestrianRouteGeometry geometry, SurfaceAnchor start, int radius) {
        if (radius < 1 || radius > 32) throw new IllegalArgumentException("unbounded local opportunity");
        this.geometry = Objects.requireNonNull(geometry); this.start = Objects.requireNonNull(start); this.radius = radius;
        frontier = LocalOpportunitySearch.Frontier.start(start);
    }
    public Slice advance(Predicate<SurfaceAnchor> suitable, Predicate<List<SurfaceAnchor>> allowed) {
        var next = LocalOpportunitySearch.advance(geometry, start, radius, WORK_PER_SLICE, frontier, suitable, allowed);
        frontier = next.frontier();
        Status status = next.result().isPresent() ? Status.FOUND : frontier.saturated() ? Status.CAPACITY
                : !geometry.clearStation(start) ? Status.BLOCKED_OR_UNKNOWN
                : frontier.expanding() == null && frontier.pending().isEmpty() ? Status.EXHAUSTED : Status.CONTINUE;
        return new Slice(next.result(), status);
    }
}
