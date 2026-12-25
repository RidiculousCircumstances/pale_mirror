package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Addressed presentation handoff; no economic title or quantities are created. */
public sealed interface ResourceStockSourceChange extends ResourceStockChange permits
        ResourceStockSourceChange.BeginLoad, ResourceStockSourceChange.Loaded, ResourceStockSourceChange.Detached, ResourceStockSourceChange.Conflict, ResourceStockSourceChange.ColdHeld, ResourceStockSourceChange.ColdReleased,
        ResourceStockSourceChange.Stored, ResourceStockSourceChange.LoadCancelled {
    ResourceStockSource expected();
    @Override default CanonicalOwnerId target() { return expected().owner(); }
    record BeginLoad(ResourceStockSource expected, OwnerOperationId operation, ContainerExactImage hotExactImage) implements ResourceStockSourceChange {
        public BeginLoad { addressed(expected, operation, OwnerOperationId.Kind.RESOURCE_SOURCE_LOAD); exact(expected, hotExactImage); }
    }
    record Loaded(ResourceStockSource expected, OwnerOperationId operation, List<ResourceStockLayout> layouts) implements ResourceStockSourceChange {
        public Loaded {
            addressed(expected, operation, OwnerOperationId.Kind.RESOURCE_SOURCE_LOADED); layouts = List.copyOf(layouts);
            if (expected.loading().isEmpty() || operation.sequence() != expected.generation() || layouts.size() > 27
                    || layouts.stream().map(value -> value.expected().id()).distinct().count() != layouts.size()
                    || layouts.stream().anyMatch(value -> !(value.source() instanceof ResourceStockLayout.Container container)
                        || !container.stock().equals(expected.owner()) || !container.custody().containerId().equals(expected.container())))
                throw new IllegalArgumentException("source load receipt lost its complete declared layout");
        }
    }
    record Detached(ResourceStockSource expected, OwnerOperationId operation, List<PhysicalStackBinding> witnessed, ContainerExactImage exactWitness) implements ResourceStockSourceChange {
        public Detached { addressed(expected, operation, OwnerOperationId.Kind.RESOURCE_SOURCE_DETACHED); witnessed = List.copyOf(witnessed); exact(expected, exactWitness); }
    }
    /** A completed stored projection without any live container admission. */
    record Stored(ResourceStockSource expected, OwnerOperationId operation, List<ResourceStockLayout> layouts, ContainerExactImage exactWitness) implements ResourceStockSourceChange {
        public Stored {
            addressed(expected, operation, OwnerOperationId.Kind.RESOURCE_SOURCE_STORED); exact(expected, exactWitness);
            layouts = List.copyOf(layouts);
            new Loaded(expected, new OwnerOperationId(operation.producer(), OwnerOperationId.Kind.RESOURCE_SOURCE_LOADED, operation.sequence()), layouts);
        }
    }
    /** Stable unloaded storage still holds the retained pre-load image. */
    record LoadCancelled(ResourceStockSource expected, OwnerOperationId operation) implements ResourceStockSourceChange {
        public LoadCancelled {
            addressed(expected, operation, OwnerOperationId.Kind.RESOURCE_SOURCE_LOAD_CANCELLED);
            if (expected.loading().isEmpty() || operation.sequence() != expected.generation())
                throw new IllegalArgumentException("source cancellation lost its retained load");
        }
    }
    record ColdHeld(ResourceStockSource expected, OwnerOperationId operation, ContainerColdLease.Claim claim) implements ResourceStockSourceChange {
        public ColdHeld {
            Objects.requireNonNull(expected); Objects.requireNonNull(operation); Objects.requireNonNull(claim);
            if (!claim.source().equals(expected) || !claim.operation().equals(operation)) throw new IllegalArgumentException("source hold lost its original exact request");
        }
    }
    record ColdReleased(ResourceStockSource expected, OwnerOperationId operation, ContainerColdLease lease) implements ResourceStockSourceChange {
        public ColdReleased {
            Objects.requireNonNull(expected); Objects.requireNonNull(operation); Objects.requireNonNull(lease);
            if (!expected.coldLease().equals(Optional.of(lease)) || !operation.producer().equals(lease.claim().operation().producer())
                    || operation.kind() != OwnerOperationId.Kind.CONTAINER_COLD_RELEASE || operation.sequence() != lease.claim().operation().sequence())
                throw new IllegalArgumentException("source release lacks the exact holder and granted lease");
        }
    }
    enum Problem { MISSING_SOURCE, FOREIGN_IMAGE, PROJECTION_FAILED }
    record Conflict(ResourceStockSource expected, OwnerOperationId operation, Problem problem) implements ResourceStockSourceChange {
        public Conflict {
            addressed(expected, operation, OwnerOperationId.Kind.RESOURCE_SOURCE_CONFLICT); Objects.requireNonNull(problem);
            if (expected.loading().isEmpty() || operation.sequence() != expected.generation())
                throw new IllegalArgumentException("source conflict lacks its retained load");
        }
    }
    private static void exact(ResourceStockSource source, ContainerExactImage image) {
        Objects.requireNonNull(image);
        if (!image.source().equals(source.owner()) || !image.container().equals(source.container()))
            throw new IllegalArgumentException("source handoff has another exact inventory witness");
    }
    private static void addressed(ResourceStockSource expected, OwnerOperationId operation, OwnerOperationId.Kind kind) {
        Objects.requireNonNull(expected); Objects.requireNonNull(operation);
        var publisher = operation.producer(); var owner = expected.owner();
        if (operation.kind() != kind || publisher.kind() != CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION
                || !publisher.world().equals(owner.world()) || !publisher.subject().equals(owner.subject()))
            throw new IllegalArgumentException("source handoff has a foreign physical publisher");
    }
}
