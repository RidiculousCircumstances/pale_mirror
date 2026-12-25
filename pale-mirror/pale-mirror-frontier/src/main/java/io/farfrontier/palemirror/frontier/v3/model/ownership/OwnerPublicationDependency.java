package io.farfrontier.palemirror.frontier.v3.model.ownership;

import java.util.Set;

/** A condition may depend on several independently publishing owners. The
 * consumer's predicate decides which changes warrant another bounded review. */
public record OwnerPublicationDependency(Set<CanonicalOwnerId> producers) implements OwnerDependency {
    public OwnerPublicationDependency {
        producers = Set.copyOf(producers);
        if (producers.isEmpty() || producers.stream().map(CanonicalOwnerId::world).distinct().count() != 1)
            throw new IllegalArgumentException("empty or foreign publication dependency");
    }
    public OwnerPublicationDependency(CanonicalOwnerId producer) { this(Set.of(producer)); }
}
