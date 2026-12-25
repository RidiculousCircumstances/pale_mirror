package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.WorldBounds;

/** Immutable read-only navigation knowledge. Null support means unknown, never open ground. */
public interface PedestrianRouteGeometry {
    /** Optional raw bulk facts plus explicit body/access policy; never a compiled route graph. */
    default java.util.Optional<PedestrianGeometryExport> nativeInput() { return java.util.Optional.empty(); }
    /** The same body/access geometry without an individual's first-edge pose.
     * A decorator must preserve its own permissions when exposing this view. */
    default PedestrianRouteGeometry sharedGeometry() { return this; }
    default java.util.Optional<SurfaceAnchor> departureSupport() { return java.util.Optional.empty(); }
    /** Derived immutable-world version only: a cache/cancellation token, never execution authority. */
    default Object version() { return this; }
    /** Explicit compatible scope and per-region revisions; absent providers invalidate conservatively. */
    default java.util.Optional<PedestrianGeometryRevision> regionalRevision() { return java.util.Optional.empty(); }
    WorldBounds bounds();
    default java.util.Optional<PedestrianKnownRegionCoverage> knownRegionCoverage() { return java.util.Optional.empty(); }
    /** Optional exact homogeneous region: one dry clear plane and all horizontal
     * edges legal at unit cost for this geometry's declared body. No certificate is inferred. */
    default java.util.OptionalInt uniformSupport(WorldBounds area) { return java.util.OptionalInt.empty(); }

    SurfaceAnchor supportAt(int x, int z);
    /** Positive complete vertical catalogue. Known empty columns are obstacles, not survey requests. */
    default boolean supportColumnKnown(int x, int z) { return false; }
    /** Exact levels, not a heightmap. Empty needs supportColumnKnown to distinguish a known void. */
    default java.util.List<SurfaceAnchor> surfacesAt(int x, int z) {
        var surface = supportAt(x, z);
        return surface == null ? java.util.List.of() : java.util.List.of(surface);
    }
    default boolean knowsSupport(SurfaceAnchor surface) {
        return surfacesAt(surface.x(), surface.z()).contains(surface);
    }
    boolean blocked(SurfaceAnchor surface);
    /** Positive traversal preference only. It never opens a blocked cell or proves a route. */
    default int traversalPenalty(SurfaceAnchor surface) { return 0; }
    default int traversalCost(SurfaceAnchor from, SurfaceAnchor to) { return 1 + traversalPenalty(to); }
    /** Missing current block facts are a wait, not proof that a route is impossible. */
    default boolean clearanceKnown(SurfaceAnchor surface) { return true; }
    /** Missing evidence only; implementations with collision volumes report exact reads. */
    default java.util.Set<io.farfrontier.palemirror.frontier.v3.model.BlockPosition> missingGeometry(SurfaceAnchor surface) {
        return clearanceKnown(surface) ? java.util.Set.of() : java.util.Set.of(surface.support());
    }
    default boolean blockKnown(io.farfrontier.palemirror.frontier.v3.model.BlockPosition position) { return true; }
    default java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCollisionView> collisions() { return java.util.Optional.empty(); }
    /** Positive knowledge that this exact support was removed or forbidden, not missing knowledge. */
    default boolean supportExcluded(SurfaceAnchor surface) { return false; }
    /** Body clearance does not require a floor at the body's intermediate swept height. */
    default boolean clearBody(SurfaceAnchor surface) { return !blocked(surface); }
    /** Support exclusion is separate from a particular reference body's clearance. */
    default boolean supportAvailable(SurfaceAnchor surface) { return !blocked(surface); }
    /** A transit node is not necessarily a place where the complete body can centre. */
    default boolean clearStation(SurfaceAnchor surface) { return !blocked(surface); }
    /** Historical birth origin need not be clear. This edge grants placement geometry, never walking. */
    default boolean canProjectPlacement(SurfaceAnchor retained, SurfaceAnchor target) {
        return Math.abs((long) retained.x() - target.x()) + Math.abs((long) retained.z() - target.z()) == 1
                && Math.abs((long) retained.y() - target.y()) <= 1
                && bounds().contains(target.support()) && knowsSupport(target) && !blocked(target);
    }

    record SupportRange(int minY, int maxY) { public boolean contains(int y) { return y >= minY && y <= maxY; } }
    default SupportRange potentialSupportRange(SurfaceAnchor reached, boolean reverse) {
        return new SupportRange(Math.subtractExact(reached.y(), 1), Math.addExact(reached.y(), 1));
    }
    /** A cheap conservative bound, not a positive edge or a terrain observation. */
    default boolean potentialTransition(SurfaceAnchor from, SurfaceAnchor to) {
        return Math.abs((long) from.x() - to.x()) + Math.abs((long) from.z() - to.z()) == 1
                && potentialSupportRange(from, false).contains(to.y());
    }
    /** Missing catalogue facts in the finite one-hop envelope. Legacy providers
     * declare a nonempty surface catalogue complete; collision providers refine it. */
    default java.util.Set<io.farfrontier.palemirror.frontier.v3.model.BlockPosition> missingColumnGeometry(
            SurfaceAnchor reached, int x, int z, boolean reverse) {
        return surfacesAt(x, z).isEmpty() && !supportColumnKnown(x, z)
                ? java.util.Set.of(new io.farfrontier.palemirror.frontier.v3.model.BlockPosition(x, reached.y(), z)) : java.util.Set.of();
    }
    /** Exact unknown reads for a refused hop whose endpoints are already known. */
    default java.util.Set<io.farfrontier.palemirror.frontier.v3.model.BlockPosition> missingTransitionGeometry(SurfaceAnchor from, SurfaceAnchor to) {
        return java.util.Set.of();
    }
    default PedestrianTransitionKnowledge transitionKnowledge(SurfaceAnchor from, SurfaceAnchor to) {
        return PedestrianTransitionKnowledge.evaluate(this, from, to);
    }

    /** Shared adult-pedestrian edge policy; both endpoints must independently be clear supports.
     * A one-block step also needs the upper body clearance over its lower support.
     * This derived query grants no route, arrival, unknown terrain or execution authority. */
    default boolean canTraverse(SurfaceAnchor from, SurfaceAnchor to) {
        if (Math.abs((long) from.x() - to.x()) + Math.abs((long) from.z() - to.z()) != 1
                || Math.abs((long) from.y() - to.y()) > 1 || blocked(from) || blocked(to)) return false;
        if (from.y() == to.y()) return true;
        SurfaceAnchor lower = from.y() < to.y() ? from : to;
        return clearBody(SurfaceAnchor.at(lower.x(), Math.max(from.y(), to.y()), lower.z()));
    }
}
