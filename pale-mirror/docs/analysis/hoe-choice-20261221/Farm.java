package io.farfrontier.palemirror.frontier.v3.model.supply;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import org.junit.jupiter.api.Test;

class Farm {
    private ProductionChainAllocation.Selection plan(int coal,long wearLeft,int people,int speed) {
        var crew=people==1?Map.of("farmer",100L):Map.of("farmer",100L,"free",100L); var use = new EquipmentTimeline.Use(List.of(new EquipmentTimeline.Item("existing", "field", 1000, 0)), false, OptionalLong.empty());
        var wear = new FiniteProductionCapacity(Map.of("existing", wearLeft), java.util.stream.IntStream.rangeClosed(1, 18)
                .mapToObj(n -> new FiniteProductionCapacity.Limit(n, n)).toList()).timed(use);
        var field = new SupplyPlanner.Process("field", "grain", 1, Map.of(), 0, Map.of(), 0, 100, 10, 18, 10,
                crew, 1, List.of(new SupplyPlanner.OutputRelease(100, 10),
                new SupplyPlanner.OutputRelease(180, 18)), Optional.of(wear));
        var bakery = new SupplyPlanner.Process("bakery", "bread", 1, Map.of("grain", 3), 0, Map.of(), 0, 5, 5, 6);
        var forge = new SupplyPlanner.Process("forge", "hoe", 1, Map.of("iron", 1), 1, Map.of("coal", 50L), 0, 120, 120, 1);
        var stock = Map.of("iron", 1L, "coal", (long) coal, "grain", 0L, "hoe", 1L, "bread", 0L);
        var planner = new ProductionChainAllocation(List.of(field, bakery, forge), stock, Map.of(), Map.of("farmer",100L,"free",100L), Map.of(), stock)
                .withRecovery(Map.of("field", List.of(new EquipmentTimeline.Recovery("hoe", 8, speed, 50))));
        return planner.allocate("bread", 6, 1000, Set.of("bakery"));
    }


 public static void main(String[]args){
 for(int people:List.of(1,2))for(int wear:List.of(10,18))for(int speed:List.of(500,1000,2000)){
 var x=new Farm().plan(1,wear,people,speed);
 System.out.println("workers="+people+" wear="+wear+" speed="+speed+" bread="+x.quantity()+" "+x.next().releases().stream().map(r->r.process()+"@"+r.releasedAt()).toList());}
 }
}