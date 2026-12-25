package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Known legal standing contacts around an interaction; no path, arrival or effect permission. */
public final class PedestrianInteractionStations {
    /** Private scan over immutable geometry views. A slice charges columns and individual surfaces. */
    public static final class Search {
        private PedestrianRouteGeometry geometry;
        private final SurfaceAnchor target;
        private final int radius;
        private final Set<SurfaceAnchor> reserved;
        private final List<SurfaceAnchor> result = new ArrayList<>();
        private Iterator<SurfaceAnchor> surfaces = Collections.emptyIterator();
        private int dx, dz;
        private List<SurfaceAnchor> complete;
        public Search(PedestrianRouteGeometry geometry, SurfaceAnchor target, int radius, Set<SurfaceAnchor> reserved) {
            if (radius < 1 || radius > BoundedPedestrianApproach.MAX_RADIUS)
                throw new IllegalArgumentException("interaction station radius exceeds bounded geometry");
            this.geometry = Objects.requireNonNull(geometry); this.target = Objects.requireNonNull(target);
            this.radius = radius; this.reserved = Set.copyOf(reserved); dx = -radius; dz = -radius;
        }
        public Optional<List<SurfaceAnchor>> advance(int budget) {
            if (budget < 1) throw new IllegalArgumentException("empty interaction scan slice");
            return advance(io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget.bounded(budget));
        }
        /** A newer immutable view does not rewind the finite column cursor.
         * Collected points remain advice; consumers recheck their chosen contact. */
        public void rebase(PedestrianRouteGeometry current) {
            if (!geometry.bounds().equals(current.bounds())) throw new IllegalArgumentException("interaction scan changed its world bounds");
            geometry = Objects.requireNonNull(current);
        }
        public Optional<List<SurfaceAnchor>> advance(io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget slice) {
            if (complete != null) return Optional.of(complete);
            while (slice.tryAcquire()) {
                if (surfaces.hasNext()) {
                    var surface = surfaces.next();
                    if (surface.manhattanDistance(target) <= radius && geometry.bounds().contains(surface.support())
                            && geometry.clearanceKnown(surface) && geometry.supportAvailable(surface)
                            && geometry.clearStation(surface) && !reserved.contains(surface)) result.add(surface);
                } else {
                    if (dx > radius) { complete = List.copyOf(result); return Optional.of(complete); }
                    int x = dx, z = dz;
                    if (++dz > radius) { dz = -radius; dx++; }
                    int distance = Math.abs(x) + Math.abs(z);
                    if (distance > 0 && distance <= radius) surfaces = geometry.surfacesAt(target.x() + x, target.z() + z).iterator();
                }
            }
            return Optional.empty();
        }
    }
    private PedestrianInteractionStations() { }
    public static List<SurfaceAnchor> within(PedestrianRouteGeometry geometry, SurfaceAnchor target,
                                             int maximumDistance, Set<SurfaceAnchor> reserved) {
        if(maximumDistance<1 || maximumDistance>BoundedPedestrianApproach.MAX_RADIUS)
            throw new IllegalArgumentException("interaction station radius exceeds bounded geometry");
        var result=new ArrayList<SurfaceAnchor>();
        for(int dx=-maximumDistance;dx<=maximumDistance;dx++) for(int dz=-maximumDistance;dz<=maximumDistance;dz++) {
            if(Math.abs(dx)+Math.abs(dz)==0 || Math.abs(dx)+Math.abs(dz)>maximumDistance)continue;
            for(var surface:geometry.surfacesAt(target.x()+dx,target.z()+dz))
                if(surface.manhattanDistance(target)<=maximumDistance && geometry.bounds().contains(surface.support())
                        && geometry.clearanceKnown(surface) && geometry.supportAvailable(surface) && geometry.clearStation(surface)
                        && !reserved.contains(surface))result.add(surface);
        }
        return List.copyOf(result);
    }
}
