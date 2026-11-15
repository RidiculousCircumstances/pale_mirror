package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** One short source exclusion for an independently owned exact-item change.
 * It reserves presentation/capacity, never changes item custody or quantity. */
public record ContainerColdLease(Claim claim, long sequence) {
    public ContainerColdLease { Objects.requireNonNull(claim); if (sequence < 1) throw new IllegalArgumentException("invalid source lease sequence"); }
    public record Claim(ResourceStockSource source, OwnerOperationId operation, SubjectId actor, ExactItemStack item,
            ActorContainerItemOrder.Direction direction, int slot, ColdContainerCapacity capacity, ContainerExactImage exact, ShipmentEndpoint endpoint) {
        public Claim {
            Objects.requireNonNull(source); Objects.requireNonNull(operation); Objects.requireNonNull(actor); Objects.requireNonNull(item);
            Objects.requireNonNull(direction); Objects.requireNonNull(capacity); Objects.requireNonNull(exact); Objects.requireNonNull(endpoint);
            if (!endpoint.containerId().equals(source.container()) || !endpoint.settlementId().equals(source.owner().subject()) || !source.permitsCold() || operation.kind() != OwnerOperationId.Kind.CONTAINER_COLD_USE
                    || operation.producer().kind() != CanonicalOwnerId.Kind.EXACT_CUSTODY || !operation.producer().subject().equals(item.id())
                    || !operation.producer().world().equals(source.owner().world()) || !item.economicOwnerId().equals(source.owner().subject())
                    || !exact.source().equals(source.owner()) || !exact.container().equals(source.container()) || slot < 0 || slot >= capacity.layout().capacity()
                    || !capacity.source().equals(source) || !capacity.individualSlots().equals(exact.slots().keySet()))
                throw new IllegalArgumentException("source lease lost its declared source, item owner or slot");
            if (direction == ActorContainerItemOrder.Direction.TAKE
                    ? !new ContainerExactImage.Entry(operation.producer(), item).equals(exact.slots().get(slot))
                        || !item.custody().equals(new InventoryCustody.ContainerSlot(source.container(), slot))
                    : exact.slots().containsKey(slot) || !item.custody().equals(new InventoryCustody.Actor(actor)))
                throw new IllegalArgumentException("source lease contradicts its selected exact input slot");
        }
        public void requireCapacity(FungibleResourceLedger resources) {
            var occupied = new HashSet<>(exact.slots().keySet());
            if (direction == ActorContainerItemOrder.Direction.PLACE) occupied.add(slot);
            var publisher = new CanonicalOwnerId(source.owner().world(), CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, source.owner().subject());
            new ColdContainerCapacity(publisher, source, capacity.layout(), occupied).requireFits(resources);
        }
    }
}
