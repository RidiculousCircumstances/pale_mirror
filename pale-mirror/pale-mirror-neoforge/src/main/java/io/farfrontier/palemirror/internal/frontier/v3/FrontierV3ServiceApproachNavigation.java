package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;

/** Ephemeral waiting leg; never changes the retained owner goal or awards its arrival. */
final class FrontierV3ServiceApproachNavigation {
    private FrontierV3ServiceApproachNavigation() { }

    /** A shared spatial directive, not the activity's semantic arrival or a service permit. */
    record WaitingDirective(ServicePointId point, FrontierV3GoalNavigation.Goal goal) {
        WaitingDirective { java.util.Objects.requireNonNull(point); java.util.Objects.requireNonNull(goal); }
        void require(FrontierWorldState state, io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId authority) {
            var order = goal.order().orElseThrow(() -> new IllegalArgumentException("waiting directive requires its exact order"));
            requireWaitingAuthority(state, order.actorId(), authority);
            if (!order.ownerId().equals(authority.execution().activityOwnerId()))
                throw new IllegalArgumentException("waiting directive has a foreign execution owner");
            var access = ServiceBoundaryComposition.geometry(state, point);
            if (!(goal.scope() instanceof FrontierV3NavigationScope.OutsideService outside)
                    || !outside.boundary().equals(access.boundary())
                    || !outside.parent().equals(new FrontierV3NavigationScope.ObservedWorld(state.bootstrap().bounds()))
                    || goal.capability() != TraversalCapability.PEDESTRIAN
                    || goal.legalStations().stream().anyMatch(station -> !access.waitingSurfaces().contains(station)
                        || access.egressSurfaces().contains(station) || !access.boundary().cleared(station.standingBody())))
                throw new IllegalArgumentException("waiting directive lost its declared outside-service destinations");
        }
        KnownPedestrianRouteKnowledge knowledge(FrontierWorldState state, SurfaceAnchor origin) {
            var access = ServiceBoundaryComposition.geometry(state, point);
            return PedestrianLocalDeparture.departure(state, origin)
                    .withTaskExclusions(access.boundary().occupiedSurfaces());
        }
    }

    /**
     * The owning provider validates its service/order relation before calling us.
     * A parcel can legitimately be serviced by a GROUP_MEMBER execution whose
     * owner is the group, not the parcel. Waiting only exercises that actor's
     * exact captured body/execution; it cannot acquire or complete service.
     */
    static void requireWaitingAuthority(FrontierWorldState state, SubjectId actorId,
            io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId authority) {
        if (!authority.execution().actorId().equals(actorId))
            throw new IllegalArgumentException("service waiting addresses a foreign actor: actor="
                    + actorId + "; authority=" + authority);
        ActorBodyAuthority.requireActuation(state, authority);
    }

    private static List<SurfaceAnchor> waitingHint(ServiceAccessPoint point, SurfaceAnchor target, List<SurfaceAnchor> approach) {
        if (approach.isEmpty()) return List.of();
        var hint = new java.util.ArrayList<SurfaceAnchor>();
        for (var surface : approach) {
            if (!point.boundary().cleared(surface.standingBody())) break;
            if (hint.size() >= io.farfrontier.palemirror.frontier.v3.model.navigation.HierarchicalPedestrianSearch.MAX_ROUTE_SURFACES - 1) break;
            hint.add(surface);
            long distance = Math.abs((long) surface.x() - target.x()) + Math.abs((long) surface.y() - target.y())
                    + Math.abs((long) surface.z() - target.z());
            // Branch towards this visitor's buffer before reaching the common throat.
            if (distance <= FrontierV3RouteNavigation.MAX_LEG_SUPPORTS) break;
        }
        if (hint.isEmpty()) return List.of();
        if (!hint.getLast().equals(target)) hint.add(target);
        return List.copyOf(hint);
    }

    static FrontierV3GoalNavigation.Goal waitingGoal(ServiceAccessPoint point, SurfaceAnchor target, WorldBounds bounds,
            io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder order) {
        return waitingGoal(point, target, bounds, order, List.of());
    }
    static FrontierV3GoalNavigation.Goal waitingGoal(ServiceAccessPoint point, SurfaceAnchor target, WorldBounds bounds,
            io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder order, List<SurfaceAnchor> approach) {
        if (!point.waitingSurfaces().contains(target) || point.egressSurfaces().contains(target)
                || !point.boundary().cleared(target.standingBody()))
            throw new IllegalArgumentException("waiting target must belong to the declared non-egress buffer");
        return new FrontierV3GoalNavigation.Goal(List.of(target), TraversalCapability.PEDESTRIAN,
                new FrontierV3NavigationScope.OutsideService(new FrontierV3NavigationScope.ObservedWorld(bounds), point.boundary()),
                Optional.of(order), waitingHint(point, target, approach));
    }
    static FrontierV3GoalNavigation.Goal waitingGoal(ServiceAccessPoint point, List<SurfaceAnchor> targets,
            WorldBounds bounds, io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder order) {
        if (targets.isEmpty() || targets.stream().anyMatch(target -> !point.waitingSurfaces().contains(target)
                || point.egressSurfaces().contains(target) || !point.boundary().cleared(target.standingBody())))
            throw new IllegalArgumentException("waiting targets must belong to the declared non-egress buffer");
        return new FrontierV3GoalNavigation.Goal(targets, TraversalCapability.PEDESTRIAN,
                new FrontierV3NavigationScope.OutsideService(new FrontierV3NavigationScope.ObservedWorld(bounds), point.boundary()),
                Optional.of(order), List.of());
    }

}
