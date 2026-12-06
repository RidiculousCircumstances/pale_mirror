package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCollisionView;
import java.util.*;

/** Explicit local-place query. The plan proposes corridors; the source remains
 * the sole collision, body, access and unknown-geometry authority. */
public final class PedestrianPlaceGeometry implements PedestrianRouteGeometry {
    private final PedestrianRouteGeometry source;
    final PedestrianPlaceNetwork places;
    private final Optional<Settlement> declarations;
    private final Optional<PedestrianGeometryRevision> revision;
    private record Scope(Object source, PedestrianPlaceNetwork places) { }
    public static PedestrianPlaceGeometry in(Settlement settlement, PedestrianRouteGeometry source) {
        return new PedestrianPlaceGeometry(source, PedestrianPlaceNetwork.of(settlement), Optional.of(settlement));
    }
    PedestrianPlaceGeometry(PedestrianRouteGeometry source, PedestrianPlaceNetwork places) {
        this(source, places, Optional.empty());
    }
    private PedestrianPlaceGeometry(PedestrianRouteGeometry source, PedestrianPlaceNetwork places, Optional<Settlement> declarations) {
        this.declarations = declarations;
        this.source = Objects.requireNonNull(source); this.places = Objects.requireNonNull(places);
        revision = source.regionalRevision().map(value -> value.inScope(new Scope(value.scope(), places)));
    }
    PedestrianRouteGeometry source() { return source; }
    @Override public Optional<PedestrianGeometryExport> nativeInput() {
        return source.nativeInput().map(raw -> declarations.map(raw::withPlaces).orElse(raw));
    }
    @Override public Optional<PedestrianKnownRegionCoverage> knownRegionCoverage() { return source.knownRegionCoverage(); }
    @Override public Object version() { return revision.<Object>map(value -> value).orElseGet(() -> new Scope(source.version(), places)); }
    @Override public Optional<PedestrianGeometryRevision> regionalRevision() { return revision; }
    @Override public PedestrianRouteGeometry sharedGeometry() { return new PedestrianPlaceGeometry(source.sharedGeometry(), places, declarations); }
    @Override public Optional<SurfaceAnchor> departureSupport() { return source.departureSupport(); }
    @Override public WorldBounds bounds() { return source.bounds(); }
    @Override public SurfaceAnchor supportAt(int x, int z) { return source.supportAt(x, z); }
    @Override public List<SurfaceAnchor> surfacesAt(int x, int z) { return source.surfacesAt(x, z); }
    @Override public boolean supportColumnKnown(int x, int z) { return source.supportColumnKnown(x, z); }
    @Override public boolean knowsSupport(SurfaceAnchor at) { return source.knowsSupport(at); }
    @Override public boolean blocked(SurfaceAnchor at) { return source.blocked(at); }
    @Override public boolean supportExcluded(SurfaceAnchor at) { return source.supportExcluded(at); }
    @Override public boolean supportAvailable(SurfaceAnchor at) { return source.supportAvailable(at); }
    @Override public boolean clearBody(SurfaceAnchor at) { return source.clearBody(at); }
    @Override public boolean clearStation(SurfaceAnchor at) { return source.clearStation(at); }
    @Override public boolean clearanceKnown(SurfaceAnchor at) { return source.clearanceKnown(at); }
    @Override public Set<BlockPosition> missingGeometry(SurfaceAnchor at) { return source.missingGeometry(at); }
    @Override public boolean blockKnown(BlockPosition point) { return source.blockKnown(point); }
    @Override public Optional<NavigationCollisionView> collisions() { return source.collisions(); }
    @Override public int traversalPenalty(SurfaceAnchor at) { return source.traversalPenalty(at); }
    @Override public int traversalCost(SurfaceAnchor from, SurfaceAnchor to) { return source.traversalCost(from, to); }
    @Override public SupportRange potentialSupportRange(SurfaceAnchor at, boolean reverse) { return source.potentialSupportRange(at, reverse); }
    @Override public boolean potentialTransition(SurfaceAnchor from, SurfaceAnchor to) { return source.potentialTransition(from, to); }
    @Override public Set<BlockPosition> missingColumnGeometry(SurfaceAnchor at, int x, int z, boolean reverse) { return source.missingColumnGeometry(at, x, z, reverse); }
    @Override public Set<BlockPosition> missingTransitionGeometry(SurfaceAnchor from, SurfaceAnchor to) { return source.missingTransitionGeometry(from, to); }
    @Override public boolean canTraverse(SurfaceAnchor from, SurfaceAnchor to) { return source.canTraverse(from, to); }
}
