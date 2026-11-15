package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Addressed presentation handoff; no economic title or quantities are created. */
public sealed interface ResourceStockSourceChange extends ResourceStockChange permits
        ResourceStockSourceChange.BeginLoad, ResourceStockSourceChange.Loaded, ResourceStockSourceChange.Detached, ResourceStockSourceChange.Conflict {
    ResourceStockSource expected();
    @Override default CanonicalOwnerId target() { return expected().owner(); }
    record BeginLoad(ResourceStockSource expected, OwnerOperationId operation) implements ResourceStockSourceChange {
        public BeginLoad { addressed(expected, operation, OwnerOperationId.Kind.RESOURCE_SOURCE_LOAD); }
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
    record Detached(ResourceStockSource expected, OwnerOperationId operation, List<PhysicalStackBinding> witnessed) implements ResourceStockSourceChange {
        public Detached { addressed(expected, operation, OwnerOperationId.Kind.RESOURCE_SOURCE_DETACHED); witnessed = List.copyOf(witnessed); }
    }
    enum Problem { MISSING_SOURCE, FOREIGN_IMAGE, PROJECTION_FAILED }
    record Conflict(ResourceStockSource expected, OwnerOperationId operation, Problem problem) implements ResourceStockSourceChange {
        public Conflict {
            addressed(expected, operation, OwnerOperationId.Kind.RESOURCE_SOURCE_CONFLICT); Objects.requireNonNull(problem);
            if (expected.loading().isEmpty() || operation.sequence() != expected.generation())
                throw new IllegalArgumentException("source conflict lacks its retained load");
        }
    }
    private static void addressed(ResourceStockSource expected, OwnerOperationId operation, OwnerOperationId.Kind kind) {
        Objects.requireNonNull(expected); Objects.requireNonNull(operation);
        var publisher = operation.producer(); var owner = expected.owner();
        if (operation.kind() != kind || publisher.kind() != CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION
                || !publisher.world().equals(owner.world()) || !publisher.subject().equals(owner.subject()))
            throw new IllegalArgumentException("source handoff has a foreign physical publisher");
    }
}
