package io.farfrontier.palemirror.frontier.v3.model.market;

import io.farfrontier.palemirror.frontier.v3.api.FixedScalar;
import io.farfrontier.palemirror.frontier.v3.model.GoodsProductionPricing;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ProductionValuationTest {
    @Test void valuesRealRecipeRatiosAndAmortizedFuelWithoutACommodityBranch() {
        var prices = Map.of("grain", FixedScalar.ONE);
        var fuel = List.of(new ProductionValuation.Fuel(FixedScalar.whole(2), 1600));
        assertEquals(new FixedScalar(3_100_000),
                ProductionValuation.unitCost(Map.of("grain", 3), 1, 80, prices, fuel).orElseThrow());
        assertEquals(new FixedScalar(3_100_000),
                ProductionValuation.unitCost(Map.of("grain", 60), 20, 1600, prices, fuel).orElseThrow());
        assertTrue(ProductionValuation.unitCost(Map.of("missing-input", 3), 1, 80, prices, fuel).isEmpty());
        assertTrue(ProductionValuation.unitCost(Map.of("grain", 3), 1, 80, prices, List.of()).isEmpty());
    }
    @Test void replacementCostSurvivesMissingInputsButOnlyBackedTimelyOutputCanCapAnImportBid() {
        var process = new SupplyPlanner.Process("mill", "flour", 1, Map.of("grain", 3), 0, Map.of(), 0, 10, 1, 10, 5);
        var costs = List.of(ProductionCost.from(process)); var unit = Map.of("mill", FixedScalar.whole(7).raw());
        var need = new SupplyPlanner.Demand(1, 0, 0, 20, Set.of(), Optional.of("mill"));
        var unbacked = new SupplyPlanner.Plan(Map.of("flour", need));
        var absent = GoodsProductionPricing.assess(costs, List.of(process), unbacked, unit);
        assertEquals(FixedScalar.whole(7), absent.opportunities().get("flour"));
        assertTrue(absent.alternatives().isEmpty(), "an installed mill with no inputs does not make imports overpriced");
        var backed = new SupplyPlanner.Plan(Map.of("flour", new SupplyPlanner.Demand(0, 1, 0, 20, Set.of(), Optional.of("mill"))), Map.of(), Map.of(), Map.of(), Map.of(), Optional.empty(), Map.of("mill", 1L));
        assertEquals(FixedScalar.whole(7), GoodsProductionPricing.assess(costs, List.of(process), backed, unit).alternatives().get("flour"));
        var late = new SupplyPlanner.Plan(Map.of("flour", new SupplyPlanner.Demand(0, 1, 0, 9, Set.of(), Optional.of("mill"))),
                Map.of(), Map.of(), Map.of(), Map.of(), Optional.empty(), Map.of("mill", 1L));
        assertTrue(GoodsProductionPricing.assess(costs, List.of(process), late, unit).alternatives().isEmpty(), "output after the deadline is no timely replacement");
        var partlyLocal = new SupplyPlanner.Plan(Map.of("flour", new SupplyPlanner.Demand(5, 5, 0, 20, Set.of(), Optional.of("mill"))),
                Map.of(), Map.of(), Map.of(), Map.of(), Optional.empty(), Map.of("mill", 5L));
        assertTrue(GoodsProductionPricing.assess(costs, List.of(process), partlyLocal, unit).alternatives().isEmpty(), "allocated five domestic units cannot also replace five uncovered imports");
    }
    @Test void seedBoundedProfileRetainsItsExplicitConstraintsWithoutTimeDiscounts() {
        var policy = new MarketPricePolicy(); var rules = MarketPricingRules.initial();
        var accessible = new MarketPricePolicy.Context(FixedScalar.whole(3), Optional.of(FixedScalar.whole(4)), 1000,
                SellerPriceDiscovery.Market.empty(), Optional.empty());
        var quote = policy.review(FixedScalar.whole(4), FixedScalar.whole(6), FixedScalar.whole(4), 64,
                Optional.empty(), Optional.empty(), 0, rules, accessible);
        assertEquals(FixedScalar.whole(4), quote.bid());
        for (long tick = 2400; tick <= 48000; tick += 2400)
            quote = policy.review(FixedScalar.whole(4), FixedScalar.whole(6), FixedScalar.whole(4), 64,
                    Optional.empty(), Optional.of(quote), tick, rules, accessible);
        assertEquals(FixedScalar.whole(4), quote.ask()); assertEquals(FixedScalar.whole(4), quote.bid());
        var pending = new MarketPricePolicy.Context(FixedScalar.whole(3), Optional.empty(), 0,
                SellerPriceDiscovery.Market.empty(), Optional.empty());
        var unchanged = policy.review(FixedScalar.whole(4), FixedScalar.whole(6), quote.reference(), 64,
                Optional.empty(), Optional.of(quote), 50400, rules, pending);
        assertEquals(quote.ask(), unchanged.ask());
    }
}
