package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Unclaimed local storage inputs, not personal cargo or route/admission authority.
 * Planning and diagnostics share this projection; actual withdrawal retains its own owner checks. */
public final class OwnedStockAvailability {
    private OwnedStockAvailability() { }
    public static Map<String, Integer> stored(ResourceStockState stock, Collection<ContainerRecord> containers) {
        var home = stock.owner().subject();
        var stores = containers.stream().filter(container -> ResourceStorageSelection.permitsWithdrawal(container, home,
                Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER))).map(ContainerRecord::id).collect(java.util.stream.Collectors.toSet());
        var result = new TreeMap<String, Integer>();
        for (var account : stock.resources().accounts().values()) if (account.custody() instanceof ResourceCustody.Container container && stores.contains(container.containerId())) {
            var kinds = new TreeSet<String>();
            account.lotQuantities().keySet().forEach(id -> kinds.add(stock.resources().lots().get(id).itemKind()));
            for (var kind : kinds) result.merge(kind, stock.resources().unclaimedQuantity(account.id(), home, kind), Math::addExact);
        }
        return Map.copyOf(result);
    }
}
