package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.KnownPedestrianRouteKnowledge;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.TraversalCapability;
import java.util.List;
import java.util.Optional;

/** Immutable first leg of an admitted activity. Its endpoint can precede the semantic destination. */
record FrontierV3PreparedDeparture(ActorExecutionId execution, UnitNavigationProfile profile,
        SurfaceAnchor destination, PedestrianPathProof path) {
    boolean matches(ActorExecutionId current, UnitNavigationProfile body, MovementOrder order) {
        return execution.equals(current) && profile.equals(body) && order.actorId().equals(current.actorId())
                && order.ownerId().equals(current.activityOwnerId()) && order.capability() == TraversalCapability.PEDESTRIAN
                && order.legalStations().equals(List.of(destination));
    }

    Optional<List<SurfaceAnchor>> validated(KnownPedestrianRouteKnowledge knowledge, SurfaceAnchor origin) {
        return path.origin().equals(origin) && knowledge.supportsPath(path) ? Optional.of(path.surfaces()) : Optional.empty();
    }
}
