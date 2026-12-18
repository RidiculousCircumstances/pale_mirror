import java.nio.file.*;import java.util.*;import java.io.*;import com.google.gson.Gson;
import io.farfrontier.palemirror.frontier.v3.persistence.*;import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
public class History {
 public static void main(String[]a)throws Exception{
 var json=new Gson();try(var in=Files.lines(Path.of(a[0]));var out=Files.newBufferedWriter(Path.of(a[1]))){
  for(var it=in.iterator();it.hasNext();){var p=it.next().split("\t");var r=ExactEquipmentOwnerCodec.event(HexFormat.of().parseHex(p[3]));if(!(r instanceof ExactEquipmentOwnerRecord.Changed e))continue;
   var c=e.change();var v=new LinkedHashMap<String,Object>();v.put("pid",p[0]);v.put("seq",Long.parseLong(p[1]));v.put("dbTime",p[2]);v.put("type",c.getClass().getName());
   if(c instanceof ExactEquipmentChange.WorkUsed w){var i=w.use().before();v.put("item",i.id().value());v.put("kind",i.itemKind());v.put("home",i.economicOwnerId().value());v.put("beforeRemaining",i.condition().remaining());v.put("wear",w.use().wear());v.put("actor",w.effect().activity().execution().actorId().value());}
   else if(c instanceof EquipmentMaintenance.Prepared m){v.put("item",m.before().id().value());v.put("home",m.before().economicOwnerId().value());v.put("kind",m.before().itemKind());v.put("beforeRemaining",m.before().condition().remaining());v.put("afterRemaining",m.after().condition().remaining());v.put("station",m.station().id().value());v.put("operation",m.completed().id().toString());}
   else if(c instanceof EquipmentMaintenance.Applied m){v.put("item",m.request().before().id().value());v.put("home",m.request().before().economicOwnerId().value());v.put("kind",m.request().before().itemKind());v.put("beforeRemaining",m.request().before().condition().remaining());v.put("afterRemaining",m.request().after().condition().remaining());v.put("station",m.request().station().id().value());v.put("operation",m.completed().id().toString());}
   else if(c instanceof EquipmentMaintenance.Cancelled m){v.put("item",m.request().before().id().value());v.put("home",m.request().before().economicOwnerId().value());v.put("kind",m.request().before().itemKind());}
   out.write(json.toJson(v));out.newLine();
  }
 }
 }
}
