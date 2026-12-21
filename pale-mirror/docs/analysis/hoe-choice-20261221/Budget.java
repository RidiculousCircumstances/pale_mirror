package io.farfrontier.palemirror.frontier.v3.model.supply;
import java.util.*;import java.nio.file.*;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ProductionChoiceJson;
public class Budget {
 static ProductionPortfolioChoice.Evaluation test(ProductionPortfolioChoice.Query q,boolean change)throws Exception{
 var a=q.alternatives().getFirst();var search=new BatchPortfolioPlanning(q);
 search.advance();
 var f=BatchPortfolioPlanning.class.getDeclaredField("trials");f.setAccessible(true);
 var trials=new ArrayList<Object>((List<?>)f.get(search));
 var tc=trials.getFirst().getClass().getDeclaredConstructors()[0];tc.setAccessible(true);
 if(change){
 var goals=a.production().requests.stream().map(g->new ProductionChainAllocation.Request(g.item(),switch(g.item()){case "minecraft:iron_hoe"->1;case "minecraft:bread"->19;default->g.maximum();},g.deadline(),g.allowed(),g.priority())).toList();
 trials.set(trials.size()-1,tc.newInstance(goals,List.of()));f.set(search,trials);
 }
 while(!search.complete())search.advance();
 var eval=search.result().alternatives().getFirst();
 var m=new TreeMap<>(eval.allocation().quantities());m.values().removeIf(x->x==0);
 System.out.println("probes="+trials.size()+" feasible="+eval.feasible()+" early="+eval.earlyService()+" essential="+eval.essentialService()+" capability="+eval.capabilityService()+" selected="+m);
 return eval;
 }
 public static void main(String[] args)throws Exception{
 var q=(ProductionPortfolioChoice.Query)ProductionChoiceJson.read(Path.of(args[0])).query();
 var original=test(q,false);var alt=test(q,true);
 if(ProductionPortfolioChoice.compare(alt,original)<=0)throw new AssertionError();
 }
}
