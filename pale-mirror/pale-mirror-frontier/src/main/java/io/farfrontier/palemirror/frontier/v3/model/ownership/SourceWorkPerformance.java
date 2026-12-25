package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;

/** Observed productive rate of retained source work, not an authority or a
 * second work clock. A worse estimate requests review without revoking work. */
public record SourceWorkPerformance(SubjectId actor, SubjectId tool, int actualRatePermille, int quotedRatePermille) {
    public boolean slower() { return actualRatePermille < quotedRatePermille; }
}
