package io.farfrontier.palemirror.frontier.v3.model.supply;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ProductionChoiceJson;
import java.nio.file.*;
import java.util.*;
public class Repeat {
 public static void main(String[] args)throws Exception {
  var q=(ProductionPortfolioChoice.Query)ProductionChoiceJson.read(Path.of(args[0])).query();
  ProductionPlanningContinuation.ProgressToken token=null;
  for(int i=0;i<5;i++){
   var distinct=new HashSet<Object>(); int[] completed={0};
   var c=new ProductionPlanningContinuation().evidence(e->{
    if(e.complete()&&e.result() instanceof BatchProductionPlanning.JointResult r){
     distinct.add(e.query()); completed[0]++;
    }
   });
   c.carry(token);
   Optional<ProductionPortfolioChoice.Result> result=Optional.empty();
   int yields=0;
   while(result.isEmpty()){ result=c.advance(()->ProductionPortfolioChoice.optimize(q.alternatives().getFirst(),q.values()));yields++;}
   token=c.progressToken().orElse(null);
   var x=result.get().alternatives().getFirst();var d=c.summary().demand().orElseThrow();
   System.out.println(i+","+completed[0]+","+distinct.size()+","+c.summary().work()+","+yields+","+d.resumed()+","+d.variant()+","+d.nextProbe()+","+d.stop()+","+x.earlyService()+","+x.essentialService()+","+x.capabilityService());
  }
 }
}
