package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ProductionBatchValuationTest {
    @Test void buyingAnInputDoesNotAlsoConsumeTheValueOfAnIdenticalOwnedArrival() {
        var bake = new SupplyPlanner.Process("bake", "bread", 1, Map.of("grain", 1), 0, Map.of(), 0, 1, 1, 2);
        var stock = Map.of("grain", 0L, "bread", 0L);
        var allocation = new ProductionChainAllocation(List.of(bake), stock, Map.of(), Map.of(), Map.of(), Map.of("grain", 7L, "bread", 100L))
                .costing(new ProductionChainAllocation.Costing(1, Map.of()))
                .withArrivals(Map.of("grain", List.of(new SupplyPlanner.Arrival(1, 10))))
                .withPurchases(Map.of("grain", List.of(new SupplyPlanner.Arrival(1, 10))));
        var selected = allocation.allocateNewOutput("bread", 2, 100, Set.of("bake"));
        assertEquals(2, selected.quantity());
        assertEquals(7, selected.next().monetaryCost(), "one owned input is consumed; the other input is paid in its purchase invoice");
        assertEquals(7, selected.next().expenditure().orElseThrow().ownedInputs());
        assertTrue(selected.next().releases().stream().allMatch(release -> release.releasedAt() <= 12),
                "equal-cost work must finish near input arrival instead of drifting to its deadline");
    }
    @Test void retainedBatchCostIncludesOpeningWorkOnceAndUsesTheActualPrefix() {
        var mine = new SupplyPlanner.Process("mine", "grain", 1, Map.of(), 0, Map.of(), 0, 1, 1, 2, 50,
                Map.of("worker", 500L), 1, List.of(new SupplyPlanner.OutputRelease(1, 1), new SupplyPlanner.OutputRelease(2, 2)), Optional.empty(),
                List.of(new FiniteProductionCapacity.Limit(1, 90), new FiniteProductionCapacity.Limit(2, 100)));
        var stock = Map.of("grain", 0L);
        var allocation = new ProductionChainAllocation(List.of(mine), stock, Map.of(), Map.of("worker", 500L), Map.of(), Map.of("grain", 1L))
                .costing(new ProductionChainAllocation.Costing(1, Map.of("mine", 3L)));
        var first = allocation.allocateNewOutput("grain", 1, 100, Set.of("mine"));
        var second = first.next().allocateNewOutput("grain", 1, 100, Set.of("mine"));
        assertEquals(93, first.next().monetaryCost(), "the first output pays the opening prefix, not the mean of both outputs");
        assertEquals(106, second.next().monetaryCost(), "the final witness is cumulative, not an additional invoice");
        assertEquals(100, second.next().expenditure().orElseThrow().productiveTicks());
    }
    @Test void laterExpensiveLandCannotPriceTheEarlyHarvestAndCannotBeRepeatedAtItsCheapPrice() {
        var bake=new SupplyPlanner.Process("bake","bread",1,Map.of("grain",1),0,Map.of(),0,1,1,2,3,Map.of("worker",500L));
        var early=source(1,Optional.empty());var expanded=source(2,Optional.empty());
        assertEquals(5,basis(List.of(early,bake),Map.of("grain",0L,"bread",100L),Map.of()).quote("bread",1).orElseThrow().expense());
        var prices=basis(List.of(expanded,bake),Map.of("grain",0L,"bread",100L),Map.of());
        assertEquals(5,prices.quote("bread",1).orElseThrow().expense());
        assertEquals(108,prices.quote("bread",2).orElseThrow().expense());
        assertTrue(prices.quote("bread",3).isEmpty(),"a cheap first unit is not an unlimited source");
    }
    @Test void fullMachineOperationsAndExternalIngredientsAreChargedForTheActualLot() {
        var bake=new SupplyPlanner.Process("bake","bread",1,Map.of("grain",1),0,Map.of(),0,1,1,8,3,Map.of("worker",500L),4);
        var prices=basis(List.of(bake),Map.of("grain",10L,"bread",100L),Map.of("bake",7L));
        assertEquals(12,prices.quote("bread",1).orElseThrow().expense());
        assertEquals(18,prices.quote("bread",4).orElseThrow().expense());
        assertEquals(30,prices.quote("bread",5).orElseThrow().expense());
    }
    @Test void finiteToolWearStillConstrainsTheReplacementQuote() {
        var wear=new FiniteProductionCapacity(Map.of("hoe",1L),List.of(new FiniteProductionCapacity.Limit(1,1),new FiniteProductionCapacity.Limit(2,2)));
        var bake=new SupplyPlanner.Process("bake","bread",1,Map.of("grain",1),0,Map.of(),0,1,1,2,3,Map.of("worker",500L));
        var processes=List.of(source(2,Optional.of(wear)),bake);
        var prices=basis(processes,Map.of("grain",0L,"bread",100L),Map.of());
        assertTrue(prices.quote("bread",1).isPresent());
        assertTrue(prices.quote("bread",2).isEmpty(),"a finite hoe cannot generate an unbacked second harvest");
        var stocked=basis(processes,Map.of("grain",100L,"bread",0L),Map.of());
        assertEquals(10,stocked.quote("bread",2).orElseThrow().expense(),"existing grain can prepare food without first being harvested again");
        assertFalse(new ProductionBatchValuation.Preparation(prices,"bread",2).sameBasis(stocked));
    }
    private static SupplyPlanner.Process source(int count,Optional<FiniteProductionCapacity> finite) {
        var curve=count==1?List.of(new FiniteProductionCapacity.Limit(1,2)):List.of(new FiniteProductionCapacity.Limit(1,2),new FiniteProductionCapacity.Limit(2,102));
        var releases=count==1?List.of(new SupplyPlanner.OutputRelease(1,1)):List.of(new SupplyPlanner.OutputRelease(1,1),new SupplyPlanner.OutputRelease(2,2));
        return new SupplyPlanner.Process("field","grain",1,Map.of(),0,Map.of(),0,1,1,count,100,Map.of("worker",500L),1,releases,finite,curve);
    }
    private static ProductionBatchValuation.Basis basis(List<SupplyPlanner.Process> processes,Map<String,Long> stock,Map<String,Long> expense) {
        return new ProductionBatchValuation.Basis(processes,stock,Map.of("grain",2L,"bread",100L),Map.of("worker",500L),500,
                new ProductionChainAllocation.Costing(1,expense));
    }
}
