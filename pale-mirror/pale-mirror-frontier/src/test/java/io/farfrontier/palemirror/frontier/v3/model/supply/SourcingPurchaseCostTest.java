package io.farfrontier.palemirror.frontier.v3.model.supply;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class SourcingPurchaseCostTest {
    @Test void lookaheadUsesTheEarliestFundableAlternativeAndIncludesTheActualFreightTariff() {
        var base = new io.farfrontier.palemirror.frontier.v3.model.SupplyPlanningWindow(96_000);
        var market = new SourcingMarket(100, 0, Map.of(), List.of(
                new SourcingMarket.Offer("near", "bread", 10, 2, 2, 120_000, 5, 5),
                new SourcingMarket.Offer("far", "bread", 10, 2, 2, 400_000, 5, 5),
                new SourcingMarket.Offer("unfunded", "ore", 10, 2, 2, 900_000, 100, 100)));
        assertEquals(216_000, market.planningWindow(base).ticks());
        assertEquals(base, SourcingMarket.none().planningWindow(base));
        assertEquals(base, new SourcingMarket(0, 0, Map.of(), market.offers()).planningWindow(base));
        assertEquals(1, market.allocate().preferPurchase("bread", 1, 120_000, Optional.empty()));
        assertEquals(100, market.availableMoney(), "lookahead must not reserve or spend money");
    }
    @Test void fixedTripIsPaidOncePerActualLotNotOncePerItemOrForAbsentSupply() {
        var market = new SourcingMarket(100, 0, Map.of(), List.of(
                new SourcingMarket.Offer("warehouse-a", "ore", 10, 2, 2, 5, 6, 6),
                new SourcingMarket.Offer("warehouse-b", "ore", 4, 3, 3, 5, 4, 4)));
        assertEquals(new SourcingPurchaseCost.Quote(1, 7), SourcingPurchaseCost.quote(market, "ore", 1, 5));
        assertEquals(new SourcingPurchaseCost.Quote(10, 26), SourcingPurchaseCost.quote(market, "ore", 10, 5));
        assertEquals(new SourcingPurchaseCost.Quote(14, 42), SourcingPurchaseCost.quote(market, "ore", 20, 5));
        assertEquals(new SourcingPurchaseCost.Quote(0, 0), SourcingPurchaseCost.quote(market, "ore", 10, 4));
        assertEquals(72, SourcingPurchaseCost.forecast(market, "ore", 20, 5));
    }
}
