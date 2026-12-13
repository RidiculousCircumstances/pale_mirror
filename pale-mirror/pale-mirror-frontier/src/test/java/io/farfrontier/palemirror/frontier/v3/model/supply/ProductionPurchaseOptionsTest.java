package io.farfrontier.palemirror.frontier.v3.model.supply;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.market.ProcurementSelection.Departure;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ProductionPurchaseOptionsTest {
    private static ProductionPortfolioChoice.Alternative programme(List<SupplyPlanner.Process> processes,
            List<ProductionChainAllocation.Request> roots, ProductionPurchaseOptions purchases) {
        var stock = new TreeMap<String, Long>(); var prices = new TreeMap<String, Long>();
        roots.forEach(root -> stock.put(root.item(), 0L));
        purchases.lots().forEach(lot -> stock.put(lot.offer().item(), 0L));
        stock.keySet().forEach(item -> prices.put(item, 1L));
        var prefix = new ProductionChainAllocation(processes, stock, Map.of(), Map.of(), Map.of(), prices)
                .costing(new ProductionChainAllocation.Costing(1, Map.of()));
        var empty = prefix.allocateAll(List.of());
        var problem = prefix.portfolioProblem(roots, List.of(), empty, empty.next()).withPurchaseOptions(purchases);
        var limits = new TreeMap<String, Long>(); roots.forEach(root -> limits.put(root.item(), root.maximum()));
        return new ProductionPortfolioChoice.Alternative(problem, Map.of(), limits, 0);
    }
    private static ProductionChainAllocation.Request bread(long amount) {
        return new ProductionChainAllocation.Request("bread", amount, 100, Set.of("bake"), 0);
    }
    private static ProductionPurchaseOptions.Lot lot(String item, long amount, LotTransportCost transport, boolean exact, Optional<SubjectId> group) {
        return new ProductionPurchaseOptions.Lot(new SourcingMarket.Offer("buy:" + item, item, amount, 1, 1, 10, transport, Departure.READY, group), exact);
    }
    private static ProductionPortfolioChoice.Evaluation choose(ProductionPortfolioChoice.Alternative alternative) {
        var result = ProductionPortfolioChoice.optimize(alternative, Map.of("bread", 100L));
        assertTrue(result.commonWitness());
        return result.alternatives().getFirst();
    }
    @Test void optionalInputsMustBackFullLoadingAndHouseholdFloorsInTheSameWitness() {
        var bake = new SupplyPlanner.Process("bake", "bread", 1, Map.of("grain", 1), 0, Map.of(), 0, 1, 1, 10);
        var local = new ProductionChainAllocation(List.of(bake), Map.of("grain", 0L, "bread", 0L), Map.of(), Map.of(), Map.of(),
                Map.of("grain", 1L, "bread", 100L)).costing(new ProductionChainAllocation.Costing(1, Map.of()));
        var floor = new ProductionChainAllocation.Requirement("household", new ProductionChainAllocation.Request("bread", 3, 20, Set.of("bake"), 0), true);
        var cargo = new ProductionChainAllocation.Requirement("road", new ProductionChainAllocation.Request("bread", 2, 20, Set.of("bake"), 0), false);
        var quote = lot("grain", 7, LotTransportCost.fixed(7, 0, 0), false, Optional.empty());
        var problem = local.requiredPortfolio(List.of(bread(5)), List.of(floor, cargo)).withPurchaseOptions(new ProductionPurchaseOptions(7, List.of(quote)));
        var alternative = new ProductionPortfolioChoice.Alternative(problem, Map.of(), Map.of("bread", 5L), 0);
        var chosen = choose(alternative);
        assertEquals(5, chosen.allocation().quantities().get("bread"), "the three required household loaves are included in the five, not added again");
        assertEquals(7, chosen.materials().get("bread").consumerAllocation(), "road cargo is an additional real consumption");
        assertEquals(7, chosen.materials().get("grain").purchased());
        assertEquals(500, chosen.service(), "road cargo provides no household benefit");
        assertEquals(-7, chosen.cash());
        var replay = choose(alternative.withIncumbent(chosen.allocation()));
        assertEquals(chosen.allocation().quantities(), replay.allocation().quantities());
        assertEquals(chosen.materials().get("bread").consumerAllocation(), replay.materials().get("bread").consumerAllocation());
    }
    @Test void directImportNeedsNoLocalRecipeAndReplayCannotDuplicatePurchasedStock() {
        var quote = lot("bread", 5, LotTransportCost.fixed(5, 0, 0), false, Optional.empty());
        var unlimited = new ProductionChainAllocation.Request("bread", 5, Long.MAX_VALUE, Set.of(), 0);
        var alternative = programme(List.of(), List.of(unlimited), new ProductionPurchaseOptions(5, List.of(quote)));
        var chosen = choose(alternative);
        assertEquals(5, chosen.allocation().quantities().get("bread"));
        assertEquals(5, chosen.materials().get("bread").purchased());
        assertEquals(-5, chosen.cash());
        assertEquals(495, chosen.score(), "the invoice is paid once and does not reappear as owned input expense");
        var replay = choose(alternative.withIncumbent(chosen.allocation()));
        assertEquals(5, replay.materials().get("bread").purchased());
        assertEquals(495, replay.score());
        var extra = replay.allocation().next().allocateAll(List.of(bread(1)));
        assertEquals(0, extra.quantities().get("bread"), "the five imported items already serve the retained consumer");
        var changed = lot("bread", 5, LotTransportCost.fixed(5, 1, 1), false, Optional.empty());
        assertThrows(IllegalArgumentException.class, () -> alternative.withIncumbent(chosen.allocation()).production()
                .withPurchaseOptions(new ProductionPurchaseOptions(6, List.of(changed))), "same arrival quantity does not authorize a different invoice");
    }
    @Test void anExactApprovedLotCannotBeSilentlyShrunkToFitCash() {
        var exact = lot("bread", 4, LotTransportCost.fixed(4, 0, 0), true, Optional.empty());
        var noConsentForThree = choose(programme(List.of(), List.of(bread(4)), new ProductionPurchaseOptions(3, List.of(exact))));
        assertEquals(0, noConsentForThree.allocation().quantities().get("bread"));
        assertTrue(noConsentForThree.allocation().purchases().isEmpty());
        var exploratory = lot("bread", 4, exact.offer().transport(), false, Optional.empty());
        assertEquals(3, choose(programme(List.of(), List.of(bread(4)), new ProductionPurchaseOptions(3, List.of(exploratory))))
                .allocation().quantities().get("bread"));
    }
    @Test void lowerCashTariffCanWinEvenWhenItsEconomicCostIsHigher() {
        var tariffs = new LotTransportCost(List.of(new LotTransportCost.Option(4, 4, 10, 10), new LotTransportCost.Option(4, 4, 20, 0)));
        var quote = lot("bread", 4, tariffs, true, Optional.empty());
        var chosen = choose(programme(List.of(), List.of(bread(4)), new ProductionPurchaseOptions(4, List.of(quote))));
        assertEquals(4, chosen.allocation().quantities().get("bread"));
        assertEquals(1, chosen.allocation().purchases().getFirst().tariff());
        assertEquals(-4, chosen.cash());
        assertEquals(20, chosen.purchaseExpense());
        assertEquals(376, chosen.score());
    }
    @Test void roundedInvoiceCanFundFiveItemsEvenThoughFourWouldCostMore() {
        var quote = lot("bread", 5, LotTransportCost.fixedPerUnitInvoice(5, 10, 10), false, Optional.empty());
        var chosen = choose(programme(List.of(), List.of(bread(5)), new ProductionPurchaseOptions(15, List.of(quote))));
        assertEquals(5, chosen.allocation().quantities().get("bread"));
        assertEquals(-15, chosen.cash());
        assertEquals(485, chosen.score());
    }
    @Test void upstreamPurchasesShareCashAndASinglePreparationCannotServeTwoOffers() {
        var bake = new SupplyPlanner.Process("bake", "bread", 1, Map.of("grain", 1, "coal", 1), 0, Map.of(), 0, 1, 1, 3);
        var grain = lot("grain", 3, LotTransportCost.fixed(3, 0, 0), false, Optional.empty());
        var coal = lot("coal", 3, LotTransportCost.fixed(3, 0, 0), false, Optional.empty());
        var chosen = choose(programme(List.of(bake), List.of(bread(3)), new ProductionPurchaseOptions(2, List.of(grain, coal))));
        assertEquals(1, chosen.allocation().quantities().get("bread"));
        assertEquals(2, chosen.allocation().purchases().stream().mapToLong(ProductionPurchaseOptions.Choice::cash).sum());
        var group = Optional.of(new SubjectId("settlement:carrier"));
        var groupedGrain = lot("grain", 3, grain.offer().transport(), false, group);
        var groupedCoal = lot("coal", 3, coal.offer().transport(), false, group);
        var blocked = choose(programme(List.of(bake), List.of(bread(3)), new ProductionPurchaseOptions(6, List.of(groupedGrain, groupedCoal))));
        assertEquals(0, blocked.allocation().quantities().get("bread"));
        assertTrue(blocked.allocation().purchases().isEmpty(), "buying an unusable isolated ingredient has no household benefit");
    }
}
