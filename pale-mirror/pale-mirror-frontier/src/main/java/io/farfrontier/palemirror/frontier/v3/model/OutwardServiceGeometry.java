package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteGeometry;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCollisionView;
import java.util.*;

/** Current service permissions constrain edges, never create terrain or admit a visitor. */
final class OutwardServiceGeometry implements PedestrianRouteGeometry {
    private record Version(Object terrain,Set<ServiceAccessBoundary> boundaries) { }
    private final PedestrianRouteGeometry source;
    private final Map<SurfaceAnchor,Set<SurfaceAnchor>> incoming;
    private final Object version;
    private final Optional<PedestrianGeometryRevision> revision;
    private final PedestrianRouteGeometry shared;
    static PedestrianRouteGeometry constrain(PedestrianRouteGeometry source,Set<ServiceAccessBoundary> boundaries) {
        return boundaries.isEmpty()?source:new OutwardServiceGeometry(source,boundaries);
    }
    private OutwardServiceGeometry(PedestrianRouteGeometry source,Set<ServiceAccessBoundary> boundaries) {
        this.source=Objects.requireNonNull(source);boundaries=Set.copyOf(boundaries);
        version=new Version(source.version(),boundaries);
        var captured=boundaries;
        revision=source.regionalRevision().map(terrain->new PedestrianGeometryRevision(
                new Version(terrain.scope(),captured),new Version(terrain.geometryScope(),captured),
                terrain.baseline(),terrain.revisions()));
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
        var common = source.sharedGeometry();
        shared = common == source ? this : constrain(common, captured);
    }
    private boolean permits(SurfaceAnchor from,SurfaceAnchor to) {
        var origins=incoming.get(to);return origins==null || origins.contains(from);
    }
    @Override public Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryExport> nativeInput() {
        return source.nativeInput().map(raw -> raw.withIncoming(incoming));
    }
    @Override public Object version() { return version; }
    @Override public PedestrianRouteGeometry sharedGeometry() { return shared; }
    @Override public Optional<SurfaceAnchor> departureSupport() { return source.departureSupport(); }
    // The complete outgoing policy scopes both demand delivery and graph reuse.
    // Passing through terrain-only tokens would lend another caller's permission;
    // omitting revision entirely would lose async results on each rebuilt view.
    @Override public Optional<PedestrianGeometryRevision> regionalRevision() { return revision; }
    // A uniform-plane certificate would bypass the directed edge checks. Absent.
    @Override public java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianKnownRegionCoverage> knownRegionCoverage() { return source.knownRegionCoverage(); }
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
    @Override public java.util.Set<io.farfrontier.palemirror.frontier.v3.model.BlockPosition> missingColumnGeometry(SurfaceAnchor reached, int x, int z, boolean reverse) { return source.missingColumnGeometry(reached, x, z, reverse); }
    @Override public SupportRange potentialSupportRange(SurfaceAnchor reached, boolean reverse) { return source.potentialSupportRange(reached, reverse); }
    @Override public boolean potentialTransition(SurfaceAnchor from, SurfaceAnchor to) { return permits(from, to) && source.potentialTransition(from, to); }
    @Override public Set<BlockPosition> missingTransitionGeometry(SurfaceAnchor from, SurfaceAnchor to) { return source.missingTransitionGeometry(from, to); }
    @Override public boolean canTraverse(SurfaceAnchor from,SurfaceAnchor to) {
        return permits(from,to) && source.canTraverse(from,to);
    }
}
