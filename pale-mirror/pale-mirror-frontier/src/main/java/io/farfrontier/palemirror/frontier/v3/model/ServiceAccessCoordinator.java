package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Read-only shared-boundary arbitration. Registered families own business stages and access demand. */
public final class ServiceAccessCoordinator {
    private static final ImmutableGroupView<SubjectId, io.farfrontier.palemirror.frontier.v3.model.navigation.ActorMovement,
            SubjectId> EXIT_CANDIDATES = new ImmutableGroupView<>();
    private ServiceAccessCoordinator() { }

    /** Brief supported maneuvers may use an unclaimed apron; the service turn and active exits remain exclusive.
     * Final resting/parking policy is deliberately stricter and remains with ServiceAreaDestinations. */
    public static java.util.function.Predicate<SurfaceAnchor> transientDestinations(FrontierWorldState state,SubjectId actor) {
        var claims=ServiceDestinationClaims.excludedFor(state,actor);
        return station->{
            if(claims.contains(station))return false;
            for(var point:ServiceBoundaryComposition.nearbyDeclarations(state,new TerrainColumn(station.x(),station.z()))){
                if(point.boundary().occupied(station.standingBody()))return false;
                if(!ServiceClearanceTargets.egressMayContainColumn(point.boundary(),new TerrainColumn(station.x(),station.z()))
                        || ServiceAccessCapabilities.current(state,point.pointId()).isEmpty())continue;
                if(ServiceBoundaryComposition.egressSurfaces(state,point.identity()).contains(station))return false;
            }
            return true;
        };
    }

    /** Bulk/group events can move several actors even when their subject is not an actor. */
    public static java.util.Set<SubjectId> wakePoints(FrontierWorldState previous, FrontierWorldState next) {
        var actors = new java.util.HashSet<SubjectId>();
        changedActors(previous.actorLocations(), next.actorLocations(), actors);
        changedActors(previous.actorMovements(), next.actorMovements(), actors);
        changedActors(previous.ambientLeases(), next.ambientLeases(), actors);
        changedActors(previous.actorExecutions().actors(), next.actorExecutions().actors(), actors);
        var points = new java.util.HashSet<>(ServiceAccessCapabilities.wakePoints(previous, next));
        if (previous.sceneLeases() != next.sceneLeases()) {
            var changedFences = new java.util.HashSet<SubjectId>();
            for (var state : List.of(previous, next)) for (var lease : state.sceneLeases().values()) {
                if (lease.status() != SceneLeaseStatus.CONFLICT
                        || Objects.equals(previous.sceneLeases().get(lease.id()), next.sceneLeases().get(lease.id()))) continue;
                lease.members().forEach(member -> changedFences.add(member.actorId()));
            }
            if (!changedFences.isEmpty()) for (var state : List.of(previous, next))
                for (var point : ServiceBoundaryComposition.operationalDeclarations(state).keySet())
                    if (ServiceAccessCapabilities.current(state, point).stream()
                            .anyMatch(demand -> changedFences.contains(demand.identity().actorId()))) points.add(point);
        }
        for (SubjectId actor : actors) {
            points.addAll(wakePoints(previous, actor));
            points.addAll(wakePoints(next, actor));
        }
        return java.util.Set.copyOf(points);
    }

    private static <T> void changedActors(java.util.Map<SubjectId, T> previous,
                                         java.util.Map<SubjectId, T> next, java.util.Set<SubjectId> actors) {
        ImmutableMapChanges.forEach(previous, next, change -> actors.add(change.key()));
    }

    /**
     * Address an actor's actual service footprint, not their home settlement.
     * Both sides of a transition are needed: completing an exit removes its
     * context and can leave the body outside the point it just released.
     */
    public static java.util.Set<SubjectId> wakePoints(FrontierWorldState state, SubjectId actorId) {
        var points = new java.util.HashSet<SubjectId>();
        var movement = state.actorMovements().get(actorId);
        if (movement != null) {
            movement.context().clearancePoint().ifPresent(points::add);
            movement.context().entranceClaim(movement).map(ServiceAccessDemand.Identity::pointId).ifPresent(points::add);
        }
        var actor = state.actorLocations().get(actorId);
        if (actor != null) ServiceBoundaryComposition.nearbyDeclarations(state,
                    new TerrainColumn(actor.body().x(), actor.body().z())).stream()
                // Approaches and waiting pockets also change distance arbitration.
                // A parked continuation must wake when its next visitor reaches the buffer,
                // rather than only after somebody has already crossed the exclusive boundary.
                .forEach(point -> points.add(point.pointId()));
        return java.util.Set.copyOf(points);
    }

    public static ServiceAccessBoundary boundary(FrontierWorldState state, SubjectId pointId) {
        return ServiceBoundaryComposition.boundary(state, pointId);
    }

    public static boolean witnessedActorMovementExit(FrontierWorldState state,
                                                     io.farfrontier.palemirror.frontier.v3.model.navigation.ActorMovement movement,
                                                     BodyPosition observedBody) {
        ActorLocation actor = state.actorLocations().get(movement.order().actorId());
        if (actor == null || actor.body().equals(observedBody)) return false;
        // Every journey can leave an occupied service point. A declared service-exit
        // context owns a particular clearance job, not the physical fact of departure:
        // input-to-station, patrol and other ordinary legs must release their source too.
        return ServiceBoundaryComposition.nearbyDeclarations(state,
                new TerrainColumn(actor.body().x(), actor.body().z())).stream()
                .anyMatch(point -> witnessedExit(point.boundary(), actor.body(), observedBody));
    }
    public enum AccessReason { RESOURCE_WAIT, EXIT_IN_PROGRESS, CURRENT_OCCUPANT, SELF_CARE_TURN, WORK_TURN, NO_READY_WORKER }
    public record AccessDecision(boolean allowed, AccessReason reason, Optional<SubjectId> actor) { }
    public static List<ServiceAccessDemand> currentDemands(FrontierWorldState state, SubjectId point) {
        return ServiceAccessCapabilities.current(state, point);
    }
    /** Exact inputs of availability arbitration, without choosing or sorting a
     * winner again. Used by an already prepared COLD movement at publication. */
    public record AvailabilityInputs(ServiceAccessBoundary boundary, List<ServiceAccessDemand> demands,
            java.util.Map<SubjectId, Visitor> visitors, java.util.Set<SubjectId> departing, boolean requestedCold) {
        public AvailabilityInputs { demands = List.copyOf(demands); visitors = java.util.Map.copyOf(visitors); departing = java.util.Set.copyOf(departing); }
    }
    public record Visitor(BodyPosition body, boolean committedEntrance, boolean committedColdEntrance) { }
    public static AvailabilityInputs availabilityInputs(FrontierWorldState state, ServiceAccessDemand.Identity requested) {
        var access = boundary(state, requested.pointId()); var demands = ServiceAccessCapabilities.current(state, requested.pointId());
        var visitors = new java.util.HashMap<SubjectId, Visitor>();
        for (var demand : demands) {
            var actor = demand.identity().actorId(); var move = state.actorMovements().get(actor);
            visitors.put(actor, new Visitor(currentBody(state, actor), committedEntrance(state, demand), move != null
                    && move.coldTravel().filter(travel -> travel.route().size() > 1 && access.occupied(travel.route().get(1).standingBody())).isPresent()));
        }
        var departing = new java.util.HashSet<SubjectId>();
        for (var actor : EXIT_CANDIDATES.keys(state.bootstrap(), state.actorMovements(), movement ->
                movement.context().clearancePoint().map(java.util.Set::of).orElseGet(java.util.Set::of), requested.pointId())) {
            var move = state.actorMovements().get(actor);
            if (move.context().clearancePoint().equals(Optional.of(requested.pointId())) && !awaitingBody(state, actor)
                    && access.occupied(currentBody(state, actor))
                    && (ServiceAccessCapabilities.priority(requested) != ServiceAccessDemand.Priority.SELF_CARE || !actor.equals(requested.actorId())))
                departing.add(actor);
        }
        return new AvailabilityInputs(access, demands, visitors, departing, ActorExecutionCoordinator.coldAvailable(state, requested.actorId()));
    }
    public static boolean available(FrontierWorldState state, ServiceAccessDemand.Identity requested) {
        return decision(state, requested).allowed();
    }
    public static AccessDecision decision(FrontierWorldState state, ServiceAccessDemand.Identity requested) {
        Objects.requireNonNull(state, "service access state");
        Objects.requireNonNull(requested, "complete service identity");
        var access = boundary(state, requested.pointId());
        var demands = ServiceAccessCapabilities.current(state, requested.pointId());
        // A waiting declaration retains its identity and physical footprint but cannot win entry.
        if (demands.stream().anyMatch(demand -> demand.identity().equals(requested) && !demand.readyToEnter())) return new AccessDecision(false, AccessReason.RESOURCE_WAIT, Optional.of(requested.actorId()));
        var selfCare = demands.stream().filter(ServiceAccessDemand::readyToEnter).filter(demand -> demand.priority() == ServiceAccessDemand.Priority.SELF_CARE).toList();
        var entering = selfCare.stream().filter(demand -> demand.presence() == ServiceAccessDemand.Presence.ENTERING || committedEntrance(state, demand))
                .min(Comparator.comparingLong(ServiceAccessDemand::requestedAtTick)
                        .thenComparing(demand -> demand.identity().actorId()));
        var workers = demands.stream().filter(ServiceAccessDemand::readyToEnter).filter(demand -> demand.priority() == ServiceAccessDemand.Priority.WORK)
                .sorted(approachOrder(state, access)).toList();
        boolean requestingSelfCare = ServiceAccessCapabilities.priority(requested) == ServiceAccessDemand.Priority.SELF_CARE;
        var departing = EXIT_CANDIDATES.keys(state.bootstrap(), state.actorMovements(), movement ->
                movement.context().clearancePoint().map(java.util.Set::of).orElseGet(java.util.Set::of), requested.pointId())
                .stream().map(state.actorMovements()::get).filter(movement ->
                movement.context().clearancePoint().equals(Optional.of(requested.pointId()))
                        && !awaitingBody(state, movement.order().actorId())
                        && access.occupied(currentBody(state, movement.order().actorId()))
                        && (!requestingSelfCare || !movement.order().actorId().equals(requested.actorId()))).findFirst();
        // Priority selects the next visitor; it cannot revoke an incumbent's
        // atomic service/clearance turn while another visitor approaches.
        var incumbent = demands.stream()
                // A retained resource wait declares its identity/footprint, not an exclusive turn.
                // An already admitted physical effect still owns its atomic interaction.
                .filter(demand -> demand.readyToEnter() || demand.physicallyAdmitted())
                .filter(demand -> demand.presence() == ServiceAccessDemand.Presence.OCCUPIED)
                .min(Comparator.comparing(ServiceAccessDemand::priority)
                        .thenComparing(demand -> !demand.physicallyAdmitted())
                        .thenComparingLong(ServiceAccessDemand::requestedAtTick)
                        .thenComparing(demand -> demand.identity().ownerId()));
        if (departing.isPresent()) return new AccessDecision(false, AccessReason.EXIT_IN_PROGRESS, Optional.of(departing.orElseThrow().order().actorId()));
        // Access belongs to the physical visitor. A successor activity of that same
        // actor does not compete with its own body. UAE/checkpoint admission still
        // owns permission to interrupt the old activity or begin a physical effect.
        if (incumbent.isPresent()) return new AccessDecision(incumbent.orElseThrow().identity().actorId().equals(requested.actorId()),
                AccessReason.CURRENT_OCCUPANT, Optional.of(incumbent.orElseThrow().identity().actorId()));
        // COLD journeys retain their independent timed approaches; only the atomic
        // interaction is exclusive. A physically retained visitor additionally needs
        // one entrance winner so real bodies do not crowd the same doorway.
        if (ActorExecutionCoordinator.coldAvailable(state, requested.actorId())) {
            if (requestingSelfCare || entering.isPresent()) return new AccessDecision(requestingSelfCare
                    && entering.map(demand -> demand.identity().equals(requested)).orElse(true),
                    AccessReason.SELF_CARE_TURN, entering.map(demand -> demand.identity().actorId()));
            return workers.stream().findFirst().map(demand -> new AccessDecision(demand.identity().equals(requested),
                    AccessReason.WORK_TURN, Optional.of(demand.identity().actorId())))
                    .orElseGet(() -> new AccessDecision(false, AccessReason.NO_READY_WORKER, Optional.empty()));
        }
        var nextSelfCare = entering.or(() -> selfCare.stream().min(approachOrder(state, access)));
        if (nextSelfCare.isPresent()) return new AccessDecision(nextSelfCare.orElseThrow().identity().equals(requested),
                AccessReason.SELF_CARE_TURN, nextSelfCare.map(demand -> demand.identity().actorId()));
        // Discovery can assess a prospective meal before its demand is committed.
        // It may enter a vacant point, but cannot compete with an existing claimant.
        if (requestingSelfCare) return new AccessDecision(true, AccessReason.SELF_CARE_TURN, Optional.empty());
        return workers.stream().findFirst().map(demand -> new AccessDecision(demand.identity().equals(requested),
                AccessReason.WORK_TURN, Optional.of(demand.identity().actorId())))
                .orElseGet(() -> new AccessDecision(false, AccessReason.NO_READY_WORKER, Optional.empty()));
    }

    private static boolean committedEntrance(FrontierWorldState state, ServiceAccessDemand demand) {
        var movement = state.actorMovements().get(demand.identity().actorId());
        return movement != null && movement.context().entranceClaim(movement).equals(Optional.of(demand.identity()));
    }
    /** A future request cannot hold the door ahead of a visitor already waiting
     * there. Preserve an explicitly committed shared journey or COLD entrance until its witnessed arrival; only
     * visitors already at a declared waiting pocket compete by request age,
     * while distant uncommitted approaches compete by distance. No route is planned. */
    static Comparator<ServiceAccessDemand> approachOrder(FrontierWorldState state, ServiceAccessBoundary access) {
        return Comparator.<ServiceAccessDemand, Boolean>comparing(demand ->
                        demand.presence() != ServiceAccessDemand.Presence.OCCUPIED)
                .thenComparing(demand -> !committedEntrance(state, demand))
                .thenComparing(demand -> {
                    var movement = state.actorMovements().get(demand.identity().actorId());
                    return movement == null || movement.coldTravel().filter(travel ->
                            travel.route().size() > 1 && access.occupied(travel.route().get(1).standingBody())).isEmpty();
                })
                .thenComparing(demand -> demand.presence() != ServiceAccessDemand.Presence.WAITING)
                .thenComparingLong(demand -> demand.presence() == ServiceAccessDemand.Presence.WAITING
                        ? demand.requestedAtTick() : access.distanceFrom(currentBody(state, demand.identity().actorId())))
                .thenComparingLong(ServiceAccessDemand::requestedAtTick)
                .thenComparing(demand -> demand.identity().ownerId());
    }

    /** The registered owner may delegate an access claim distinct from its movement owner. */
    public static void requireDeclared(FrontierWorldState state, ServiceAccessDemand.Identity requested) {
        if (ServiceAccessCapabilities.current(state, requested.pointId()).stream()
                .noneMatch(demand -> demand.identity().equals(requested)))
            throw new IllegalArgumentException("service approach has no exact current owner declaration: " + requested);
    }

    /** COLD transit is shared; only entry into the service boundary needs a turn. */
    public static boolean mayAdvance(FrontierWorldState state, ServiceAccessDemand.Identity requested,
                                     SurfaceAnchor destination) {
        Objects.requireNonNull(destination, "service approach destination");
        Objects.requireNonNull(requested, "complete service approach identity");
        requireDeclared(state, requested);
        return boundary(state, requested.pointId()).cleared(destination.standingBody()) || available(state, requested);
    }

    /** Access ends at the first witnessed exit, never on a later work or return-route endpoint. */
    public static boolean witnessedExit(ServiceAccessBoundary boundary, BodyPosition previous, BodyPosition observed) {
        return boundary.occupied(previous) && boundary.cleared(observed);
    }

    static boolean occupies(FrontierWorldState state, ServiceAccessBoundary access, SubjectId actorId) {
        return !awaitingBody(state, actorId) && access.occupied(currentBody(state, actorId));
    }

    private static boolean awaitingBody(FrontierWorldState state, SubjectId actorId) {
        AmbientActorLease ambient = state.ambientLeases().get(actorId);
        return ambient != null && ambient.status() == AmbientLeaseStatus.PREPARED
                || state.sceneLeases().values().stream().anyMatch(lease -> lease.status() == SceneLeaseStatus.PREPARED
                        && lease.retainsMemberCustody(actorId));
    }

    private static BodyPosition currentBody(FrontierWorldState state, SubjectId actorId) {
        ActorLocation actor = state.actorLocations().get(actorId);
        if (actor == null) throw new IllegalArgumentException("service access has no exact actor position");
        return actor.body();
    }

    /** Derived turnover request; activity owns whether and when this occupant may leave. */
    public static Optional<ServiceBoundaryProvider.Declaration> turnoverPoint(FrontierWorldState state, SubjectId residentId) {
        ResidentProfile resident = state.humanPopulation().resident(residentId);
        ActorLocation actor = state.actorLocations().get(residentId);
        if (resident == null || actor == null) return Optional.empty();
        // A service visitor need not belong to the facility's settlement.
        // The declared point owns geometry; residence owns neither occupancy nor exit.
        return ServiceBoundaryComposition.turnoverPoint(state, actor.supportingSurface());
    }

    /**
     * A personal clear, materialized apron spot, selected before the permit is taken and then
     * retained by the meal. Another resident's current body is never chosen as an exit.
     */
    public static Optional<SurfaceAnchor> mealClearingSurface(FrontierWorldState state, SubjectId residentId, SubjectId containerId) {
        return mealClearingSelection(state, residentId, containerId).map(ServiceClearanceTargets.Selection::surface);
    }

    public static Optional<ServiceClearanceTargets.Selection> mealClearingSelection(FrontierWorldState state,
            SubjectId residentId, SubjectId containerId) {
        Objects.requireNonNull(state.humanPopulation().resident(residentId), "service resident");
        var point = ServiceBoundaryComposition.declaration(state, containerId).identity();
        java.util.Set<SurfaceAnchor> excluded = ServiceDestinationClaims.excludedFor(state, residentId);
        return ServiceClearanceTargets.plannedSelection(ServiceBoundaryComposition.geometry(state, point),
                residentId, ServiceBoundaryComposition.knowledge(state, point).forActor(state, residentId), excluded);
    }

    public static boolean mayPlanMealClearance(FrontierWorldState state, SubjectId residentId, SubjectId containerId) {
        var point = ServiceBoundaryComposition.declaration(state, containerId).identity();
        return ServiceClearanceTargets.mayPlan(ServiceBoundaryComposition.geometry(state, point),
                ServiceBoundaryComposition.knowledge(state, point).forActor(state, residentId), ServiceDestinationClaims.excludedFor(state, residentId));
    }

    public static void requireMealClearance(FrontierWorldState state, SubjectId residentId, SubjectId containerId,
            ServiceClearanceTargets.Selection selected) {
        var point = ServiceBoundaryComposition.declaration(state, containerId).identity();
        ServiceClearanceTargets.requireSelected(ServiceBoundaryComposition.geometry(state, point),
                ServiceBoundaryComposition.knowledge(state, point).forActor(state, residentId), ServiceDestinationClaims.excludedFor(state, residentId), selected);
    }

    public static boolean selectedMealClearanceAvailable(FrontierWorldState state, SubjectId residentId,
            SubjectId containerId, ServiceClearanceTargets.Selection selected) {
        if (!state.inventory().containers().containsKey(containerId)) return false;
        var point = ServiceBoundaryComposition.declaration(state, containerId).identity();
        return ServiceClearanceTargets.selectedAvailable(ServiceBoundaryComposition.geometry(state, point),
                ServiceBoundaryComposition.knowledge(state, point).forActor(state, residentId),
                ServiceDestinationClaims.excludedFor(state, residentId), selected);
    }

}
