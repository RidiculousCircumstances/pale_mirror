package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorDeparturePose;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import java.util.*;

/** One outward first edge from a real supported pose. The underlying graph and
 * centred station policy remain authoritative everywhere else. */
public final class ObservedDepartureGeometry implements PedestrianRouteGeometry {
    private record Version(Object geometry,ActorDeparturePose pose) { }
    private record Region(Object previous,ActorDeparturePose pose) { }
    private final ProfiledPedestrianGeometry delegate;
    private final UnitNavigationProfile profile;
    private final ActorDeparturePose pose;
    private final NavigationCollisionView collisions;
    private final Object version;
    private final Optional<PedestrianGeometryRevision> revision;
    public ObservedDepartureGeometry(ProfiledPedestrianGeometry delegate,UnitNavigationProfile profile,ActorDeparturePose pose) {
        this.delegate=Objects.requireNonNull(delegate);this.profile=Objects.requireNonNull(profile);this.pose=Objects.requireNonNull(pose);
        collisions=delegate.collisions().orElseThrow();version=new Version(delegate.version(),pose);
        revision=delegate.regionalRevision().map(base->{
            var updates=new HashMap<PedestrianGeometryRevision.Region,Optional<Object>>();
            for(int dx:new int[]{-1,0,1})for(int dz:new int[]{-1,0,1}) {
                var region=new PedestrianGeometryRevision.Region((origin().x()+dx)>>4,(origin().z()+dz)>>4);
                updates.put(region,Optional.of(new Region(base.at(region.x(),region.z()),pose)));
            }
            return new PedestrianGeometryRevision(new Version(base.scope(),pose),base.geometryScope(),base.baseline(),
                    ImmutableRegionMap.copyOf(base.revisions()).with(updates)).publishedAt(base.publicationOrder());
        });
    }
    private SurfaceAnchor origin(){return pose.contact().support();}
    private boolean valid(){return bounds().contains(origin().support()) && delegate.knowsSupport(origin())
            && !delegate.supportExcluded(origin()) && NavigationBodyGeometry.supports(collisions,profile,pose.contact());}
    @Override public Object version(){return version;}
    @Override public Optional<PedestrianGeometryRevision> regionalRevision(){return revision;}
    @Override public Optional<UnitNavigationProfile> navigationProfile() { return delegate.navigationProfile(); }
    @Override public PedestrianRouteGeometry meshGeometry() { return delegate.meshGeometry(); }
    @Override public Optional<NavigationContact> departureContact(SurfaceAnchor start) {
        return start.equals(origin()) && valid() ? Optional.of(pose.contact()) : Optional.empty();
    }
    @Override public java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianKnownRegionCoverage> knownRegionCoverage() { return delegate.knownRegionCoverage(); }
    @Override public WorldBounds bounds(){return delegate.bounds();}
    @Override public OptionalInt uniformSupport(WorldBounds area){return area.contains(origin().support())?OptionalInt.empty():delegate.uniformSupport(area);}
    @Override public SurfaceAnchor supportAt(int x,int z){return delegate.supportAt(x,z);}
    @Override public List<SurfaceAnchor> surfacesAt(int x,int z){return delegate.surfacesAt(x,z);}
    @Override public boolean supportColumnKnown(int x,int z){return delegate.supportColumnKnown(x,z);}
    @Override public boolean supportExcluded(SurfaceAnchor p){return delegate.supportExcluded(p);}
    @Override public boolean blockKnown(BlockPosition p){return delegate.blockKnown(p);}
    @Override public Optional<NavigationCollisionView> collisions(){return delegate.collisions();}
    @Override public boolean clearanceKnown(SurfaceAnchor p){return delegate.clearanceKnown(p);}
    @Override public Set<BlockPosition> missingGeometry(SurfaceAnchor p){return delegate.missingGeometry(p);}
    @Override public boolean blocked(SurfaceAnchor p){return p.equals(origin())?!valid():delegate.blocked(p);}
    @Override public boolean clearBody(SurfaceAnchor p){return p.equals(origin())?valid():delegate.clearBody(p);}
    @Override public boolean supportAvailable(SurfaceAnchor p){return p.equals(origin())?valid():delegate.supportAvailable(p);}
    @Override public boolean clearStation(SurfaceAnchor p){return delegate.clearStation(p);}
    @Override public int traversalPenalty(SurfaceAnchor p){return delegate.traversalPenalty(p);}
    @Override public int traversalCost(SurfaceAnchor from,SurfaceAnchor to){return delegate.traversalCost(from,to);}
    @Override public boolean canProjectPlacement(SurfaceAnchor retained,SurfaceAnchor target){return delegate.canProjectPlacement(retained,target);}
    @Override public boolean canTraverse(SurfaceAnchor from,SurfaceAnchor to){
        if(to.equals(origin()))return false;
        if(!from.equals(origin()))return delegate.canTraverse(from,to);
        if(!valid() || Math.abs((long)from.x()-to.x())+Math.abs((long)from.z()-to.z())!=1
                || !bounds().contains(to.support()) || !delegate.knowsSupport(to) || delegate.blocked(to))return false;
        return delegate.canDepart(pose.contact(),to);
    }
}
