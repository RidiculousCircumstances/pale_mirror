package io.farfrontier.palemirror.frontier.v3.model.supply;
import java.util.*;
public class FuelProbe {
 public static void main(String[] args){
  for (int heat:List.of(298,301,599))
   for(boolean scoped:List.of(true,false))
    for(int local:List.of(0,1,2)){
     var oven=new SupplyPlanner.Process("oven","bread",1,Map.of("grain",3),heat,Map.of("board",300L,"log",300L),0,heat,heat,1,0,Map.of());
     var stock=Map.of("grain",3L,"bread",0L,"board",local==1?0L:1L,"log",local==2?0L:1L);
     if (!scoped&&local!=0)continue;
     var port=new ProductionChainAllocation.ProcessStock("oven",Map.of(),local==0?Map.of():Map.of(local==1?"board":"log",1L),0,3000);
     var allocation=new ProductionChainAllocation(List.of(oven),stock,Map.of(),Map.of(),Map.of(),Map.of("bread",6L,"grain",1L,"board",1L,"log",4L),scoped?Map.of("oven",port):Map.of());
     var r=allocation.allocate("bread",1,3000,Set.of("oven"));
     System.out.printf("heat=%d scoped=%b local=%d baked=%d%n",heat,scoped,local,r.quantity());
    }
 }
}
