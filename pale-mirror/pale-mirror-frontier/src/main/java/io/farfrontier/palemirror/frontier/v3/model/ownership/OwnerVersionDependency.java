package io.farfrontier.palemirror.frontier.v3.model.ownership;

import java.util.Map;
import java.util.Set;
import java.util.function.ToLongFunction;

/** A captured condition for another bounded review, not evidence that the
 * consuming work succeeded. The same versions drive wakeup and explanation. */
public record OwnerVersionDependency(Map<CanonicalOwnerId, Long> observed) implements OwnerDependency {
    public OwnerVersionDependency {
        observed = Map.copyOf(observed);
        if (observed.isEmpty() || observed.keySet().stream().map(CanonicalOwnerId::world).distinct().count() != 1
                || observed.values().stream().anyMatch(value -> value < -1))
            throw new IllegalArgumentException("invalid publication version condition");
    }
    @Override public Set<CanonicalOwnerId> producers() { return observed.keySet(); }
    public boolean changed(ToLongFunction<CanonicalOwnerId> current) {
        return observed.entrySet().stream().anyMatch(entry -> current.applyAsLong(entry.getKey()) > entry.getValue());
    }
}
