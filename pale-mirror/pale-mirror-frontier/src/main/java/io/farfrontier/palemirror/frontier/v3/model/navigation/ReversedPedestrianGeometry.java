package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCollisionView;
import java.util.*;

/** Directed connectivity transpose for one destination and interchangeable origins.
 * Node preferences are retained, not a transpose of weighted travel cost. A
 * caller must reverse and validate the witness before using the original path.
 * Raw native policy is deliberately absent: it describes forward transitions. */
public final class ReversedPedestrianGeometry implements PedestrianRouteGeometry {
    private record Scope(Object source) { }
    private final PedestrianRouteGeometry source;
    private final Optional<PedestrianGeometryRevision> revision;
    private final Object version;
    public ReversedPedestrianGeometry(PedestrianRouteGeometry source) {
        this.source=Objects.requireNonNull(source);
        revision=source.regionalRevision().map(before->new PedestrianGeometryRevision(
                new Scope(before.scope()),new Scope(before.geometryScope()),before.baseline(),before.revisions()).publishedAt(before.publicationOrder()));
        version=revision.<Object>map(value->value).orElseGet(()->new Scope(source.version()));
    }
    public PedestrianRouteGeometry source() {return source;}
    @Override public Object version() {return version;}
    @Override public Optional<PedestrianGeometryRevision> regionalRevision() {return revision;}
    @Override public PedestrianRouteGeometry sharedGeometry() {
        var shared=source.sharedGeometry();return shared==source?this:new ReversedPedestrianGeometry(shared);
    }
    @Override public WorldBounds bounds() {return source.bounds();}
    @Override public Optional<PedestrianKnownRegionCoverage> knownRegionCoverage() {return source.knownRegionCoverage();}
    @Override public OptionalInt uniformSupport(WorldBounds area) {return source.uniformSupport(area);}
    @Override public SurfaceAnchor supportAt(int x,int z) {return source.supportAt(x,z);}
    @Override public List<SurfaceAnchor> surfacesAt(int x,int z) {return source.surfacesAt(x,z);}
    @Override public boolean supportColumnKnown(int x,int z) {return source.supportColumnKnown(x,z);}
    @Override public boolean knowsSupport(SurfaceAnchor at) {return source.knowsSupport(at);}
    @Override public boolean blocked(SurfaceAnchor at) {return source.blocked(at);}
    @Override public boolean supportExcluded(SurfaceAnchor at) {return source.supportExcluded(at);}
    @Override public boolean supportAvailable(SurfaceAnchor at) {return source.supportAvailable(at);}
    @Override public boolean clearBody(SurfaceAnchor at) {return source.clearBody(at);}
    @Override public boolean clearStation(SurfaceAnchor at) {return source.clearStation(at);}
    @Override public boolean clearanceKnown(SurfaceAnchor at) {return source.clearanceKnown(at);}
    @Override public boolean blockKnown(BlockPosition at) {return source.blockKnown(at);}
    @Override public Set<BlockPosition> missingGeometry(SurfaceAnchor at) {return source.missingGeometry(at);}
    @Override public Optional<NavigationCollisionView> collisions() {return source.collisions();}
    @Override public int traversalPenalty(SurfaceAnchor at) {return source.traversalPenalty(at);}
    @Override public int traversalCost(SurfaceAnchor from,SurfaceAnchor to) {return source.traversalCost(to,from);}
    @Override public SupportRange potentialSupportRange(SurfaceAnchor at,boolean reverse) {return source.potentialSupportRange(at,!reverse);}
    @Override public boolean potentialTransition(SurfaceAnchor from,SurfaceAnchor to) {return source.potentialTransition(to,from);}
    @Override public Set<BlockPosition> missingColumnGeometry(SurfaceAnchor at,int x,int z,boolean reverse) {return source.missingColumnGeometry(at,x,z,!reverse);}
    @Override public Set<BlockPosition> missingTransitionGeometry(SurfaceAnchor from,SurfaceAnchor to) {return source.missingTransitionGeometry(to,from);}
    @Override public PedestrianTransitionKnowledge transitionKnowledge(SurfaceAnchor from,SurfaceAnchor to) {return source.transitionKnowledge(to,from);}
    @Override public boolean canTraverse(SurfaceAnchor from,SurfaceAnchor to) {return source.canTraverse(to,from);}
    @Override public boolean equals(Object other) {return this==other||other instanceof ReversedPedestrianGeometry value&&version.equals(value.version)&&bounds().equals(value.bounds());}
    @Override public int hashCode() {return Objects.hash(version,bounds());}
}
