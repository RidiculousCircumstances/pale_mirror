package io.farfrontier.palemirror.frontier.v3.model.ownership;

import java.util.Objects;

/** Stock admission of the economic owner's decision. The operation sequence is
 * the decision identity, not the volatile resource-ledger revision. */
public record ResourceAllocationChanged(CanonicalOwnerId target, OwnerOperationId operation,
        SettlementProductionPlan plan) implements ResourceStockChange {
    public ResourceAllocationChanged {
        Objects.requireNonNull(target); Objects.requireNonNull(operation); Objects.requireNonNull(plan);
        if (target.kind() != CanonicalOwnerId.Kind.RESOURCE_CUSTODY || !target.world().equals(plan.owner().world())
                || !target.subject().equals(plan.owner().subject()) || !operation.producer().equals(plan.owner())
                || operation.kind() != OwnerOperationId.Kind.RESOURCE_ALLOCATE || operation.sequence() != plan.sequence())
            throw new IllegalArgumentException("allocation lost its economic decision or stock owner");
    }
}
