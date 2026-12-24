import java.nio.file.Path;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ProductionChoiceJson;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
class Probe {
 public static void main(String[] args) throws Exception {
  for(String arg:args) {
   var input=ProductionChoiceJson.read(Path.of(arg));
   for(int steps:new int[]{4096}) {
    var replay=ProductionPlanningEvidence.replay(input.query(),input.workLimit(),steps);
    var result=(ProductionPortfolioChoice.Result)replay.result();
    if(result==null){System.out.println(arg+" no result "+steps);continue;}
    var e=result.alternatives().getFirst();
    var w=e.witness().orElseThrow();
    var ovens=new java.util.TreeMap<String,Long>();
    for(var v:w.next().materialWitness().orElseThrow().events())if(v.product().equals("minecraft:bread"))ovens.merge(v.scope().orElse("?").replace("station:structure-3-workshop-bakery","M"),v.output(),Long::sum);
    System.out.print(ovens+" ");
    System.out.println(Path.of(arg).getFileName()+" "+steps+" "+replay.complete()+" "+result.assessment()+" "+e.earlyCoverage()+" "+e.essentialCoverage()+" "+e.capabilityService()+" "+e.continuityService()+" "+w.serviceAssignments().entrySet().stream().filter(x->x.getKey().startsWith("equipment:field")).flatMap(x->x.getValue().entrySet().stream()).filter(x->x.getValue()>0).map(x->x.getKey().substring(x.getKey().lastIndexOf(":")+1)+"="+x.getValue()).sorted().toList()+" bread="+w.quantities().get("minecraft:bread")+" tools="+w.quantities().entrySet().stream().filter(x->x.getValue()>0 && x.getKey().contains("hoe")).map(x->x.getKey().substring(x.getKey().lastIndexOf(":")+1)+"="+x.getValue()).sorted().toList());
   }
  }
 }
}
