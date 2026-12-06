package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import java.util.*;

/** A hard horizontal search scope over an existing immutable geometry; no copied world or new planner. */
public final class BoundedPedestrianGeometry implements PedestrianRouteGeometry {
    private final PedestrianRouteGeometry source;
    private final WorldBounds bounds;
    private final Optional<PedestrianGeometryRevision> revision;
    private final Object version;
    public BoundedPedestrianGeometry(PedestrianRouteGeometry source, WorldBounds bounds) {
        this.source = Objects.requireNonNull(source); this.bounds = Objects.requireNonNull(bounds);
        revision = source.regionalRevision().flatMap(original -> {
            long regions = ((long) ((bounds.maxXExclusive() - 1) >> 4) - (bounds.minX() >> 4) + 1)
                    * (((long) (bounds.maxZExclusive() - 1) >> 4) - (bounds.minZ() >> 4) + 1);
            if (regions > PedestrianGeometryRevision.MAX_REGIONS) return Optional.empty();
            var dependencies = new HashSet<PedestrianGeometryRevision.Region>();
            for (int x = bounds.minX() >> 4; x <= (bounds.maxXExclusive() - 1) >> 4; x++)
                for (int z = bounds.minZ() >> 4; z <= (bounds.maxZExclusive() - 1) >> 4; z++)
                    dependencies.add(new PedestrianGeometryRevision.Region(x, z));
            var local = original.restrictedTo(dependencies);
            return Optional.of(new PedestrianGeometryRevision(List.of(original.scope(), bounds),
                    List.of(original.geometryScope(), bounds), local.baseline(), local.revisions()).publishedAt(original.publicationOrder()));
        });
        version = revision.<Object>map(value -> value).orElseGet(() -> List.of(source.version(), bounds));
    }
    public PedestrianRouteGeometry source() { return source; }
    @Override public WorldBounds bounds() { return bounds; }
    @Override public java.util.Optional<PedestrianGeometryExport> nativeInput() {
        return source.nativeInput().map(raw -> raw.withBounds(bounds));
    }
    @Override public Object version() { return version; }
    @Override public Optional<PedestrianGeometryRevision> regionalRevision() { return revision; }
    @Override public boolean equals(Object other) {
        return this == other || other instanceof BoundedPedestrianGeometry value && bounds.equals(value.bounds) && version.equals(value.version)
                && (revision.isPresent() && value.revision.isPresent() || source.equals(value.source));
    }
    @Override public int hashCode() { return Objects.hash(bounds, version); }
    @Override public SurfaceAnchor supportAt(int x, int z) { return bounds.contains(new BlockPosition(x, 0, z)) ? source.supportAt(x, z) : null; }
    @Override public List<SurfaceAnchor> surfacesAt(int x, int z) { return bounds.contains(new BlockPosition(x, 0, z)) ? source.surfacesAt(x, z) : List.of(); }
    @Override public boolean supportColumnKnown(int x, int z) { return source.supportColumnKnown(x, z); }
    @Override public boolean knowsSupport(SurfaceAnchor at) { return bounds.contains(at.support()) && source.knowsSupport(at); }
    @Override public boolean blocked(SurfaceAnchor at) { return !bounds.contains(at.support()) || source.blocked(at); }
    @Override public boolean supportExcluded(SurfaceAnchor at) { return !bounds.contains(at.support()) || source.supportExcluded(at); }
    @Override public boolean supportAvailable(SurfaceAnchor at) { return bounds.contains(at.support()) && source.supportAvailable(at); }
    @Override public boolean clearBody(SurfaceAnchor at) { return bounds.contains(at.support()) && source.clearBody(at); }
    @Override public boolean clearStation(SurfaceAnchor at) { return bounds.contains(at.support()) && source.clearStation(at); }
    @Override public boolean clearanceKnown(SurfaceAnchor at) { return source.clearanceKnown(at); }
    @Override public Set<BlockPosition> missingGeometry(SurfaceAnchor at) { return source.missingGeometry(at); }
    @Override public boolean blockKnown(BlockPosition position) { return source.blockKnown(position); }
    @Override public Optional<NavigationCollisionView> collisions() { return source.collisions(); }
    @Override public int traversalPenalty(SurfaceAnchor at) { return source.traversalPenalty(at); }
    @Override public int traversalCost(SurfaceAnchor from, SurfaceAnchor to) { return source.traversalCost(from, to); }
    @Override public java.util.Set<io.farfrontier.palemirror.frontier.v3.model.BlockPosition> missingColumnGeometry(SurfaceAnchor reached, int x, int z, boolean reverse) { return source.missingColumnGeometry(reached, x, z, reverse); }
    @Override public SupportRange potentialSupportRange(SurfaceAnchor reached, boolean reverse) { return source.potentialSupportRange(reached, reverse); }
    @Override public boolean potentialTransition(SurfaceAnchor from, SurfaceAnchor to) { return source.potentialTransition(from, to); }
    @Override public java.util.Set<io.farfrontier.palemirror.frontier.v3.model.BlockPosition> missingTransitionGeometry(SurfaceAnchor from, SurfaceAnchor to) { return source.missingTransitionGeometry(from, to); }
    @Override public boolean canTraverse(SurfaceAnchor from, SurfaceAnchor to) {
        return bounds.contains(from.support()) && bounds.contains(to.support()) && source.canTraverse(from, to);
    }
}
