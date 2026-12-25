package io.farfrontier.palemirror.frontier.v3.model.ownership;

import java.util.Objects;
import java.util.OptionalLong;
import java.util.Set;
import java.util.function.ToLongFunction;

/** Resume on a changed captured fact OR the declared game-clock boundary.
 * Neither event grants work or proves the consuming operation succeeded. */
public record OwnerReviewDependency(OwnerVersionDependency publications, OptionalLong deadline) implements OwnerDependency {
    public OwnerReviewDependency {
        Objects.requireNonNull(publications); Objects.requireNonNull(deadline);
        if (deadline.isPresent() && (deadline.getAsLong() < 0 || deadline.getAsLong() == Long.MAX_VALUE))
            throw new IllegalArgumentException("invalid review deadline");
    }
    @Override public Set<CanonicalOwnerId> producers() { return publications.producers(); }
    public boolean ready(long tick, ToLongFunction<CanonicalOwnerId> versions) {
        return deadline.isPresent() && tick >= deadline.getAsLong() || publications.changed(versions);
    }
}
