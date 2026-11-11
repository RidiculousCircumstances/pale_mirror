package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.navigation.KnownPedestrianNavigation;
import io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteReceipt;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Closed placement Strategies. The lease purpose remains unchanged; placement awards no arrival. */
public final class AmbientPlacementPolicy {
    @FunctionalInterface private interface Strategy {
        List<SurfaceAnchor> candidates(FrontierWorldState state, AmbientActorLease lease);
        default Optional<PedestrianRouteReceipt> selectedRoute(FrontierWorldState state, AmbientActorLease lease, SurfaceAnchor surface) {
            requireExact(lease, surface); return Optional.empty();
        }
        default void requireSelected(FrontierWorldState state, AmbientActorLease lease, SurfaceAnchor surface, PedestrianRouteReceipt route) {
            throw new IllegalArgumentException("this placement capability admits only the exact retained body");
        }
        default FrontierWorldState admitted(FrontierWorldState state, AmbientActorLease lease, BodyPosition body) { return state; }
    }
    private static final Map<AmbientGoalKind, Strategy> STRATEGIES = Map.ofEntries(
            Map.entry(AmbientGoalKind.MEAL, new Strategy() {
                @Override public List<SurfaceAnchor> candidates(FrontierWorldState state, AmbientActorLease lease) {
                    return ResidentMealAdmissionPlacement.mayRelocate(state, lease.actorId())
                            ? localServiceZone(state, lease) : exact(state, lease);
                }
                @Override public FrontierWorldState admitted(FrontierWorldState state, AmbientActorLease lease, BodyPosition body) {
                    return ResidentMealAdmissionPlacement.confirmed(state, lease.actorId(), body);
                }
                @Override public Optional<PedestrianRouteReceipt> selectedRoute(FrontierWorldState state, AmbientActorLease lease, SurfaceAnchor surface) {
                    if (!ResidentMealAdmissionPlacement.mayRelocate(state, lease.actorId())) { requireExact(lease, surface); return Optional.empty(); }
                    return selectedServiceRoute(state, lease, surface);
                }
                @Override public void requireSelected(FrontierWorldState state, AmbientActorLease lease, SurfaceAnchor surface, PedestrianRouteReceipt route) {
                    if (!ResidentMealAdmissionPlacement.mayRelocate(state, lease.actorId()))
                        throw new IllegalArgumentException("the meal's physical step forbids relocation");
                    requireServiceRoute(state, lease, surface, route);
                }
            }),
            Map.entry(AmbientGoalKind.ACTOR_MOVEMENT, new Strategy() {
                @Override public List<SurfaceAnchor> candidates(FrontierWorldState state, AmbientActorLease lease) { return movementZone(state, lease); }
                @Override public Optional<PedestrianRouteReceipt> selectedRoute(FrontierWorldState state, AmbientActorLease lease, SurfaceAnchor surface) {
                    var local = movementKnowledge(state, lease).localPlacementRoutes(lease.handoffBody().supportingSurface()).get(surface);
                    return local == null ? selectedServiceRoute(state, lease, surface) : Optional.of(new PedestrianRouteReceipt(local));
                }
                @Override public void requireSelected(FrontierWorldState state, AmbientActorLease lease, SurfaceAnchor surface, PedestrianRouteReceipt route) {
                    var scope = LocalNavigationEnvelope.around(lease.handoffBody(), lease.handoffBody());
                    if (route.route().stream().allMatch(value -> scope.contains(value.support())))
                        movementKnowledge(state, lease).requireLocalPlacementRoute(route);
                    else requireServiceRoute(state, lease, surface, route);
                }
            }),
            Map.entry(AmbientGoalKind.WORK, new ServiceStrategy()),
            Map.entry(AmbientGoalKind.CLINICAL_CARE, new ServiceStrategy()),
            Map.entry(AmbientGoalKind.GUARD, new ServiceStrategy()),
            Map.entry(AmbientGoalKind.PATROL, new ServiceStrategy()),
            Map.entry(AmbientGoalKind.SCOUT_PATROL, AmbientPlacementPolicy::exact),
            Map.entry(AmbientGoalKind.TRANSIT, AmbientPlacementPolicy::exact),
            Map.entry(AmbientGoalKind.ENGINEERING_ASSEMBLY, AmbientPlacementPolicy::exact),
            Map.entry(AmbientGoalKind.HIVE_TASK_ASSEMBLY, AmbientPlacementPolicy::exact),
            Map.entry(AmbientGoalKind.HIVE_TASK_RETURN, AmbientPlacementPolicy::exact));
    static {
        if (STRATEGIES.size() != AmbientGoalKind.values().length)
            throw new IllegalStateException("ambient placement capability registry is incomplete");
    }
    /** Validate the closed catalog at world composition, before a player can demand any body. */
    public static void requireComposition(){if(!STRATEGIES.keySet().equals(java.util.EnumSet.allOf(AmbientGoalKind.class)))throw new IllegalStateException("ambient placement capability registry is incomplete");}
    private AmbientPlacementPolicy() { }
    private static final class ServiceStrategy implements Strategy {
        @Override public List<SurfaceAnchor> candidates(FrontierWorldState state, AmbientActorLease lease) { return localServiceZone(state, lease); }
        @Override public Optional<PedestrianRouteReceipt> selectedRoute(FrontierWorldState state, AmbientActorLease lease, SurfaceAnchor surface) {
            return selectedServiceRoute(state, lease, surface);
        }
        @Override public void requireSelected(FrontierWorldState state, AmbientActorLease lease, SurfaceAnchor surface, PedestrianRouteReceipt route) {
            requireServiceRoute(state, lease, surface, route);
        }
    }
    /** Immutable, dependency-local basis for optional birth proposals. No lease/body authority. */
    public static final class Preparation {
        private final FrontierWorldState state;
        private final AmbientActorLease lease;
        private final KnownPedestrianRouteKnowledge geometry;
        private final java.util.Set<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region> regions;
        private List<SurfaceAnchor> candidates;
        private int next;
        private final Map<SurfaceAnchor,Optional<PedestrianRouteReceipt>> proofs=new java.util.LinkedHashMap<>();
        public Preparation(FrontierWorldState state,AmbientActorLease lease) {
            this.state=state;this.lease=lease;
            geometry=KnownPedestrianRouteKnowledge.forFrontier(state);
            var local=new java.util.HashSet<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region>();
            var origin=lease.handoffBody().supportingSurface();
            // A waiting point is at most 16 from its centre; its alternatives another 16 away.
            for(int x=Math.floorDiv(origin.x()-34,16);x<=Math.floorDiv(origin.x()+34,16);x++)
                for(int z=Math.floorDiv(origin.z()-34,16);z<=Math.floorDiv(origin.z()+34,16);z++)
                    local.add(new io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region(x,z));
            regions=java.util.Set.copyOf(local);
        }
        public boolean current(FrontierWorldState current) {
            if(state.bootstrap()!=current.bootstrap() || !lease.equals(current.ambientLeases().get(lease.actorId()))
                    || !java.util.Objects.equals(state.actorMovements().get(lease.actorId()),current.actorMovements().get(lease.actorId()))
                    || !java.util.Objects.equals(state.actorLocations().get(lease.actorId()).navigationProfile(),current.actorLocations().get(lease.actorId()).navigationProfile())
                    || !java.util.Objects.equals(state.actorLocations().get(lease.actorId()).departurePose(),current.actorLocations().get(lease.actorId()).departurePose())
                    || lease.goal()==AmbientGoalKind.MEAL && !java.util.Objects.equals(state.humanPopulation().meals().get(lease.actorId()),current.humanPopulation().meals().get(lease.actorId()))
                    || !ServiceBoundaryComposition.operationalDeclarations(state).equals(ServiceBoundaryComposition.operationalDeclarations(current)))return false;
            if(KnownPedestrianRouteKnowledge.sameGeometryInputs(state,current))return true;
            var before=geometry.geometry().regionalRevision();
            var after=KnownPedestrianRouteKnowledge.forFrontier(current).geometry().regionalRevision();
            return before.isPresent() && after.isPresent() && after.orElseThrow().matches(before.orElseThrow(),regions);
        }
        /** One candidate per worker slice; partial search never becomes a body permission. */
        public Optional<Map<SurfaceAnchor,Optional<PedestrianRouteReceipt>>> advance() {
            if(candidates==null) { candidates=AmbientPlacementPolicy.candidates(state,lease);return Optional.empty(); }
            if(next>=candidates.size())return Optional.of(java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(proofs)));
            var candidate=candidates.get(next);
            try { proofs.put(candidate,selectedRoute(state,lease,candidate));next++; }
            catch(KnownPedestrianNavigation.RouteUnavailable unavailable) {
                if(io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRoutePlanning.awaitingDependency())throw unavailable;
                next++;
            }
            return Optional.empty();
        }
        public io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteRequest currentRequest(
                FrontierWorldState current,io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteRequest prior) {
            var views=new ArrayList<KnownPedestrianRouteKnowledge>();views.add(localPlacementKnowledge(current,lease));
            if(lease.goal()==AmbientGoalKind.ACTOR_MOVEMENT)views.add(movementKnowledge(current,lease));
            ServiceBoundaryComposition.turnoverPoint(current,lease.handoffBody().supportingSurface())
                    .ifPresent(point->views.add(serviceKnowledge(current,lease,point)));
            return views.stream().map(view->view.routeRequest(prior.start(),prior.target(),prior.extent()))
                    .filter(prior::sameDemand).findFirst().orElseThrow(()->new IllegalArgumentException("placement dependency lost its declared knowledge scope"));
        }
    }
    public static List<SurfaceAnchor> candidates(FrontierWorldState state, AmbientActorLease lease) {
        if (!lease.equals(state.ambientLeases().get(lease.actorId())) || lease.status() != AmbientLeaseStatus.PREPARED)
            throw new IllegalArgumentException("placement needs the exact prepared lease");
        return STRATEGIES.get(lease.goal()).candidates(state, lease);
    }
    public static FrontierWorldState admitted(FrontierWorldState state, AmbientActorLease previous, BodyPosition body) {
        return STRATEGIES.get(previous.goal()).admitted(state, previous, body);
    }
    /** Producer-owned selected proof. The body controller separately witnesses physical birth/position. */
    public static Optional<PedestrianRouteReceipt> selectedRoute(FrontierWorldState state, AmbientActorLease lease, SurfaceAnchor surface) {
        if (!lease.equals(state.ambientLeases().get(lease.actorId())) || lease.status() != AmbientLeaseStatus.PREPARED)
            throw new IllegalArgumentException("placement needs the exact prepared lease");
        if (surface.equals(lease.handoffBody().supportingSurface())) return Optional.empty();
        return STRATEGIES.get(lease.goal()).selectedRoute(state, lease, surface);
    }
    /** Event/replay validation: declared capability and selected geometry only; never candidate search. */
    public static void requireSelected(FrontierWorldState state, AmbientActorLease lease, SurfaceAnchor surface,
                                       Optional<PedestrianRouteReceipt> receipt) {
        if (surface.equals(lease.handoffBody().supportingSurface())) {
            if (receipt.isPresent()) throw new IllegalArgumentException("exact body placement cannot carry a relocation route");
            return;
        }
        var route = receipt.orElseThrow(() -> new IllegalArgumentException("relocated body lacks its selected access proof"));
        if (!route.route().getFirst().equals(lease.handoffBody().supportingSurface()) || !route.route().getLast().equals(surface))
            throw new IllegalArgumentException("body placement has foreign route endpoints");
        STRATEGIES.get(lease.goal()).requireSelected(state, lease, surface, route);
    }
    private static void requireExact(AmbientActorLease lease, SurfaceAnchor surface) {
        if (!surface.equals(lease.handoffBody().supportingSurface())) throw new IllegalArgumentException("placement is not the exact retained body");
    }
    private static KnownPedestrianRouteKnowledge movementKnowledge(FrontierWorldState state, AmbientActorLease lease) {
        var movement = state.actorMovements().get(lease.actorId());
        if (movement == null) throw new IllegalArgumentException("movement placement lost its exact movement");
        return io.farfrontier.palemirror.frontier.v3.process.ActorMovementProviders.require(movement).placementKnowledge(state, movement);
    }
    private static List<SurfaceAnchor> exact(FrontierWorldState state, AmbientActorLease lease) {
        return List.of(lease.handoffBody().supportingSurface());
    }
    private static List<SurfaceAnchor> movementZone(FrontierWorldState state, AmbientActorLease lease) {
        var result = new ArrayList<>(serviceZone(state, lease));
        var movement = state.actorMovements().get(lease.actorId());
        if (movement != null) {
            var knowledge = io.farfrontier.palemirror.frontier.v3.process.ActorMovementProviders.require(movement)
                    .placementKnowledge(state, movement);
            try {
                for (var candidate : knowledge.localPlacement(lease.handoffBody().supportingSurface()))
                    if (!result.contains(candidate)) result.add(candidate);
            } catch (KnownPedestrianNavigation.RouteUnavailable unavailable) {
                // Unknown or changed support does not authorize invented neighbouring geometry.
            }
        }
        return List.copyOf(result);
    }
    /** Birth proposals only. Existing indexed bodies are never moved by placement policy. */
    private static KnownPedestrianRouteKnowledge localPlacementKnowledge(FrontierWorldState state, AmbientActorLease lease) {
        return PedestrianLocalDeparture.departure(state, lease.handoffBody().supportingSurface()).forActor(state, lease.actorId());
    }
    private static List<SurfaceAnchor> localServiceZone(FrontierWorldState state, AmbientActorLease lease) {
        // Service turnover has its own declared buffer and arbitration. Extend only
        // births outside it; a local alternative must not become a second service socket.
        if (ServiceBoundaryComposition.turnoverPoint(state,lease.handoffBody().supportingSurface()).isPresent())
            return serviceZone(state,lease);
        var result = new ArrayList<>(exact(state, lease));
        try {
            result.addAll(localPlacementKnowledge(state, lease).localPlacement(lease.handoffBody().supportingSurface()).stream()
                    .filter(surface -> !result.contains(surface)).toList());
        } catch (KnownPedestrianNavigation.RouteUnavailable unavailable) {
            // Optional neighbours cannot erase the retained spatial cell.
            // The body owner still proves its actual contact and clearance;
            // this preserves no alternative route or work-arrival permission.
        }
        for (var surface : serviceZone(state, lease)) if (!result.contains(surface)) result.add(surface);
        return List.copyOf(result);
    }
    private static List<SurfaceAnchor> serviceZone(FrontierWorldState state, AmbientActorLease lease) {
        ResidentProfile resident = state.humanPopulation().resident(lease.actorId());
        if (resident == null) return exact(state, lease);
        List<SurfaceAnchor> result = new ArrayList<>(exact(state, lease));
        for (var declaration : ServiceBoundaryComposition.turnoverPoint(state, lease.handoffBody().supportingSurface()).stream().toList()) {
            var point = ServiceBoundaryComposition.geometry(state, declaration.identity());
            // These are bounded geometric proposals, not admission proofs. The physical
            // selector tries the retained body first and proves only a usable alternative.
            for (var surface : point.waitingSurfaces().stream().sorted(Comparator.comparingLong(
                    value -> distance(value, lease.handoffBody().supportingSurface()))).toList()) {
                if (!result.contains(surface)) result.add(surface);
            }
        }
        return List.copyOf(result);
    }
    private static ServiceBoundaryProvider.Declaration requireServicePoint(FrontierWorldState state, AmbientActorLease lease, SurfaceAnchor surface) {
        var resident = state.humanPopulation().resident(lease.actorId());
        if (resident == null) throw new IllegalArgumentException("service placement lacks its exact resident");
        var declaration = ServiceBoundaryComposition.turnoverPoint(state, lease.handoffBody().supportingSurface())
                .orElseThrow(() -> new IllegalArgumentException("body placement is outside a declared service zone"));
        var point = ServiceBoundaryComposition.geometry(state, declaration.identity());
        if (!point.waitingSurfaces().contains(surface)) throw new IllegalArgumentException("body placement is not a declared waiting surface");
        return declaration;
    }
    private static KnownPedestrianRouteKnowledge serviceKnowledge(FrontierWorldState state, AmbientActorLease lease,
            ServiceBoundaryProvider.Declaration point) {
        return ServiceBoundaryComposition.knowledge(state, point.identity()).forActor(state, lease.actorId());
    }
    private static Optional<PedestrianRouteReceipt> selectedServiceRoute(FrontierWorldState state, AmbientActorLease lease, SurfaceAnchor surface) {
        var local = localPlacementKnowledge(state, lease).localPlacementRoutes(lease.handoffBody().supportingSurface()).get(surface);
        if (local != null) return Optional.of(new PedestrianRouteReceipt(local));
        var point = requireServicePoint(state, lease, surface);
        var order = new MovementOrder(lease.actorId(), lease.actorId(), 0, lease.revision(), List.of(surface),
                TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.EXACT_STATION);
        return Optional.of(new PedestrianRouteReceipt(serviceKnowledge(state, lease, point).plannedPath(lease.handoffBody().supportingSurface(), order)));
    }
    private static void requireServiceRoute(FrontierWorldState state, AmbientActorLease lease, SurfaceAnchor surface, PedestrianRouteReceipt route) {
        var scope = LocalNavigationEnvelope.around(lease.handoffBody(), lease.handoffBody());
        if (route.route().stream().allMatch(value -> scope.contains(value.support())))
            localPlacementKnowledge(state, lease).requireLocalPlacementRoute(route);
        else serviceKnowledge(state, lease, requireServicePoint(state, lease, surface)).requireRoute(route.route());
    }
    private static long distance(SurfaceAnchor first, SurfaceAnchor second) {
        return Math.abs((long) first.x() - second.x()) + Math.abs((long) first.y() - second.y()) + Math.abs((long) first.z() - second.z());
    }
}
