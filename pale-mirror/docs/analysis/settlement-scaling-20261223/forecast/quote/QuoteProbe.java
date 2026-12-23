import io.farfrontier.palemirror.internal.frontier.v3.trace.ProductionChoiceJson;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.*;
import com.google.gson.*;
import java.util.*;
import java.nio.file.*;

class QuoteProbe {
    record Branch(Map<String,Long> targets, Set<String> only) {}
    record Context(Map<String,Stock> facts,List<SupplyPlanner.Process> capacities,long horizon,Set<String> stations) {
        static int comparisons, deep;
        public int hashCode(){ return Objects.hash(facts,horizon,capacities.size(),stations.size()); }
        public boolean equals(Object v) {
            comparisons++;
            if (!(v instanceof Context o) || horizon!=o.horizon || !facts.equals(o.facts) || !stations.equals(o.stations))return false;
            if(capacities!=o.capacities)deep++;
            return capacities.equals(o.capacities);
        }
    }
    static int calls;
    record Flat(Context c,Branch b,boolean improved) {
        public int hashCode(){return improved ? Objects.hash(b,c.hashCode()) : Objects.hash(b.targets,b.only,c.horizon);}
        public boolean equals(Object obj){calls++;return obj instanceof Flat f && b.equals(f.b) && c.equals(f.c);}
    }
    static void run(List<Context> inputs,List<Branch> branches,int mode) throws Exception {
        var key=Class.forName(SupplyPlanner.class.getName()+"$QuoteKey").getDeclaredConstructors()[0];
        key.setAccessible(true);
        var oracle=new HashMap<Object,Integer>();
        var groups=new HashMap<Context,Map<Branch,Integer>>();
        var flat=new HashMap<Flat,Integer>();
        int count=0,hits=0;
        Context.comparisons=0;Context.deep=0;calls=0;
        for(var ctx:inputs){
            Map<Branch,Integer> group=null;
            if(mode==2)group=groups.computeIfAbsent(ctx,k->new HashMap<>());
            for(var b:branches){
                var f=new Flat(ctx,b,mode==1);
                var old=mode==2 ? group.get(b):flat.get(f);
                Object actual=key.newInstance(ctx.facts,ctx.capacities,b.targets,b.only,ctx.horizon,ctx.stations);
                var expected=oracle.putIfAbsent(actual,oracle.size()+1);
                if(!Objects.equals(expected,old))throw new AssertionError("disagreement with baseline QuoteKey");
                if(old==null){
                    if(mode==2)group.put(b,++count);else flat.put(f,++count);
                }else hits++;
            }
        }
        System.out.printf("mode=%d stored=%d hits=%d contextEquals=%d distinctListEquals=%d%n",mode,count,hits,Context.comparisons,Context.deep);
    }
    public static void main(String[] args)throws Exception {
        var a=JsonParser.parseString(Files.readString(Path.of(args[0]))).getAsJsonObject().getAsJsonObject("query").getAsJsonArray("alternatives").get(0).getAsJsonObject();
        var basis=a.getAsJsonObject("production").getAsJsonObject("basis");
        var trees=basis.get("processes");
        var branches=new ArrayList<Branch>();
        for(var x:a.getAsJsonArray("serviceDemands")){
            var s=x.getAsJsonObject();
            var only=new HashSet<String>();
            for(var o:s.getAsJsonArray("localOnlyOptions"))only.add(o.getAsString());
            s.getAsJsonObject("optionLimits").entrySet().forEach(e->branches.add(new Branch(Map.of(e.getKey(),e.getValue().getAsLong()),Set.copyOf(only))));
        }
        var original=List.of(ProductionChoiceJson.JSON.fromJson(trees,SupplyPlanner.Process[].class));
        var copy=List.of(ProductionChoiceJson.JSON.fromJson(trees,SupplyPlanner.Process[].class));
        if(original==copy||!original.equals(copy))throw new AssertionError();
        var stations=Set.copyOf(basis.getAsJsonObject("local").keySet());
        System.out.println("processes="+original.size()+" branches="+branches.size());
        for(int variants:new int[]{1,12,-2}) {
            var inputs=new ArrayList<Context>();
            for(int round=0;round<2;round++)for(int i=0;i<Math.abs(variants);i++){
                var facts=new TreeMap<String,Stock>();
                int extra=variants<0 ? 0:i;
                basis.getAsJsonObject("stock").entrySet().forEach(e->facts.put(e.getKey(),new Stock(e.getValue().getAsLong()+(e.getKey().equals("minecraft:bread")?extra:0),0,0,0,0,0,1,new SupplyPolicy(0,1,1,1,1,false))));
                var chosen=round==0?original:copy;
                if(variants<0 && i==1)chosen=List.copyOf(chosen.reversed());
                inputs.add(new Context(Map.copyOf(facts),chosen,48000L,stations));
            }
            System.out.println("variants="+variants);
            for(int m=0;m<3;m++)run(inputs,branches,m);
        }
    }
}
