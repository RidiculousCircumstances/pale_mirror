package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;

/** Finite, explicit pilot prerequisites through ordinary declared warehouses.
 * No work, ownership result, route or production progress is arranged here. */
final class FrontierV3PilotStockInputs {
    private FrontierV3PilotStockInputs() { }
    static FrontierV3InitialResources prepare(FrontierV3InitialResources initial, SubjectId home,
            Set<String> removed, Map<String, Integer> added, String tag) {
        var stocks = new ArrayList<ResourceStockGenesis>();
        for (var seed : initial.stock()) {
            if (!seed.settlement().equals(home)) { stocks.add(seed); continue; }
            var ledger = seed.resources();
            for (var account : List.copyOf(ledger.accounts().values())) {
                var quantities = new TreeMap<SubjectId, Integer>();
                account.lotQuantities().forEach((id, count) -> { if (removed.contains(seed.resources().lots().get(id).itemKind())) quantities.put(id, count); });
                if (!quantities.isEmpty()) ledger = ledger.destroy(account.id(), quantities, Map.of());
            }
            for (var material : new TreeMap<>(added).entrySet()) {
                var store = seed.sources().stream().filter(value -> ResourceStorageSelection.permits(value.container(), home, material.getKey(), Set.of(ResourceStorageRole.WAREHOUSE)))
                        .min(Comparator.comparing(value -> value.container().id())).orElseThrow();
                var custody = new ResourceCustody.Container(store.container().id()); var destination = ContainerResourceAccounts.id(custody);
                var suffix = tag + "-" + material.getKey().replace(':', '-');
                var staging = new SubjectId("custody:" + suffix); var lot = new SubjectId("lot:" + suffix);
                ledger = ledger.issue(new ResourceLot(lot, home, material.getKey(), material.getValue(), "explicit-pilot-input:" + tag, List.of()),
                        new CustodyAccount(staging, custody, Map.of(lot, material.getValue()), Map.of()));
                ledger = ledger.accounts().containsKey(destination) ? ledger.transfer(staging, destination, Map.of(lot, material.getValue()), Map.of())
                        : ledger.transferToNewAccount(staging, new CustodyAccount(destination, custody, Map.of(lot, material.getValue()), Map.of()));
            }
            stocks.add(new ResourceStockGenesis(home, ledger, seed.sources(), seed.mobile()));
        }
        return new FrontierV3InitialResources(initial.equipment(), stocks);
    }
}
