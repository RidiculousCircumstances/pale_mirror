package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import java.util.*;
import java.util.function.Predicate;

/** Exact unfinished owner's bounded CPU cursor, independent of shared cache
 * residency. Geometry and predicates belong to one captured immutable query;
 * current publication must independently revalidate its result. A terminal
 * empty result proves no global disconnection. */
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
    private final Predicate<SurfaceAnchor> suitable;
    private final Predicate<List<SurfaceAnchor>> allowed;
    private int reviewed;
    private Slice completed;
    public PedestrianOpportunitySearch(PedestrianRouteGeometry geometry, SurfaceAnchor start, int radius,
            Predicate<SurfaceAnchor> suitable,Predicate<List<SurfaceAnchor>> allowed) {
        if (radius < 1 || radius > 32) throw new IllegalArgumentException("unbounded local opportunity");
        this.geometry = Objects.requireNonNull(geometry); this.start = Objects.requireNonNull(start); this.radius = radius;
        this.suitable=Objects.requireNonNull(suitable);this.allowed=Objects.requireNonNull(allowed);
        frontier = LocalOpportunitySearch.Frontier.start(start);
    }
    public Slice advance() {
        if(completed!=null)return completed;
        var next = LocalOpportunitySearch.advanceFixed(geometry,start,radius,WORK_PER_SLICE,frontier,suitable,allowed,reviewed);
        frontier=next.frontier();reviewed=next.reviewed();
        boolean remainingCandidates=reviewed<frontier.visited().size();
        Status status = next.result().isPresent() ? Status.FOUND : remainingCandidates ? Status.CONTINUE
                : frontier.saturated() ? Status.CAPACITY : !geometry.clearStation(start) ? Status.BLOCKED_OR_UNKNOWN
                : frontier.expanding()==null && frontier.pending().isEmpty() ? Status.EXHAUSTED : Status.CONTINUE;
        var result=new Slice(next.result(),status);
        if(status!=Status.CONTINUE)completed=result;
        return result;
    }
}
