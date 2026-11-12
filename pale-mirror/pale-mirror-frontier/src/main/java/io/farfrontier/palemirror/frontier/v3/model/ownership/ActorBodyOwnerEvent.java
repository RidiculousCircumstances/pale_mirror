package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.FrontierPayload;
import io.farfrontier.palemirror.frontier.v3.model.ActorBodyState;
import io.farfrontier.palemirror.frontier.v3.model.WorldBounds;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import java.util.Objects;

/** Body-only canonical facts. Native operation witnesses remain with the physical executor. */
public record ActorBodyOwnerEvent(CanonicalOwnerId owner, java.util.UUID operation, long predecessorSequence, Change change) {
    public sealed interface Change permits Prepared, Observed { }
    public record Prepared(ActorBodyId body) implements Change {
        public Prepared { Objects.requireNonNull(body); }
    }
    public record Observed(FrontierPayload observation) implements Change {
        public Observed {
            Objects.requireNonNull(observation);
            if (!(observation instanceof ActorBodyPresent || observation instanceof ActorBodyInspected || observation instanceof ActorBodyDied))
                throw new IllegalArgumentException("unsupported body observation; it cannot settle a family's work or resources");
        }
    }
    public ActorBodyOwnerEvent {
        Objects.requireNonNull(owner); Objects.requireNonNull(operation); Objects.requireNonNull(change);
        if (predecessorSequence < 0 || predecessorSequence == Long.MAX_VALUE)
            throw new IllegalArgumentException("invalid body operation predecessor");
    }
    public ActorBodyState apply(ActorBodyState state, WorldBounds bounds) {
        if (!state.owner().equals(owner)) throw new IllegalArgumentException("body event belongs to a foreign canonical owner");
        if (change instanceof Prepared prepared) return state.prepare(prepared.body());
        var observation = ((Observed) change).observation();
        if (observation instanceof ActorBodyPresent present) return state.present(present, bounds);
        if (observation instanceof ActorBodyInspected inspected) return state.inspected(inspected, bounds);
        return state.died((ActorBodyDied) observation, bounds);
    }
}
