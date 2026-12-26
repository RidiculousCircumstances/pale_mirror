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
    /** Read-only room for one incoming 64-stack kind in its actual section.
     * Occupied slots of other kinds and independent items cannot be borrowed. */
    public int remaining(FungibleResourceLedger resources, ResourceCustody.Container destination, String kind) {
        if (!destination.containerId().equals(source.container())) throw new IllegalArgumentException("capacity belongs to another receiver");
        var quantities = new HashMap<String, Integer>();
        for (var account : FungibleResourceCustodySupport.accountsAt(resources, destination))
            account.lotQuantities().forEach((id, count) -> quantities.merge(resources.lots().get(id).itemKind(), count, Math::addExact));
        long slots = layout.slots(destination.section()).stream().filter(slot -> !individualSlots.contains(slot)).count();
        long otherSlots = quantities.entrySet().stream().filter(entry -> !entry.getKey().equals(kind)).mapToLong(entry -> Math.ceilDiv(entry.getValue(), 64)).sum();
        return Math.toIntExact(Math.max(0, (slots - otherSlots) * 64 - quantities.getOrDefault(kind, 0)));
    }
    /** Room is offered when a carrier sets out and may be gone when they arrive. The hand-over asks again. */
    public boolean accepts(FungibleResourceLedger resources, ActorContainerItemOrder order) {
        if (!(order.portion() instanceof ActorContainerItemOrder.Portion.Fungible portion)
                || !(portion.destinationCustody() instanceof ResourceCustody.Container destination)) return true;
        return remaining(resources, destination, portion.itemKind()) >= portion.lotQuantities().values().stream().mapToInt(Integer::intValue).sum();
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
