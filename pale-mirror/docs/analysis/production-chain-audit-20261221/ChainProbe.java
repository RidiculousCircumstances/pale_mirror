package io.farfrontier.palemirror.frontier.v3.model.supply;
import io.farfrontier.palemirror.frontier.v3.model.ownership.DeliveryBatching;
import io.farfrontier.palemirror.frontier.v3.model.SettlementDailySchedule;
import java.util.*;

public class ChainProbe {
    static final SettlementDailySchedule day = new SettlementDailySchedule(24000,List.of(
            new SettlementDailySchedule.Segment(0,12000,SettlementDailySchedule.Window.WORK),
            new SettlementDailySchedule.Segment(12000,24000,SettlementDailySchedule.Window.FREE)));
    static void heat(int count,long deadline,boolean allowLogs) {
        var crew = Map.of("worker",3000L);
        var saw = new SupplyPlanner.Process("saw","board",4,Map.of("log",1),0,Map.of(),0,100,100,4,100,crew);
        var fuels = allowLogs ? Map.of("board",300L,"log",300L) : Map.of("board",300L);
        var oven = new SupplyPlanner.Process("oven","bread",1,Map.of("grain",3),298,fuels,0,298,298,4,298,crew);
        var stock = Map.of("grain",12L,"board",0L,"bread",0L,"log",1L);
        var prices = Map.of("grain",1L,"board",1L,"bread",6L,"log",4L);
        var local = new TreeMap<String,ProductionChainAllocation.ProcessStock>();
        for (var id : List.of("saw","oven")) local.put(id,new ProductionChainAllocation.ProcessStock(id,Map.of(),Map.of(),0,3000));
        var result = new ProductionChainAllocation(List.of(saw,oven),stock,Map.of(),crew,Map.of(),prices,local)
                .allocate("bread",count,deadline,Set.of("oven"));
        System.out.println("logs="+allowLogs+" requested="+count+" deadline="+deadline+" bread="+result.quantity()+
                " processes="+result.next().materialWitness().map(w->w.events().stream().map(e->e.process()+"@"+e.releasedAt()).toList()).orElse(List.of()));
    }
    static void bake(String location, long deadline) {
        var crew = Map.of("baker", 1000L);
        var bake = new SupplyPlanner.Process("oven", "bread", 1, Map.of("grain",3), 298,
                Map.of("board",300L), 0, 298, 298, 1, 298, crew);
        var prices = Map.of("grain",1L,"bread",6L,"board",1L);
        boolean local = location.equals("oven") || location.equals("night");
        var station = new ProductionChainAllocation.ProcessStock("oven", local ? Map.of("grain",3L) : Map.of(),
                Map.of("board",1L), 0, 1000);
        var plan = new ProductionChainAllocation(List.of(bake), Map.of("grain",location.equals("store") ? 3L : 0L,"bread",0L,"board",0L),
                Map.of(),crew,Map.of(),prices,Map.of("oven",station));
        plan = plan.withLabourCalendar(Optional.of(LabourCalendar.at(day,location.equals("night") ? 17043 : 0)));
        if (location.equals("dated")) plan = plan.withArrivals(Map.of("grain",List.of(new SupplyPlanner.Arrival(3,400))));
        var choice = plan.allocate("bread",1,deadline,Set.of("oven"));
        System.out.println(location+" deadline="+deadline+" bread="+choice.quantity()+" "+
                choice.next().materialWitness().map(w->w.events().toString()).orElse("-"));
    }
    public static void main(String[] args) {
        for (int first : List.of(2,3)) for (int due : List.of(0,500)) {
            boolean efficient = DeliveryBatching.worthwhile(first,6,3,400,450);
            boolean timely = DeliveryBatching.keepsUsefulDeadline(first,3,400,450,due);
            System.out.println("first="+first+" due="+due+" efficient="+efficient+" timely="+timely);
        }
        for (boolean logs : List.of(true,false)) for (int count : List.of(1,4)) for (long deadline : List.of(298L,1400L)) heat(count,deadline,logs);
        for (String source : List.of("oven","store","dated","night"))
            for (long deadline : List.of(298L,698L)) bake(source,deadline);
        var cells = Collections.nCopies(6, new RenewableWorkForecast.Source(1,0,100,0,1000,100,true,true));
        for (int horizon : List.of(550,800))
        for (int people=1; people<=3; people++) {
            var result = new RenewableWorkForecast.Memo(4).forecast(cells,people,day,0,horizon);
            System.out.println("workers="+people+" visited="+result.dispatched().size()+" by300="+
                    result.releases().stream().filter(x->x.afterTicks()<=300).mapToLong(x->x.recipes()).max().orElse(0)+
                    " by"+horizon+"="+result.releases().getLast().recipes());
        }
    }
}
