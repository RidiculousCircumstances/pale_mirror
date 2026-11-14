package io.farfrontier.palemirror.frontier.v3.model.execution;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.ownership.ActorBodyOwnerState;
import io.farfrontier.palemirror.frontier.v3.model.ownership.ResidentAuthorityState;
import java.util.Objects;

/** The physical adapter witnessed exact supported arrival, under this body publication and grant. */
public record ActorStationArrival(ActorHotObservation observation, SurfaceAnchor station) {
    public ActorStationArrival { Objects.requireNonNull(observation); Objects.requireNonNull(station); }
    public boolean matches(ActorBodyOwnerState body, ResidentAuthorityState authority, SurfaceAnchor expected) {
        var actuation = observation.actuation();
        var binding = body.body().recovery().current().get(ActorBodyId.recoveryBindingId(actuation.body().actorId()));
        return body.body().owner().world().equals(authority.owner().world()) && body.body().owner().subject().equals(actuation.body().actorId()) && station.equals(expected)
                && body.sequence() == observation.scopeRevision() && body.body().location().supportingSurface().equals(station)
                && binding != null && binding.authorityEpoch() == actuation.body().physicalEpoch()
                && binding.phase() == io.farfrontier.palemirror.frontier.v3.model.FencedRecoveryPhase.RUNNING
                && body.travel().isEmpty() && authority.permitsActuation(actuation.execution());
    }
}
