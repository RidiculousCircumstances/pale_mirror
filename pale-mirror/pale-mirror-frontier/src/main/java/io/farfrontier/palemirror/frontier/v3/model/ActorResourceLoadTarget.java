package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.*;

/** One declared carried stack. Progress is read from actual custody, never a
 * second counter of historically delivered or subsequently consumed items. */
public record ActorResourceLoadTarget(SubjectId account, SubjectId actor, ResourceCustody custody,
        String item, ActorItemSlot slot, int quantity) {
    public ActorResourceLoadTarget {
        Objects.requireNonNull(account); Objects.requireNonNull(actor); Objects.requireNonNull(custody);
        Objects.requireNonNull(item); Objects.requireNonNull(slot);
        if (quantity < 1 || quantity > 64 || !(slot instanceof ActorItemSlot.Pocket || slot instanceof ActorItemSlot.AttachedStorage)
                || !custody.equals(slot instanceof ActorItemSlot.AttachedStorage attached
                    ? new ResourceCustody.Container(attached.containerId()) : new ResourceCustody.Actor(actor)))
            throw new IllegalArgumentException("carried load lost its finite declared compartment");
    }
    public static ActorResourceLoadTarget of(ActorContainerItemOrder order) {
        if (order.direction() != ActorContainerItemOrder.Direction.TAKE
                || !(order.portion() instanceof ActorContainerItemOrder.Portion.Fungible part) || part.claimId().isPresent())
            throw new IllegalArgumentException("carried load requires an unclaimed incoming portion");
        return new ActorResourceLoadTarget(part.destinationAccountId(), order.actorId(), part.destinationCustody(),
                part.itemKind(), order.actorSlot(), part.quantity());
    }
    /** Empty means foreign/occupied/overfilled, rather than zero remaining. */
    public OptionalInt remaining(FungibleResourceLedger resources, SubjectId owner) {
        var held = resources.accounts().get(account);
        if (held == null) {
            if (slot instanceof ActorItemSlot.Pocket && (!ActorCarriedResources.canAddAccount(resources, actor, account)
                    || ActorCarriedResources.accounts(resources, actor).stream().anyMatch(value -> value.actorPresentation().equals(Optional.of(slot)))))
                return OptionalInt.empty();
            return OptionalInt.of(quantity);
        }
        if (!held.custody().equals(custody) || !held.claimQuantities().isEmpty()
                || slot instanceof ActorItemSlot.Pocket && !held.actorPresentation().equals(Optional.of(slot))) return OptionalInt.empty();
        int filled = 0;
        for (var entry : held.lotQuantities().entrySet()) {
            var lot = resources.lots().get(entry.getKey());
            if (lot == null || !lot.economicOwnerId().equals(owner) || !lot.itemKind().equals(item)) return OptionalInt.empty();
            filled = Math.addExact(filled, entry.getValue());
        }
        return filled > quantity ? OptionalInt.empty() : OptionalInt.of(quantity - filled);
    }
    public boolean admits(FungibleResourceLedger resources, SubjectId owner, int incoming) {
        var remaining = remaining(resources, owner);
        return incoming > 0 && remaining.isPresent() && incoming <= remaining.getAsInt();
    }
}
