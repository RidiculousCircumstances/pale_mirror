package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Complete observed native exact slots. A saved predecessor is comparison
 * evidence only; current item custody remains in each exact owner. */
public record ContainerExactImage(CanonicalOwnerId source, SubjectId container, Map<Integer, Entry> slots) {
    public record Entry(CanonicalOwnerId owner, ExactItemStack item) {
        public Entry {
            Objects.requireNonNull(owner); Objects.requireNonNull(item);
            if (owner.kind() != CanonicalOwnerId.Kind.EXACT_CUSTODY || !owner.subject().equals(item.id()))
                throw new IllegalArgumentException("exact source image lacks its declared item owner");
        }
    }
    public ContainerExactImage {
        Objects.requireNonNull(source); Objects.requireNonNull(container); slots = Map.copyOf(slots);
        if (source.kind() != CanonicalOwnerId.Kind.RESOURCE_CUSTODY || slots.size() > 27
                || slots.values().stream().map(Entry::owner).distinct().count() != slots.size())
            throw new IllegalArgumentException("exact source image is not a bounded unique declared presentation");
        for (var entry : slots.entrySet()) {
            var value = entry.getValue();
            if (entry.getKey() < 0 || entry.getKey() >= 27 || !value.owner().world().equals(source.world())
                    || !value.item().economicOwnerId().equals(source.subject())
                    || !value.item().custody().equals(new InventoryCustody.ContainerSlot(container, entry.getKey())))
                throw new IllegalArgumentException("exact source image has a foreign slot, world or economic scope");
        }
    }
    public static ContainerExactImage empty(CanonicalOwnerId source, SubjectId container) { return new ContainerExactImage(source, container, Map.of()); }
}
