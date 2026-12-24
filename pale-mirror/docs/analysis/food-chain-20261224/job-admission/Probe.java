import java.nio.file.Path;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ProductionChoiceJson;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
class Probe {
 public static void main(String[] args) throws Exception {
  for(String arg:args) {
   var input=ProductionChoiceJson.read(Path.of(arg));
   for(int steps:new int[]{1,4096}) {
    var replay=ProductionPlanningEvidence.replay(input.query(),input.workLimit(),steps);
    var result=(ProductionPortfolioChoice.Result)replay.result();
    System.out.print(arg+" "+steps+" "+replay.complete()+" ");
    if(result==null){System.out.println("none");continue;}
    var e=result.alternatives().getFirst();
    System.out.print(result.assessment()+" "+e.earlyService()+" "+e.essentialService()+" "+e.capabilityService()+" ");
    if(!e.feasible()){System.out.println(e.feasibility());continue;}
    for(var x:e.allocation().next().plannedProcesses())if(x.product().contains("hoe")||x.process().contains("extraction")||x.product().contains("bread"))
        System.out.print(x.process().split("@")[0].replaceAll(".*:","")+"="+x.batches()+" ");
    if(e.allocation().next().materialWitness().isPresent())for(var ev:e.allocation().next().materialWitness().orElseThrow().events())if(ev.process().contains("stone_hoe")||ev.process().contains("stone_extraction"))System.out.print(ev.process().split("@")[0].replaceAll(".*:","")+"@"+ev.releasedAt()+" ");
    System.out.println();
   }
  }
 }
}
