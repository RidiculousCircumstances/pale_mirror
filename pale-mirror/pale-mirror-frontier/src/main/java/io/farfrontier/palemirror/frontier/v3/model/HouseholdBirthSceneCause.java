package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;

import java.util.Objects;

/** One retained household-birth permit temporarily executing as a naturally loaded care scene. */
public record HouseholdBirthSceneCause(SubjectId jobId) implements SceneCause {
    public HouseholdBirthSceneCause {
        Objects.requireNonNull(jobId, "household birth scene job");
        if (!jobId.value().startsWith("job:resident-birth-")) {
            throw new IllegalArgumentException("household birth scene requires a resident birth permit");
        }
    }

    @Override public SceneCauseKind kind() { return SceneCauseKind.HOUSEHOLD_BIRTH; }
}
