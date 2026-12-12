package io.farfrontier.palemirror.frontier.v3.model.ownership;

import java.util.Objects;

/** The authoritative producer of a retained operation's response. This is a
 * continuation reference, not another operation or a resource reservation. */
public record OwnerOperationDependency(CanonicalOwnerId producer, OwnerOperationId operation) {
    public OwnerOperationDependency {
        Objects.requireNonNull(producer); Objects.requireNonNull(operation);
        if (!producer.world().equals(operation.producer().world())) throw new IllegalArgumentException("foreign operation dependency");
    }
}
