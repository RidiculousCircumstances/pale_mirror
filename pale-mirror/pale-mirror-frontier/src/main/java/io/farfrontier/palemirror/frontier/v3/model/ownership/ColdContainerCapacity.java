package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Capacity read at the same detached source generation. Native inventory
 * changes first load/fence that source; the adapter includes independent item
 * slots and admits this compact packing proof only for ordinary 64-stack goods. */
public record ColdContainerCapacity(CanonicalOwnerId publisher, ResourceStockSource source, ContainerCompartmentLayout layout, Set<Integer> individualSlots) {
    public ColdContainerCapacity {
        Objects.requireNonNull(publisher); Objects.requireNonNull(source); Objects.requireNonNull(layout); individualSlots = Set.copyOf(individualSlots);
        if (!source.permitsCold() || !publisher.equals(new CanonicalOwnerId(source.owner().world(), CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, source.owner().subject()))
                || individualSlots.stream().anyMatch(slot -> slot < 0 || slot >= layout.capacity()))
            throw new IllegalArgumentException("COLD capacity lacks its detached source or declared physical publisher");
    }
    public void requireFits(FungibleResourceLedger resources) {
        var quantities = new TreeMap<ContainerSectionId,Map<String,Integer>>();
        for (var account : resources.accounts().values()) if (account.custody() instanceof ResourceCustody.Container container && container.containerId().equals(source.container())) {
            var section = quantities.computeIfAbsent(container.section(), ignored -> new TreeMap<>());
            account.lotQuantities().forEach((id, count) -> section.merge(resources.lots().get(id).itemKind(), count, Math::addExact));
        }
        for (var entry : quantities.entrySet()) {
            long available = layout.slots(entry.getKey()).stream().filter(slot -> !individualSlots.contains(slot)).count();
            long needed = entry.getValue().values().stream().mapToLong(count -> Math.ceilDiv(count, 64)).sum();
            if (needed > available) throw new IllegalArgumentException("COLD delivery exceeds the declared container capacity");
        }
    }
}
