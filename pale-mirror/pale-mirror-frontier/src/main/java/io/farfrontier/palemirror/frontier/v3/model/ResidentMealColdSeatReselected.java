package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.FrontierPayload;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteReceipt;
import io.farfrontier.palemirror.frontier.v3.model.seating.SeatPlace;
import java.util.Objects;
import java.util.Optional;

/** Changes an unused meal reservation; the accepted route does not claim movement or arrival. */
public record ResidentMealColdSeatReselected(ActorExecutionId execution, long revision, SeatPlace.Id previous,
        BodyPosition origin, SeatPlace.Id destination, Optional<PedestrianRouteReceipt> route) implements FrontierPayload {
    public static final String TYPE = "frontier.resident_meal_cold_seat_reselected";

    public ResidentMealColdSeatReselected {
        Objects.requireNonNull(execution);
        Objects.requireNonNull(previous);
        Objects.requireNonNull(origin);
        Objects.requireNonNull(destination);
        Objects.requireNonNull(route);
        if (execution.activityKind() != ActorActivityKind.MEAL || revision < 1 || previous.equals(destination)
                || !previous.buildingId().equals(destination.buildingId()))
            throw new IllegalArgumentException("seat change requires the exact meal and a different seat in its facility");
    }

    @Override public String type() { return TYPE; }
}
