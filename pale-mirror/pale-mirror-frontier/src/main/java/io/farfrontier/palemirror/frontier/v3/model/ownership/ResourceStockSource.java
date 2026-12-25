package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Fungible presentation of one declared container. Exact-item custody is independent.
 * The saved image is the predecessor to compare on load, never replenishment stock. */
public record ResourceStockSource(CanonicalOwnerId owner, SubjectId container, long generation,
        Phase phase, List<PhysicalStackBinding> savedImage, ContainerExactImage savedExactImage, Optional<Load> loading, long leaseSequence, Optional<ContainerColdLease> coldLease) {
    public enum Phase {
        NEVER_WRITTEN(1), DETACHED(2), LOADING(3), HOT(4), CONFLICT(5);
        private final int tag;
        Phase(int tag) { this.tag = tag; }
        public int wireTag() { return tag; }
        public static Phase require(int tag) {
            return switch (tag) {
                case 1 -> NEVER_WRITTEN; case 2 -> DETACHED; case 3 -> LOADING; case 4 -> HOT; case 5 -> CONFLICT;
                default -> throw new IllegalArgumentException("unknown source presentation phase");
            };
        }
    }
    public record Load(OwnerOperationId operation, Phase predecessor) {
        public Load {
            Objects.requireNonNull(operation); Objects.requireNonNull(predecessor);
            if (operation.kind() != OwnerOperationId.Kind.RESOURCE_SOURCE_LOAD || predecessor != Phase.NEVER_WRITTEN
                    && predecessor != Phase.DETACHED && predecessor != Phase.HOT)
                throw new IllegalArgumentException("source load lacks its exact admitted predecessor");
        }
    }
    public ResourceStockSource {
        Objects.requireNonNull(owner); Objects.requireNonNull(container); Objects.requireNonNull(phase); Objects.requireNonNull(loading); Objects.requireNonNull(savedExactImage); Objects.requireNonNull(coldLease);
        savedImage = List.copyOf(savedImage);
        if (owner.kind() != CanonicalOwnerId.Kind.RESOURCE_CUSTODY || generation < 0 || savedImage.size() > 27
                || !savedExactImage.source().equals(owner) || !savedExactImage.container().equals(container)
                || savedImage.stream().anyMatch(binding -> binding.address() instanceof PhysicalStackAddress.ContainerSlot slot && savedExactImage.slots().containsKey(slot.slot().slot()))
                || leaseSequence < 0 || coldLease.filter(lease -> lease.sequence() != leaseSequence || !lease.claim().source().owner().equals(owner)
                    || !lease.claim().source().container().equals(container) || phase != Phase.NEVER_WRITTEN && phase != Phase.DETACHED).isPresent()
                || loading.isPresent() != (phase == Phase.LOADING)
                || (phase == Phase.NEVER_WRITTEN || phase == Phase.HOT) && (!savedImage.isEmpty() || !savedExactImage.slots().isEmpty())
                || savedImage.stream().anyMatch(binding -> !(binding.address() instanceof PhysicalStackAddress.ContainerSlot slot)
                    || !slot.slot().containerId().equals(container))
                || savedImage.stream().map(PhysicalStackBinding::address).distinct().count() != savedImage.size()
                || loading.filter(value -> !value.operation().producer().world().equals(owner.world())
                    || value.operation().producer().kind() != CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION
                    || !value.operation().producer().subject().equals(owner.subject()) || value.operation().sequence() != generation).isPresent())
            throw new IllegalArgumentException("source presentation lost its scope, generation or saved predecessor");
    }
    public static ResourceStockSource fresh(CanonicalOwnerId owner, SubjectId container) {
        return new ResourceStockSource(owner, container, 0, Phase.NEVER_WRITTEN, List.of(), ContainerExactImage.empty(owner, container), Optional.empty(), 0, Optional.empty());
    }
    public boolean permitsCold() { return coldLease.isEmpty() && (phase == Phase.NEVER_WRITTEN || phase == Phase.DETACHED); }
    /** Route selection is independent of the visitor's body residence. The
     * selected interaction still needs its exact canonical/native executor. */
    public boolean available() { return permitsCold() || phase==Phase.HOT; }
    public ResourceStockSource begin(OwnerOperationId operation, List<PhysicalStackBinding> current, ContainerExactImage hotExactImage) {
        if (coldLease.isPresent() || (!permitsCold() && phase != Phase.HOT) || operation.sequence() <= generation)
            throw new IllegalArgumentException("source load has another predecessor or generation");
        var image = phase == Phase.HOT ? current : savedImage;
        var exact = phase == Phase.HOT ? hotExactImage : savedExactImage;
        return new ResourceStockSource(owner, container, operation.sequence(), Phase.LOADING, image, exact, Optional.of(new Load(operation, phase)), leaseSequence, Optional.empty());
    }
    public ResourceStockSource loaded(Load expected) {
        if (!loading.equals(Optional.of(expected))) throw new IllegalArgumentException("source load receipt is stale or foreign");
        return new ResourceStockSource(owner, container, generation, Phase.HOT, List.of(), ContainerExactImage.empty(owner, container), Optional.empty(), leaseSequence, Optional.empty());
    }
    public ResourceStockSource detached(List<PhysicalStackBinding> witnessed, ContainerExactImage exact) {
        if (phase != Phase.HOT) throw new IllegalArgumentException("only a current HOT source can detach");
        return new ResourceStockSource(owner, container, generation, Phase.DETACHED, witnessed, exact, Optional.empty(), leaseSequence, Optional.empty());
    }
    /** The read never became exposed. Retain its generation to reject late load
     * receipts, and retain the disk predecessor rather than recreating stock. */
    public ResourceStockSource cancelled() {
        var predecessor = loading.orElseThrow().predecessor();
        return new ResourceStockSource(owner, container, generation, predecessor == Phase.HOT ? Phase.DETACHED : predecessor,
                savedImage, savedExactImage, Optional.empty(), leaseSequence, Optional.empty());
    }
    public ResourceStockSource hold(ContainerColdLease.Claim claim) {
        if (!equals(claim.source()) || !permitsCold()) throw new IllegalArgumentException("source is busy or lease predecessor changed");
        var lease = new ContainerColdLease(claim, Math.incrementExact(leaseSequence));
        return new ResourceStockSource(owner, container, generation, phase, savedImage, savedExactImage, loading, lease.sequence(), Optional.of(lease));
    }
    public ResourceStockSource release(ContainerColdLease lease) {
        if (!coldLease.equals(Optional.of(lease))) throw new IllegalArgumentException("source release belongs to another lease");
        return new ResourceStockSource(owner, container, generation, phase, savedImage, savedExactImage, loading, leaseSequence, Optional.empty());
    }
}
