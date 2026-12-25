package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.List;

/** Feeding owns its entrance checkpoint and meal completion, not the shared access arbiter. */
public final class ResidentMealServiceAccess implements ServiceAccessCapability {
    private final ImmutableGroupView<SubjectId, ResidentMeal, SubjectId> candidates = new ImmutableGroupView<>();
    @Override public ServiceAccessDemand.Kind kind() { return ServiceAccessDemand.Kind.MEAL; }
    @Override public ServiceAccessDemand.Priority priority() { return ServiceAccessDemand.Priority.SELF_CARE; }
    @Override public java.util.Set<SubjectId> wakePoints(FrontierWorldState previous, FrontierWorldState next) {
        return ServiceAccessWakeDependencies.changed(previous.humanPopulation().meals(), next.humanPopulation().meals(),
                meal -> meal.portable() ? java.util.stream.Stream.empty() : java.util.stream.Stream.of(meal.depotId()));
    }

    @Override public List<ServiceAccessDemand> demands(FrontierWorldState state, SubjectId pointId) {
        var meals = candidates.keys(state.bootstrap(), state.humanPopulation().meals(),
                meal -> meal.portable() ? java.util.Set.of() : java.util.Set.of(meal.depotId()), pointId).stream()
                .map(state.humanPopulation().meals()::get).filter(meal -> !meal.portable() && meal.depotId().equals(pointId))
                .filter(meal -> meal.phase() == ResidentMeal.Phase.MOVE || meal.phase() == ResidentMeal.Phase.TAKE
                        || meal.phase() == ResidentMeal.Phase.CLEAR_ACCESS).toList();
        if (meals.isEmpty()) return List.of();
        var boundary = ServiceAccessCoordinator.boundary(state, pointId);
        // Clearance retains an occupied passage, never a new entrance turn.
        // Body departure and the meal's stage acknowledgment are separate
        // publications; a delayed acknowledgment must not close a free point.
        meals = meals.stream().filter(meal -> meal.phase() != ResidentMeal.Phase.CLEAR_ACCESS
                || ServiceAccessCoordinator.occupies(state, boundary, meal.residentId())).toList();
        if (meals.isEmpty()) return List.of();
        // Only an already admitted live visitor can retain a physical queue position.
        // Resolve geometry once per point, never for COLD/prepared-only demand.
        var waiting = meals.stream().anyMatch(meal -> mayWaitPhysically(state, meal))
                ? ServiceBoundaryComposition.geometry(state, ServiceBoundaryComposition.declaration(state, pointId).identity()).waitingSurfaces()
                : java.util.Set.<SurfaceAnchor>of();
        return meals.stream().map(meal -> new ServiceAccessDemand(identity(pointId, meal.residentId()), priority(),
                        ServiceAccessCoordinator.occupies(state, boundary, meal.residentId()) ? ServiceAccessDemand.Presence.OCCUPIED
                                : committedEntrance(meal, boundary) ? ServiceAccessDemand.Presence.ENTERING
                                : mayWaitPhysically(state, meal)
                                    && waiting.contains(state.actorLocations().get(meal.residentId()).supportingSurface())
                                    ? ServiceAccessDemand.Presence.WAITING : ServiceAccessDemand.Presence.APPROACH,
                        meal.startedAtTick(), physicallyAdmitted(state, meal.residentId()))).toList();
    }

    private static boolean mayWaitPhysically(FrontierWorldState state, ResidentMeal meal) {
        var lease = state.ambientLeases().get(meal.residentId());
        return meal.phase() == ResidentMeal.Phase.MOVE && meal.coldTravel().isEmpty()
                && lease != null && lease.status() == AmbientLeaseStatus.HOT
                && meal.executionId().equals(state.actorExecutions().current(
                    io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.MEAL).get(meal.residentId()))
                && state.actorLocations().get(meal.residentId()).condition().status() == ActorLifeStatus.ALIVE;
    }

    private static ServiceAccessDemand.Identity identity(SubjectId pointId, SubjectId residentId) {
        return new ServiceAccessDemand.Identity(ServiceAccessDemand.Kind.MEAL, residentId, residentId, pointId);
    }
    public static boolean available(FrontierWorldState state, SubjectId pointId, SubjectId residentId) {
        return ServiceAccessCoordinator.available(state, identity(pointId, residentId));
    }
    public static boolean mayStart(FrontierWorldState state, SubjectId pointId, SubjectId residentId) {
        var actor = state.actorLocations().get(residentId);
        return actor != null && mayStart(state, pointId, residentId, actor.body());
    }
    /** Read-only assessment of a retained movement checkpoint; it cannot reserve service access. */
    static boolean mayStart(FrontierWorldState state, SubjectId pointId, SubjectId residentId, BodyPosition body) {
        return ServiceAccessCoordinator.boundary(state, pointId).cleared(body)
                || available(state, pointId, residentId);
    }
    private static boolean committedEntrance(ResidentMeal meal, ServiceAccessBoundary boundary) {
        return meal.phase() == ResidentMeal.Phase.MOVE && meal.coldTravel().map(travel -> {
            var destination = travel.route().getLast();
            return boundary.occupied(destination.standingBody());
        }).orElse(false);
    }
    private static boolean physicallyAdmitted(FrontierWorldState state, SubjectId actorId) {
        var lease = state.ambientLeases().get(actorId);
        return lease != null && (lease.status() == AmbientLeaseStatus.HOT || lease.status() == AmbientLeaseStatus.DRAINING);
    }
    public static boolean witnessedExit(FrontierWorldState state, ResidentMeal meal, BodyPosition observedBody) {
        if (meal.portable() || meal.phase() != ResidentMeal.Phase.CLEAR_ACCESS || meal.pendingPhysicalStep().isPresent()) return false;
        var actor = state.actorLocations().get(meal.residentId());
        return actor != null && ServiceAccessCoordinator.witnessedExit(
                ServiceAccessCoordinator.boundary(state, meal.depotId()), actor.body(), observedBody);
    }
    public static boolean cleared(FrontierWorldState state, ResidentMeal meal, BodyPosition body) {
        if (meal.portable()) return body.equals(state.actorLocations().get(meal.residentId()).body());
        return body.equals(meal.clearingSurface().standingBody())
                && ServiceAccessCoordinator.boundary(state, meal.depotId()).cleared(body);
    }
}
