package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell;
import io.farfrontier.palemirror.frontier.v3.model.geometry.RegionalBlockMap;
import io.farfrontier.palemirror.frontier.v3.model.geometry.RegionalSurfaceMap;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianKnownRegionCoverage;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRoutePlanning;

import java.util.LinkedHashMap;
import java.util.Map;

/** Composes authored solid surfaces before natural terrain; no task owns a private road datum. */
public final class KnownPedestrianGround {
    private record Roads(RouteTopology topology, ChunkSurfaceIndex surfaces) {}

    // Rebuildable knowledge cache: one current bootstrap identity/road revision, never world state.
    private static FrontierBootstrap cachedBootstrap;
    private static Roads cachedRoads;
    private static ChunkSurfaceIndex bootstrapRoads;
    private static ChunkSurfaceIndex frontierLocal;
    private static final Map<SubjectId, ChunkSurfaceIndex> LOCAL = new LinkedHashMap<>();
    private static final ImmutableResultView<
                    String,
                    java.util.Set<
                            io.farfrontier.palemirror.frontier.v3.model.navigation
                                    .PedestrianGeometryRevision.Region>>
            SURVEYS = new ImmutableResultView<>(4);
    private static final int MAX_COVERAGE_REGIONS = 65_536;
    private static final BoundedValueMemo<java.util.Set<Region>, PedestrianKnownRegionCoverage>
            COVERAGE = new BoundedValueMemo<>(4);
    // Immutable coverage is shared across thread-confined ground/body views.
    // The exact producer inputs change independently of passage or worker scopes.
    private static final ImmutableResultView<String, java.util.Optional<PedestrianKnownRegionCoverage>>
            COVERAGE_PROJECTIONS = new ImmutableResultView<>(16);
    private static final ImmutableInputView<BoundedPedestrianApproach.SurveyedSurface>
            FRONTIER_VIEWS = new ImmutableInputView<>();
    private static final ImmutableInputView<BoundedPedestrianApproach.SurveyedSurface>
            BOOTSTRAP_VIEWS = new ImmutableInputView<>();
    private static final KnownSiteGeometry.View EMPTY_SITES =
            new KnownSiteGeometry.View(Map.of(), java.util.Set.of(), java.util.Set.of());
    private static final ImmutableInputView<
                    io.farfrontier.palemirror.frontier.v3.model.geometry.RegionalBlockSet>
            UNKNOWN = new ImmutableInputView<>();

    private KnownPedestrianGround() {}
    /** Read-only completed projection accounting; reading it starts no work. */
    public static Map<String, Object> projectionCacheDiagnostic() { return RetainedNavigationGeometry.diagnostic(); }

    public static BoundedPedestrianApproach.SurveyedSurface forSettlement(
            FrontierWorldState state, SubjectId settlementId) {
        return forSettlement(state, settlementId, KnownSiteGeometry.forState(state));
    }

    static BoundedPedestrianApproach.SurveyedSurface forSettlement(
            FrontierWorldState state, SubjectId settlementId, KnownSiteGeometry.View sites) {
        return KnownSpatialGeometry.forState(state)
                .overlay(
                        restricted(
                                state,
                                RetainedNavigationGeometry.overlay(
                                        layered(
                                                state.bootstrap(),
                                                roads(state.bootstrap(), state.routeTopology()),
                                                local(state.bootstrap(), settlementId),
                                                sites),
                                        state.navigationGeometry(),
                                        sites.retainedBlocks())));
    }

    /** Immutable admission/hydration datum, using the same authored-ground policy. */
    public static BoundedPedestrianApproach.SurveyedSurface forBootstrap(
            FrontierBootstrap bootstrap) {
        return frontierSurvey(bootstrap, bootstrapRoads(bootstrap));
    }

    /** Authored work-site admission uses current roads without inventing a staging floor. */
    public static BoundedPedestrianApproach.SurveyedSurface forBootstrap(
            FrontierBootstrap bootstrap, RouteTopology topology) {
        return frontierSurvey(bootstrap, roads(bootstrap, topology));
    }

    /** Cross-settlement movement uses all authored local floors, not one origin's datum. */
    public static BoundedPedestrianApproach.SurveyedSurface forFrontier(FrontierWorldState state) {
        return forFrontier(state, KnownSiteGeometry.forState(state));
    }

    static BoundedPedestrianApproach.SurveyedSurface forFrontier(
            FrontierWorldState state, KnownSiteGeometry.View sites) {
        var spatial = KnownSpatialGeometry.forState(state);
        return FRONTIER_VIEWS.get(
                java.util.List.of(
                        state.bootstrap(),
                        state.routeTopology(),
                        sites,
                        state.navigationGeometry(),
                        state.physicalDeltas(),
                        spatial),
                () ->
                        withCoverage(state, sites, spatial,
                                spatial.overlay(
                                        restricted(
                                                state,
                                                RetainedNavigationGeometry.overlay(
                                                        layered(
                                                                state.bootstrap(),
                                                                roads(state.bootstrap(), state.routeTopology()),
                                                                frontierLocal(state.bootstrap()), sites),
                                                        state.navigationGeometry(), sites.retainedBlocks())))));
    }

    /** All added-support providers contribute an upper bound. This deliberately
     * ignores obstacles, permissions and heights, so it can only reject a gap
     * in retained knowledge. Labels are built lazily by the query worker, shared
     * by all passage/body views of this captured frontier datum. */
    private static BoundedPedestrianApproach.SurveyedSurface withCoverage(
            FrontierWorldState state, KnownSiteGeometry.View sites, KnownSpatialGeometry.Composite spatial,
            BoundedPedestrianApproach.SurveyedSurface ground) {
        if (state.bootstrap().terrain().surveyedTerrain().isEmpty()) return ground;
        var terrain = state.bootstrap().terrain().surveyedTerrain().orElseThrow();
        var roads = roads(state.bootstrap(), state.routeTopology());
        var local = frontierLocal(state.bootstrap());
        var cells = state.navigationGeometry().cells();
        var supports = sites.supports();
        var retained = sites.retainedBlocks();
        var inputs = java.util.List.<Object>of(terrain, roads, local, supports, retained, cells, spatial);
        var coverage = com.google.common.base.Suppliers.memoize(() ->
                COVERAGE_PROJECTIONS.get(inputs, "frontier-support", () -> {
                    var regions = new java.util.HashSet<>(terrain.tiles().keySet());
                    regions.addAll(roads.regions()); regions.addAll(local.regions());
                    regions.addAll(RegionalSurfaceMap.copyOf(supports).regions());
                    regions.addAll(RegionalBlockMap.copyOf(retained).regions());
                    regions.addAll(RegionalBlockMap.copyOf(cells).regions());
                    regions.addAll(spatial.potentialSupportRegions());
                    var envelope = java.util.Collections.unmodifiableSet(regions);
                    return regions.size() > MAX_COVERAGE_REGIONS
                            ? java.util.Optional.<PedestrianKnownRegionCoverage>empty()
                            : java.util.Optional.of(COVERAGE.get(envelope, () -> new PedestrianKnownRegionCoverage(envelope)));
                }));
        return new BoundedPedestrianApproach.SurveyedSurface() {
            private volatile java.util.Optional<PedestrianKnownRegionCoverage> ready;
            @Override public java.util.Optional<PedestrianKnownRegionCoverage> knownRegionCoverage() {
                var published = ready;
                if (published != null) return published;
                if (!PedestrianRoutePlanning.preparing()) return java.util.Optional.empty();
                published = coverage.get(); ready = published; return published;
            }
            @Override public java.util.OptionalInt uniformSupport(WorldBounds area) { return ground.uniformSupport(area); }
            @Override public SurfaceAnchor at(int x, int z) { return ground.at(x, z); }
            @Override public java.util.List<SurfaceAnchor> surfacesAt(int x, int z) { return ground.surfacesAt(x, z); }
            @Override public boolean excluded(SurfaceAnchor surface) { return ground.excluded(surface); }
            @Override public boolean supportColumnKnown(int x,int z) { return ground.supportColumnKnown(x,z); }
            @Override public boolean blockKnown(BlockPosition position) { return ground.blockKnown(position); }
            @Override public boolean clearanceKnown(SurfaceAnchor surface) { return ground.clearanceKnown(surface); }
            @Override public java.util.Optional<NavigationCell> collisionAt(BlockPosition position) { return ground.collisionAt(position); }
            @Override public boolean detailedCollisionAt(int x, int z) { return ground.detailedCollisionAt(x, z); }
            @Override public io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationBlockFacts blockFacts(BlockPosition position) { return ground.blockFacts(position); }
        };
    }

    /**
     * Explicit public floor datum for retained two-dimensional consumers, validated against current
     * multi-level facts.
     */
    public static SurfaceAnchor publicDatumAt(FrontierWorldState state, int x, int z) {
        var expected = forBootstrap(state.bootstrap(), state.routeTopology()).at(x, z);
        if (expected == null) return null;
        var current = forFrontier(state);
        return current.surfacesAt(x, z).contains(expected)
                        && current.blockKnown(expected.support())
                        && current.clearanceKnown(expected)
                ? expected
                : null;
    }

    private static BoundedPedestrianApproach.SurveyedSurface restricted(
            FrontierWorldState state, BoundedPedestrianApproach.SurveyedSurface source) {
        var unknown = PhysicalDeltaGeometry.unknown(state);
        return new BoundedPedestrianApproach.SurveyedSurface() {
            @Override
            public java.util.OptionalInt uniformSupport(WorldBounds area) {
                return io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationRegionCoverage
                                .intersects(unknown.regions(), area)
                        ? java.util.OptionalInt.empty()
                        : source.uniformSupport(area);
            }

            @Override
            public SurfaceAnchor at(int x, int z) {
                return source.at(x, z);
            }

            @Override
            public java.util.List<SurfaceAnchor> surfacesAt(int x, int z) {
                return source.surfacesAt(x, z);
            }

            @Override
            public boolean excluded(SurfaceAnchor surface) {
                return source.excluded(surface);
            }

            @Override
            public boolean supportColumnKnown(int x,int z) {
                return source.supportColumnKnown(x,z) && unknown.in(new Region(x>>4,z>>4)).stream()
                        .noneMatch(point->point.x()==x && point.z()==z);
            }

            @Override
            public boolean blockKnown(BlockPosition position) {
                return !unknown.contains(position) && source.blockKnown(position);
            }

            @Override
            public java.util.Optional<
                            io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell>
                    collisionAt(BlockPosition position) {
                return source.collisionAt(position);
            }

            @Override
            public boolean detailedCollisionAt(int x, int z) {
                return source.detailedCollisionAt(x, z);
            }
            @Override public io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationBlockFacts blockFacts(BlockPosition position) {
                var facts = source.blockFacts(position);
                return unknown.contains(position) ? facts.withKnown(false) : facts;
            }

            @Override
            public boolean clearanceKnown(SurfaceAnchor surface) {
                for (int y = 0; y <= 2; y++)
                    if (!blockKnown(surface.support().offset(0, y, 0))) return false;
                return source.clearanceKnown(surface);
            }
        };
    }

    private static BoundedPedestrianApproach.SurveyedSurface frontierSurvey(
            FrontierBootstrap bootstrap, ChunkSurfaceIndex roads) {
        return BOOTSTRAP_VIEWS.get(
                java.util.List.of(bootstrap, roads),
                () -> SurveyedTerrainKnownGeometry.initial(bootstrap,layered(bootstrap, roads, frontierLocal(bootstrap), EMPTY_SITES)));
    }

    private static BoundedPedestrianApproach.SurveyedSurface layered(
            FrontierBootstrap bootstrap,
            ChunkSurfaceIndex roads,
            ChunkSurfaceIndex local,
            KnownSiteGeometry.View sites) {
        // Sparse site columns need the same direct chunk index as roads. MapN's
        // clustered probing of coordinate hashes made absent-column queries costly
        // for every body-volume sample in long-distance region construction.
        var siteIndex =
                io.farfrontier.palemirror.frontier.v3.model.geometry.RegionalSurfaceMap.copyOf(
                        sites.supports());
        var surveyRegions =
                SURVEYS.get(
                        java.util.List.of(bootstrap.terrain()),
                        "survey-regions",
                        () ->
                                bootstrap.terrain().surveyedSupportY().keySet().stream()
                                        .map(
                                                column ->
                                                        new io.farfrontier.palemirror.frontier.v3
                                                                .model.navigation
                                                                .PedestrianGeometryRevision.Region(
                                                                column.x() >> 4, column.z() >> 4))
                                        .collect(java.util.stream.Collectors.toUnmodifiableSet()));
        var supports = siteIndex.regions();
        var withdrawals =
                io.farfrontier.palemirror.frontier.v3.model.geometry.RegionalBlockSet.copyOf(
                                sites.withdrawnSupports())
                        .regions();
        var missing =
                io.farfrontier.palemirror.frontier.v3.model.geometry.RegionalBlockSet.copyOf(
                                sites.unknown())
                        .regions();
        return new BoundedPedestrianApproach.SurveyedSurface() {
            @Override
            public java.util.OptionalInt uniformSupport(WorldBounds area) {
                if (bootstrap.terrain().surveyedTerrain().isPresent()) return java.util.OptionalInt.empty();
                if (area.minX() < bootstrap.bounds().minX()
                        || area.minZ() < bootstrap.bounds().minZ()
                        || area.maxXExclusive() > bootstrap.bounds().maxXExclusive()
                        || area.maxZExclusive() > bootstrap.bounds().maxZExclusive()
                        || roads.intersects(area)
                        || local.intersects(area)) return java.util.OptionalInt.empty();
                for (var regions : java.util.List.of(surveyRegions, supports, withdrawals, missing))
                    if (io.farfrontier.palemirror.frontier.v3.model.geometry
                            .NavigationRegionCoverage.intersects(regions, area))
                        return java.util.OptionalInt.empty();
                return java.util.OptionalInt.of(bootstrap.terrain().baselineSupportY());
            }

            @Override
            public boolean excluded(SurfaceAnchor surface) {
                return sites.withdrawnSupports().contains(surface.support());
            }

            @Override
            public boolean blockKnown(BlockPosition position) {
                return !sites.unknown().contains(position) && (bootstrap.terrain().surveyedTerrain().isEmpty()
                        || bootstrap.terrain().surveyedTerrain().orElseThrow().cellAt(position).isPresent());
            }

            @Override
            public SurfaceAnchor at(int x, int z) {
                var levels = surfacesAt(x, z);
                return levels.isEmpty() ? null : levels.getLast();
            }

            @Override
            public java.util.List<SurfaceAnchor> surfacesAt(int x, int z) {
                var knownNatural=bootstrap.terrain().knownSupportYAt(x,z);
                var natural=knownNatural.isPresent() ? SurfaceAnchor.at(x,knownNatural.getAsInt(),z) : null;
                var road = roads.surfacesAt(x, z);
                var floor = local.surfacesAt(x, z);
                var site = siteIndex.getOrDefault(new TerrainColumn(x, z), java.util.List.of());
                if (road.isEmpty() && floor.isEmpty() && site.isEmpty())
                    return natural==null || sites.withdrawnSupports().contains(natural.support())
                            ? java.util.List.of()
                            : java.util.List.of(natural);
                var result =
                        new java.util.TreeSet<SurfaceAnchor>(
                                java.util.Comparator.comparingInt(SurfaceAnchor::y));
                if(natural!=null)result.add(natural);
                result.addAll(road);
                result.addAll(floor);
                result.addAll(site);
                result.removeIf(surface -> sites.withdrawnSupports().contains(surface.support()));
                return java.util.List.copyOf(result);
            }
        };
    }

    private static synchronized ChunkSurfaceIndex frontierLocal(FrontierBootstrap bootstrap) {
        useBootstrap(bootstrap);
        if (frontierLocal == null)
            frontierLocal =
                    ChunkSurfaceIndex.of(
                            bootstrap.settlements().stream()
                                    .flatMap(
                                            settlement ->
                                                    SettlementPedestrianGround.localSupports(
                                                            bootstrap, settlement.id())
                                                            .values()
                                                            .stream())
                                    .toList());
        return frontierLocal;
    }

    private static synchronized ChunkSurfaceIndex bootstrapRoads(FrontierBootstrap bootstrap) {
        useBootstrap(bootstrap);
        if (bootstrapRoads == null)
            bootstrapRoads =
                    ChunkSurfaceIndex.of(
                            FrontierRouteNetwork.footprint(bootstrap, RouteTopology.initial())
                                    .surfaceCells()
                                    .stream()
                                    .map(SurfaceAnchor::new)
                                    .toList());
        return bootstrapRoads;
    }

    private static synchronized ChunkSurfaceIndex roads(
            FrontierBootstrap bootstrap, RouteTopology topology) {
        useBootstrap(bootstrap);
        Roads cached = cachedRoads;
        if (cached != null && cached.topology() == topology) return cached.surfaces();
        ChunkSurfaceIndex immutable =
                ChunkSurfaceIndex.of(
                        FrontierRouteNetwork.footprint(bootstrap, topology).surfaceCells().stream()
                                .map(SurfaceAnchor::new)
                                .toList());
        cachedRoads = new Roads(topology, immutable);
        return immutable;
    }

    private static synchronized ChunkSurfaceIndex local(
            FrontierBootstrap bootstrap, SubjectId settlementId) {
        useBootstrap(bootstrap);
        return LOCAL.computeIfAbsent(
                settlementId,
                id ->
                        ChunkSurfaceIndex.of(
                                SettlementPedestrianGround.localSupports(bootstrap, id).values()));
    }

    private static void useBootstrap(FrontierBootstrap bootstrap) {
        if (cachedBootstrap == bootstrap) return;
        cachedBootstrap = bootstrap;
        cachedRoads = null;
        bootstrapRoads = null;
        frontierLocal = null;
        LOCAL.clear();
    }
}
