package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianCalculationMemory;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult;
import io.farfrontier.palemirror.frontier.v3.model.ownership.ResidentAuthorityState;
import java.util.Optional;
import java.util.function.Supplier;

/** Disposable completed route outcome. A waiting search, unloaded chunk or traffic
 * is not a rejection. FORECAST_EXHAUSTED rejects the current coarse proposal,
 * never proves physical NO_PATH. A changed grant, order, origin or geometry invalidates it. */
record FrontierV3OwnedRouteRejection(ResidentAuthorityState.Grant grant, MovementOrder order, SurfaceAnchor origin,
        FrontierWorldState geometry, PedestrianRouteResult.Status failure, Optional<PedestrianCalculationMemory.Read> proof) {
    FrontierV3OwnedRouteRejection(ResidentAuthorityState.Grant grant, MovementOrder order, SurfaceAnchor origin, FrontierWorldState geometry) {
        this(grant, order, origin, geometry, PedestrianRouteResult.Status.NO_PATH, Optional.empty());
    }

    boolean matches(ResidentAuthorityState.Grant current, MovementOrder goal, SurfaceAnchor from, FrontierWorldState view,
            Optional<Supplier<KnownPedestrianRouteKnowledge>> knowledge) {
        return grant.equals(current) && order.equals(goal) && origin.equals(from) && geometryCurrent(view, knowledge);
    }

    boolean geometryCurrent(FrontierWorldState view, Optional<Supplier<KnownPedestrianRouteKnowledge>> knowledge) {
        if (KnownPedestrianRouteKnowledge.sameGeometryInputs(geometry, view)) return true;
        if (proof.isEmpty() || knowledge.isEmpty()) return false;
        var read = proof.orElseThrow();
        try {
            var current = knowledge.orElseThrow().get();
            if (read.matches(current.routeRequest(read.query()))) return true;
            var profile = view.humanPopulation().resident(order.actorId());
            var query = read.query();
            return profile != null && read.matches(current.localPlaceRequest(profile.settlementId(),
                    query.start(), query.targets(), query.extent()));
        } catch (io.farfrontier.palemirror.frontier.v3.model.navigation.KnownPedestrianNavigation.RouteUnavailable changed) {
            return false;
        }
    }
}
