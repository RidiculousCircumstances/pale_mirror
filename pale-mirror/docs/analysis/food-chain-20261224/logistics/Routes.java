import io.farfrontier.palemirror.frontier.v3.persistence.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import java.nio.file.*;
import java.util.*;
class Routes {
 static String pt(SurfaceAnchor a){return a.x()+","+a.y()+","+a.z();}
 public static void main(String[]args)throws Exception{
 for(String file:args) try(var lines=Files.lines(Path.of(file))){
 for(var line:(Iterable<String>)lines::iterator){
 var p=line.split("\t");var data=HexFormat.of().parseHex(p[4]);String label=file+" "+p[3]+" ";
 boolean snap=p[1].equals("snapshot");
 if(p[0].equals("logistics")){
 var owner=snap?LogisticsOwnerCodec.snapshot(data):LogisticsOwnerCodec.event(data).next();
 for(var job:owner.jobs().values())System.out.println(label+"JOB "+job.id().value()+" "+job.phase()+" "+pt(job.cargo().source())+" "+pt(job.cargo().destination())+" "+job.request().value()+" "+job.economicUse().map(x->x.step().value()).orElse("-"));
 continue;}
 if(snap)continue;
 var c=ActorBodyOwnerCodec.event(data).change();
 if(c instanceof ActorBodyOwnerEvent.TravelStarted t)print(label+"START",t.travel());
 else if(c instanceof ActorBodyOwnerEvent.TravelCheckpointed t)print(label+"CHECK"+t.atTick(),t.expected());
 }
 }
 }
 static void print(String label,ActorBodyTravel t){
 var e=t.grant().execution();
 if(!(t.journey() instanceof TimedKnownRoute j)||j.order().goalOrdinal()!=LogisticsJob.Phase.TO_DESTINATION.tag())return;
 System.out.println(label+" "+e.activityOwnerId().value()+" "+j.departedAtTick()+" "+j.arrivalTick()+" "+j.ticksPerEdge()+" "+j.route().stream().map(Routes::pt).collect(java.util.stream.Collectors.joining(";")));
 }
}
