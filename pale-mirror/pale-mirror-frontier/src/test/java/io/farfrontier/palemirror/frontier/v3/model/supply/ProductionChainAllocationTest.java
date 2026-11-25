package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ProductionChainAllocationTest {
    @Test void downstreamDemandIncludesFuelAndTransitiveIngredientsWithoutInventingUnrelatedUse() {
        var oven = new SupplyPlanner.Process("oven", "food", 1, Map.of("grain", 2), 1, Map.of("fuel", 10L), 0, 5, 1, 20, 3);
        var mill = new SupplyPlanner.Process("mill", "grain", 2, Map.of("crop", 1), 0, Map.of(), 0, 5, 1, 20, 3);
        var processes = List.of(oven, mill);
        assertEquals(Set.of("crop", "grain", "food"), ProductionReachability.consumers(processes, "crop"));
        assertEquals(Set.of("fuel", "food"), ProductionReachability.consumers(processes, "fuel"));
        assertEquals(Set.of("metal"), ProductionReachability.consumers(processes, "metal"));
    }

    @Test void exactWearIsSharedBetweenProductsAndAFailedDownstreamBranchReturnsIt() {
        var finite = new FiniteProductionCapacity(Map.of("hoe:one", 1L), List.of(new FiniteProductionCapacity.Limit(1, 1)));
        var wheat = new SupplyPlanner.Process("wheat-field", "wheat", 1, Map.of(), 0, Map.of(), 0, 1, 1, 1, 0,
                Map.of(), 1, List.of(), Optional.of(finite));
        var cotton = new SupplyPlanner.Process("cotton-field", "cotton", 1, Map.of(), 0, Map.of(), 0, 1, 1, 1, 0,
                Map.of(), 1, List.of(), Optional.of(finite));
        var bread = new SupplyPlanner.Process("oven", "bread", 1, Map.of("wheat", 1, "fuel", 1), 0, Map.of(), 0, 1, 1, 1);
        var processes = List.of(wheat, cotton, bread);
        var quantities = Map.of("wheat", 0L, "cotton", 0L, "bread", 0L, "fuel", 0L);
        var values = Map.of("wheat", 1L, "cotton", 1L, "bread", 1L, "fuel", 1L);
        var original = new ProductionChainAllocation(processes, quantities, Map.of(), Map.of(), Map.of(), values);
        var failed = original.allocate("bread", 1, 10, Set.of("oven"));
        assertEquals(0, failed.quantity());
        var first = failed.next().allocate("wheat", 1, 10, Set.of("wheat-field")); assertEquals(1, first.quantity());
        assertEquals(0, first.next().allocate("cotton", 1, 10, Set.of("cotton-field")).quantity(), "the same exact hoe cannot harvest twice");
        assertEquals(1, original.allocate("cotton", 1, 10, Set.of("cotton-field")).quantity(), "a rejected branch leaves no wear debt");
        var policy = new SupplyPolicy(1000, 1, 1, 10, 100, false);
        var stock = new SupplyPlanner.Stock(0, 0, 0, 1, 0, 0, 1, policy);
        var plan = new SupplyPlanner().plan(Map.of("wheat", stock, "cotton", stock), List.of(wheat, cotton));
        assertEquals(1L, plan.backedRecipes().values().stream().mapToLong(Long::longValue).sum(), "supply and chain advice share the finite constraint");
    }

    @Test void simultaneousHarvestsKeepPartialWearForAnotherCrop() {
        var source = new RenewableWorkForecast.Source(1, 0, 1, 0, 100, 1, true, false, 0, 1);
        var forecast = new RenewableWorkForecast.Memo(1).forecast(List.of(source, source), 2, 100, 100, 10);
        assertEquals(List.of(new SupplyPlanner.OutputRelease(1, 2)), forecast.releases());
        var finite = new FiniteProductionCapacity(Map.of("hoe:a", 1L, "hoe:b", 1L), forecast.wear());
        var wheat = new SupplyPlanner.Process("wheat-field", "wheat", 1, Map.of(), 0, Map.of(), 0, 1, 1, 2, 0,
                Map.of(), 1, forecast.releases(), Optional.of(finite));
        var cotton = new SupplyPlanner.Process("cotton-field", "cotton", 1, Map.of(), 0, Map.of(), 0, 1, 1, 2, 0,
                Map.of(), 1, forecast.releases(), Optional.of(finite));
        var original = new ProductionChainAllocation(List.of(wheat, cotton), Map.of("wheat", 0L, "cotton", 0L),
                Map.of(), Map.of(), Map.of(), Map.of("wheat", 1L, "cotton", 1L));
        var first = original.allocate("wheat", 1, 10, Set.of("wheat-field")); assertEquals(1, first.quantity());
        var second = first.next().allocate("cotton", 1, 10, Set.of("cotton-field")); assertEquals(1, second.quantity());
        assertEquals(0, second.next().allocate("wheat", 1, 10, Set.of("wheat-field")).quantity());
    }
    private static ProductionChainAllocation allocation(long labour, long fuel) {
        var field = new SupplyPlanner.Process("field", "grain", 2, Map.of(), 0, Map.of(), 0, 10, 1, 20, 2, Map.of("person", labour));
        var oven = new SupplyPlanner.Process("oven", "food", 1, Map.of("grain", 2), 1, Map.of("fuel", 10L), 0,
                5, 1, 20, 3, Map.of("person", labour));
        return new ProductionChainAllocation(List.of(field, oven), Map.of("grain", 0L, "food", 0L, "fuel", fuel),
                Map.of(), Map.of("person", labour), Map.of(), Map.of("grain", 1L, "food", 5L, "fuel", 1L));
    }
    @Test void finalProductPullsItsRealUpstreamChainWithoutBuyingInputsOrDuplicatingLabour() {
        var original = allocation(25, 1);
        var selected = original.allocate("food", 10, 100, Set.of("oven"));
        assertEquals(5, selected.quantity()); assertEquals(0, selected.existingStock());
        assertEquals(Map.of("grain", 10L, "food", 5L), selected.next().additionalProduction());
        assertEquals(Map.of(), original.additionalProduction(), "advice never mutates its predecessor");
        assertEquals(0, selected.next().allocate("grain", 1, 100, Set.of("field")).quantity(), "same resident's labour is not reused");
    }
    @Test void missingFuelOrLateHarvestCannotCreateOutputAndFailureConsumesNothing() {
        assertEquals(0, allocation(25, 0).allocate("food", 10, 100, Set.of("oven")).quantity());
        var original = allocation(25, 1);
        var blocked = original.allocate("food", 5, 14, Set.of("oven"));
        assertEquals(0, blocked.quantity()); assertSame(original, blocked.next());
        assertEquals(5, blocked.next().allocate("food", 5, 100, Set.of("oven")).quantity());
        var futureSurplus = original.allocate("grain", 1, 100, Set.of("field")).next();
        assertEquals(0, futureSurplus.allocate("grain", 1, 9, Set.of("field")).quantity(),
                "the spare unit of a future two-unit batch is not stock available before harvest");
        assertEquals(1, futureSurplus.allocate("grain", 1, 100, Set.of("field")).quantity());
    }
    @Test void workplaceStockIsSharedByAlternativesButNeverByOtherWorkplaces() {
        var a = new SupplyPlanner.Process("bake:a", "bread", 1, Map.of("wheat", 3), 1, Map.of("coal", 10L), 0, 1, 1, 20);
        var b = new SupplyPlanner.Process("bake:b", "bread", 1, Map.of("wheat", 3), 1, Map.of("coal", 10L), 0, 1, 1, 20);
        var other = new SupplyPlanner.Process("other:a", "other", 1, Map.of("wheat", 3), 0, Map.of(), 0, 1, 1, 20);
        var stock = Map.of("bread", 0L, "other", 0L, "wheat", 0L, "coal", 0L);
        var scopeA = new ProductionChainAllocation.ProcessStock("a", Map.of("wheat", 3L), Map.of("coal", 1L), 0);
        var scopeB = new ProductionChainAllocation.ProcessStock("b", Map.of("wheat", 3L), Map.of("coal", 1L), 0);
        var original = new ProductionChainAllocation(List.of(a, b, other), stock, Map.of(), Map.of(), Map.of(),
                Map.of("bread", 1L, "other", 1L, "wheat", 1L, "coal", 1L), Map.of(a.id(), scopeA, b.id(), scopeB, other.id(), scopeA));
        var selected = original.allocate("bread", 2, 100, Set.of(a.id(), b.id()));
        assertEquals(2, selected.quantity());
        assertEquals(0, selected.next().allocate("other", 1, 100, Set.of(other.id())).quantity());
        var wrong = new ProductionChainAllocation(List.of(a, b), stock, Map.of(), Map.of(), Map.of(),
                Map.of("bread", 1L, "other", 1L, "wheat", 1L, "coal", 1L), Map.of(a.id(),
                        new ProductionChainAllocation.ProcessStock("a", Map.of("wheat", 6L), Map.of(), 0), b.id(),
                        new ProductionChainAllocation.ProcessStock("b", Map.of(), Map.of("coal", 2L), 0)));
        assertEquals(0, wrong.allocate("bread", 2, 100, Set.of(a.id(), b.id())).quantity(), "fuel at b cannot power a");
        assertEquals(2, original.allocate("bread", 2, 100, Set.of(a.id(), b.id())).quantity(), "trials leave their predecessor untouched");
    }

}
