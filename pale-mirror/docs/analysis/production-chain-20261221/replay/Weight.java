package io.farfrontier.palemirror.frontier.v3.model.supply;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ProductionChoiceJson;
import java.nio.file.*;
import java.lang.management.*;
import java.util.*;
public class Weight {
 public static void main(String[] args)throws Exception{
  var q=(ProductionPortfolioChoice.Query)ProductionChoiceJson.read(Path.of(args[0])).query();
  for(int run=0; run<Integer.parseInt(args[1]);run++) {
   var bean=(com.sun.management.ThreadMXBean)ManagementFactory.getThreadMXBean();long bytes=bean.getCurrentThreadAllocatedBytes();long[] fa={0};var start=bean.getCurrentThreadCpuTime();long[] first={0};int[] count={0};
   var c=new ProductionPlanningContinuation().evidence(e->{
    if(e.complete()&&e.result() instanceof BatchProductionPlanning.JointResult x){
     if(first[0]==0&&x.quantities().values().stream().anyMatch(n->n>0)){first[0]=bean.getCurrentThreadCpuTime()-start;fa[0]=bean.getCurrentThreadAllocatedBytes()-bytes;}
     if(++count[0]<=32 && args.length>2) System.out.println(count[0]+" "+((BatchProductionPlanning.Query)e.query()).requests()+" "+x.quantities()+" "+x.outcome().status()+" "+x.outcome().workUnits());
    }});
   Optional<ProductionPortfolioChoice.Result> result=Optional.empty();
   while(result.isEmpty())result=c.advance(()->ProductionPortfolioChoice.optimize(q.alternatives().getFirst(),q.values()));
   var x=result.get().alternatives().getFirst(); var m=new TreeMap<>(x.allocation().quantities());m.values().removeIf(v->v==0);
   System.out.println("CPU ms="+(bean.getCurrentThreadCpuTime()-start)/1e6+" firstCompletedPositivePhaseMs="+first[0]/1e6+ " bytes="+(bean.getCurrentThreadAllocatedBytes()-bytes)+" firstBytes="+fa[0]+" work="+c.summary().work()+" queries="+count[0]+" early="+x.earlyService()+" essential="+x.essentialService()+" cap="+x.capabilityService()+" "+m);
   if(run==0)System.out.println(x.allocation().next().releases());
   if(count[0]>32||x.earlyService()<3||x.essentialService()<19||x.capabilityService()<32||m.getOrDefault("minecraft:stone_hoe",0L)==0)throw new AssertionError();
  }
 }
}
