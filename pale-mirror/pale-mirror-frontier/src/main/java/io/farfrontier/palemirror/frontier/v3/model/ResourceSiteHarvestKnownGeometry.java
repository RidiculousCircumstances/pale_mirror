package io.farfrontier.palemirror.frontier.v3.model;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Field support/occupancy facts shared with the current route provider and legacy route replay. */
public final class ResourceSiteHarvestKnownGeometry {
    private ResourceSiteHarvestKnownGeometry() { }

    public static Set<BlockPosition> occupiedBodies(FrontierBootstrap bootstrap, ResourceSite site) {
        Objects.requireNonNull(bootstrap, "field navigation bootstrap");
        Objects.requireNonNull(site, "field navigation site");
        Set<BlockPosition> blocked = KnownPedestrianRouteKnowledge.staticOccupancy(bootstrap);
        blocked.addAll(site.irrigationSlots());
        // Field supports remain pedestrian surfaces even after their crop outcome changes.
        return blocked;
    }

    /** The real terrain support, except for declared settlement ground and field farmland. */
    public static BoundedPedestrianApproach.SurveyedSurface surveyedSupports(FrontierWorldState state, ResourceSite site) {
        return surveyedSupports(state, site, KnownSiteGeometry.forState(state));
    }
    static BoundedPedestrianApproach.SurveyedSurface surveyedSupports(FrontierWorldState state, ResourceSite site,
            KnownSiteGeometry.View sites) {
        BoundedPedestrianApproach.SurveyedSurface ground = KnownPedestrianGround.forSettlement(state, site.settlementId(), sites);
        Map<Long, SurfaceAnchor> field = new HashMap<>();
        for (BlockPosition crop : site.cropSlots())
            field.put(column(crop.x(), crop.z()), new SurfaceAnchor(crop.offset(0, -1, 0)));
        return new BoundedPedestrianApproach.SurveyedSurface() {
            @Override public boolean excluded(SurfaceAnchor surface) { return ground.excluded(surface); }
            @Override public boolean clearanceKnown(SurfaceAnchor surface) { return ground.clearanceKnown(surface); }
            @Override public boolean supportColumnKnown(int x,int z) { return ground.supportColumnKnown(x,z); }
            @Override public boolean blockKnown(BlockPosition position) { return ground.blockKnown(position); }
            @Override public java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell> collisionAt(BlockPosition position) { return ground.collisionAt(position); }
            @Override public io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationBlockFacts blockFacts(BlockPosition position) { return ground.blockFacts(position); }
            @Override public boolean detailedCollisionAt(int x, int z) { return ground.detailedCollisionAt(x, z); }
            @Override public SurfaceAnchor at(int x, int z) {
                var known = field.get(column(x, z)); return known != null ? known : ground.at(x, z);
            }
            @Override public java.util.List<SurfaceAnchor> surfacesAt(int x, int z) {
                var known = field.get(column(x, z)); var levels = ground.surfacesAt(x, z);
                if (known == null || levels.contains(known)) return levels;
                var merged = new java.util.ArrayList<>(levels); merged.add(known);
                merged.sort(java.util.Comparator.comparingInt(SurfaceAnchor::y)); return java.util.List.copyOf(merged);
            }
        };
    }

    /** Historical traversal decoding has no current road topology; active goals use the state overload. */
    public static BoundedPedestrianApproach.SurveyedSurface surveyedSupports(FrontierBootstrap bootstrap, ResourceSite site) {
        Objects.requireNonNull(bootstrap, "field navigation bootstrap");
        Objects.requireNonNull(site, "field navigation site");
        Map<Long, SurfaceAnchor> fieldSurfaces = new HashMap<>();
        for (BlockPosition crop : site.cropSlots())
            fieldSurfaces.put(column(crop.x(), crop.z()), new SurfaceAnchor(crop.offset(0, -1, 0)));
        Map<TerrainColumn, SurfaceAnchor> localGround = SettlementPedestrianGround.localSupports(bootstrap, site.settlementId());
        return (x, z) -> {
            var known = fieldSurfaces.get(column(x, z));
            return known != null ? known : SettlementPedestrianGround.surveyedSupport(bootstrap, localGround, x, z);
        };
    }

    private static long column(int x, int z) {
        return (Integer.toUnsignedLong(x) << 32) | Integer.toUnsignedLong(z);
    }
}
