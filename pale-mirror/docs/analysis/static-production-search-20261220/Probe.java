package io.farfrontier.palemirror.frontier.v3.model.supply;
import java.util.*;
import static io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation.*;
public class Probe {
 public static void main(String[] args) {
 for(int count:List.of(1,4,10))for(int target:List.of(4,40,446)){
 var ps=new ArrayList<SupplyPlanner.Process>();
 var ids=new TreeSet<String>();
 for(int i=0;i<count;i++){
 String id="p"+i;ids.add(id);
 ps.add(new SupplyPlanner.Process(id,"food",1,Map.of("grain",1),0,Map.of(),0,1,1,4));
 }
 for(int k:List.of(0,10,30,50,70,100,150,200,250)) {extra=k;test(ps,ids,target,10000); }
 }
 extra=0; var fast=new SupplyPlanner.Process("fast","food",1,Map.of("grain",2),0,Map.of(),0,1,1,4);
 var slow=new SupplyPlanner.Process("slow","food",1,Map.of("grain",1),0,Map.of(),0,2,2,4);
 for(var ids:List.of(Set.of("slow"),Set.of("slow","fast")))test(List.of(fast,slow),ids,4,4);
 }
 static int extra; static void test(List<SupplyPlanner.Process> ps, Set<String> ids,int target,long grain){
 var stock=Map.of("grain",grain,"food",0L);var prices=Map.of("grain",1L,"food",1L);
 stock=new TreeMap<>(stock);prices=new TreeMap<>(prices);for(int i=0;i<extra;i++){stock.put("a"+i,1L);prices.put("a"+i,1L);} System.out.print(extra+" "); var basis=new Basis(ps,stock,Map.of(),Map.of(),Map.of(),prices,Map.of());
 var q=new BatchProductionPlanning.Query(basis,List.of(),List.of(new Goal("food",target,100,ids,false)),List.of(0),Map.of(),Map.of(),false);
 var r=BatchProductionPlanning.calculate(q,12000);
 var plan=new ProductionChainAllocation(ps,stock,Map.of(),Map.of(),Map.of(),prices,Map.of()).costing(new Costing(1,Map.of()));
 var services=Map.of("food",(long)target);
 var a=new ProductionPortfolioChoice.Alternative(plan.requiredPortfolio(List.of(new Request("food",target,100,ids,0)),List.of()),Map.of(),services,0,services,List.of());
 var result=ProductionPortfolioChoice.optimize(a,Map.of("food",100L,"grain",1L));
 var e=result.alternatives().getFirst();
 System.out.println((grain==4?new TreeSet<>(ids):ids.size())+" "+target+" "+r.quantities()+" "+r.outcome().status()+" "+r.outcome().workUnits()+" "+e.allocation().quantities()+" "+result.assessment());
 }
}
