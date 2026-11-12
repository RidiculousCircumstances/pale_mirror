package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.ActorBodyState;
import io.farfrontier.palemirror.frontier.v3.model.WorldBounds;
import java.util.Objects;
import java.util.Optional;

/** One bounded receipt suffices for immediate retries; older callers must reconcile against the current facts. */
public record ActorBodyOwnerState(ActorBodyState body, Optional<ActorBodyOwnerEvent> lastAccepted) {
    public ActorBodyOwnerState {
        Objects.requireNonNull(body); Objects.requireNonNull(lastAccepted);
        if (lastAccepted.filter(event -> !event.owner().equals(body.owner())).isPresent())
            throw new IllegalArgumentException("body receipt belongs to another owner");
    }
    public long sequence() { return lastAccepted.map(event -> event.predecessorSequence() + 1).orElse(0L); }
    public ActorBodyOwnerState apply(ActorBodyOwnerEvent event, WorldBounds bounds) {
        if (lastAccepted.equals(Optional.of(event))) return this;
        if (sequence() != event.predecessorSequence()
                || lastAccepted.filter(previous -> previous.operation().equals(event.operation())).isPresent())
            throw new IllegalArgumentException("body operation has a stale predecessor or reused identity");
        return new ActorBodyOwnerState(event.apply(body, bounds), Optional.of(event));
    }
}
