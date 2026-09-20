package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.FrontierPayload;
import io.farfrontier.palemirror.frontier.v3.api.SceneLeaseId;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;

import java.util.Objects;
import java.util.UUID;

/**
 * Trusted HOT-scene observation that one retained birth permit produced its one exact body.
 *
 * <p>This is deliberately separate from {@link ResidentBorn}: a scheduler may complete a COLD
 * semantic permit, but a materialized household must not manufacture a resident from elapsed
 * canonical time.  The native scene supplies the exact lease and newborn UUID after it has
 * observed the physical body at the retained care position.</p>
 */
public record HouseholdBirthObserved(SubjectId jobId, SceneLeaseId leaseId, UUID newbornEntityId) implements FrontierPayload {
    public HouseholdBirthObserved {
        Objects.requireNonNull(jobId, "birth observation job");
        Objects.requireNonNull(leaseId, "birth observation lease");
        Objects.requireNonNull(newbornEntityId, "birth observation newborn entity");
    }

    @Override public String type() { return "frontier.household_birth_observed"; }
}
