package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** A material owner publishes only the remaining manifest, never its mutable ledger.
 * Refreshing an order preserves the activity, receiver, approach and claim policy. */
public record CargoManifestRefresh(Map<SubjectId,Integer> remaining, boolean unchanged, boolean refreshable) {
    public CargoManifestRefresh { remaining = Map.copyOf(remaining); }
    public static CargoManifestRefresh read(ResourceStockState state, ActorContainerItemOrder place) {
        var expected = (ActorContainerItemOrder.Portion.Fungible) place.portion();
        var account = state.resources().accounts().get(expected.sourceAccountId());
        if (account == null) return new CargoManifestRefresh(Map.of(), false, false);
        boolean identity = account.custody().equals(expected.sourceCustody())
                && account.actorPresentation().equals(Optional.of(place.actorSlot()));
        boolean same = identity && account.lotQuantities().equals(expected.lotQuantities());
        boolean remainder = identity && !account.lotQuantities().isEmpty() && account.claimQuantities().isEmpty()
                && expected.claimId().isEmpty() && expected.delegation().isEmpty()
                && account.lotQuantities().entrySet().stream().allMatch(entry -> entry.getValue() > 0
                    && entry.getValue() <= expected.lotQuantities().getOrDefault(entry.getKey(), 0)
                    && Optional.ofNullable(state.resources().lots().get(entry.getKey()))
                        .filter(lot -> lot.itemKind().equals(expected.itemKind())).isPresent());
        return new CargoManifestRefresh(account.lotQuantities(), same, remainder);
    }
    public ActorContainerItemOrder apply(ActorContainerItemOrder place) {
        if (!refreshable) throw new IllegalStateException("remaining cargo is not a refreshable manifest");
        var previous = (ActorContainerItemOrder.Portion.Fungible) place.portion();
        return place.withPortion(new ActorContainerItemOrder.Portion.Fungible(previous.sourceAccountId(), previous.sourceCustody(),
                previous.destinationAccountId(), previous.destinationCustody(), previous.claimId(), previous.itemKind(), remaining, previous.delegation()));
    }
}
