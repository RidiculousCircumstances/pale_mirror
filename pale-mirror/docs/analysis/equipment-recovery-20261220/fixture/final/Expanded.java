package io.farfrontier.palemirror.frontier.v3.model.supply;
import java.util.*;
import static io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation.*;
public class Expanded {
 public static void main(String[] args){
 for(int coal:List.of(0,1))for(int extra:List.of(0,1)){
 var wear=new FiniteProductionCapacity(Map.of("hoe#existing",10L),java.util.stream.IntStream.rangeClosed(1,18).mapToObj(n->new FiniteProductionCapacity.Limit(n,n)).toList()).timed(new EquipmentTimeline.Use(List.of(new EquipmentTimeline.Item("hoe#existing","farm",1000,0)),false,OptionalLong.empty()));
 var ps=List.of(new SupplyPlanner.Process("field","grain",1,Map.of(),0,Map.of(),0,10,10,18,10,Map.of("farmer",1000L),1,List.of(),Optional.of(wear)),new SupplyPlanner.Process("bakery","bread",1,Map.of("grain",3),0,Map.of(),0,5,5,6),new SupplyPlanner.Process("forge","hoe",1,Map.of("iron",1),1,Map.of("coal",50L),0,20,20,1));
 var stock=Map.of("iron",1L,"coal",(long)coal,"grain",0L,"hoe",0L,"bread",0L);
 var prices=Map.of("iron",1L,"coal",1L,"grain",1L,"hoe",100L,"bread",100L);
 var plan=new ProductionChainAllocation(ps,stock,Map.of(),Map.of("farmer",1000L),Map.of(),prices,Map.of()).withRecovery(Map.of("field",List.of(new EquipmentTimeline.Recovery("hoe",8,1000,50)))).costing(new Costing(1,Map.of()));
 var roots=List.of(new Request("bread",6,1000,Set.of("bakery"),0),new Request("hoe",extra,1000,Set.of("forge"),1));
 var metric=new ProductionServiceDemand.Metric("availability",1,new ProductionPortfolioChoice.ServiceValue(100,Map.of()),Map.of("hoe",new ProductionServiceDemand.Contribution(1,0)),false,ProductionServiceDemand.Minimum.AVAILABILITY);
 var a=new ProductionPortfolioChoice.Alternative(plan.requiredPortfolio(roots,List.of()),Map.of(),Map.of("bread",6L),0,Map.of("bread",6L),List.of(new ProductionServiceDemand("equipment",Map.of("hoe",1L),List.of(metric))),0,0,Map.of("bread",new ProductionRequirement(1,100)),Map.of());
 var scope=new ProductionPlanningContinuation();Optional<ProductionPortfolioChoice.Result> r=Optional.empty();
 while(r.isEmpty())r=scope.advance(()->ProductionPortfolioChoice.optimize(a,prices));
 var e=r.get().alternatives().getFirst();
 System.out.println("coal="+coal+" extra="+extra+" "+new TreeMap<>(e.allocation().quantities())+" early="+e.earlyService()+" cap="+e.capabilityService()+" work="+scope.summary().work()+" slices="+scope.progress().visits());
System.out.println(e.allocation().next().plannedProcesses());}}}
