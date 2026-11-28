package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult;
import io.farfrontier.palemirror.frontier.v3.model.ownership.ResidentAuthorityState;

/** Disposable negative route result. A waiting search, unloaded chunk or traffic
 * is not a rejection. A changed grant, order, origin or geometry invalidates it. */
record FrontierV3OwnedRouteRejection(ResidentAuthorityState.Grant grant, MovementOrder order, SurfaceAnchor origin,
        FrontierWorldState geometry, PedestrianRouteResult.Status failure) {
    FrontierV3OwnedRouteRejection(ResidentAuthorityState.Grant grant, MovementOrder order, SurfaceAnchor origin, FrontierWorldState geometry) {
        this(grant, order, origin, geometry, PedestrianRouteResult.Status.NO_PATH);
    }

    boolean matches(ResidentAuthorityState.Grant current, MovementOrder goal, SurfaceAnchor from, FrontierWorldState view) {
        return grant.equals(current) && order.equals(goal) && origin.equals(from) && KnownPedestrianRouteKnowledge.sameGeometryInputs(geometry, view);
    }
}
