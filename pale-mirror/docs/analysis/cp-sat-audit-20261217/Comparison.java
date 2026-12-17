import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import java.util.*;
public class Comparison {
    static void compare(long woodHeat, long coalHeat, long coalPrice, boolean reverse) {
        var bake = new SupplyPlanner.Process("bake", "bread", 1, Map.of(), 10, Map.of("wood", woodHeat, "coal", coalHeat), 0, 1, 1, 1);
        var tool = new SupplyPlanner.Process("tool", "tool", 1, Map.of("wood", 1), 0, Map.of(), 0, 1, 1, 1);
        var stock = Map.of("bread", 0L, "tool", 0L, "wood", 1L, "coal", 1L);
        var plan = new ProductionChainAllocation(List.of(bake, tool), stock, Map.of(), Map.of(), Map.of(),
                Map.of("bread", 1L, "tool", 1L, "wood", 1L, "coal", coalPrice));
        long bread=0, tools=0;
        for (boolean food : List.of(!reverse, reverse)) {
            var result = plan.allocate(food?"bread":"tool",1,10,Set.of(food?"bake":"tool"));
            if (food) bread=result.quantity(); else tools=result.quantity();
            plan=result.next();
        }
        System.out.printf("fuel,%d,%d,%d,%s,%d,%d%n",woodHeat,coalHeat,coalPrice,reverse?"tool":"bread",bread,tools);
        if (plan.allocate("wood",1,10,Set.of()).quantity()!=0) throw new AssertionError("wood reused");
    }
    static void workers(String baker, String farmer) {
        var field = new SupplyPlanner.Process("harvest", "grain", 1, Map.of(), 0, Map.of(), 0, 1, 1, 2, 10,
                Map.of(baker, 10L, farmer, 10L));
        var oven = new SupplyPlanner.Process("bake", "bread", 1, Map.of("grain", 1), 0, Map.of(), 0, 1, 1, 2, 10,
                Map.of(baker, 10L));
        var plan = new ProductionChainAllocation(List.of(field, oven), Map.of("grain", 0L, "bread", 0L),
                Map.of(), field.labourCapacity(), Map.of(), Map.of("grain", 1L, "bread", 1L));
        var food = plan.allocate("bread", 2, 100, Set.of("bake"));
        System.out.printf("labour,,,,%s,%d,%n",baker,food.quantity());
    }
    public static void main(String[] args) {
        workers("a-baker","b-farmer");
        workers("b-baker","a-farmer");
        for(boolean reverse:List.of(false,true)){
            compare(10,10,2,reverse);
            compare(10,10,20,reverse);
            compare(4,6,1,reverse);
        }
    }
}
