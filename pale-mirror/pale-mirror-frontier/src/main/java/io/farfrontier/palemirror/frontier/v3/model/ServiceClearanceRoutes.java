package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.List;

/** Departure permission only. Never admits a service turn, resource access or a new private destination. */
public final class ServiceClearanceRoutes {
    private final java.util.Map<TerrainColumn, List<ServiceBoundaryProvider.Declaration>> nearby;
    private final SurfaceAnchor origin;
    private final java.util.function.Predicate<SubjectId> demand;
    private List<SettlementStructure> originBuildings;
    private final KnownPedestrianRouteKnowledge departure;
    private final KnownPedestrianRouteKnowledge publicGeometry;
    private final FrontierWorldState state;
    private final java.util.Optional<ServicePointId> incumbent;
    private final java.util.Map<SurfaceAnchor, Boolean> publicContacts = new java.util.HashMap<>();
    private final java.util.Map<SubjectId, Boolean> busy = new java.util.HashMap<>();
    private final java.util.Map<SubjectId, ServiceAccessPoint> evaluated = new java.util.HashMap<>();

    private ServiceClearanceRoutes(FrontierWorldState state, SubjectId actor, SurfaceAnchor origin, java.util.Optional<ServicePointId> incumbent) {
        this(state, actor, origin, incumbent, java.util.Optional.empty());
    }
    private ServiceClearanceRoutes(FrontierWorldState state, SubjectId actor, SurfaceAnchor origin,
            java.util.Optional<ServicePointId> incumbent,
            java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianPathProof> selected) {
        this(state, origin, incumbent, selected, state.actorLocations().get(actor).navigationProfile().footprintRadius() + 1,
                PedestrianLocalDeparture.departure(state, origin).forActor(state, actor),
                KnownPedestrianRouteKnowledge.forFrontier(state).forActor(state, actor),
                point -> ServiceAccessCapabilities.current(state, point).stream().anyMatch(value -> value.readyToEnter() || value.physicallyAdmitted()));
    }
    private ServiceClearanceRoutes(FrontierWorldState state, SurfaceAnchor origin, java.util.Optional<ServicePointId> incumbent,
            java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianPathProof> selected, int halo,
            KnownPedestrianRouteKnowledge departure, KnownPedestrianRouteKnowledge publicGeometry,
            java.util.function.Predicate<SubjectId> demand) {
        this.origin = origin; this.state = state; this.incumbent = incumbent; this.demand = demand;
        nearby = ServiceBoundaryComposition.nearbyDeclarationIndex(state);
        incumbent.ifPresent(point -> ServiceBoundaryComposition.require(state, point));
        // Reject unheld, currently demanded throats during the shared search,
        // rather than calculating an illegal shortcut for every parking target.
        var excluded = new java.util.ArrayList<ServiceAccessBoundary>();
        var outward = new java.util.ArrayList<ServiceAccessBoundary>();
        var points = selected.map(path -> selectedPoints(halo, path))
                .orElseGet(() -> ServiceBoundaryComposition.operationalDeclarations(state).values());
        for (var point : points) {
            boolean retained=incumbent.filter(point.identity()::equals).isPresent();
            if(retained)outward.add(point.boundary());
            if (point.boundary().occupied(origin.standingBody())) {
                if(!retained && demanded(point.pointId()))outward.add(point.boundary());
                continue;
            }
            if (demanded(point.pointId())) excluded.add(point.boundary());
        }
        this.publicGeometry = publicGeometry;
        this.departure = departure.excludingServiceBoundaries(excluded)
                .withOutwardServiceBoundaries(outward);
    }

    private java.util.Collection<ServiceBoundaryProvider.Declaration> selectedPoints(int halo,
            io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianPathProof path) {
        var relevant = new java.util.TreeMap<SubjectId,ServiceBoundaryProvider.Declaration>();
        for (var contact : path.surfaces()) for (int dx = -halo; dx <= halo; dx++) for (int dz = -halo; dz <= halo; dz++)
            for (var point : nearby.getOrDefault(new TerrainColumn(contact.x()+dx,contact.z()+dz),List.of()))
                relevant.put(point.pointId(),point);
        return relevant.values();
    }

    /** Only this exact path is validated with a contact-scoped demand view.
     * The scoped geometry never escapes into a new search. Current declaration
     * indexing includes absence/new points; the actor envelope covers edge contact.
     * Unrelated service demand outside that footprint cannot constrain this path. */
    public static boolean selectedParkingExitAvailable(FrontierWorldState state, SubjectId actor, SurfaceAnchor origin,
            ServicePointId incumbent, io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianPathProof path) {
        if (!path.origin().equals(origin)) return false;
        var current = new ServiceClearanceRoutes(state,actor,origin,java.util.Optional.of(incumbent),java.util.Optional.of(path));
        return !current.temporary(path.destination()) && current.selectedPathAvailable(path);
    }

    public static ServiceClearanceRoutes from(FrontierWorldState state, SubjectId actor, SurfaceAnchor actual) {
        return new ServiceClearanceRoutes(state, actor, actual, java.util.Optional.empty());
    }
    /** Independent owners supply body geometry and current demanded throats explicitly.
     * This view grants only a transient exit, never service or inventory access. */
    public static ServiceClearanceRoutes fromOwned(FrontierWorldState geometry,
            io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationFacts body,
            KnownPedestrianRouteKnowledge departure, java.util.Set<SubjectId> demandedPoints) {
        if (!geometry.bootstrap().worldId().equals(body.world())) throw new IllegalArgumentException("foreign clearance body");
        var demand = java.util.Set.copyOf(demandedPoints);
        return new ServiceClearanceRoutes(geometry, body.location().supportingSurface(), java.util.Optional.empty(), java.util.Optional.empty(),
                body.location().navigationProfile().footprintRadius() + 1, departure.forOwnedActor(body),
                KnownPedestrianRouteKnowledge.forFrontier(geometry).forOwnedActor(body), demand::contains);
    }
    public static ServiceClearanceRoutes fromService(FrontierWorldState state, SubjectId actor, SurfaceAnchor actual, ServicePointId point) {
        return new ServiceClearanceRoutes(state, actor, actual, java.util.Optional.of(point));
    }
    /** Validation of this exact clearance path only. Unlike parking, clearance
     * may stop at a declared interior contact outside its service throat. The
     * path-scoped permission view never escapes into a new route search. */
    public static void requireSelectedClearancePath(FrontierWorldState state,SubjectId actor,ServicePointId point,List<SurfaceAnchor> route) {
        var path=io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianPathProof.from(route);
        new ServiceClearanceRoutes(state,actor,path.origin(),java.util.Optional.of(point),java.util.Optional.of(path)).departure.requireRoute(route);
    }
    private boolean demanded(SubjectId point) {
        return busy.computeIfAbsent(point, demand::test);
    }
    public KnownPedestrianRouteKnowledge knowledge() { return departure; }
    public int evaluatedPointCount() { return evaluated.size(); }
    /** Exact indexed candidates only. Distant service geometry cannot affect this contact. */
    public boolean temporary(SurfaceAnchor surface) { return temporary(state, nearby, evaluated, surface); }
    private static boolean temporary(FrontierWorldState state, java.util.Map<TerrainColumn, List<ServiceBoundaryProvider.Declaration>> nearby,
            java.util.Map<SubjectId, ServiceAccessPoint> evaluated, SurfaceAnchor surface) {
        return nearby.getOrDefault(new TerrainColumn(surface.x(), surface.z()), List.of()).stream()
                .anyMatch(declaration -> declaration.idleClearanceAt(surface)
                        || ServiceAreaDestinations.temporary(evaluated.computeIfAbsent(declaration.pointId(),
                            ignored -> ServiceBoundaryComposition.geometry(state, declaration.identity())), surface));
    }
    /** A completed local activity may relinquish its body here. This is only
     * public parking classification; current HOT/COLD arrival is a separate fact.
     * Uses the existing indexed boundaries, without constructing a new exit search. */
    public static boolean publicParkingPosition(FrontierWorldState geometry,
            io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile profile, SurfaceAnchor surface) {
        return !FacilityPedestrianContacts.of(geometry.bootstrap()).noParking().contains(surface.support())
                && !SeatAccessClearance.furnitureContact(geometry, surface)
                && !temporary(geometry, ServiceBoundaryComposition.nearbyDeclarationIndex(geometry), new java.util.HashMap<>(), surface)
                && KnownPedestrianRouteKnowledge.forFrontier(geometry).forProfile(profile).traversable(List.of(surface));
    }
    public boolean publicDestination(SurfaceAnchor surface) {
        return publicContacts.computeIfAbsent(surface, contact ->
                !FacilityPedestrianContacts.of(state.bootstrap()).noParking().contains(contact.support())
                        && publicGeometry.traversable(List.of(contact)));
    }

    /** A brief body sidestep is transit, not idle parking in an exclusive service area. */
    public boolean transientDestination(SurfaceAnchor surface) {
        if (SeatAccessClearance.furnitureContact(state, surface)) return false;
        if (nearby.getOrDefault(new TerrainColumn(surface.x(), surface.z()), List.of()).stream()
                .anyMatch(point -> point.boundary().occupied(surface.standingBody()))) return false;
        if (publicDestination(surface)) return true;
        // Only transient interior clearance needs this immutable placement lookup.
        // Ordinary service and outdoor parking queries do not scan building plans.
        if (originBuildings == null) originBuildings = state.bootstrap().settlements().stream()
                .flatMap(home -> home.structures().stream())
                .filter(building -> io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingSpatialPlan.of(building)
                        .blocks().containsKey(origin.support())).toList();
        for (var building : originBuildings) {
            var plan = io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingSpatialPlan.of(building);
            if (plan.workstations().contains(surface) || !plan.blocks().containsKey(surface.support())) continue;
            if (plan.authoredFloors().contains(surface)) return true;
            var feet = building.placement().local(surface.support()).offset(0, 1, 0);
            for (var zone : building.definition().zones().values())
                if ((zone.use() == io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingDefinition.ZoneUse.DINING
                        || zone.use() == io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingDefinition.ZoneUse.REST)
                        && feet.y() == zone.volume().min().y() && zone.volume().contains(feet)) return true;
        }
        return false;
    }

    public boolean allows(List<SurfaceAnchor> route) {
        if (route.isEmpty() || !route.getFirst().equals(origin) || !publicDestination(route.getLast())) return false;
        int firstPublic = 0;
        // The declared outward prefix may traverse the facility's no-parking
        // access contacts; the public continuation begins at its first idle contact.
        while (firstPublic < route.size() && !publicDestination(route.get(firstPublic))) firstPublic++;
        if (firstPublic == route.size()) return false;
        // Only the declared, geometrically valid private exit may precede public service space.
        if (firstPublic > 0 && !departure.traversable(route.subList(0, firstPublic + 1))) return false;
        var continuation = route.subList(firstPublic, route.size());
        if (!publicGeometry.traversable(continuation)) return false;
        var touched = touched(route);
        for (var point : touched.values()) {
            var boundary = point.boundary();
            // An unused service envelope is ordinary transit, never inventory authority.
            // Keep the incumbent's outward-only crossing and currently demanded throats.
            if (incumbent.filter(point.identity()::equals).isEmpty() && !demanded(point.pointId())) continue;
            if (boundary.allowsWaitingRoute(route)) continue;
            // The first public contact may be inside its service throat. This is outward
            // clearance, not permission to cross another service zone or re-enter after leaving.
            if (firstPublic == 0 || !boundary.occupied(continuation.getFirst().standingBody())
                    || !boundary.allowsWaitingRoute(continuation)) return false;
            boolean entered = false;
            for (var surface : route.subList(0, firstPublic + 1)) {
                boolean inside = boundary.occupied(surface.standingBody());
                if (entered && !inside) return false;
                entered |= inside;
            }
        }
        return true;
    }
    /** A detached positive path faces current edges and current departure
     * permissions. A changed/unknown origin is ordinary stale evidence. */
    private boolean selectedPathAvailable(io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianPathProof path) {
        try { return path.origin().equals(origin) && departure.supportsPath(path) && allows(path.surfaces()); }
        catch (io.farfrontier.palemirror.frontier.v3.model.navigation.KnownPedestrianNavigation.RouteUnavailable changed) { return false; }
    }

    /** A short courtesy step can remain in a declared room, but cannot enter or re-enter a demanded throat. */
    public boolean allowsLocal(List<SurfaceAnchor> route) {
        if (route.isEmpty() || !route.getFirst().equals(origin) || !departure.traversable(route)) return false;
        for (var point : touched(route).values())
            if ((demanded(point.pointId()) || point.boundary().occupied(origin.standingBody()))
                    && !point.boundary().allowsWaitingRoute(route)) return false;
        return true;
    }
    private java.util.Map<SubjectId, ServiceBoundaryProvider.Declaration> touched(List<SurfaceAnchor> route) {
        var touched = new java.util.TreeMap<SubjectId, ServiceBoundaryProvider.Declaration>();
        for (var surface : route) for (var declaration : nearby.getOrDefault(
                new TerrainColumn(surface.x(), surface.z()), List.of())) touched.put(declaration.pointId(), declaration);
        return touched;
    }

}
