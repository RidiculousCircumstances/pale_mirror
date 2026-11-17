package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.Objects;

/** One finite personal cargo portion between explicitly declared physical ports. */
public record CargoTrip(ActorContainerItemOrder take, ActorContainerItemOrder place) {
    public CargoTrip {
        Objects.requireNonNull(take); Objects.requireNonNull(place);
        if (!(take.portion() instanceof ActorContainerItemOrder.Portion.Fungible from) || !(place.portion() instanceof ActorContainerItemOrder.Portion.Fungible to)
                || take.direction() != ActorContainerItemOrder.Direction.TAKE || place.direction() != ActorContainerItemOrder.Direction.PLACE
                || !take.actorId().equals(place.actorId()) || !take.ownerId().equals(place.ownerId()) || !take.actorSlot().equals(place.actorSlot())
                || !from.destinationAccountId().equals(to.sourceAccountId()) || !from.destinationCustody().equals(to.sourceCustody())
                || !from.itemKind().equals(to.itemKind()) || !from.lotQuantities().equals(to.lotQuantities()))
            throw new IllegalArgumentException("cargo trip differs in worker, portion, slot or destination");
    }
}
