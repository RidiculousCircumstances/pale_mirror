package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId;
import java.util.Objects;

/** Publication of an already durable body-owner fatality, never a new health observation or inferred death. */
public record ResidentDeathNotice(CanonicalOwnerId target, CanonicalOwnerId publisher, long sourceSequence, ActorBodyId body) {
    public ResidentDeathNotice {
        Objects.requireNonNull(target); Objects.requireNonNull(publisher); Objects.requireNonNull(body);
        if (target.kind() != CanonicalOwnerId.Kind.ACTOR_EXECUTION || sourceSequence < 1
                || !target.subject().equals(body.actorId()) || !publisher.equals(new CanonicalOwnerId(target.world(),
                        CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, body.actorId())))
            throw new IllegalArgumentException("death notice lacks its exact resident, body or durable lifecycle publisher");
    }
}
