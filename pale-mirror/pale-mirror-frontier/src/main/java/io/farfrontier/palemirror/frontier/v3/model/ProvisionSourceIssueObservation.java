package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentId;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalObservationId;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;

import java.util.Objects;

/** Observed partial source withdrawal into one retained provision batch bearer. */
public record ProvisionSourceIssueObservation(PhysicalObservationId id, PhysicalIntentId intentId, SubjectId settlementId,
                                             SubjectId allocationId, SubjectId sourceItemId, SubjectId issuedItemId,
                                             SubjectId bearerId, InventoryCustody.ContainerSlot sourceSlot,
                                             int sourceCountBefore, int sourceCountAfter) implements PhysicalEffectObservation {
    public ProvisionSourceIssueObservation {
        Objects.requireNonNull(id, "provision issue observation"); Objects.requireNonNull(intentId, "provision issue intent");
        Objects.requireNonNull(settlementId, "provision issue settlement"); Objects.requireNonNull(allocationId, "provision issue allocation");
        Objects.requireNonNull(sourceItemId, "provision issue source"); Objects.requireNonNull(issuedItemId, "provision issued stack");
        Objects.requireNonNull(bearerId, "provision batch bearer"); Objects.requireNonNull(sourceSlot, "provision issue source slot");
        if (sourceCountBefore < 1 || sourceCountBefore > 64 || sourceCountAfter < 0 || sourceCountAfter >= sourceCountBefore) {
            throw new IllegalArgumentException("provision issue must remove a positive bounded source quantity");
        }
    }
    public int issuedCount() { return sourceCountBefore - sourceCountAfter; }
}
