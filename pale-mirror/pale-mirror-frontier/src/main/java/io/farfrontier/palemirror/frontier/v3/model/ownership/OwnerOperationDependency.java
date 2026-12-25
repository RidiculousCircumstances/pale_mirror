package io.farfrontier.palemirror.frontier.v3.model.ownership;

import java.util.Objects;
import java.util.Set;

/** The authoritative producer of a retained operation's response. This is a
 * continuation reference, not another operation or a resource reservation. */
public record OwnerOperationDependency(CanonicalOwnerId producer, OwnerOperationId operation) implements OwnerDependency {
    public OwnerOperationDependency {
        Objects.requireNonNull(producer); Objects.requireNonNull(operation);
        if (!producer.world().equals(operation.producer().world())) throw new IllegalArgumentException("foreign operation dependency");
    }
    @Override public boolean observes(CanonicalOwnerId owner) { return producer.equals(owner); }
    @Override public Set<CanonicalOwnerId> producers() { return Set.of(producer); }
    /** Join key within the world/incarnation scope of the operation. */
    public String resultKey() {
        return "owner-result:" + producer.kind() + "/" + producer.subject().value() + "/" + operation.producer().kind() + "/"
                + operation.producer().subject().value() + "/" + operation.kind() + "/" + operation.sequence();
    }
}
