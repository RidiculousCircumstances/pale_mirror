import java.nio.file.*;import java.util.*;import java.lang.reflect.*;import com.google.gson.*;
import io.farfrontier.palemirror.frontier.v3.persistence.*;import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
public class Decode {
 static Object plain(Object o)throws Exception{
  if(o==null||o instanceof String||o instanceof Number||o instanceof Boolean)return o;
  if(o instanceof Enum<?> e)return e.name();
  if(o instanceof Optional<?> v)return plain(v.orElse(null));
  if(o instanceof OptionalLong v)return v.isPresent()?v.getAsLong():null;
  if(o instanceof OptionalInt v)return v.isPresent()?v.getAsInt():null;
  if(o instanceof Map<?,?> m){var r=new TreeMap<String,Object>();for(var e:m.entrySet())r.put(e.getKey().toString(),plain(e.getValue()));return r;}
  if(o instanceof Iterable<?> a){var r=new ArrayList<Object>();for(var v:a)r.add(plain(v));return r;}
  if(o.getClass().isRecord()){var r=new LinkedHashMap<String,Object>();r.put("_type",o.getClass().getSimpleName());for(var f:o.getClass().getRecordComponents()){var m=f.getAccessor();m.setAccessible(true);r.put(f.getName(),plain(m.invoke(o)));}return r;}
  if(o.getClass().getName().startsWith("io.farfrontier")){var r=new LinkedHashMap<String,Object>();r.put("_type",o.getClass().getSimpleName());for(var f:o.getClass().getDeclaredFields()){if(Modifier.isStatic(f.getModifiers()))continue;f.setAccessible(true);r.put(f.getName(),plain(f.get(o)));}return r;}
  return o.toString();
 }
 static Object decode(String type,boolean snapshot,byte[]b)throws Exception{
  var codec=Class.forName("io.farfrontier.palemirror.frontier.v3.persistence."+type);return codec.getMethod(snapshot?"snapshot":"event",byte[].class).invoke(null,b);
 }
 public static void main(String[]a)throws Exception{
  String prefix=a[0],codec=a[1]; var states=new HashMap<String,Object>();var seqs=new HashMap<String,Long>();var gson=new GsonBuilder().serializeNulls().create();
  try(var out=Files.newBufferedWriter(Path.of(prefix+"-decoded.jsonl"))){
   for(String mode:List.of("snapshots","events")){
    var path=Path.of(prefix+"-"+mode+".tsv");if(!Files.exists(path))continue;
    for(var l:Files.readAllLines(path)){if(l.isBlank())continue;var p=l.split("\t");long seq=Long.parseLong(p[1]);var x=decode(codec,mode.equals("snapshots"),HexFormat.of().parseHex(p[3]));
     out.write(gson.toJson(Map.of("pid",p[0],"seq",seq,"time",p[2],"mode",mode,"value",plain(x))));out.newLine();
     if(mode.equals("snapshots")){states.put(p[0],x);seqs.put(p[0],seq);}
     else {
      if(!states.containsKey(p[0]) && x instanceof ExactEquipmentOwnerRecord.Initialized){states.put(p[0],ExactEquipmentOwnerRecord.State.empty());seqs.put(p[0],0L);}
      if(seq<=seqs.getOrDefault(p[0],Long.MAX_VALUE))continue;
      var s=states.get(p[0]);if(x instanceof CultivationOwnerState.Change e)s=e.apply((CultivationOwnerState)s);
      else if(x instanceof SettlementEconomyEvent e)s=e.apply((SettlementEconomyState)s);
      else if(x instanceof ProductionStationOwnerState.Changed e)s=e.apply((ProductionStationOwnerState)s);
      else if(x instanceof LogisticsOwnerState.Changed e)s=e.apply((LogisticsOwnerState)s);
      else if(x instanceof ResourceStockChange e)s=((ResourceStockState)s).apply(e);
      else if(x instanceof SettlementActivityState.Changed e)s=e.apply((SettlementActivityState)s);
      else if(x instanceof ExactEquipmentOwnerRecord e)s=((ExactEquipmentOwnerRecord.State)s).apply(e);
      else if(x instanceof ResidentAuthorityEvent e)s=e.apply((ResidentAuthorityState)s);
      else continue;
      states.put(p[0],s);seqs.put(p[0],seq);
     }
    }
   }
  }
  try(var out=Files.newBufferedWriter(Path.of(prefix+"-final.jsonl"))){for(var p:new TreeMap<>(states).entrySet()){out.write(gson.toJson(Map.of("pid",p.getKey(),"seq",seqs.get(p.getKey()),"value",plain(p.getValue()))));out.newLine();}}
 }
}
