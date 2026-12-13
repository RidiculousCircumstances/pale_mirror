package io.farfrontier.palemirror.frontier.v3.model.ownership;

import java.util.Objects;
import java.util.Set;

/** One separately delivered output of the same admitted calculation. Its
 * readiness belongs to the real output envelope, not the parent future. */
public record OwnerCalculationPartDependency(OwnerCalculationDependency calculation, String part) implements OwnerDependency {
    public OwnerCalculationPartDependency {
        Objects.requireNonNull(calculation); Objects.requireNonNull(part);
        if (part.isBlank() || part.length() > 1024) throw new IllegalArgumentException("invalid calculation output identity");
    }
    @Override public Set<CanonicalOwnerId> producers() { return calculation.producers(); }
    public String resultKey() { return calculation.resultKey() + "/part/" + part; }
}
