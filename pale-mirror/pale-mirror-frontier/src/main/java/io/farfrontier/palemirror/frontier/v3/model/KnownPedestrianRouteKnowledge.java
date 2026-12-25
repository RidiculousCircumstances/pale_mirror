package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.model.geometry.RegionalBlockSet;
import io.farfrontier.palemirror.frontier.v3.model.geometry.RegionalSurfaceMap;
import io.farfrontier.palemirror.frontier.v3.model.geometry.RegionalSurfaceContributions;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.navigation.KnownPedestrianNavigation;
import io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRoutePlanning;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianPathValidation;

import java.util.HashSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** One read-only known-geometry policy for pedestrian routes and typed area overlays. */
public final class KnownPedestrianRouteKnowledge {
    private final Optional<io.farfrontier.palemirror.frontier.v3.model.execution.ActorDeparturePose> departurePose;
    private final Optional<io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact> coldContact;
    private record Departure(Optional<io.farfrontier.palemirror.frontier.v3.model.execution.ActorDeparturePose> nativePose,
            Optional<io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact> modelContact) { }
    private final Map<Departure,KnownPedestrianRouteKnowledge> poseViews=new LinkedHashMap<>();
    /** Computing-thread scratch only: an advisory snapshot must never replace the owner's
     * geometry basis or evict its route views. Every returned view remains immutable and
     * region proofs compare actual facts across threads, not this cache's identity. */
    private static final class GeometryCache {
        FrontierBootstrap cachedBootstrap;
        RegionalBlockSet cachedStaticOccupancy = RegionalBlockSet.copyOf(Set.of());
        KnownPedestrianObstacleIndex obstacleIndex = new KnownPedestrianObstacleIndex();
        Object accessBootstrap, accessStorage;
        RegionalBlockSet accessBase = RegionalBlockSet.copyOf(Set.of());
        final java.util.Map<Set<BlockPosition>, RegionalBlockSet> accessExclusions =
            new java.util.LinkedHashMap<>(16, .75f, true);
        Object viewBootstrap, viewOrgans, viewDeltas, viewTopology, viewSites, viewStorageGeometry, viewDepartureSupports;
        io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationGeometryState viewNavigation;
        final java.util.Map<ViewKey, KnownPedestrianRouteKnowledge> views = new java.util.LinkedHashMap<>();
        KnownPedestrianRouteKnowledge frontierView;
        RegionalSurfaceContributions<GroundSource> groundSupports = new RegionalSurfaceContributions<>();
        final java.util.Map<SubjectId, FieldView> fields = new java.util.LinkedHashMap<>();
        KnownSpatialGeometry.Composite viewNatural;
        final KnownPedestrianGroundVersions groundVersions = new KnownPedestrianGroundVersions();
        io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision selectedGround;
        final java.util.Map<JourneyKey, KnownPedestrianRouteKnowledge> journeys = new java.util.LinkedHashMap<>(16, .75f, true);
    }
    private static final ThreadLocal<GeometryCache> CACHE = ThreadLocal.withInitial(GeometryCache::new);
    private static GeometryCache cache() { return CACHE.get(); }

    // Each computing thread retains one bounded world basis. No world history or
    // record-keyed map may hash the entire bootstrap on each lookup.
    private record ViewKey(SubjectId settlementId, Set<Passage> passages) { }
    private enum FrontierViewKey { FRONTIER }
    private record FieldScope(SubjectId site, ShipmentEndpoint storage, Set<SettlementPassage> departures) { }
    private record RefinedScope(Object view, SurfaceAnchor departure) { }
    private record TaskExclusionScope(Object view, Set<SurfaceAnchor> excluded) { }
    private record WitnessedScope(Object view, SurfaceAnchor departure) { }
    static final int MAX_LOCAL_VIEWS = SimulationCapacity.MAX_SETTLEMENTS * 4;
    private static final ImmutableResultView<String, java.util.Map<TerrainColumn, List<SurfaceAnchor>>> ROAD_SUPPORTS = new ImmutableResultView<>(4);
    private static final ImmutableInputView<Set<BlockPosition>> RAISED_SUPPORTS = new ImmutableInputView<>();
    private enum GroundSource { ROADS, SITES }
    private record FieldView(ResourceSite site, ResourceStorageAccess port, ResourceFieldCycle cycle,
                             List<SettlementPassage> departures, Set<BlockPosition> obstructions, KnownPedestrianRouteKnowledge knowledge,
                             java.util.Map<SurfaceAnchor, KnownPedestrianRouteKnowledge> witnessedDepartures) { }
    private static final ImmutableResultView<String, Set<BlockPosition>> FIELD_OBSTRUCTIONS = new ImmutableResultView<>(64);

    private final FrontierBootstrap bootstrap;
    private final RegionalBlockSet hard;
    private final Set<BlockPosition> raisedDepartureSupports;
    private final BoundedPedestrianApproach.SurveyedSurface surveyed;
    private final RegionalBlockSet accessRestrictions;
    /** Additional contact permissions must travel with the survey, not just its predicate. */
    private record AccessSurvey(BoundedPedestrianApproach.SurveyedSurface surface, RegionalBlockSet restrictions) {
        AccessSurvey excluding(Set<BlockPosition> contacts) {
            return new AccessSurvey(BoundedPedestrianApproach.excluding(surface, contacts), restrictions.overlay(Set.of(), contacts));
        }
    }
    private final Object scopeKey;
    private final io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision capturedGround;
    private final RegionalSurfaceMap overlay;
    private final io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteGeometry geometry;
    private final io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteGeometry terrainGeometry;
    private final UnitNavigationProfile profile;
    private final Set<ServiceAccessBoundary> outwardBoundaries;
    private final java.util.Map<UnitNavigationProfile, KnownPedestrianRouteKnowledge> profiles = new java.util.LinkedHashMap<>();
    private final java.util.Map<SurfaceAnchor, io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteGeometry> departures = new java.util.LinkedHashMap<>();
    // Passage permissions form a union. Stock-account encounter order must not
    // invent a different route scope for the same complete declarations.
    private record JourneyKey(Set<SettlementPassage> passages) { }

    /** A task declares a real facility passage, never an arbitrary list of cells to clear. */
    public record Passage(SettlementStructure facility, Reach reach) {
        public enum Reach { EXTERIOR, PUBLIC_ACCESS, STATIONS }

        public Passage {
            Objects.requireNonNull(facility, "pedestrian passage facility");
            Objects.requireNonNull(reach, "pedestrian passage reach");
        }
        // Identity is cheap to hash; equality still checks the complete declaration.
        @Override public int hashCode() { return 31 * facility.id().hashCode() + reach.hashCode(); }
    }

    public record SettlementPassage(SubjectId settlementId, Passage passage) {
        public SettlementPassage { Objects.requireNonNull(settlementId); Objects.requireNonNull(passage); }
    }

    /** Public entrances survive a container transaction. They grant walking, not stock or private workstation access. */
    public static KnownPedestrianRouteKnowledge forPublicJourney(FrontierWorldState state, SubjectId home,
                                                                 List<SettlementPassage> additional) {
        var settlement = FrontierWorldStateSupport.settlement(state.bootstrap(), home);
        var passages = new ArrayList<SettlementPassage>();
        settlement.structures().stream().filter(facility -> FrontierTraversalPlan.facilityPort(facility).isPresent())
                .forEach(facility -> passages.add(new SettlementPassage(home, new Passage(facility, Passage.Reach.PUBLIC_ACCESS))));
        passages.addAll(additional);
        return forJourney(state, passages);
    }

    /** Cross-settlement tasks declare their authorized ports, not their own obstacle rules. */
    public static KnownPedestrianRouteKnowledge forJourney(FrontierWorldState state, List<SettlementPassage> passages) {
        if (passages.isEmpty()) return forFrontier(state);
        var sites = KnownSiteGeometry.forState(state);
        return forJourneyPrepared(state, passages, sites);
    }
    private static KnownPedestrianRouteKnowledge forJourneyPrepared(FrontierWorldState state, List<SettlementPassage> passages,
            KnownSiteGeometry.View sites) {
        var cache = cache();
        // Storage declares its enclosing facility, not a new passage per chest.
        // Apply the facility bound to distinct declarations before retaining a cache key.
        passages = List.copyOf(passages).stream().distinct().toList();
        if (passages.size() > SettlementLayout.MAX_PLOTS * 2)
            throw new IllegalArgumentException("journey needs bounded declared facility passages");
        refresh(state, sites);
        JourneyKey key = new JourneyKey(Set.copyOf(passages));
        var cached = cache.journeys.get(key);
        if (cached != null) return cached;
        var cleared = new HashSet<BlockPosition>();
        for (var declaration : passages) {
            var settlement = FrontierWorldStateSupport.settlement(state.bootstrap(), declaration.settlementId());
            cleared.addAll(passageClearance(settlement, List.of(declaration.passage())));
        }
        var hard = cache.obstacleIndex.withPassages(cleared);
        var result = new KnownPedestrianRouteKnowledge(state.bootstrap(), hard,
                accessSurvey(state, KnownPedestrianGround.forFrontier(state, sites), cleared), key,
                java.util.Map.of(), raisedDepartureSupports(state));
        if (cache.journeys.size() >= MAX_LOCAL_VIEWS) cache.journeys.remove(cache.journeys.keySet().iterator().next());
        cache.journeys.put(key, result); return result;
    }

    private KnownPedestrianRouteKnowledge(FrontierBootstrap bootstrap, Set<BlockPosition> hard,
            AccessSurvey access, Object scopeKey,
            java.util.Map<TerrainColumn, List<SurfaceAnchor>> overlay, Set<BlockPosition> raisedDepartureSupports) {
        this(bootstrap, hard, access, scopeKey, overlay, raisedDepartureSupports, Objects.requireNonNull(cache().selectedGround));
    }
    private KnownPedestrianRouteKnowledge(FrontierBootstrap bootstrap, Set<BlockPosition> hard,
            AccessSurvey access, Object scopeKey,
            java.util.Map<TerrainColumn, List<SurfaceAnchor>> overlay, Set<BlockPosition> raisedDepartureSupports,
            io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision capturedGround) {
        this.bootstrap = bootstrap;
        this.departurePose=Optional.empty();this.coldContact=Optional.empty();
        this.hard = RegionalBlockSet.copyOf(hard);
        this.raisedDepartureSupports = Set.copyOf(raisedDepartureSupports);
        this.surveyed = access.surface(); this.accessRestrictions = access.restrictions();
        this.scopeKey = Objects.requireNonNull(scopeKey); this.overlay = RegionalSurfaceMap.copyOf(overlay);
        this.capturedGround = capturedGround;
        var revision = KnownPedestrianGeometryScopes.revision(scopeKey, this.hard, this.overlay, this.accessRestrictions, capturedGround);
        this.outwardBoundaries = Set.of();
        this.geometry = KnownPedestrianNavigation.geometry(bootstrap, this.hard, surveyed, revision, Optional.of(revision));
        this.terrainGeometry = geometry; this.profile = null; // Unbound terrain knowledge grants no actor profile.
    }

    private KnownPedestrianRouteKnowledge(KnownPedestrianRouteKnowledge source,
            UnitNavigationProfile profile) {
        this.departurePose=source.departurePose;this.coldContact=source.coldContact;
        this.bootstrap = source.bootstrap; this.hard = source.hard; this.raisedDepartureSupports = source.raisedDepartureSupports;
        this.surveyed = source.surveyed; this.accessRestrictions = source.accessRestrictions; this.scopeKey = source.scopeKey; this.overlay = source.overlay;
        this.capturedGround = source.capturedGround;
        this.terrainGeometry = source.terrainGeometry; this.profile = Objects.requireNonNull(profile);
        this.outwardBoundaries = source.outwardBoundaries;
        this.geometry = restrict(profiled(terrainGeometry));
    }
    private KnownPedestrianRouteKnowledge(KnownPedestrianRouteKnowledge source,Set<ServiceAccessBoundary> boundaries) {
        this.departurePose=source.departurePose;this.coldContact=source.coldContact;
        this.bootstrap=source.bootstrap;this.hard=source.hard;this.raisedDepartureSupports=source.raisedDepartureSupports;
        this.surveyed=source.surveyed;this.accessRestrictions=source.accessRestrictions;this.scopeKey=source.scopeKey;this.overlay=source.overlay;
        this.capturedGround=source.capturedGround;this.terrainGeometry=source.terrainGeometry;this.profile=source.profile;
        this.outwardBoundaries=Set.copyOf(boundaries);this.geometry=restrict(profiled(terrainGeometry));
    }
    private io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteGeometry restrict(
            io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteGeometry terrain) {
        return OutwardServiceGeometry.constrain(terrain,outwardBoundaries);
    }
    /** Exact producer-declared outgoing service permission, applied after the body profile. */
    KnownPedestrianRouteKnowledge withOutwardServiceBoundaries(java.util.Collection<ServiceAccessBoundary> boundaries) {
        var combined=new HashSet<>(outwardBoundaries);combined.addAll(boundaries);
        return combined.equals(outwardBoundaries)?this:new KnownPedestrianRouteKnowledge(this,combined);
    }

    /** Bind the exact producer declaration, never infer an envelope from activity or kind. */
    public KnownPedestrianRouteKnowledge forActor(FrontierWorldState state, SubjectId actorId) {
        var actor = Objects.requireNonNull(state.actorLocations().get(actorId), "navigation actor declaration");
        actor.departurePose().ifPresent(pose->{if(!pose.body().actorId().equals(actorId))throw new IllegalArgumentException("foreign actor departure pose");});
        return forProfile(actor.navigationProfile()).withDeparture(actor.departurePose(), actor.coldContact());
    }
    /** Current owned contact is bound after reusable geometry; geometry freshness alone cannot retain an old pose. */
    public KnownPedestrianRouteKnowledge forOwnedActor(io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationFacts facts) {
        if (!bootstrap.worldId().equals(facts.world())) throw new IllegalArgumentException("navigation contact belongs to another world");
        facts.location().departurePose().ifPresent(pose -> {
            if (!pose.body().actorId().equals(facts.actorId())) throw new IllegalArgumentException("navigation contact belongs to another actor");
            facts.body().filter(binding -> binding.phase() == FencedRecoveryPhase.RUNNING).ifPresent(binding ->
                    pose.requireActor(new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId(facts.actorId(), binding.authorityEpoch()),
                            facts.location().body(), true));
        });
        return forProfile(facts.location().navigationProfile()).withDeparture(facts.location().departurePose(), facts.location().coldContact());
    }
    private synchronized KnownPedestrianRouteKnowledge withDeparture(
            Optional<io.farfrontier.palemirror.frontier.v3.model.execution.ActorDeparturePose> pose,
            Optional<io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact> contact) {
        if(departurePose.equals(pose) && coldContact.equals(contact))return this;
        var key=new Departure(pose,contact);
        var retained=poseViews.get(key);if(retained!=null)return retained;
        var result=new KnownPedestrianRouteKnowledge(this,pose,contact);
        if(poseViews.size()>=32)poseViews.remove(poseViews.keySet().iterator().next());
        poseViews.put(key,result);return result;
    }
    private KnownPedestrianRouteKnowledge(KnownPedestrianRouteKnowledge source,
            Optional<io.farfrontier.palemirror.frontier.v3.model.execution.ActorDeparturePose> pose,
            Optional<io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact> contact) {
        bootstrap=source.bootstrap;hard=source.hard;raisedDepartureSupports=source.raisedDepartureSupports;
        surveyed=source.surveyed;accessRestrictions=source.accessRestrictions;scopeKey=source.scopeKey;overlay=source.overlay;
        capturedGround=source.capturedGround;terrainGeometry=source.terrainGeometry;profile=source.profile;
        outwardBoundaries=source.outwardBoundaries;departurePose=pose;coldContact=contact;geometry=restrict(profiled(terrainGeometry));
    }
    public synchronized KnownPedestrianRouteKnowledge forProfile(UnitNavigationProfile requested) {
        Objects.requireNonNull(requested);
        if (!requested.capabilities().contains(TraversalCapability.PEDESTRIAN))
            throw new IllegalArgumentException("known pedestrian geometry requires an explicitly declared walking capability");
        if (requested.equals(profile)) return this;
        if (profiles.size() >= 16) profiles.clear();
        return profiles.computeIfAbsent(requested, value -> new KnownPedestrianRouteKnowledge(this, value));
    }
    public KnownPedestrianRouteKnowledge forActors(FrontierWorldState state, List<SubjectId> actorIds) {
        if (actorIds.isEmpty() || actorIds.size() > 32 || actorIds.stream().distinct().count() != actorIds.size())
            throw new IllegalArgumentException("navigation group needs a bounded exact roster");
        return forProfile(UnitNavigationProfile.enclosing(actorIds.stream()
                .map(id -> Objects.requireNonNull(state.actorLocations().get(id), "navigation group actor").navigationProfile()).toList()));
    }
    private io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteGeometry profiled(
            io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteGeometry terrain) {
        if(profile==null)return terrain;
        var bound=new io.farfrontier.palemirror.frontier.v3.model.navigation.ProfiledPedestrianGeometry(terrain, profile, io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationObstacleView.indexed(hard));
        return departurePose.filter(io.farfrontier.palemirror.frontier.v3.model.execution.ActorDeparturePose::supported).<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteGeometry>map(pose->
                new io.farfrontier.palemirror.frontier.v3.model.navigation.ObservedDepartureGeometry(bound,profile,pose))
                .orElseGet(() -> coldContact.<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteGeometry>map(contact ->
                        new io.farfrontier.palemirror.frontier.v3.model.navigation.ObservedDepartureGeometry(bound,profile,contact)).orElse(bound));
    }

    public static List<SurfaceAnchor> path(FrontierWorldState state, SubjectId settlementId,
                                           SurfaceAnchor start, MovementOrder order,
                                           List<Passage> passages) {
        return forSettlement(state, settlementId, passages).forActor(state, order.actorId()).path(start, order);
    }

    /** Reuse one immutable view while trying several legal destinations in one planning turn. */
    public static KnownPedestrianRouteKnowledge forSettlement(FrontierWorldState state, SubjectId settlementId, List<Passage> passages) {
        var sites = KnownSiteGeometry.forState(state);
        return forSettlementPrepared(state, settlementId, passages, sites);
    }
    private static KnownPedestrianRouteKnowledge forSettlementPrepared(FrontierWorldState state, SubjectId settlementId, List<Passage> passages,
            KnownSiteGeometry.View sites) {
        var cache = cache();
        Objects.requireNonNull(state, "pedestrian route state");
        passages = List.copyOf(Objects.requireNonNull(passages, "pedestrian route passages"));
        refresh(state, sites);
        ViewKey key = new ViewKey(settlementId, Set.copyOf(passages));
        KnownPedestrianRouteKnowledge prior = cache.views.get(key);
        if (prior != null) return prior;
        Settlement settlement = FrontierWorldStateSupport.settlement(state.bootstrap(), settlementId);
        Set<BlockPosition> hard = occupied(state, settlement, passages);
        KnownPedestrianRouteKnowledge result = new KnownPedestrianRouteKnowledge(state.bootstrap(), hard,
                accessSurvey(state, KnownPedestrianGround.forFrontier(state, sites), passageClearance(settlement, passages)),
                key, java.util.Map.of(), raisedDepartureSupports(state));
        if (cache.views.size() >= MAX_LOCAL_VIEWS) cache.views.remove(cache.views.keySet().iterator().next());
        cache.views.put(key, result);
        return result;
    }

    /** Same obstacle policy for cross-settlement approaches; no actor is a hard wall. */
    public static KnownPedestrianRouteKnowledge forFrontier(FrontierWorldState state) {
        var sites = KnownSiteGeometry.forState(state);
        return forFrontierPrepared(state, sites);
    }
    private static KnownPedestrianRouteKnowledge forFrontierPrepared(FrontierWorldState state,
            KnownSiteGeometry.View sites) {
        var cache = cache();
        Objects.requireNonNull(state, "frontier pedestrian route state");
        refresh(state, sites);
        if (cache.frontierView == null) {
            var hard = cache.obstacleIndex.complete();
            cache.frontierView = new KnownPedestrianRouteKnowledge(state.bootstrap(), hard,
                    accessSurvey(state, KnownPedestrianGround.forFrontier(state, sites), Set.of()),
                    FrontierViewKey.FRONTIER, java.util.Map.of(), raisedDepartureSupports(state));
        }
        return cache.frontierView;
    }

    private static void refresh(FrontierWorldState state, KnownSiteGeometry.View sites) {
        var cache = cache();
        var storage = KnownStorageGeometry.forState(state);
        var natural = KnownSpatialGeometry.forState(state);
        var departures = KnownStorageGeometry.fixedSupports(state);
        if (cache.viewBootstrap != state.bootstrap() || cache.viewOrgans != state.hiveColony().addedOrgans()
                || cache.viewDeltas != state.physicalDeltas() || cache.viewTopology != state.routeTopology()
                || cache.viewSites != sites || cache.viewStorageGeometry != storage || cache.viewDepartureSupports != departures
                || cache.viewNavigation != state.navigationGeometry() || cache.viewNatural != natural) {
            if (cache.viewBootstrap != state.bootstrap()) {
                cache.obstacleIndex = new KnownPedestrianObstacleIndex(); cache.groundSupports = new RegionalSurfaceContributions<>();
            }
            cache.obstacleIndex.refresh(state, sites, storage, () -> retainedStaticOccupancy(state.bootstrap()));
            cache.views.clear();
            cache.fields.clear();
            var roads = ROAD_SUPPORTS.get(List.of(state.bootstrap(), state.routeTopology()), "road-supports", () -> {
                var roadCells = FrontierRouteNetwork.surfaceCells(state.bootstrap(), state.routeTopology());
                var supports = new java.util.LinkedHashMap<TerrainColumn, List<SurfaceAnchor>>();
                for (var position : roadCells) {
                    var column = new TerrainColumn(position.x(), position.z());
                    var levels = new ArrayList<>(supports.getOrDefault(column, List.of()));
                    var surface = new SurfaceAnchor(position);
                    if (!levels.contains(surface)) levels.add(surface);
                    levels.sort(java.util.Comparator.comparingInt(SurfaceAnchor::y)); supports.put(column, List.copyOf(levels));
                }
                return RegionalSurfaceMap.copyOf(supports);
            });
            cache.groundSupports.replace(GroundSource.ROADS, RegionalSurfaceMap.copyOf(roads));
            var supports = cache.groundSupports.replace(GroundSource.SITES, RegionalSurfaceMap.copyOf(sites.supports()));
            cache.selectedGround = cache.groundVersions.capture(state.bootstrap(), cache.obstacleIndex.groundChanges(), supports,
                    sites.withdrawnSupports(), sites.unknown(), PhysicalDeltaGeometry.unknown(state),
                    RetainedNavigationGeometry.facts(state.navigationGeometry(), sites.retainedBlocks()), natural)
                    .publishedAt(state.navigationGeometry().revision());
            cache.viewNatural = natural;
            cache.viewNavigation = state.navigationGeometry();
            cache.journeys.clear();
            cache.frontierView = null;
            cache.viewBootstrap = state.bootstrap(); cache.viewOrgans = state.hiveColony().addedOrgans();
            cache.viewDeltas = state.physicalDeltas(); cache.viewTopology = state.routeTopology();
            cache.viewSites = sites; cache.viewStorageGeometry = storage; cache.viewDepartureSupports = departures;
        }
    }

    public boolean traversable(List<SurfaceAnchor> remainingPath) {
        return remainingPath.stream().allMatch(surface -> bootstrap.bounds().contains(surface.support())
                && geometry.knowsSupport(surface) && !geometry.blocked(surface));
    }
    /** Transit knowledge does not imply that a complete body can centre at a service station. */
    public boolean clearStation(SurfaceAnchor surface) {
        return geometry.clearStation(surface);
    }
    /** Only the terrain/permission facts which can change a set of stationary contacts. */
    public Object stationRevision(Set<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region> regions) {
        return geometry.regionalRevision().<Object>map(revision -> revision.restrictedTo(regions)).orElseGet(geometry::version);
    }
    /** Positive equivalence for adjacent stationary contacts in this exact
     * profile and access scope. Unknown or asymmetric edges prove nothing. */
    public boolean mutuallyAdjacentStations(SurfaceAnchor a, SurfaceAnchor b) {
        return geometry.clearanceKnown(a) && geometry.clearanceKnown(b)
                && geometry.canTraverse(a, b) && geometry.canTraverse(b, a);
    }

    /** Work families receive real supported/body-clear candidates, never a guessed constant Y. */
    public List<SurfaceAnchor> interactionStations(BlockPosition target,
            io.farfrontier.palemirror.frontier.v3.model.geometry.BlockInteractionReach reach) {
        return interactionAccess(target, reach).candidates();
    }
    public io.farfrontier.palemirror.frontier.v3.model.geometry.BlockWorkAccess.Assessment interactionAccess(BlockPosition target,
            io.farfrontier.palemirror.frontier.v3.model.geometry.BlockInteractionReach reach) {
        return interactions.get(new InteractionQuery(target, reach),
                () -> io.farfrontier.palemirror.frontier.v3.model.geometry.BlockWorkAccess.assess(geometry, target, reach));
    }
    public int formationSpacing(int requested) {
        return profile == null ? requested : io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianHeadway.formationSpacing(requested, profile.width());
    }

    /** Cheap conservative input identity check. A miss still compares the owner's regional facts. */
    public static boolean sameGeometryInputs(FrontierWorldState a, FrontierWorldState b) {
        return a.navigationGeometry() == b.navigationGeometry() && sameStructuralGeometryInputs(a, b);
    }
    /** Bounded local projections depend on their complete collision halo, not remote native observations. */
    public static boolean sameGeometryInputs(FrontierWorldState a, FrontierWorldState b, WorldBounds area) {
        if (sameGeometryInputs(a, b)) return true;
        if (!sameStructuralGeometryInputs(a, b) || a.navigationGeometry().definitions() != b.navigationGeometry().definitions()) return false;
        var before = io.farfrontier.palemirror.frontier.v3.model.geometry.RegionalBlockMap.copyOf(a.navigationGeometry().cells());
        var after = io.farfrontier.palemirror.frontier.v3.model.geometry.RegionalBlockMap.copyOf(b.navigationGeometry().cells());
        for (int x = area.minX() >> 4; x <= (area.maxXExclusive() - 1) >> 4; x++)
            for (int z = area.minZ() >> 4; z <= (area.maxZExclusive() - 1) >> 4; z++) {
                var region = new io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region(x, z);
                if (before.in(region) != after.in(region)
                        || a.navigationGeometry().surveys().get(region) != b.navigationGeometry().surveys().get(region)) return false;
            }
        return true;
    }
    public static Set<PedestrianGeometryRevision.Region> geometryFootprint(List<SurfaceAnchor> path, int halo) {
        var result = new HashSet<PedestrianGeometryRevision.Region>();
        for (var point : path)
            for (int x = (point.x() - halo) >> 4; x <= (point.x() + halo) >> 4; x++)
                for (int z = (point.z() - halo) >> 4; z <= (point.z() + halo) >> 4; z++)
                    result.add(new PedestrianGeometryRevision.Region(x, z));
        return Set.copyOf(result);
    }
    /** Exact captured route footprint, including the producer's collision halo.
     * Structural/access changes remain conservative; remote native observations
     * cannot cancel a completed route whose own regions are unchanged. */
    public static boolean sameGeometryInputs(FrontierWorldState a, FrontierWorldState b,
            Set<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region> regions) {
        if (regions.isEmpty() || regions.size() > io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.MAX_REGIONS)
            throw new IllegalArgumentException("route preparation needs its bounded nonempty collision footprint");
        if (sameGeometryInputs(a, b)) return true;
        if (!sameStructuralGeometryInputs(a, b) || a.navigationGeometry().definitions() != b.navigationGeometry().definitions()) return false;
        var before = io.farfrontier.palemirror.frontier.v3.model.geometry.RegionalBlockMap.copyOf(a.navigationGeometry().cells());
        var after = io.farfrontier.palemirror.frontier.v3.model.geometry.RegionalBlockMap.copyOf(b.navigationGeometry().cells());
        return regions.stream().allMatch(region -> before.in(region) == after.in(region)
                && a.navigationGeometry().surveys().get(region) == b.navigationGeometry().surveys().get(region));
    }
    private static boolean sameStructuralGeometryInputs(FrontierWorldState a, FrontierWorldState b) {
        return a.bootstrap()==b.bootstrap()
                && a.hiveColony().addedOrgans()==b.hiveColony().addedOrgans() && a.physicalDeltas()==b.physicalDeltas()
                && a.routeTopology()==b.routeTopology() && a.resourceSites()==b.resourceSites() && a.extractionSites()==b.extractionSites()
                && a.inventory().surfaces()==b.inventory().surfaces() && a.inventory().containers()==b.inventory().containers()
                && a.forest()==b.forest() && a.siteUses()==b.siteUses();
    }

    /** Current immutable query address, without starting a search or acquiring a demand. */
    public io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteRequest routeRequest(
            SurfaceAnchor start, SurfaceAnchor target,
            io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteExtent extent) {
        return io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteRequest.of(queryGeometry(start), start, target, extent);
    }

    public io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteRequest routeToAnyRequest(
            SurfaceAnchor start, java.util.Collection<SurfaceAnchor> targets) {
        return routeToAnyRequest(start, targets, io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteExtent.COMPLETE);
    }
    public io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteRequest routeToAnyRequest(
            SurfaceAnchor start, java.util.Collection<SurfaceAnchor> targets,
            io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteExtent extent) {
        return io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteRequest.toAny(queryGeometry(start), start, targets, extent);
    }

    /** Local COLD/admission precision is explicit; physical/native callers keep
     * using their ordinary exact geometry and confirmed handoff. */
    public io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteRequest localPlaceRequest(
            io.farfrontier.palemirror.frontier.v3.api.SubjectId settlement, SurfaceAnchor start,
            java.util.Collection<SurfaceAnchor> targets,
            io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteExtent extent) {
        var places = io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianPlaceGeometry.in(
                FrontierWorldStateSupport.settlement(bootstrap, settlement), queryGeometry(start));
        return io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteRequest.toAny(places, start, targets, extent);
    }
    public List<SurfaceAnchor> localPlaceSegment(io.farfrontier.palemirror.frontier.v3.api.SubjectId settlement,
            SurfaceAnchor start, MovementOrder order) {
        return localPlaceApproach(settlement,start,order).route();
    }
    public io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult localPlaceApproach(SubjectId settlement,SurfaceAnchor start,MovementOrder order){
        if (order.capability() != TraversalCapability.PEDESTRIAN)
            throw new IllegalArgumentException("local pedestrian connection cannot change actor capability");
        return KnownPedestrianNavigation.approach(localPlaceRequest(settlement, start, order.legalStations(),
                io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteExtent.COLD_CONNECTION));
    }
    public List<SurfaceAnchor> localPlaceBetween(SubjectId settlement, SurfaceAnchor start, SurfaceAnchor target) {
        return KnownPedestrianNavigation.plannedToAny(localPlaceRequest(settlement, start, List.of(target),
                io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteExtent.COMPLETE));
    }

    public io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteRequest routeRequest(
            io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianCalculationMemory.Query query) {
        var geometry = queryGeometry(query.start());
        return new io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteRequest(
                geometry, geometry.version(), query.start(), query.targets(), query.extent());
    }

    private io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteGeometry queryGeometry(SurfaceAnchor start) {
        try { return geometryFrom(start); }
        catch (KnownPedestrianNavigation.RouteUnavailable unavailable) {
            if (unavailable.status() != io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.UNKNOWN_GEOMETRY) throw unavailable;
            // Let the normal search publish its exact missing facts and wake.
            return geometry;
        }
    }

    public List<SurfaceAnchor> plannedPath(SurfaceAnchor start, MovementOrder order) {
        return KnownPedestrianNavigation.plannedRoute(geometryFrom(start), start, order);
    }
    public List<SurfaceAnchor> plannedSegment(SurfaceAnchor start, MovementOrder order) {
        return preparedSegment(start, order, cells -> true).orElseGet(() -> searchSegment(start, order));
    }
    public Optional<List<SurfaceAnchor>> preparedSegment(SurfaceAnchor start, MovementOrder order,
            java.util.function.Predicate<List<SurfaceAnchor>> permitted) {
        return PedestrianRoutePlanning.preparedDeparture(start, order,
                (destination, cells) -> {
                    if (!permitted.test(cells)) return false;
                    var current = geometryFrom(start);
                    return current.bounds().contains(destination.support())
                            && !(current.clearanceKnown(destination) && current.blocked(destination))
                            && PedestrianPathValidation.supportsRoute(current, cells);
                });
    }
    /** A native refusal must be able to bypass advisory prefixes. */
    public List<SurfaceAnchor> searchSegment(SurfaceAnchor start, MovementOrder order) {
        return KnownPedestrianNavigation.plannedSegment(geometryFrom(start), start, order);
    }
    public io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult movementApproach(SurfaceAnchor start,MovementOrder order){
        if(order.capability()!=TraversalCapability.PEDESTRIAN)throw new IllegalArgumentException("resident approach cannot change movement capability");
        return KnownPedestrianNavigation.approach(routeToAnyRequest(start,order.legalStations(),io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteExtent.ACTIVITY_SEGMENT));
    }
    public List<SurfaceAnchor> plannedSegment(SurfaceAnchor start, MovementOrder order, List<SurfaceAnchor> hint) {
        return KnownPedestrianNavigation.plannedSegment(geometryFrom(start), start, order, hint);
    }
    public List<SurfaceAnchor> retainedPath(SurfaceAnchor start, MovementOrder order) {
        return KnownPedestrianNavigation.retainedRoute(geometryFrom(start), start, order);
    }
    public List<SurfaceAnchor> plannedToAny(SurfaceAnchor start, java.util.Collection<SurfaceAnchor> targets) {
        return KnownPedestrianNavigation.plannedToAny(routeToAnyRequest(start, targets));
    }

    public List<SurfaceAnchor> plannedBetween(SurfaceAnchor start, SurfaceAnchor target) {
        return KnownPedestrianNavigation.plannedBetween(geometryFrom(start), start, target);
    }
    public io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianPathProof plannedItinerary(
            SurfaceAnchor start, SurfaceAnchor target) {
        return KnownPedestrianNavigation.plannedItinerary(geometryFrom(start), start, target);
    }
    public io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteEstimate estimateBetween(
            SurfaceAnchor start, SurfaceAnchor target) {
        return KnownPedestrianNavigation.estimateBetween(geometryFrom(start), start, target);
    }
    public io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteEstimate estimateToAny(
            SurfaceAnchor start, java.util.Collection<SurfaceAnchor> targets) {
        return KnownPedestrianNavigation.estimateToAny(routeToAnyRequest(start, targets,
                io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteExtent.ESTIMATE));
    }
    public List<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianPathProof> plannedItineraryBatch(
            List<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteLeg> legs) {
        return KnownPedestrianNavigation.plannedItineraryBatch(legs, this::geometryFrom);
    }
    /** Acquire independent selected legs together; a missing result never invents an estimate. */
    public List<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteEstimate> estimateBatch(
            List<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteLeg> legs) {
        return KnownPedestrianNavigation.estimateBatch(legs, this::geometryFrom);
    }
    public io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianAccessSelection accessSelection(SurfaceAnchor origin) {
        return new io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianAccessSelection(geometryFrom(origin), origin);
    }
    /** Geometry-only admission, without inventing an actor assignment or movement authority. */
    public boolean reachable(SurfaceAnchor start, SurfaceAnchor target) {
        try {
            return io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRoutePlanning
                    .calculate(geometryFrom(start), start, target).status()
                    == io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.FOUND;
        } catch (KnownPedestrianNavigation.RouteUnavailable unavailable) { return false; }
    }
    /** Connected known supports inside the existing one-cell local collision latitude.
     * No task goal, route clock, arrival or physical actor position is changed. */
    public List<SurfaceAnchor> localPlacement(SurfaceAnchor origin) {
        return List.copyOf(localPlacementRoutes(origin).keySet());
    }
    /** Bounded local access proofs; this small placement envelope is not a world route search. */
    public java.util.Map<SurfaceAnchor, List<SurfaceAnchor>> localPlacementRoutes(SurfaceAnchor origin) {
        return localRoutes(origin, LocalNavigationEnvelope.around(origin.standingBody(), origin.standingBody()), true);
    }
    /** Small exact known-geometry escape proofs; no cooperative/global route queue or movement authority. */
    public java.util.Map<SurfaceAnchor, List<SurfaceAnchor>> localMovementRoutes(SurfaceAnchor origin) {
        return localRoutes(origin, LocalNavigationEnvelope.localLeg(List.of(origin), origin), false);
    }
    /** A bounded miss with incomplete collision facts is not proof of disconnection. */
    public List<SurfaceAnchor> localMovementTo(SurfaceAnchor origin, java.util.function.Predicate<SurfaceAnchor> destination) {
        var result = scanLocal(origin, LocalNavigationEnvelope.localLeg(List.of(origin), origin), false);
        return result.routes().entrySet().stream().filter(entry -> destination.test(entry.getKey()))
                .min(java.util.Comparator.<java.util.Map.Entry<SurfaceAnchor, List<SurfaceAnchor>>>comparingInt(entry -> entry.getValue().size())
                        .thenComparingInt(entry -> entry.getKey().x()).thenComparingInt(entry -> entry.getKey().z())
                        .thenComparingInt(entry -> entry.getKey().y()))
                .map(java.util.Map.Entry::getValue).orElseThrow(() -> new KnownPedestrianNavigation.RouteUnavailable(
                        result.unknown() ? io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.UNKNOWN_GEOMETRY
                                : io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.NO_PATH,
                        "retained departure has no bounded known continuation"));
    }
    private record LocalRoutes(java.util.Map<SurfaceAnchor, List<SurfaceAnchor>> routes, boolean unknown) { }
    private java.util.Map<SurfaceAnchor, List<SurfaceAnchor>> localRoutes(SurfaceAnchor origin, LocalNavigationEnvelope scope,
            boolean placement) {
        return scanLocal(origin, scope, placement).routes();
    }
    private LocalRoutes scanLocal(SurfaceAnchor origin, LocalNavigationEnvelope scope, boolean placement) {
        var geometry = geometryFrom(origin);
        boolean unknown = !geometry.clearanceKnown(origin);
        var queue = new java.util.ArrayDeque<SurfaceAnchor>();
        var routes = new java.util.LinkedHashMap<SurfaceAnchor, List<SurfaceAnchor>>();
        queue.add(origin); routes.put(origin, List.of(origin));
        while (!queue.isEmpty()) {
            var current = queue.removeFirst();
            for (int[] offset : List.of(new int[]{0, -1}, new int[]{-1, 0}, new int[]{1, 0}, new int[]{0, 1})) {
                var probe = current.support().offset(offset[0], 0, offset[1]);
                if (!scope.contains(probe) || !geometry.bounds().contains(probe)) continue;
                var levels = geometry.surfacesAt(probe.x(), probe.z());
                if (levels.isEmpty()) unknown = true;
                for (var next : levels) {
                    if (!geometry.clearanceKnown(next)) unknown = true;
                    if (!scope.contains(next.support()) || !geometry.bounds().contains(next.support())
                            || geometry.blocked(next) || routes.containsKey(next)) continue;
                    boolean connected = placement && current.equals(origin) ? geometry.canProjectPlacement(current, next)
                            : geometry.canTraverse(current, next);
                    if (connected) {
                        var route = new java.util.ArrayList<>(routes.get(current)); route.add(next);
                        routes.put(next, List.copyOf(route)); queue.addLast(next);
                    }
                }
            }
        }
        return new LocalRoutes(java.util.Collections.unmodifiableMap(routes), unknown);
    }
    /** Projection may leave an unavailable retained birth cell; this does not authorize HOT locomotion. */
    public void requireLocalPlacementRoute(io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteReceipt receipt) {
        var route = receipt.route(); var origin = route.getFirst();
        var scope = LocalNavigationEnvelope.around(origin.standingBody(), origin.standingBody());
        if (route.stream().anyMatch(surface -> !scope.contains(surface.support())))
            throw new IllegalArgumentException("placement access leaves its bounded local envelope");
        // The retained origin is historical projection knowledge, not a claim that its
        // current body volume is clear. Every proposed actual placement/connecting cell is clear.
        var geometry = geometryFrom(origin);
        if (route.size() < 2 || !geometry.canProjectPlacement(origin, route.get(1)))
            throw new IllegalArgumentException("placement lacks an exact adjacent clear contact");
        KnownPedestrianNavigation.requireRoute(geometry, route.subList(1, route.size()));
    }
    public List<SurfaceAnchor> plannedPath(SurfaceAnchor start, MovementOrder order, List<SurfaceAnchor> hint) {
        return KnownPedestrianNavigation.plannedRoute(geometryFrom(start), start, order, hint);
    }
    public Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult> planningEvidence(SurfaceAnchor start, SurfaceAnchor target) {
        return io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRoutePlanning.peek(geometryFrom(start), start, target);
    }
    public Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult> segmentEvidence(SurfaceAnchor start, SurfaceAnchor target) {
        return io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRoutePlanning.peek(geometryFrom(start), start, target,
                io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteExtent.MOVEMENT_SEGMENT);
    }

    public void requireRoute(List<SurfaceAnchor> route) {
        if (route.isEmpty()) throw new IllegalArgumentException("accepted route is empty");
        KnownPedestrianNavigation.requireRoute(geometryFrom(route.getFirst()), route);
    }
    public boolean supportsPath(io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianPathProof path) {
        return io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianPathValidation.supports(geometryFrom(path.origin()), path);
    }
    public void requirePath(io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianPathProof path) {
        io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianPathValidation.require(geometryFrom(path.origin()), path);
    }

    /** Verify selected area access through the same retained-departure geometry as its producer. */
    public void requireAccess(io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianAccessReceipt access,
            SurfaceAnchor origin, Set<SurfaceAnchor> destinations) {
        access.require(geometryFrom(origin), origin, destinations);
    }

    /** The exact retained departure may refine its one column; it cannot invent remote terrain. */
    private synchronized io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteGeometry geometryFrom(SurfaceAnchor start) {
        // Surveyed existence and permission are independent. A captured chest
        // top is a known support but remains excluded from ordinary transit;
        // its retained occupant still needs the exact departure permission.
        if (geometry.knowsSupport(start) && !geometry.supportExcluded(start)) return geometry;
        if (!geometry.clearanceKnown(start)) throw new KnownPedestrianNavigation.RouteUnavailable(
                io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.UNKNOWN_GEOMETRY,
                "retained departure lacks current block facts: " + start);
        // A known container remains a transit obstacle, but an actor physically
        // pushed onto it can depart from that retained contact. Only this origin
        // is refined; no destination, body clearance or foreign scar is opened.
        boolean raisedContact = surveyed.surfacesAt(start.x(), start.z()).stream().anyMatch(surface -> start.y() == surface.y() + 1)
                && raisedDepartureSupports.contains(start.support())
                && !hard.contains(start.support().offset(0, 1, 0)) && !hard.contains(start.support().offset(0, 2, 0));
        if (!bootstrap.bounds().contains(start.support()) || surveyed.excluded(start) && !raisedContact || blocked(start, hard) && !raisedContact)
            throw new KnownPedestrianNavigation.RouteUnavailable(
                    io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.NO_PATH,
                    "retained departure violates known hard scope: " + start);
        if (surveyed.surfacesAt(start.x(), start.z()).stream().noneMatch(surface -> Math.abs((long) start.y() - surface.y()) <= 1L))
            throw new KnownPedestrianNavigation.RouteUnavailable(
                    io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.UNKNOWN_GEOMETRY,
                    "retained departure is not on compatible known support: " + start);
        var previous = departures.get(start);
        if (previous != null) return previous;
        var refinedOverlay = overlay.with(Map.of(new TerrainColumn(start.x(), start.z()), List.of(start)));
        var revision = KnownPedestrianGeometryScopes.revision(new RefinedScope(scopeKey, start), hard, refinedOverlay,
                raisedContact ? accessRestrictions.overlay(Set.of(start.support()), Set.of()) : accessRestrictions, capturedGround);
        var refined = new io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteGeometry() {
            @Override public Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryExport> nativeInput() {
                return Optional.of(io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryExport.raw(this,
                        io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationObstacleView.indexed(hard)));
            }
            @Override public Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianKnownRegionCoverage> knownRegionCoverage() { return terrainGeometry.knownRegionCoverage(); }
            @Override public WorldBounds bounds() { return terrainGeometry.bounds(); }
            @Override public Object version() { return revision; }
            @Override public Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision> regionalRevision() {
                return Optional.of(revision);
            }
            @Override public java.util.OptionalInt uniformSupport(WorldBounds area) {
                return area.contains(start.support()) ? java.util.OptionalInt.empty() : terrainGeometry.uniformSupport(area);
            }
            @Override public SurfaceAnchor supportAt(int x, int z) { return x == start.x() && z == start.z() ? start : surveyed.at(x, z); }
            @Override public List<SurfaceAnchor> surfacesAt(int x, int z) {
                var levels = surveyed.surfacesAt(x, z);
                if (x != start.x() || z != start.z() || levels.contains(start)) return levels;
                return java.util.stream.Stream.concat(levels.stream(), java.util.stream.Stream.of(start))
                        .sorted(java.util.Comparator.comparingInt(SurfaceAnchor::y)).toList();
            }
            @Override public boolean blocked(SurfaceAnchor surface) {
                return !(raisedContact && surface.equals(start)) && terrainGeometry.blocked(surface);
            }
            @Override public boolean supportExcluded(SurfaceAnchor surface) {
                return !(raisedContact && surface.equals(start)) && terrainGeometry.supportExcluded(surface);
            }
            @Override public boolean clearBody(SurfaceAnchor surface) { return terrainGeometry.clearBody(surface); }
            @Override public boolean clearanceKnown(SurfaceAnchor surface) { return terrainGeometry.clearanceKnown(surface); }
            @Override public boolean supportColumnKnown(int x,int z) { return terrainGeometry.supportColumnKnown(x,z); }
            @Override public boolean blockKnown(BlockPosition position) { return terrainGeometry.blockKnown(position); }
            @Override public java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCollisionView> collisions() { return terrainGeometry.collisions(); }
            @Override public boolean supportAvailable(SurfaceAnchor surface) {
                return raisedContact && surface.equals(start) || terrainGeometry.supportAvailable(surface);
            }
        };
        if (departures.size() >= 32) departures.remove(departures.keySet().iterator().next());
        var result = restrict(profiled(refined)); departures.put(start, result); return result;
    }

    private static RegionalBlockSet occupied(FrontierWorldState state, Settlement settlement,
                                               List<Passage> passages) {
        var cache = cache();
        return cache.obstacleIndex.withPassages(passageClearance(settlement, passages));
    }
    private static Set<BlockPosition> passageClearance(Settlement settlement, List<Passage> passages) {
        Set<BlockPosition> cleared = new HashSet<>();
        for (Passage passage : passages) {
            SettlementStructure structure = settlement.structures().stream()
                    .filter(candidate -> candidate.id().equals(passage.facility().id()))
                    .reduce((left, right) -> { throw new IllegalArgumentException("duplicate pedestrian passage facility"); })
                    .orElseThrow(() -> new IllegalArgumentException("pedestrian passage has no local facility"));
            if (!structure.equals(passage.facility()))
                throw new IllegalArgumentException("pedestrian passage differs from its declared facility");
            var ports = FrontierTraversalPlan.facilityPorts(structure);
            if (ports.isEmpty()) throw new IllegalArgumentException("pedestrian passage has no declared traversal port");
            boolean authored = structure.definition().representation() == io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingDefinition.Representation.AUTHORED;
            if (authored && passage.reach() != Passage.Reach.STATIONS)
                ports = io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingSpatialPlan.of(structure).publicEntrances();
            for (var port : ports) {
                clearance(cleared, port.exteriorApproach().getFirst());
                if (passage.reach() != Passage.Reach.EXTERIOR) port.ingressSurfaces().forEach(surface -> clearance(cleared,surface));
                if (passage.reach() == Passage.Reach.STATIONS) port.stations().forEach(surface -> clearance(cleared,surface));
            }

        }
        // A witnessed physical change can close even an authored passage. Never clear it
        // together with the planned structure, and never treat another moving actor as a wall.
        return Set.copyOf(cleared);
    }
    private static Set<BlockPosition> raisedDepartureSupports(FrontierWorldState state) {
        var fixed = KnownStorageGeometry.fixedSupports(state);
        return RAISED_SUPPORTS.get(List.of(state.bootstrap(), fixed, state.physicalDeltas()), () -> fixed.stream()
                .filter(position -> !state.physicalDeltas().containsKey(position))
                .collect(java.util.stream.Collectors.toUnmodifiableSet()));
    }
    /** Facility access and container tops are explicit contact permissions, not
     * collision volumes. Opening a passage never opens a physical container. */
    private static AccessSurvey accessSurvey(FrontierWorldState state,
            BoundedPedestrianApproach.SurveyedSurface ground, Set<BlockPosition> cleared) {
        var cache = cache();
        var storage = KnownStorageGeometry.fixedSupports(state);
        // Access restrictions are independent of collision volumes. A solid authored
        // block can be a known safe floor when the body above it is clear; treating
        // every solid support as forbidden would make observed plinths/steps unusable.
        // Private work stations and container tops remain explicit access restrictions.
        if (cache.accessBootstrap != state.bootstrap() || cache.accessStorage != storage) {
            cache.accessExclusions.clear(); cache.accessBootstrap = state.bootstrap(); cache.accessStorage = storage;
            cache.accessBase = FacilityPedestrianContacts.of(state.bootstrap()).workstations().overlay(Set.of(), storage);
        }
        var denied = cache.accessExclusions.get(cleared);
        if (denied == null) {
            var protectedClearance = new HashSet<BlockPosition>();
            for (var position : cleared) if (storage.contains(position)) protectedClearance.add(position);
            denied = cache.accessBase.overlay(cleared, protectedClearance);
            if (cache.accessExclusions.size() >= MAX_LOCAL_VIEWS) cache.accessExclusions.remove(cache.accessExclusions.keySet().iterator().next());
            cache.accessExclusions.put(Set.copyOf(cleared), denied);
        }
        return new AccessSurvey(BoundedPedestrianApproach.excluding(ground, denied), denied);
    }

    /** Typed field overlay on the same structural/physical knowledge and route operation. */
    public static KnownPedestrianRouteKnowledge forField(FrontierWorldState state, ResourceSite site, ResourceFieldCycle cycle, ResourceStorageAccess port, SurfaceAnchor witnessedStart) {
        var sites = KnownSiteGeometry.forState(state);
        return forFieldPrepared(state, site, cycle, port, witnessedStart, sites);
    }
    private static KnownPedestrianRouteKnowledge forFieldPrepared(FrontierWorldState state, ResourceSite site, ResourceFieldCycle cycle, ResourceStorageAccess port, SurfaceAnchor witnessedStart,
            KnownSiteGeometry.View sites) {
        var cache = cache();
        Objects.requireNonNull(state, "field route state");
        Objects.requireNonNull(site, "field route site");
        Objects.requireNonNull(cycle, "field route cycle");
        Objects.requireNonNull(port, "field route depot");
        Objects.requireNonNull(witnessedStart, "field route start");
        refresh(state, sites);
        if (!site.equals(state.resourceSite(site.id())) || cycle != state.resourceSites().cycle(site.id()))
            throw new IllegalArgumentException("field route overlay is not the current canonical field");
        if (!port.settlementId().equals(site.settlementId()))
            throw new IllegalArgumentException("field route has a foreign depot passage");
        Settlement settlement = FrontierWorldStateSupport.settlement(state.bootstrap(), site.settlementId());
        if (!ResourceStorageAccess.at(state, port.containerId()).equals(port))
            throw new IllegalArgumentException("field route storage passage differs from its declaration");
        var departures = PedestrianLocalDeparture.exits(state, witnessedStart).stream()
                .filter(declaration -> declaration.settlementId().equals(site.settlementId())).toList();
        FieldView cached = cache.fields.get(site.id());
        if (cached == null || cached.cycle() != cycle || !cached.site().equals(site) || !cached.port().equals(port)
                || !cached.departures().equals(departures)) {
            Set<BlockPosition> obstructions = fieldObstructions(cycle);
            if (cached != null && cached.site().equals(site) && cached.port().equals(port) && cached.departures().equals(departures)
                    && cached.cycle().layout() == cycle.layout() && cached.obstructions().equals(obstructions)) {
                cached = new FieldView(site, port, cycle, departures, cached.obstructions(), cached.knowledge(), cached.witnessedDepartures());
            } else {
                var passages = java.util.stream.Stream.concat(ShipmentEndpointComposition.passages(state, port.endpoint()).stream(),
                        departures.stream()).distinct().map(SettlementPassage::passage).toList();
                var hard = occupied(state, settlement, passages).overlay(Set.of(), Set.copyOf(site.irrigationSlots()))
                        .overlay(Set.of(), obstructions);
                var knowledge = new KnownPedestrianRouteKnowledge(state.bootstrap(), hard,
                        accessSurvey(state, ResourceSiteHarvestKnownGeometry.surveyedSupports(state, site, sites),
                                passageClearance(settlement, passages)).excluding(Set.copyOf(site.irrigationSlots())).excluding(obstructions), new FieldScope(site.id(), port.endpoint(), Set.copyOf(departures)),
                        site.cropSlots().stream().collect(java.util.stream.Collectors.toMap(
                                crop -> new TerrainColumn(crop.x(), crop.z()), crop -> List.of(new SurfaceAnchor(crop.offset(0, -1, 0))))),
                        raisedDepartureSupports(state));
                cached = new FieldView(site, port, cycle, departures, obstructions, knowledge, new java.util.LinkedHashMap<>());
            }
            if (cache.fields.size() >= SimulationCapacity.MAX_SETTLEMENTS * 2 && !cache.fields.containsKey(site.id())) cache.fields.remove(cache.fields.keySet().iterator().next());
            cache.fields.put(site.id(), cached);
        }
        var knowledge = cached.knowledge();
        boolean compatibleStart = knowledge.surveyed.surfacesAt(witnessedStart.x(), witnessedStart.z()).stream()
                .anyMatch(surface -> Math.abs((long) witnessedStart.y() - surface.y()) <= 1L);
        if (!state.bootstrap().bounds().contains(witnessedStart.support())
                || !knowledge.geometry.knowsSupport(witnessedStart) && !compatibleStart
                    && !port.ownedAccessSurfaces().contains(witnessedStart))
            throw new KnownPedestrianNavigation.RouteUnavailable(
                    "field worker body is not on retained known support");
        if (!knowledge.geometry.knowsSupport(witnessedStart) && !port.ownedAccessSurfaces().contains(witnessedStart)) {
            // Preserve the existing exact witnessed-column exception, never a remote passage.
            var departure = cached.witnessedDepartures().get(witnessedStart);
            if (departure != null) return departure;
            var cleared = new HashSet<BlockPosition>(); clearance(cleared, witnessedStart);
            var hard = knowledge.hard.overlay(cleared, Set.of());
            departure = new KnownPedestrianRouteKnowledge(state.bootstrap(), hard, new AccessSurvey(knowledge.surveyed, knowledge.accessRestrictions),
                    new WitnessedScope(knowledge.scopeKey, witnessedStart), knowledge.overlay, knowledge.raisedDepartureSupports, knowledge.capturedGround);
            if (cached.witnessedDepartures().size() >= 32)
                cached.witnessedDepartures().remove(cached.witnessedDepartures().keySet().iterator().next());
            cached.witnessedDepartures().put(witnessedStart, departure);
            return departure;
        }
        // This factory supplies knowledge, not actor clearance admission. The shared
        // profiled route query distinguishes UNKNOWN_GEOMETRY from a proven obstacle.
        // In particular, a pending neighbouring block observation is not NO_PATH.
        return knowledge;
    }

    /** Only obstacle facts affect geometry; growth, yield and worker progress do not. */
    private static Set<BlockPosition> fieldObstructions(ResourceFieldCycle cycle) {
        return FIELD_OBSTRUCTIONS.get(List.of(cycle), "field-obstructions", () -> compileFieldObstructions(cycle));
    }
    private static Set<BlockPosition> compileFieldObstructions(ResourceFieldCycle cycle) {
        Set<BlockPosition> hard = new HashSet<>();
        for (ResourceFieldLayout.Cell cell : cycle.layout().cells()) {
            ResourceFieldCycle.CellState condition = cycle.cell(cell.id());
            if (condition.crop() == ResourceFieldCycle.Crop.OBSTRUCTED
                    || condition.soil() == ResourceFieldCycle.Soil.OBSTRUCTED)
                hard.add(cell.soil().support());
            if (condition.workAccessBlocked())
                hard.add(cell.workstation().support().offset(0, 2, 0));
        }
        return Set.copyOf(hard);
    }

    public List<SurfaceAnchor> path(SurfaceAnchor start, MovementOrder order) {
        Objects.requireNonNull(start, "pedestrian route start");
        Objects.requireNonNull(order, "pedestrian route order");
        return KnownPedestrianNavigation.route(geometryFrom(start), start, order);
    }

    /** Explicit task exclusions for bounded alternative selection, not caller-owned terrain rules. */
    public KnownPedestrianRouteKnowledge withTaskExclusions(Set<SurfaceAnchor> excluded) {
        excluded = Set.copyOf(Objects.requireNonNull(excluded, "excluded task surfaces"));
        if (excluded.size() > io.farfrontier.palemirror.frontier.v3.model.navigation.TraversalRejoin.MAX_SURFACES)
            throw new IllegalArgumentException("task surface exclusions exceed the bounded path profile");
        return excludingAccessSurfaces(excluded);
    }

    /** Closed service declarations, bounded by the installed world's registry rather
     * than the caller-owned local rejoin profile. This grants no new access. */
    KnownPedestrianRouteKnowledge excludingServiceBoundaries(java.util.Collection<ServiceAccessBoundary> boundaries) {
        var excluded = boundaries.stream().flatMap(boundary -> boundary.occupiedSurfaces().stream())
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        return excludingAccessSurfaces(excluded);
    }

    private KnownPedestrianRouteKnowledge excludingAccessSurfaces(Set<SurfaceAnchor> excluded) {
        if (excluded.isEmpty()) return this;
        var exact = Set.copyOf(excluded);
        return constrainedViews.get(exact, () -> constrainAccessSurfaces(exact));
    }

    private final BoundedValueMemo<Set<SurfaceAnchor>, KnownPedestrianRouteKnowledge> constrainedViews = new BoundedValueMemo<>(16);
    private KnownPedestrianRouteKnowledge constrainAccessSurfaces(Set<SurfaceAnchor> excluded) {
        var forbidden = excluded.stream().map(SurfaceAnchor::support).collect(java.util.stream.Collectors.toSet());
        var allowedDepartures = new HashSet<>(raisedDepartureSupports);
        excluded.forEach(surface -> allowedDepartures.remove(surface.support()));
        var constrainedKnowledge = new KnownPedestrianRouteKnowledge(bootstrap, hard, new AccessSurvey(surveyed, accessRestrictions).excluding(forbidden),
                new TaskExclusionScope(scopeKey, excluded), overlay, allowedDepartures, capturedGround);
        return (profile == null ? constrainedKnowledge : constrainedKnowledge.forProfile(profile))
                .withOutwardServiceBoundaries(outwardBoundaries);
    }

    /** Explicit task exclusions for bounded alternative selection, not caller-owned terrain rules. */
    public List<SurfaceAnchor> pathAvoiding(SurfaceAnchor start, MovementOrder order, Set<SurfaceAnchor> excluded) {
        excluded = Set.copyOf(Objects.requireNonNull(excluded, "excluded task surfaces"));
        if (excluded.size() > io.farfrontier.palemirror.frontier.v3.model.navigation.TraversalRejoin.MAX_SURFACES)
            throw new IllegalArgumentException("task surface exclusions exceed the bounded path profile");
        if (excluded.isEmpty()) return path(start, order);
        return withTaskExclusions(excluded).path(start, order);
    }

    public SurfaceAnchor supportAt(int x, int z) {
        return surveyed.at(x, z);
    }
    public List<SurfaceAnchor> surfacesAt(int x, int z) { return geometry.surfacesAt(x, z); }
    /** Read-only known geometry; callers may choose semantic goals, not invent traversability. */
    public io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteGeometry geometry() { return geometry; }

    static Set<BlockPosition> staticOccupancy(FrontierBootstrap bootstrap) {
        var result=new HashSet<>(retainedStaticOccupancy(bootstrap));
        // Coarse legacy/bootstrap clients cannot consume fractional shapes. Keep their
        // conservative solid occupancy; detailed pedestrian queries use the shared provider.
        for(var settlement:bootstrap.settlements())for(var structure:settlement.structures())
            if(structure.definition().representation()==io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingDefinition.Representation.AUTHORED)
                io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingSpatialPlan.of(structure).blocks().forEach((p,cell)-> {
                    var material=(StructureMaterial.Authored)cell.material();
                    if(io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingCollisionCatalog.standard(material.block())
                            .flatMap(io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationObservation::cell)
                            .map(value->!value.shape().boxes().isEmpty()).orElse(true))result.add(p);
                });
        return result;
    }
    private static Set<BlockPosition> retainedStaticOccupancy(FrontierBootstrap bootstrap) {
        var cache = cache();
        if (cache.cachedBootstrap != bootstrap) {
            cache.cachedStaticOccupancy = RegionalBlockSet.copyOf(compileStaticOccupancy(bootstrap));
            cache.cachedBootstrap = bootstrap;
        }
        // Passages and dynamic overlays mutate their own view, never the cached base.
        return cache.cachedStaticOccupancy;
    }

    private static Set<BlockPosition> compileStaticOccupancy(FrontierBootstrap bootstrap) {
        Set<BlockPosition> occupied = new HashSet<>();
        for (Settlement settlement : bootstrap.settlements())
            occupied.addAll(FrontierGrayboxPlan.intactStructurePedestrianObstacles(
                    bootstrap.terrain(), settlement.structures()));
        occupied.addAll(FrontierGrayboxPlan.intactOrganOccupancy(bootstrap.hive().organs()));
        return occupied;
    }

    private static boolean blocked(SurfaceAnchor surface, Set<BlockPosition> occupied) {
        return occupied.contains(surface.support()) || occupied.contains(surface.support().offset(0, 1, 0))
                || occupied.contains(surface.support().offset(0, 2, 0));
    }

    private static void clearance(Set<BlockPosition> cleared, SurfaceAnchor surface) {
        cleared.add(surface.support());
        cleared.add(surface.support().offset(0, 1, 0));
        cleared.add(surface.support().offset(0, 2, 0));
    }

    // Geometry, profile and access scope belong to this immutable view. Repeated
    // cooperative route polls reuse only candidate facts, never availability,
    // route completion, reservations or permission to interact with a container.
    private final BoundedValueMemo<InteractionQuery, io.farfrontier.palemirror.frontier.v3.model.geometry.BlockWorkAccess.Assessment> interactions = BoundedValueMemo.readMostly(64);
    private record InteractionQuery(BlockPosition target,
            io.farfrontier.palemirror.frontier.v3.model.geometry.BlockInteractionReach reach) { }
}
