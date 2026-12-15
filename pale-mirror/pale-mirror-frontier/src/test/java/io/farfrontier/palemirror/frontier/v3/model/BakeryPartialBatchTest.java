package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import java.util.*;

/** Shared setup for the remaining market and recipe scenarios. */
class BakeryPartialBatchTest {
    static FrontierWorldState fixture(int stock) {
        return fixture(stock, FrontierRulesets.production());
    }
    static FrontierWorldState fixture(int stock, FrontierRuleset rules) {
        var state = ProductionProcessFixture.productionTask(FrontierWorldState.initial(FrontierBootstrapper.create(
                new WorldId("frontier:partial-bakery"), 41L, rules)), StrategicTaskStatus.PENDING);
        var owner = state.bootstrap().settlements().getFirst().id();
        var depot = FrontierWorldState.depotId(owner);
        var accountId = ReferenceContainerCustody.scopeId(depot);
        var prior = state.inventory().fungibleResources();
        var lots = new LinkedHashMap<>(prior.lots());
        var accounts = new LinkedHashMap<>(prior.accounts());
        var account = accounts.remove(accountId);
        account.lotQuantities().keySet().forEach(lots::remove);
        var quantities = new LinkedHashMap<SubjectId, Integer>();
        for (int remaining = stock, part = 0; remaining > 0; part++) {
            int count = Math.min(30, remaining);
            var id = new SubjectId("lot:partial-wheat-" + part);
            lots.put(id, new ResourceLot(id, owner, "minecraft:wheat", count, "test:partial-stock", List.of()));
            quantities.put(id, count); remaining -= count;
        }
        if (stock > 0) accounts.put(accountId, new CustodyAccount(accountId,
                new ResourceCustody.Container(depot), quantities, Map.of()));
        return state.withInventory(state.inventory().withFungibleResources(
                new FungibleResourceLedger(lots, prior.claims(), accounts, prior.bindings())));
    }
}
