package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.Objects;

/** Stable economic purpose of a withdrawal, independent of its courier or
 * body generation. The stock owner still validates the exact real transfer. */
public record EconomicResourceUse(SubjectId step, CanonicalOwnerId producer,
        ResourceCustody.Container destination, String item) {
    public EconomicResourceUse {
        Objects.requireNonNull(step); Objects.requireNonNull(producer); Objects.requireNonNull(destination); Objects.requireNonNull(item);
        if (item.isBlank())
            throw new IllegalArgumentException("invalid economic resource purpose");
    }
}
