package io.farfrontier.palemirror.frontier.v3.model.ownership;

import java.util.Objects;

/** The current execution dependency. Scheduling and read-only diagnostics use
 * the same immutable condition; this record owns no job or resource state. */
public record OwnerWait(OwnerDependency dependency, ExpectedResult expectedResult, String reason, long sinceTick) {
    public enum ExpectedResult { OWNER_RESPONSE, EFFECT_TERMINAL, EFFECT_RELEASED, PUBLICATION_CHANGE, CALCULATION_COMPLETION, CALCULATION_PART, PREPARATION_INPUT, PUBLICATION_OR_DEADLINE }
    public OwnerWait {
        Objects.requireNonNull(dependency); Objects.requireNonNull(expectedResult); Objects.requireNonNull(reason);
        if (reason.isBlank() || reason.length() > 256 || sinceTick < 0)
            throw new IllegalArgumentException("invalid continuation wait");
    }
    public boolean sameCondition(OwnerWait other) {
        return dependency.equals(other.dependency) && expectedResult == other.expectedResult && reason.equals(other.reason);
    }
}
