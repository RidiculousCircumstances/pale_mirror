package io.farfrontier.palemirror.frontier.v3.model.execution;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.model.ActorBodyAuthority;
import io.farfrontier.palemirror.frontier.v3.model.ActorLocation;
import io.farfrontier.palemirror.frontier.v3.model.FencedRecoveryBinding;
import io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.ResidentAuthorityState;
import java.util.Objects;
import java.util.Optional;

/** Read-only actuator input. It never changes either body's or activity's canonical authority. */
public record ActorActuationFacts(WorldId world, SubjectId actorId, ActorLocation location,
        Optional<FencedRecoveryBinding> body, Optional<ActorExecutionId> execution, boolean executionAdmitted) {
    public ActorActuationFacts {
        Objects.requireNonNull(world); Objects.requireNonNull(actorId); Objects.requireNonNull(location);
        Objects.requireNonNull(body); Objects.requireNonNull(execution);
        if (execution.filter(value -> !value.actorId().equals(actorId)).isPresent() || executionAdmitted && execution.isEmpty())
            throw new IllegalArgumentException("actuator facts declare a foreign or absent activity");
    }
    public static ActorActuationFacts owned(CanonicalOwnerId bodyOwner, ActorLocation location,
            Optional<FencedRecoveryBinding> body, ResidentAuthorityState activity) {
        Objects.requireNonNull(bodyOwner); Objects.requireNonNull(activity);
        if (bodyOwner.kind() != CanonicalOwnerId.Kind.PHYSICAL_EXECUTION
                || !bodyOwner.world().equals(activity.owner().world()) || !bodyOwner.subject().equals(activity.owner().subject()))
            throw new IllegalArgumentException("body and activity facts belong to different owners, worlds or residents");
        return new ActorActuationFacts(bodyOwner.world(), bodyOwner.subject(), location, body,
                activity.current().map(ResidentAuthorityState.Grant::execution),
                activity.alive() && activity.pending().isEmpty() && activity.current().isPresent());
    }
    public void require(ActorActuationId captured) {
        if (!actorId.equals(captured.body().actorId()) || !executionAdmitted || !execution.equals(Optional.of(captured.execution())))
            throw new IllegalArgumentException("actuator has stale, pending or foreign activity permission");
        ActorBodyAuthority.requireRunningBody(location, body.orElse(null), captured.body());
    }
}
