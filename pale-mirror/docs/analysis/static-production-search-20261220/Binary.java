package io.farfrontier.palemirror.frontier.v3.model.supply;
import java.util.*;
import static io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation.*;
public class Binary {
 public static void main(String[] args) {
 var fast=new SupplyPlanner.Process("fast","a",1,Map.of("y",2,"z",1),0,Map.of(),0,1,1,4);
 var slow=new SupplyPlanner.Process("slow","a",1,Map.of(),0,Map.of(),0,2,2,4,0,Map.of(),4);
 var finish=new SupplyPlanner.Process("finish","food",1,Map.of("a",1,"y",1),0,Map.of(),0,1,1,4);
 var basis=new Basis(List.of(fast,slow,finish),Map.of("a",0L,"food",0L,"y",4L,"z",0L),Map.of(),Map.of(),Map.of(),Map.of("a",1L,"food",1L,"y",1L,"z",1L),Map.of());
 var arrivals=Map.of("z",List.of(new SupplyPlanner.Arrival(4,6)));
 for(int n=1;n<=4;n++){
 var state=new BatchProductionSchedule(basis,arrivals,Map.of(),new BatchProductionPlanning.Budget(12000),0);
 boolean ok=state.produce(finish,n,10,Set.of("food"));
 System.out.println(n+" "+ok+" "+state.used);
 if(n==4 && ok){if(!state.root(new Goal("food",4,10,Set.of("finish"),false),4)) throw new AssertionError();var outcome=state.result(new Goal("food",4,10,Set.of("finish"),false),Map.of("food",4L),true,"control",false,12000-state.budget.remaining); System.out.println("direct "+outcome.status()+" "+outcome.planned()+" witness="+outcome.materialWitness().isPresent());}
 }
 for(var processes:List.of(List.of(fast,slow,finish),List.of(slow,finish))){
 var allocation=new ProductionChainAllocation(processes,basis.stock(),Map.of(),Map.of(),Map.of(),basis.prices(),Map.of()).withArrivals(arrivals).costing(new Costing(1,Map.of()));
 var services=Map.of("food",4L);
 var alt=new ProductionPortfolioChoice.Alternative(allocation.requiredPortfolio(List.of(new Request("food",4,10,Set.of("finish"),0)),List.of()),Map.of(),services,0,services,List.of());
 var result=ProductionPortfolioChoice.optimize(alt,Map.of("food",100L,"y",1L,"z",1L,"a",1L));
 System.out.println("Portfolio producers="+(processes.size()-1)+" "+result.alternatives().getFirst().allocation().quantities()+" "+result.assessment());
 }
 var q=new BatchProductionPlanning.Query(basis,List.of(),List.of(new Goal("food",4,10,Set.of("finish"),false)),List.of(0),arrivals,Map.of(),false);
 var r=BatchProductionPlanning.calculate(q,12000);
 System.out.println(r.quantities()+" "+r.outcome().status()+" "+r.outcome().workUnits());
 }
}
