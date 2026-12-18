import java.nio.file.*;import java.util.*;import java.io.*;import java.util.zip.GZIPInputStream;import com.google.gson.Gson;
import io.farfrontier.palemirror.frontier.v3.persistence.*;import io.farfrontier.palemirror.frontier.v3.model.*;import io.farfrontier.palemirror.frontier.v3.model.ownership.*;import io.farfrontier.palemirror.frontier.v3.model.tooling.*;
public class Probe {
 static Map<String,ExactEquipmentOwnerRecord.State> read(Path root)throws Exception{
  var states=new HashMap<String,ExactEquipmentOwnerRecord.State>();var seqs=new HashMap<String,Long>();
  for(String mode:List.of("snapshots","events"))try(var r=new BufferedReader(new InputStreamReader(new GZIPInputStream(Files.newInputStream(root.resolve("exact-equipment-"+mode+".tsv.gz")))))){
   for(String l;(l=r.readLine())!=null;){var p=l.split("\t");long seq=Long.parseLong(p[1]);var b=HexFormat.of().parseHex(p[3]);
    if(mode.equals("snapshots")){states.put(p[0],ExactEquipmentOwnerCodec.snapshot(b));seqs.put(p[0],seq);}
    else if(seq>seqs.getOrDefault(p[0],0L)){var s=states.getOrDefault(p[0],ExactEquipmentOwnerRecord.State.empty()).apply(ExactEquipmentOwnerCodec.event(b));states.put(p[0],s);seqs.put(p[0],seq);}
   }
  }
  return states;
 }
 public static void main(String[]a)throws Exception{
  var states=read(Path.of(a[0])).values().stream().flatMap(s->s.equipment().stream()).toList();
  var target=states.stream().filter(s->s.owner().subject().value().equals("lot:station-station-structure-5-forge-39")).findFirst().orElseThrow();
  var item=target.item();var claim=target.coldUse().last().orElseThrow().request().source();var endpoint=(ShipmentEndpoint.ProductionPort)claim.endpoint();var spec=endpoint.spec();
  var container=new ContainerRecord(spec.containerId(),item.economicOwnerId(),12,ContainerPurpose.PRODUCTION_STATION,Optional.of(spec));
  var ordinary=new ShipmentEndpoint.ProductionPort(item.economicOwnerId(),spec,ActorContainerItemOrder.StationPort.OUTPUT,endpoint.exteriorApproach());
  var r=new LinkedHashMap<String,Object>();r.put("item",item.id().value());r.put("remaining",item.condition().remaining());r.put("slot",((InventoryCustody.ContainerSlot)item.custody()).slot());
  r.put("ordinaryOutputWithdrawal",EquipmentSourceAccess.permits(container,item,ordinary,11,true));r.put("explicitMaintenanceWithdrawal",EquipmentSourceAccess.permits(container,item,endpoint,11,true));
  var other=states.stream().filter(s->s.owner().subject().value().equals("lot:station-station-structure-5-forge-613")).findFirst().orElseThrow();
  r.put("repairSlotAvailableFor613",OwnedProductionDemand.maintenanceStationAvailable(states,spec,other.item()));r.put("repairSlotAvailableFor39",OwnedProductionDemand.maintenanceStationAvailable(states,spec,item));
  var def=new ToolDefinition("minecraft:wooden_hoe",Map.of(ToolAbilities.TILL,0,ToolAbilities.HARVEST,0),59,500,1);var catalog=new ToolCatalog(Map.of(def.itemKind(),def));
  var need=new EquipmentDemand("captured-wheat46-fragment",List.of(new ToolRequirement(ToolAbilities.HARVEST,0,1)),1,46,200);
  var u=new EquipmentStockProjection.Unit(item.id(),item.itemKind(),item.condition());
  r.put("deficitsCounting39",EquipmentStockProjection.deficits(catalog,List.of(u),List.of(need)).size());r.put("deficitsWithout39",Decode.plain(EquipmentStockProjection.deficits(catalog,List.of(),List.of(need))));
  // Admission at reserve and at reserve+one wear: use actual current exhausted item.
  var exhausted=other.item();var stone=GrayboxToolCatalog.initial();r.put("exhausted613Admission",Decode.plain(EquipmentRequirements.allOf(Set.of(new ToolRequirement(ToolAbilities.HARVEST,0,1))).admission(stone,exhausted)));
  var toolStates=states.stream().filter(s->s.lastItem().itemKind().endsWith("_hoe")||s.lastItem().itemKind().endsWith("_axe")||s.lastItem().itemKind().endsWith("_pickaxe")).toList();
  r.put("registeredToolOwners",toolStates.size());r.put("retiredToolOwners",toolStates.stream().filter(ExactEquipmentState::retired).count());r.put("nativePendingToolOwners",toolStates.stream().filter(ExactEquipmentState::nativePending).count());
  System.out.println(new Gson().toJson(r));
  if(EquipmentSourceAccess.permits(container,item,ordinary,11,true)||!EquipmentSourceAccess.permits(container,item,endpoint,11,true)||OwnedProductionDemand.maintenanceStationAvailable(states,spec,other.item()))throw new AssertionError("Captured boundary changed");
 }
}
