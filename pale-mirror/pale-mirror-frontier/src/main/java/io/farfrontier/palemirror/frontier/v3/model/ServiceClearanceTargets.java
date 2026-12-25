package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.navigation.KnownPedestrianNavigation;
import io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Geometry-owned selection of a reachable free target outside a declared service passage. */
public final class ServiceClearanceTargets {
    // Weak identity lookup mirrors ImmutableResultView's exact input identity,
    // but cached exit sets retain only an opaque token, never the reader/world.
    private static final com.google.common.cache.Cache<KnownPedestrianRouteKnowledge, Object> READERS =
            com.google.common.cache.CacheBuilder.newBuilder().maximumSize(64).weakKeys().build();
    private static final ImmutableResultView<ServiceAccessBoundary, Set<SurfaceAnchor>> EGRESSES = new ImmutableResultView<>(64);
    private ServiceClearanceTargets() { }

    public record Selection(SurfaceAnchor surface,
            io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteReceipt access) {
        public Selection {
            java.util.Objects.requireNonNull(surface);
            java.util.Objects.requireNonNull(access);
            if (!access.route().getLast().equals(surface))
                throw new IllegalArgumentException("clearance selection has a foreign route endpoint");
        }
    }

    /** Bounded exit region, independent of any preferred parking destination or activity. */
    public static List<SurfaceAnchor> exits(ServiceAccessBoundary boundary,
            SurfaceAnchor start, KnownPedestrianRouteKnowledge knowledge, Set<SurfaceAnchor> excluded) {
        // A centre/feet-derived HOT position can already be outside the boundary while
        // the body still straddles its raised sill. It is not a standable destination.
        // Keep pursuing the shared region until real supported exit observation wins.
        if (boundary.cleared(start.standingBody())
                && !excluded.contains(start)
                && knowledge.geometry().knowsSupport(start)
                && knowledge.traversable(List.of(start))) return List.of(start);
        return egressRegion(boundary, knowledge).stream().filter(candidate -> !excluded.contains(candidate))
                .sorted(java.util.Comparator
                .comparingInt((SurfaceAnchor surface) -> Math.abs(surface.x() - start.x())
                        + Math.abs(surface.z() - start.z()) + Math.abs(surface.y() - start.y()))
                .thenComparingInt(SurfaceAnchor::x).thenComparingInt(SurfaceAnchor::z)
                .thenComparingInt(SurfaceAnchor::y)).toList();
    }

    /** Declaration-only negative proof: egressRegion visits only cardinal neighbour columns.
     * Height, support and reachability still require its ordinary geometry calculation. */
    public static boolean egressMayContainColumn(ServiceAccessBoundary boundary, TerrainColumn column) {
        return boundary.occupiedSurfaces().stream().anyMatch(occupied ->
                Math.abs((long) occupied.x() - column.x()) + Math.abs((long) occupied.z() - column.z()) == 1);
    }

    /** Immediate escape capacity is passage space, never a waiting/parking reservation. */
    public static Set<SurfaceAnchor> egressRegion(ServiceAccessBoundary boundary,
            KnownPedestrianRouteKnowledge knowledge) {
        // Only immutable supported contacts. Current actors/claims are excluded
        // by exits on every call, and native movement still checks actual access.
        return new EgressSearch(boundary,knowledge).advance(
                io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget.inline()).orElseThrow();
    }
    public static final class EgressSearch {
        private static final int[][] STEPS={{1,0},{-1,0},{0,1},{0,-1}};
        private final ServiceAccessBoundary boundary;
        private final KnownPedestrianRouteKnowledge knowledge;
        private final Object reader;
        private final java.util.Iterator<SurfaceAnchor> occupied;
        private final Set<SurfaceAnchor> candidates=new java.util.HashSet<>();
        private java.util.Iterator<SurfaceAnchor> neighbours=java.util.Collections.emptyIterator();
        private SurfaceAnchor current;
        private int step;
        private Set<SurfaceAnchor> completed;
        public EgressSearch(ServiceAccessBoundary boundary,KnownPedestrianRouteKnowledge knowledge) {
            this.boundary=boundary;this.knowledge=knowledge;occupied=boundary.occupiedSurfaces().iterator();
            reader=READERS.asMap().computeIfAbsent(knowledge,ignored->new Object());
            completed=EGRESSES.find(List.of(reader),boundary).orElse(null);
        }
        public Optional<Set<SurfaceAnchor>> advance(io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget budget) {
            if(completed!=null)return Optional.of(completed);
            while(budget.tryAcquire()) {
                if(neighbours.hasNext()) {
                    var candidate=neighbours.next();
                    if(!candidates.contains(candidate) && boundary.cleared(candidate.standingBody())
                            && knowledge.geometry().canTraverse(current,candidate) && knowledge.traversable(List.of(candidate)))candidates.add(candidate);
                } else if(current!=null && step<STEPS.length) {
                    var offset=STEPS[step++];neighbours=knowledge.surfacesAt(current.x()+offset[0],current.z()+offset[1]).iterator();
                } else if(occupied.hasNext()) {current=occupied.next();step=0;}
                else {
                    completed=EGRESSES.get(List.of(reader),boundary,()->Set.copyOf(candidates));return Optional.of(completed);
                }
            }
            return Optional.empty();
        }
    }

    /** Exclusions reserve final destinations; they do not make walking actors terrain obstacles. */
    public static Optional<SurfaceAnchor> select(ServiceAccessPoint point, SubjectId actorId,
            KnownPedestrianRouteKnowledge knowledge, Set<SurfaceAnchor> excluded) {
        return plannedSelection(point, actorId, knowledge, excluded).map(Selection::surface);
    }

    /** Queue readiness inspects retained evidence only. Missing evidence admits planning, not walking. */
    public static boolean mayPlan(ServiceAccessPoint point, KnownPedestrianRouteKnowledge knowledge,
                                  Set<SurfaceAnchor> excluded) {
        if (knownBlockedStation(point, knowledge)) return false;
        return point.waitingSurfaces().stream().filter(candidate -> admissible(point, candidate, excluded))
                .anyMatch(candidate -> knowledge.planningEvidence(point.station(), candidate)
                        .map(result -> result.status()
                            != io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.NO_PATH)
                        .orElse(true));
    }

    public static void requireSelected(ServiceAccessPoint point, KnownPedestrianRouteKnowledge knowledge,
            Set<SurfaceAnchor> excluded, Selection selected) {
        if (!declaredSelection(point, excluded, selected))
            throw new IllegalArgumentException("clearance selection lost its declared service endpoint");
        knowledge.requireRoute(selected.access().route());
    }

    /** Validate the selected route under today's permissions without acquiring a search. */
    public static boolean selectedAvailable(ServiceAccessPoint point, KnownPedestrianRouteKnowledge knowledge,
            Set<SurfaceAnchor> excluded, Selection selected) {
        if (!declaredSelection(point, excluded, selected)) return false;
        try { return knowledge.supportsPath(
                io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianPathProof.from(selected.access().route())); }
        catch (KnownPedestrianNavigation.RouteUnavailable changed) { return false; }
    }
    private static boolean declaredSelection(ServiceAccessPoint point, Set<SurfaceAnchor> excluded, Selection selected) {
        return admissible(point, selected.surface(), excluded)
                && selected.access().route().getFirst().equals(point.station());
    }

    private static boolean admissible(ServiceAccessPoint point, SurfaceAnchor candidate, Set<SurfaceAnchor> excluded) {
        return point.waitingSurfaces().contains(candidate) && point.boundary().cleared(candidate.standingBody())
                && !excluded.contains(candidate);
    }

    /** Retained occupants wait beyond immediate egress, so later visitors can still approach. */
    public static List<SurfaceAnchor> waitingTargets(ServiceAccessPoint point, SurfaceAnchor origin, Set<SurfaceAnchor> excluded) {
        return point.waitingSurfaces().stream().filter(candidate -> admissible(point, candidate, excluded))
                .filter(candidate -> !point.egressSurfaces().contains(candidate))
                .sorted(java.util.Comparator.comparingInt((SurfaceAnchor candidate) -> Math.abs(candidate.x() - origin.x())
                        + Math.abs(candidate.y() - origin.y()) + Math.abs(candidate.z() - origin.z()))
                        .thenComparingInt(SurfaceAnchor::x).thenComparingInt(SurfaceAnchor::z).thenComparingInt(SurfaceAnchor::y)).toList();
    }

    /** The producer serializes bounded candidate searches; unfinished work is never treated as NO_PATH. */
    public static Optional<Selection> plannedSelection(ServiceAccessPoint point, SubjectId actorId,
            KnownPedestrianRouteKnowledge knowledge, Set<SurfaceAnchor> excluded) {
        if (knownBlockedStation(point, knowledge)) return Optional.empty();
        List<SurfaceAnchor> candidates = point.waitingSurfaces();
        if (candidates.isEmpty()) return Optional.empty();
        var local = io.farfrontier.palemirror.frontier.v3.model.navigation.KnownLocalAccess.nearest(
                knowledge.geometry(), point.station(), candidates.stream().filter(candidate -> admissible(point,candidate,excluded))
                        .collect(java.util.stream.Collectors.toUnmodifiableSet()), 16);
        if (local.isPresent()) return Optional.of(new Selection(local.orElseThrow().route().getLast(),local.orElseThrow()));
        candidates = candidates.stream().sorted(java.util.Comparator
                .comparingInt((SurfaceAnchor candidate) -> Math.abs(candidate.y() - point.station().y()))
                .thenComparingLong(candidate -> candidate.manhattanDistance(point.station()))
                .thenComparingInt(SurfaceAnchor::x).thenComparingInt(SurfaceAnchor::z)).toList();
        for (int offset = 0; offset < candidates.size(); offset++) {
            SurfaceAnchor candidate = candidates.get(offset);
            if (!admissible(point, candidate, excluded)) continue;
            MovementOrder order = new MovementOrder(actorId, actorId, 0, 1L, List.of(candidate),
                    TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.EXACT_STATION);
            try {
                var route = knowledge.plannedPath(point.station(), order);
                return Optional.of(new Selection(candidate,
                        new io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteReceipt(route)));
            } catch (KnownPedestrianNavigation.RouteUnavailable unavailable) {
                if (unavailable.status() != io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.NO_PATH)
                    throw unavailable;
                // Try another declared target; never invent support or force admission.
            }
        }
        return Optional.empty();
    }

    /** A known closed service origin cannot feed an executable exit. Unknown geometry
     * still enters ordinary planning; this check neither searches nor grants access. */
    private static boolean knownBlockedStation(ServiceAccessPoint point, KnownPedestrianRouteKnowledge knowledge) {
        return knowledge.geometry().knowsSupport(point.station()) && !knowledge.traversable(List.of(point.station()));
    }
}
