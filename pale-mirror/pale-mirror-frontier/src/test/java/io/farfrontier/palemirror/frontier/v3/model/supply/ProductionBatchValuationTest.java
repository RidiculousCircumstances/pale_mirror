package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ProductionBatchValuationTest {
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
