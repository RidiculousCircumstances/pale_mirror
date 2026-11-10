package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteGeometry;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCollisionView;
import java.util.*;

/** Current service permissions constrain edges, never create terrain or admit a visitor. */
final class OutwardServiceGeometry implements PedestrianRouteGeometry {
    private record Version(Object terrain,Set<ServiceAccessBoundary> boundaries) { }
    private final PedestrianRouteGeometry source;
    private final Map<SurfaceAnchor,Set<SurfaceAnchor>> incoming;
    private final Object version;
    static PedestrianRouteGeometry constrain(PedestrianRouteGeometry source,Set<ServiceAccessBoundary> boundaries) {
        return boundaries.isEmpty()?source:new OutwardServiceGeometry(source,boundaries);
    }
    private OutwardServiceGeometry(PedestrianRouteGeometry source,Set<ServiceAccessBoundary> boundaries) {
        this.source=Objects.requireNonNull(source);boundaries=Set.copyOf(boundaries);
        version=new Version(source.version(),boundaries);
        var rules=new HashMap<SurfaceAnchor,Set<SurfaceAnchor>>();
        for(var boundary:boundaries)for(var target:boundary.occupiedSurfaces()) {
            var prior=rules.get(target);
            if(prior==null)rules.put(target,boundary.occupiedSurfaces());
            else {
                var intersection=new HashSet<>(prior);intersection.retainAll(boundary.occupiedSurfaces());
                rules.put(target,Set.copyOf(intersection));
            }
        }
        incoming=Map.copyOf(rules);
    }
    private boolean permits(SurfaceAnchor from,SurfaceAnchor to) {
        var origins=incoming.get(to);return origins==null || origins.contains(from);
    }
    @Override public Object version() { return version; }
    // Terrain-only regional and uniform-plane certificates do not prove these
    // directed permissions. The default absent certificates invalidate conservatively.
    @Override public WorldBounds bounds() { return source.bounds(); }
    @Override public SurfaceAnchor supportAt(int x,int z) { return source.supportAt(x,z); }
    @Override public List<SurfaceAnchor> surfacesAt(int x,int z) { return source.surfacesAt(x,z); }
    @Override public boolean knowsSupport(SurfaceAnchor surface) { return source.knowsSupport(surface); }
    @Override public boolean blocked(SurfaceAnchor surface) { return source.blocked(surface); }
    @Override public int traversalPenalty(SurfaceAnchor surface) { return source.traversalPenalty(surface); }
    @Override public int traversalCost(SurfaceAnchor from,SurfaceAnchor to) { return source.traversalCost(from,to); }
    @Override public boolean clearanceKnown(SurfaceAnchor surface) { return source.clearanceKnown(surface); }
    @Override public Set<BlockPosition> missingGeometry(SurfaceAnchor surface) { return source.missingGeometry(surface); }
    @Override public boolean blockKnown(BlockPosition position) { return source.blockKnown(position); }
    @Override public Optional<NavigationCollisionView> collisions() { return source.collisions(); }
    @Override public boolean supportExcluded(SurfaceAnchor surface) { return source.supportExcluded(surface); }
    @Override public boolean clearBody(SurfaceAnchor surface) { return source.clearBody(surface); }
    @Override public boolean supportAvailable(SurfaceAnchor surface) { return source.supportAvailable(surface); }
    @Override public boolean clearStation(SurfaceAnchor surface) { return source.clearStation(surface); }
    @Override public boolean canProjectPlacement(SurfaceAnchor from,SurfaceAnchor to) {
        return permits(from,to) && source.canProjectPlacement(from,to);
    }
    @Override public boolean canTraverse(SurfaceAnchor from,SurfaceAnchor to) {
        return permits(from,to) && source.canTraverse(from,to);
    }
}
