package io.farfrontier.palemirror.frontier.v3.model.supply;
import java.util.*;
import static io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation.*;
public class Phases {
 public static void main(String[] args){
 for(int n:List.of(0,1))for(int goal:List.of(0,4,40,298,446)){
 var ps=new ArrayList<SupplyPlanner.Process>();
 for(int i=0;i<n;i++)ps.add(new SupplyPlanner.Process("field"+i,"grain",1,Map.of(),0,Map.of(),0,393,393,1101,100,Map.of("farmer",48000L)));
 ps.add(new SupplyPlanner.Process("bakery","food",1,Map.of("grain",3),1,Map.of("fuel",100L),0,2,2,500));
 ps.add(new SupplyPlanner.Process("workshop","tool",1,Map.of("iron",1),0,Map.of(),0,2,2,1));
 var stock=Map.of("food",0L,"grain",0L,"fuel",0L,"iron",1L,"tool",0L);
 var prices=Map.of("food",100L,"grain",1L,"fuel",1L,"iron",1L,"tool",100L);
 var basis=new Basis(ps,stock,Map.of(),Map.of("farmer",48000L),Map.of(),prices,Map.of());
 var roots=List.of(new Request("food",goal,96000,Set.of("bakery"),0),new Request("tool",1,96000,Set.of("workshop"),1));
 var q=new BatchProductionPlanning.Query(basis,List.of(),roots.stream().map(r->new Goal(r.item(),r.maximum(),r.deadline(),r.allowed(),false)).toList(),List.of(0,1),Map.of(),Map.of(),false);
 var r=BatchProductionPlanning.calculate(q,12000);
 var plan=new ProductionChainAllocation(ps,stock,Map.of(),Map.of("farmer",48000L),Map.of(),prices,Map.of()).costing(new Costing(1,Map.of()));
 var metric=new ProductionServiceDemand.Metric("availability",1,new ProductionPortfolioChoice.ServiceValue(100,Map.of()),Map.of("tool",new ProductionServiceDemand.Contribution(1,0)),false,ProductionServiceDemand.Minimum.AVAILABILITY);
 var tool=new ProductionServiceDemand("equipment",Map.of("tool",1L),List.of(metric));
 var a=new ProductionPortfolioChoice.Alternative(plan.requiredPortfolio(roots,List.of()),Map.of(),Map.of("food",(long)goal),0,Map.of("food",Math.min(298L,goal)),List.of(tool),0,0,goal==0?Map.of():Map.of("food",new ProductionRequirement(Math.min(148,goal),12000)),Map.of());
 if(n==0 || goal!=446)continue;
 var observations=new ArrayList<ProductionPlanningContinuation.Evidence>(); var sink=new ProductionPlanningContinuation().evidence(event->{
 observations.add(event);
 });
 Optional<ProductionPortfolioChoice.Result> end=Optional.empty();int slices=0;
 while(end.isEmpty()&&slices++<1000)end=sink.advance(()->ProductionPortfolioChoice.optimize(a,prices));
 for(var event:observations){ if(event.result() instanceof BatchProductionPlanning.JointResult j && event.query() instanceof BatchProductionPlanning.Query trial){
  var cursor=new BatchProductionPlanning.Search(trial,12000);var last=""; boolean toolVisited=false;
  while(!cursor.complete()){last=cursor.nextPhase();if(last.contains("ROOT:1/"))toolVisited=true;cursor.advance();}
  if(!cursor.result().quantities().equals(j.quantities()))throw new AssertionError();System.out.println(trial.requests().stream().map(g->g.item()+"="+g.quantity()).toList()+" "+last+" toolReached="+toolVisited+" steps="+j.outcome().workUnits()+" "+new TreeMap<>(j.quantities()));
 }
 }
 System.out.println("slices="+slices);
 var result=end.orElseThrow();var e=result.alternatives().getFirst();
 System.out.println(n+" "+goal+" "+new TreeMap<>(r.quantities())+" "+r.outcome().status()+" "+r.outcome().workUnits()+" "+new TreeMap<>(e.allocation().quantities())+" "+result.assessment()+" cap="+e.capabilityService());
 }}}
