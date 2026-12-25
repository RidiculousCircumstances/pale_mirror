package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.Objects;

/** Identity of a real accepted intention, independent of attempts and physical
 * workers. It grants no resources. Repeated work on the same subject has a new
 * generation, so an old reply cannot be attributed to its successor. */
public record OwnerIntentReference(CanonicalOwnerId owner, SubjectId subject, long generation) {
    public OwnerIntentReference {
        Objects.requireNonNull(owner); Objects.requireNonNull(subject);
        if (generation < 1) throw new IllegalArgumentException("intent generation must be positive");
    }
    public String resultKey() { return "owner-intent:" + owner.kind() + "/" + owner.subject().value() + "/" + subject.value() + "/" + generation; }
}
