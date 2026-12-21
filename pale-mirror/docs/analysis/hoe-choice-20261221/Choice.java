package io.farfrontier.palemirror.frontier.v3.model.supply;
import java.util.*;import java.nio.file.*;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ProductionChoiceJson;
public class Choice{
 static Map<String,Long> keep(Map<String,Long> m){var s=new TreeMap<>(m);s.entrySet().removeIf(e->e.getValue()==0||(!e.getKey().contains("hoe")&&!e.getKey().contains("bread")));return s;}
 public static void main(String[] args)throws Exception{
 var q=(ProductionPortfolioChoice.Query)ProductionChoiceJson.read(Path.of(args[0])).query();
 var a=q.alternatives().getFirst();var obs=new ArrayList<ProductionPlanningContinuation.Evidence>();
 var cont=new ProductionPlanningContinuation().evidence(e->{if(e.complete()&&e.result() instanceof BatchProductionPlanning.JointResult)obs.add(e);});
 Optional<ProductionPortfolioChoice.Result> end=Optional.empty();
 while(end.isEmpty())end=cont.advance(()->ProductionPortfolioChoice.optimize(a,q.values()));
 var best=end.get().alternatives().getFirst();
 System.out.println("best "+keep(best.allocation().quantities())+" work="+cont.summary().work()+" early="+best.earlyService()+" cap="+best.capabilityService()+" queries="+obs.size());
 var outer=new BatchPortfolioPlanning(q);
 var tc=Class.forName(BatchPortfolioPlanning.class.getName()+"$Trial").getDeclaredConstructors()[0];tc.setAccessible(true);
 var pc=Class.forName(BatchPortfolioPlanning.class.getName()+"$PlanCalculation").getDeclaredConstructors()[0];pc.setAccessible(true);
 var step=pc.getDeclaringClass().getDeclaredMethod("advance");step.setAccessible(true);
 var field=pc.getDeclaringClass().getDeclaredField("candidate");field.setAccessible(true);
 for(var tool:a.production().requests)if(tool.item().endsWith("_hoe")){
 var goals=a.production().requests.stream().map(g->new ProductionChainAllocation.Request(g.item(),g.item().equals(tool.item())?1:g.item().equals("minecraft:bread")?best.allocation().quantities().getOrDefault(g.item(),0L):0,g.deadline(),g.allowed(),g.priority())).toList();
 var plan=pc.newInstance(outer,a,tc.newInstance(goals,List.of()));
 while(!(boolean)step.invoke(plan)){}
 var eval=(ProductionPortfolioChoice.Evaluation)field.get(plan);
 System.out.println("COMPARE "+tool.item()+" "+keep(eval.allocation().quantities())+" early="+eval.earlyService()+" essential="+eval.essentialService()+" baselineEssential="+best.essentialService()+" cap="+eval.capabilityService()+" feasible="+eval.feasible()+" vsBest="+ProductionPortfolioChoice.compare(eval,best));}
 int i=0;for(var e:obs){
 var r=(BatchProductionPlanning.JointResult)e.result();var t=(BatchProductionPlanning.Query)e.query();
 var asks=new TreeMap<String,Long>();for(var g:t.requests())asks.merge(g.item(),g.quantity(),Long::sum);
 System.out.println((++i)+" "+keep(asks)+" -> "+keep(r.quantities())+" "+r.outcome().status()+" "+r.outcome().workUnits());
 if(i==2){
 var search=new BatchProductionPlanning.Search(t,12000);
 while(!search.complete())search.advance();
 if(!search.result().quantities().equals(r.quantities()))throw new AssertionError();
 for(var v:search.review().roots())if(v.item().contains("hoe")||v.item().contains("bread"))System.out.println(v);
 for(var tool:t.requests())if(tool.item().endsWith("_hoe")){
 for(long qty:List.of(0L,r.quantities().getOrDefault("minecraft:bread",0L))){
 var goals=t.requests().stream().map(g->new ProductionChainAllocation.Goal(g.item(),g.item().equals(tool.item())?1:g.item().equals("minecraft:bread")?qty:0,g.deadline(),g.allowed(),g.fresh(),g.carry(),g.purpose())).toList();
 var test=new BatchProductionPlanning.Query(t.basis(),t.accepted(),goals,t.priorities(),t.arrivals(),t.reservations(),t.required(),t.minima());
 var alt=BatchProductionPlanning.calculate(test,12000);
 System.out.println("isolated "+tool.item()+" and "+qty+" bread: "+keep(alt.quantities())+" "+alt.outcome().status());}}
 }
 if(i==2)Files.writeString(Path.of(args[1]),ProductionChoiceJson.JSON.toJson(t));}
 }}
