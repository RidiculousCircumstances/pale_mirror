package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Accepted economic use of actual stock, independent of a production station.
 * The identity can precede an activity; it grants no worker or physical authority. */
public record ResourceConsumptionCommitment(SubjectId id, SubjectId justification,
        CanonicalOwnerId consumer, String item, int quantity,
        Set<ResourceCustody.Container> sources, ClaimPurpose executionPurpose) {
    public ResourceConsumptionCommitment {
        Objects.requireNonNull(id); Objects.requireNonNull(justification); Objects.requireNonNull(consumer);
        Objects.requireNonNull(item); Objects.requireNonNull(executionPurpose); sources = Set.copyOf(sources);
        if (!item.matches("[a-z][a-z0-9_-]{0,31}:[a-z0-9][a-z0-9_./-]{0,127}")
                || quantity < 1 || quantity > 4096 || sources.isEmpty() || sources.size() > 4096
                || executionPurpose == ClaimPurpose.EXTERNAL_RESERVATION
                || sources.stream().anyMatch(source -> !source.section().equals(ContainerSectionId.STOCK)
                    && !source.section().equals(ContainerSectionId.OUTPUT)))
            throw new IllegalArgumentException("invalid bounded economic consumption commitment");
    }
    public record Use(SubjectId id, SubjectId justification, CanonicalOwnerId consumer) {
        public Use { Objects.requireNonNull(id); Objects.requireNonNull(justification); Objects.requireNonNull(consumer); }
    }
    public Use use() { return new Use(id, justification, consumer); }

    /** One real portion handed to an admitted execution. The stock owner splits
     * the existing pinned reservation; it does not create material or a grant. */
    public record Slice(Use use, SubjectId account, SubjectId reservation, SubjectId executionClaim,
            Map<SubjectId, Integer> lots) {
        public Slice {
            Objects.requireNonNull(use); Objects.requireNonNull(account); Objects.requireNonNull(reservation);
            Objects.requireNonNull(executionClaim); lots = Map.copyOf(lots);
            if (reservation.equals(executionClaim) || lots.isEmpty() || lots.size() > 64
                    || lots.values().stream().anyMatch(count -> count < 1 || count > 64)
                    || lots.values().stream().mapToLong(Integer::longValue).sum() > 64)
                throw new IllegalArgumentException("invalid bounded consumer portion");
        }
        public int quantity() { return lots.values().stream().mapToInt(Integer::intValue).sum(); }
    }
}
