package io.farfrontier.palemirror.frontier.v3.model.combat;

import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.WorldBounds;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteGeometry;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteRequest;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** The existing pedestrian search treats the observed attacker as a local obstacle and prices exposure. */
public final class EvasionRouteGeometry implements PedestrianRouteGeometry {
    private record ThreatArea(SurfaceAnchor departure, SurfaceAnchor attacker, WorldBounds bounds) { }
    private record Version(Object terrain, ThreatArea threat) { }
    private final PedestrianRouteGeometry terrain;
    private final ThreatArea threat;
    private final Version version;
    private final Optional<PedestrianGeometryRevision> revision;
    private final double departureDistance;

    public static PedestrianRouteRequest apply(PedestrianRouteRequest request, SurfaceAnchor attacker, WorldBounds area) {
        var source = request.geometry().bounds();
        int x = Math.max(area.minX(), source.minX()), z = Math.max(area.minZ(), source.minZ());
        var bounds = new WorldBounds(x, z, Math.min(area.maxXExclusive(), source.maxXExclusive()) - x,
                Math.min(area.maxZExclusive(), source.maxZExclusive()) - z);
        return request.readdress(new EvasionRouteGeometry(request.geometry(), new ThreatArea(request.start(), attacker, bounds)));
    }
    private EvasionRouteGeometry(PedestrianRouteGeometry terrain, ThreatArea threat) {
        this.terrain = terrain;
        this.threat = threat;
        this.departureDistance = EvasionDestinations.distance(threat.departure(), threat.attacker());
        this.version = new Version(terrain.version(), threat);
        this.revision = terrain.regionalRevision().map(base -> new PedestrianGeometryRevision(new Version(base.scope(), threat),
                new Version(base.geometryScope(), threat), base.baseline(), base.revisions()).publishedAt(base.publicationOrder()));
    }
    @Override public Object version() { return version; }
    @Override public Optional<PedestrianGeometryRevision> regionalRevision() { return revision; }
    @Override public WorldBounds bounds() { return threat.bounds(); }
    @Override public SurfaceAnchor supportAt(int x, int z) { return terrain.supportAt(x, z); }
    @Override public List<SurfaceAnchor> surfacesAt(int x, int z) { return terrain.surfacesAt(x, z); }
    @Override public boolean supportColumnKnown(int x, int z) { return terrain.supportColumnKnown(x, z); }
    @Override public boolean knowsSupport(SurfaceAnchor surface) { return terrain.knowsSupport(surface); }
    @Override public boolean clearanceKnown(SurfaceAnchor surface) { return terrain.clearanceKnown(surface); }
    @Override public Set<BlockPosition> missingGeometry(SurfaceAnchor surface) { return terrain.missingGeometry(surface); }
    @Override public boolean blockKnown(BlockPosition position) { return terrain.blockKnown(position); }
    @Override public boolean blocked(SurfaceAnchor surface) { return exposed(surface) || terrain.blocked(surface); }
    @Override public boolean supportExcluded(SurfaceAnchor surface) { return exposed(surface) || terrain.supportExcluded(surface); }
    @Override public boolean clearBody(SurfaceAnchor surface) { return terrain.clearBody(surface); }
    @Override public boolean supportAvailable(SurfaceAnchor surface) { return !exposed(surface) && terrain.supportAvailable(surface); }
    @Override public boolean clearStation(SurfaceAnchor surface) { return !exposed(surface) && terrain.clearStation(surface); }
    @Override public java.util.Set<io.farfrontier.palemirror.frontier.v3.model.BlockPosition> missingColumnGeometry(SurfaceAnchor reached, int x, int z, boolean reverse) { return terrain.missingColumnGeometry(reached, x, z, reverse); }
    @Override public SupportRange potentialSupportRange(SurfaceAnchor reached, boolean reverse) { return terrain.potentialSupportRange(reached, reverse); }
    @Override public boolean potentialTransition(SurfaceAnchor from, SurfaceAnchor to) { return !exposed(from) && !exposed(to) && terrain.potentialTransition(from, to); }
    @Override public Set<BlockPosition> missingTransitionGeometry(SurfaceAnchor from, SurfaceAnchor to) { return terrain.missingTransitionGeometry(from, to); }
    @Override public boolean canTraverse(SurfaceAnchor from, SurfaceAnchor to) {
        return !exposed(from) && !exposed(to) && terrain.canTraverse(from, to);
    }
    @Override public int traversalCost(SurfaceAnchor from, SurfaceAnchor to) {
        var approach = Math.max(0.0, departureDistance - EvasionDestinations.distance(to, threat.attacker()));
        return Math.addExact(terrain.traversalCost(from, to), (int) Math.ceil(4 * approach));
    }
    private boolean exposed(SurfaceAnchor surface) {
        return !bounds().contains(surface.support()) || !EvasionDestinations.avoidsAttacker(threat.departure(), surface, threat.attacker());
    }
}
