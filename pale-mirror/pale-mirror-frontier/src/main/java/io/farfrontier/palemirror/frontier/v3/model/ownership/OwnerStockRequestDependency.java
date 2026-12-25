package io.farfrontier.palemirror.frontier.v3.model.ownership;

import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Exact stock response plus the owner forwarding its refusal. A refusal may
 * change that owner's publication without changing its canonical revision. */
public record OwnerStockRequestDependency(ResourceStockChange request, CanonicalOwnerId replyOwner) implements OwnerDependency {
    public OwnerStockRequestDependency {
        Objects.requireNonNull(request); Objects.requireNonNull(replyOwner);
        if (!request.target().world().equals(replyOwner.world())) throw new IllegalArgumentException("foreign stock reply owner");
    }
    public OwnerOperationDependency result() { return new OwnerOperationDependency(request.target(), request.operation()); }
    public String resultKey() { return result().resultKey(); }
    /** The consumer's one retained request changed; this requests review,
     * never certifies a stock result. Unrelated owner revisions do not matter. */
    public boolean retainedBy(Optional<ResourceStockChange> currentRequest) { return currentRequest.equals(Optional.of(request)); }
    @Override public Set<CanonicalOwnerId> producers() {
        return request.target().equals(replyOwner) ? Set.of(replyOwner) : Set.of(request.target(), replyOwner);
    }
}
