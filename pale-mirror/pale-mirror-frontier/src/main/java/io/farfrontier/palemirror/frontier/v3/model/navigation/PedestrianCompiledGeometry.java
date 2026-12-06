package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCollisionView;
import java.util.*;

/** Local-search view of already compiled connectivity. It does not build or
 * wait for regions. Missing images retain the bounded original geometry path;
 * an individual's first edge and service permissions remain exact. */
final class PedestrianCompiledGeometry implements PedestrianRouteGeometry {
    private final PedestrianRouteGeometry source, shared;
    private final PedestrianRegionCache cache;
    private final SurfaceAnchor departure;
    // Two immutable regional images per local cursor, not a second world cache.
    private PedestrianRegion first, second;
    PedestrianCompiledGeometry(PedestrianRouteGeometry source, PedestrianRegionCache cache) {
        this.source = source; shared = source.sharedGeometry(); this.cache = cache;
        departure = source.departureSupport().orElse(null);
    }
    private PedestrianRegion region(int x, int z) {
        var tile = new PedestrianRegion.Tile(Math.floorDiv(x, PedestrianRegion.SIDE), Math.floorDiv(z, PedestrianRegion.SIDE));
        if (first != null && first.tile.equals(tile)) return first;
        if (second != null && second.tile.equals(tile)) return second;
        var region = cache.completed(source, tile);
        if (region == null && shared != source) region = cache.completed(shared, tile);
        if (region == null || !region.compiled()) return null;
        second = first; first = region; return region;
    }
    private PedestrianRegion region(SurfaceAnchor at) { return region(at.x(), at.z()); }
    private boolean originalColumn(int x, int z) { return departure != null && departure.x() == x && departure.z() == z; }
    /** Compiled facts are an exact Java acceleration, not additional authority.
     * Native evaluation receives the same source facts and access policy. */
    @Override public Optional<PedestrianGeometryExport> nativeInput() { return source.nativeInput(); }
    @Override public Object version() { return source.version(); }
    @Override public Optional<PedestrianGeometryRevision> regionalRevision() { return source.regionalRevision(); }
    @Override public Optional<PedestrianKnownRegionCoverage> knownRegionCoverage() { return source.knownRegionCoverage(); }
    @Override public WorldBounds bounds() { return source.bounds(); }
    @Override public OptionalInt uniformSupport(WorldBounds area) { return source.uniformSupport(area); }
    @Override public SurfaceAnchor supportAt(int x, int z) { return source.supportAt(x, z); }
    @Override public List<SurfaceAnchor> surfacesAt(int x, int z) {
        var region = originalColumn(x, z) ? null : region(x, z);
        return region != null && !region.unknown() ? region.surfaces(Math.floorMod(x, PedestrianRegion.SIDE), Math.floorMod(z, PedestrianRegion.SIDE))
                : source.surfacesAt(x, z);
    }
    @Override public boolean supportColumnKnown(int x, int z) {
        var region = originalColumn(x, z) ? null : region(x, z);
        return region != null && !region.unknown() || source.supportColumnKnown(x, z);
    }
    @Override public boolean knowsSupport(SurfaceAnchor at) {
        var region = at.equals(departure) ? null : region(at);
        return region != null && region.topologyIndex(at) >= 0 || source.knowsSupport(at);
    }
    @Override public boolean blocked(SurfaceAnchor at) {
        var region = at.equals(departure) ? null : region(at);
        return region != null && region.topologyIndex(at) >= 0 ? false : source.blocked(at);
    }
    @Override public boolean clearanceKnown(SurfaceAnchor at) {
        var region = at.equals(departure) ? null : region(at);
        return region != null && region.topologyIndex(at) >= 0 || source.clearanceKnown(at);
    }
    @Override public Set<BlockPosition> missingGeometry(SurfaceAnchor at) { return source.missingGeometry(at); }
    @Override public boolean supportExcluded(SurfaceAnchor at) { return source.supportExcluded(at); }
    @Override public boolean blockKnown(BlockPosition at) { return source.blockKnown(at); }
    @Override public Optional<NavigationCollisionView> collisions() { return source.collisions(); }
    @Override public boolean clearBody(SurfaceAnchor at) { return source.clearBody(at); }
    @Override public boolean clearStation(SurfaceAnchor at) { return source.clearStation(at); }
    @Override public boolean supportAvailable(SurfaceAnchor at) { return source.supportAvailable(at); }
    @Override public boolean canProjectPlacement(SurfaceAnchor from, SurfaceAnchor to) { return source.canProjectPlacement(from, to); }
    @Override public int traversalPenalty(SurfaceAnchor at) {
        var region = region(at); int index = region == null ? -1 : region.topologyIndex(at);
        return index >= 0 ? region.cost(index, index) - 1 : source.traversalPenalty(at);
    }
    @Override public int traversalCost(SurfaceAnchor from, SurfaceAnchor to) { return 1 + traversalPenalty(to); }
    @Override public java.util.Set<io.farfrontier.palemirror.frontier.v3.model.BlockPosition> missingColumnGeometry(SurfaceAnchor reached, int x, int z, boolean reverse) { return source.missingColumnGeometry(reached, x, z, reverse); }
    @Override public SupportRange potentialSupportRange(SurfaceAnchor reached, boolean reverse) { return source.potentialSupportRange(reached, reverse); }
    @Override public boolean potentialTransition(SurfaceAnchor from, SurfaceAnchor to) { return source.potentialTransition(from, to); }
    @Override public java.util.Set<io.farfrontier.palemirror.frontier.v3.model.BlockPosition> missingTransitionGeometry(SurfaceAnchor from, SurfaceAnchor to) { return source.missingTransitionGeometry(from, to); }
    @Override public boolean canTraverse(SurfaceAnchor from, SurfaceAnchor to) {
        if (to.equals(departure)) { cache.localGraphEdge(); return false; }
        if (from.equals(departure)) { cache.localDepartureEdge(); return source.canTraverse(from, to); }
        var a = region(from); var b = region(to);
        if (a != null && a == b) {
            int i = a.topologyIndex(from), j = a.topologyIndex(to);
            if (i >= 0 && j >= 0) { cache.localGraphEdge(); return a.outgoing(i).contains(j); }
        }
        if (a != null && b != null && !a.tile.equals(b.tile)) {
            var portals = cache.completedBoundary(shared, a, b);
            if (portals != null) { cache.localGraphEdge(); return portals.stream().anyMatch(portal -> portal.exit().equals(from) && portal.entrance().equals(to)); }
        }
        cache.localGeometryEdge();
        return source.canTraverse(from, to);
    }
}
