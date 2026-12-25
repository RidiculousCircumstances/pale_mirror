package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorDeparturePose;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import java.util.*;

/** One outward first edge from a real supported pose. The underlying graph and
 * centred station policy remain authoritative everywhere else. */
public final class ObservedDepartureGeometry implements PedestrianRouteGeometry {
    private record Version(Object geometry,Object evidence) { }
    private record Region(Object previous,Object evidence) { }
    private final ProfiledPedestrianGeometry delegate;
    private final UnitNavigationProfile profile;
    private final NavigationContact contact;
    private final NavigationCollisionView collisions;
    private final Object version;
    private final Optional<PedestrianGeometryRevision> revision;
    private record Departure(Optional<NavigationContact> contact, Set<BlockPosition> missing) { }
    private volatile Departure departure;
    public ObservedDepartureGeometry(ProfiledPedestrianGeometry delegate,UnitNavigationProfile profile,ActorDeparturePose pose) {
        this(delegate, profile, Objects.requireNonNull(pose).contact(), pose);
    }
    /** A model-owned contact carries no native lease or observation epoch.
     * It receives the same current support/clearance/sweep checks as a physical departure. */
    public ObservedDepartureGeometry(ProfiledPedestrianGeometry delegate, UnitNavigationProfile profile, NavigationContact contact) {
        this(delegate, profile, contact, contact);
    }
    private ObservedDepartureGeometry(ProfiledPedestrianGeometry delegate, UnitNavigationProfile profile,
            NavigationContact contact, Object evidence) {
        this.delegate=Objects.requireNonNull(delegate);this.profile=Objects.requireNonNull(profile);this.contact=Objects.requireNonNull(contact);
        collisions=delegate.collisions().orElseThrow();version=new Version(delegate.version(),evidence);
        revision=delegate.regionalRevision().map(base->{
            var updates=new HashMap<PedestrianGeometryRevision.Region,Optional<Object>>();
            // The profile already versions its full collision halo. Individual
            // first-edge policy changes only this node; seams include BOTH
            // endpoint tile tokens, so neighbouring internal graphs stay shared.
            var region=PedestrianGeometryRevision.Region.at(origin().support());
            updates.put(region,Optional.of(new Region(base.at(region.x(),region.z()),evidence)));
            return new PedestrianGeometryRevision(new Version(base.scope(),evidence),base.geometryScope(),base.baseline(),
                    ImmutableRegionMap.copyOf(base.revisions()).with(updates)).publishedAt(base.publicationOrder());
        });
    }
    private SurfaceAnchor origin(){return contact.support();}
    @Override public Optional<PedestrianGeometryExport> nativeInput() {
        return delegate.nativeInput().map(raw -> raw.withDeparture(contact));
    }
    @Override public PedestrianRouteGeometry sharedGeometry() { return delegate; }
    @Override public Optional<SurfaceAnchor> departureSupport() { return Optional.of(origin()); }
    private boolean valid(){return bounds().contains(origin().support()) && delegate.knowsSupport(origin())
            && !delegate.supportExcluded(origin()) && departure().contact().isPresent();}
    /** Retain the observed horizontal pose. A changed partial block can move
     * its supporting top down, or leave support under another footprint column.
     * This is first-edge geometry, never a new native observation or arrival. */
    private Departure departure() {
        var retained = departure;
        if (retained != null) return retained;
        var missing = new LinkedHashSet<BlockPosition>();
        NavigationCollisionView observed = position -> {
            var cell = collisions.cell(position);
            if (cell.isEmpty()) missing.add(position);
            return cell;
        };
        Optional<NavigationContact> effective;
        if (NavigationBodyGeometry.supports(observed, profile, contact)) effective = Optional.of(contact);
        else effective = NavigationBodyGeometry.contactsAt(observed, delegate::surfacesAt, profile, contact.x(), contact.z()).stream()
                .filter(candidate -> bounds().contains(candidate.support().support()) && delegate.knowsSupport(candidate.support())
                        && !delegate.supportExcluded(candidate.support()))
                .filter(candidate -> Math.abs(candidate.feetY() - contact.feetY()) <= 1e-7
                        || NavigationBodyGeometry.canDescend(observed, profile, contact.x(), contact.feetY(), contact.z(), candidate))
                .max(Comparator.comparingDouble(NavigationContact::feetY));
        // Unknown alternatives do not invalidate a completely proved contact.
        // A refused descent, however, retains precisely the facts it is missing.
        var result = new Departure(effective, effective.isPresent() ? Set.of() : Set.copyOf(missing));
        departure = result;
        return result;
    }
    /** Missing facts belong to the actual footprint, not the blocked centred
     * alternative. Its refusal must wake when these columns become known. */
    private Set<BlockPosition> missingContact() { return departure().missing(); }
    @Override public Object version(){return version;}
    @Override public Optional<PedestrianGeometryRevision> regionalRevision(){return revision;}
    @Override public java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianKnownRegionCoverage> knownRegionCoverage() { return delegate.knownRegionCoverage(); }
    @Override public WorldBounds bounds(){return delegate.bounds();}
    @Override public OptionalInt uniformSupport(WorldBounds area){return area.contains(origin().support())?OptionalInt.empty():delegate.uniformSupport(area);}
    @Override public SurfaceAnchor supportAt(int x,int z){return delegate.supportAt(x,z);}
    @Override public List<SurfaceAnchor> surfacesAt(int x,int z){return delegate.surfacesAt(x,z);}
    @Override public boolean supportColumnKnown(int x,int z){return delegate.supportColumnKnown(x,z);}
    @Override public boolean supportExcluded(SurfaceAnchor p){return delegate.supportExcluded(p);}
    @Override public boolean blockKnown(BlockPosition p){return delegate.blockKnown(p);}
    @Override public Optional<NavigationCollisionView> collisions(){return delegate.collisions();}
    @Override public boolean clearanceKnown(SurfaceAnchor p){return p.equals(origin()) ? missingContact().isEmpty() : delegate.clearanceKnown(p);}
    @Override public Set<BlockPosition> missingGeometry(SurfaceAnchor p){return p.equals(origin()) ? missingContact() : delegate.missingGeometry(p);}
    @Override public boolean blocked(SurfaceAnchor p){return p.equals(origin())?!valid():delegate.blocked(p);}
    @Override public boolean clearBody(SurfaceAnchor p){return p.equals(origin())?valid():delegate.clearBody(p);}
    @Override public boolean supportAvailable(SurfaceAnchor p){return p.equals(origin())?valid():delegate.supportAvailable(p);}
    @Override public boolean clearStation(SurfaceAnchor p){return delegate.clearStation(p);}
    @Override public int traversalPenalty(SurfaceAnchor p){return delegate.traversalPenalty(p);}
    @Override public int traversalCost(SurfaceAnchor from,SurfaceAnchor to){return delegate.traversalCost(from,to);}
    @Override public boolean canProjectPlacement(SurfaceAnchor retained,SurfaceAnchor target){return delegate.canProjectPlacement(retained,target);}
    @Override public java.util.Set<io.farfrontier.palemirror.frontier.v3.model.BlockPosition> missingColumnGeometry(SurfaceAnchor reached, int x, int z, boolean reverse) { return reached.equals(origin()) ? reverse || !valid() ?
        Set.of() : delegate.missingDepartureColumnGeometry(departure().contact().orElseThrow(), x, z) : delegate.missingColumnGeometry(reached, x, z, reverse); }
    @Override public SupportRange potentialSupportRange(SurfaceAnchor reached, boolean reverse) {
        return reached.equals(origin()) && valid() ? delegate.departureSupportRange(departure().contact().orElseThrow(), reverse) : delegate.potentialSupportRange(reached, reverse);
    }
    @Override public boolean potentialTransition(SurfaceAnchor from, SurfaceAnchor to) {
        return !to.equals(origin()) && Math.abs((long) from.x() - to.x()) + Math.abs((long) from.z() - to.z()) == 1
                && potentialSupportRange(from, false).contains(to.y());
    }
    @Override public java.util.Set<io.farfrontier.palemirror.frontier.v3.model.BlockPosition> missingTransitionGeometry(SurfaceAnchor from, SurfaceAnchor to) { return from.equals(origin()) && valid() ?
        delegate.missingDepartureGeometry(departure().contact().orElseThrow(), to) : delegate.missingTransitionGeometry(from, to); }
    @Override public boolean canTraverse(SurfaceAnchor from,SurfaceAnchor to){
        if(to.equals(origin()))return false;
        if(!from.equals(origin()))return delegate.canTraverse(from,to);
        if(!valid() || Math.abs((long)from.x()-to.x())+Math.abs((long)from.z()-to.z())!=1
                || !bounds().contains(to.support()) || !delegate.knowsSupport(to) || delegate.blocked(to))return false;
        return delegate.canDepart(departure().contact().orElseThrow(),to);
    }
}
