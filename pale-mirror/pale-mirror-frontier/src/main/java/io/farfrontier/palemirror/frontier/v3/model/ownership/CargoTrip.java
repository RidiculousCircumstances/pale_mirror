package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.Objects;

/** A finite pickup and its remaining deliverable portion between declared physical ports. */
public record CargoTrip(ActorContainerItemOrder take, ActorContainerItemOrder place) {
    public CargoTrip {
        Objects.requireNonNull(take); Objects.requireNonNull(place);
        if (!(take.portion() instanceof ActorContainerItemOrder.Portion.Fungible from) || !(place.portion() instanceof ActorContainerItemOrder.Portion.Fungible to)
                || take.direction() != ActorContainerItemOrder.Direction.TAKE || place.direction() != ActorContainerItemOrder.Direction.PLACE
                || !take.actorId().equals(place.actorId()) || !take.ownerId().equals(place.ownerId()) || !take.actorSlot().equals(place.actorSlot())
                || !from.destinationAccountId().equals(to.sourceAccountId()) || !from.destinationCustody().equals(to.sourceCustody())
                || !from.itemKind().equals(to.itemKind()) || to.lotQuantities().entrySet().stream()
                    .anyMatch(entry -> from.lotQuantities().getOrDefault(entry.getKey(), 0) < entry.getValue()))
            throw new IllegalArgumentException("cargo trip differs in worker, portion, slot or destination: pickup="
                    + take.ownerId() + "/" + take.actorId() + "/" + take.actorSlot() + "/" + take.portion()
                    + "; receiving=" + place.ownerId() + "/" + place.actorId() + "/" + place.actorSlot() + "/" + place.portion());
    }
}
