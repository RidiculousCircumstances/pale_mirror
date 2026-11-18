package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.seating.SeatUse;
import java.util.Objects;

/** Local supported exit under positive native absence. This is neither a route nor a native observation. */
public record ActorSeatExit(ResidentAuthorityState.Grant grant, SeatUse seat, ActorColdTravel.Vacancy vacancy,
        SurfaceAnchor origin, SurfaceAnchor destination) {
    public ActorSeatExit {
        Objects.requireNonNull(grant); Objects.requireNonNull(seat); Objects.requireNonNull(vacancy);
        Objects.requireNonNull(origin); Objects.requireNonNull(destination);
        if (!seat.execution().equals(grant.execution()) || !seat.execution().actorId().equals(vacancy.owner().subject())
                || !grant.controller().world().equals(vacancy.owner().world()) || seat.phase() != SeatUse.Phase.SEATED
                || seat.pendingBody().isPresent() || origin.manhattanDistance(destination) > 4
                || destination.equals(seat.place().contact()))
            throw new IllegalArgumentException("seat exit lacks its exact local standing transition");
    }
    public void require(ActorBodyOwnerState body) {
        vacancy.require(body.body());
        if (body.travel().isPresent() || !body.body().location().supportingSurface().equals(origin))
            throw new IllegalArgumentException("seat exit cannot replace body travel or another origin");
    }
}
