package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** A producer's retained request, applied only by the common physical body controller. */
public record VitalityRecovery(CanonicalOwnerId source, CanonicalOwnerId target, CommandId operation,
        FixedScalar before, FixedScalar after, FixedScalar maximum, long throughTick) {
    public VitalityRecovery {
        Objects.requireNonNull(source); Objects.requireNonNull(target); Objects.requireNonNull(operation);
        Objects.requireNonNull(before); Objects.requireNonNull(after); Objects.requireNonNull(maximum);
        if (!source.world().equals(target.world()) || target.kind() != CanonicalOwnerId.Kind.PHYSICAL_EXECUTION
                || before.raw() < 1 || after.compareTo(before) <= 0 || after.compareTo(maximum) > 0 || throughTick < 0)
            throw new IllegalArgumentException("invalid vitality recovery request");
    }
    public void require(ActorBodyState body) {
        if (!target.equals(body.owner()) || body.location().condition().status() != ActorLifeStatus.ALIVE
                || !before.equals(body.location().condition().health())) throw new IllegalArgumentException("recovery lost its living health predecessor");
    }
}
