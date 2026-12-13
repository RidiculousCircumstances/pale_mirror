package io.farfrontier.palemirror.frontier.v3.model.ownership;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/** Await the exact result OR changed consumer context (refusal, cancellation,
 * replacement). Changed context requests review; it does not certify result. */
public record OwnerResultDependency(OwnerDependency result, OwnerVersionDependency reconsideration) implements OwnerDependency {
    public OwnerResultDependency {
        Objects.requireNonNull(result); Objects.requireNonNull(reconsideration);
        if (!(result instanceof OwnerOperationDependency || result instanceof OwnerNativeEffectDependency))
            throw new IllegalArgumentException("exact owner result required");
    }
    @Override public Set<CanonicalOwnerId> producers() {
        var owners = new HashSet<>(result.producers()); owners.addAll(reconsideration.producers()); return Set.copyOf(owners);
    }
    @Override public boolean observes(CanonicalOwnerId producer) { return result.observes(producer) || reconsideration.observes(producer); }
}
