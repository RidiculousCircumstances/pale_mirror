package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.KnownPedestrianRouteKnowledge;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianTraversalPolicy;
import io.farfrontier.palemirror.frontier.v3.model.navigation.TravelPace;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId;
import java.util.Optional;

/** Current owner facts for a native actuator. No route search, mutation or cached readiness grant. */
interface FrontierV3ActuationNavigation {
    default Optional<SubjectId> assignedSettlement() { return Optional.empty(); }
    boolean permitsMovement(MovementOrder order);
    boolean permitsActivityGoal(MovementOrder order);
    PedestrianTraversalPolicy traversal();
    Optional<TravelPace> pace();
    boolean permitsCourtesy();
    /** Addressed readiness only; the owner rereads its actual current inputs. */
    default void movementChanged() { }
    void requireWaiting(FrontierV3ServiceApproachNavigation.WaitingDirective waiting, ActorActuationId captured);
    KnownPedestrianRouteKnowledge waitingKnowledge(FrontierV3ServiceApproachNavigation.WaitingDirective waiting, SurfaceAnchor origin);
    Optional<KnownPedestrianRouteKnowledge> movementKnowledge(MovementOrder order);
    Optional<KnownPedestrianRouteKnowledge> activityKnowledge(MovementOrder order);
}
