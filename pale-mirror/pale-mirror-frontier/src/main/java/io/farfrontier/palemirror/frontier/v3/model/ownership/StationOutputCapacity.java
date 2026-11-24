package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;

/** The single declared output slot holds compatible finite product lots. */
public final class StationOutputCapacity {
    private StationOutputCapacity() { }
    public static int remaining(FungibleResourceLedger stock, ProductionStationSpec station, SubjectId home, String item) {
        var account = stock.accounts().get(ContainerResourceAccounts.id(station.custody(ActorContainerItemOrder.StationPort.OUTPUT)));
        if (account == null) return 64;
        if (!account.custody().equals(station.custody(ActorContainerItemOrder.StationPort.OUTPUT))) return 0;
        int occupied = 0;
        for (var entry : account.lotQuantities().entrySet()) {
            var lot = stock.lots().get(entry.getKey());
            if (lot == null || !lot.economicOwnerId().equals(home) || !lot.itemKind().equals(item)) return 0;
            occupied = Math.addExact(occupied, entry.getValue());
        }
        return Math.max(0, 64 - occupied);
    }
}
