import java.nio.file.*;
import java.util.*;
import jdk.jfr.consumer.*;
class QuoteFrames {
 public static void main(String[] args) throws Exception {
  try(var r=new RecordingFile(Path.of(args[0]))){
   while(r.hasMoreEvents()){
    var e=r.readEvent();
    if(!e.getEventType().getName().equals("jdk.ExecutionSample")||!e.getThread("sampledThread").getJavaName().contains("pm-forecast-dispatcher-"))continue;
    var frames=e.getStackTrace().getFrames();
    if(frames.stream().noneMatch(f->f.getMethod().getType().getName().endsWith("SupplyPlanner$QuoteKey")&&f.getMethod().getName().equals("equals")))continue;
    var out=new ArrayList<String>();
    for(var f:frames){
     var m=f.getMethod();
     var s=m.getType().getName();
     if(s.startsWith("java.util.HashMap")||s.endsWith("SupplyPlanner$Process")||s.endsWith("SupplyPlanner$QuoteKey")||s.endsWith("SupplyPlanner")||s.contains("OwnedProductionDemand")||s.endsWith("ProductionPlanningContinuation")||s.contains("ImmutableCollections$AbstractImmutableList"))out.add(s.substring(s.lastIndexOf(".")+1)+"."+m.getName()+":"+f.getLineNumber()+"@"+f.getBytecodeIndex());
    }
    System.out.println(String.join(" ",out));
   }
  }
 }
}
