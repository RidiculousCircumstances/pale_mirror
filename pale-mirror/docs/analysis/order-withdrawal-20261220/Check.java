package io.farfrontier.palemirror.internal.frontier.v3;
import java.util.*;
import java.nio.file.*;
import io.farfrontier.palemirror.frontier.v3.persistence.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
public class Check {
 public static void main(String[] args)throws Exception{
 var plans=new ArrayList<SettlementProductionPlan>();
 for(String s:Files.readAllLines(Path.of("../equipment-recovery-20261220/stock-events.tsv"))){
  var ev=(ResourceAllocationChanged)ResourceStockCodec.event(HexFormat.of().parseHex(s.split("\t")[3]));
  plans.add(ev.plan());
 }
 var a=plans.get(5);var b=plans.get(6);
 System.out.println(a.sequence()+" -> "+b.sequence()+" new steps="+b.steps().size()+" addsSupplyWork="+FrontierV3OwnedProductionAllocation.addsSupplyWork(b,Optional.of(a)));
 for(var r:b.sourceRequests()){
  var old=a.sourceRequests().stream().filter(x->x.witness().process().equals(r.witness().process())).findFirst().orElseThrow();
  var m=(MiningProductionWitness)r.witness();var p=(MiningProductionWitness)old.witness();
  System.out.println(m.item()+" "+old.quantity()+" -> "+r.quantity()+" sameWork="+r.sameWorkAs(old)+" prefixEqual="+m.prefix(r.quantity()).equals(p.prefix(old.quantity()))+" cutsEqual="+m.cuts().equals(p.cuts()));
 }
 }
}
