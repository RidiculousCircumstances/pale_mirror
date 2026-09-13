package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;

import java.util.Objects;

/**
 * Immutable semantic location for one bounded provision batch.  It is deliberately not the
 * depot: the depot is the source/allocation owner, whereas this station is where an exact
 * recipient is served and consumes.  The physical adapter may only use the retained station;
 * it must never infer a replacement from a convenient loaded container.
 */
public record ProvisionServingStation(SubjectId facilityId, BlockPosition position, int batchLimit) {
    public static final int MAX_BATCH_LIMIT = 8;

    public ProvisionServingStation {
        Objects.requireNonNull(facilityId, "provision serving facility");
        Objects.requireNonNull(position, "provision serving position");
        if (batchLimit < 1 || batchLimit > MAX_BATCH_LIMIT) {
            throw new IllegalArgumentException("provision serving batch limit must be bounded");
        }
    }
}
