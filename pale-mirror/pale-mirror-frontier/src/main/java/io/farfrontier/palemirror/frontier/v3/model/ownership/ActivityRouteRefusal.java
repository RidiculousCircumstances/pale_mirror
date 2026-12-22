package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult;
import java.util.Objects;

/** Completed movement refusal after the route adapter has validated the geometry.
 * Only the activity owner chooses the consequence for its own resources. */
public record ActivityRouteRefusal(ResidentAuthorityState.Grant grant, MovementOrder order, SurfaceAnchor origin,
        PedestrianRouteResult.Status failure) {
    public ActivityRouteRefusal {
        Objects.requireNonNull(grant); Objects.requireNonNull(order); Objects.requireNonNull(origin); Objects.requireNonNull(failure);
        if (failure != PedestrianRouteResult.Status.NO_PATH && failure != PedestrianRouteResult.Status.FORECAST_EXHAUSTED
                && failure != PedestrianRouteResult.Status.SAFETY_LIMIT)
            throw new IllegalArgumentException("movement refusal needs a completed unsuccessful search");
    }
    public boolean current(ResidentAuthorityState authority, ActorBodyOwnerState body, MovementOrder expected) {
        return authority.current().filter(grant::equals).isPresent() && authority.permitsActuation(grant.execution())
                && body.travel().isEmpty() && order.equals(expected) && origin.equals(body.body().location().supportingSurface())
                && !order.arrivedAt(origin);
    }
}
