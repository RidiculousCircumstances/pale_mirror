import java.nio.file.*;
import java.util.*;
import java.time.Instant;
import jdk.jfr.consumer.*;

class ForecastSamples {
    record Point(Instant time, long id, int mask) {}
    public static void main(String[] args) throws Exception {
        Map<Long,List<Point>> byThread = new TreeMap<>();
        try (var file = new RecordingFile(Path.of(args[0]))) {
            while (file.hasMoreEvents()) {
                var e=file.readEvent();
                switch (e.getEventType().getName()) {
                case "pale_mirror.DelayPoint" -> {
                    if (!"ECONOMIC_FORECAST".equals(e.getString("type"))) continue;
                    String phase=e.getString("phase");
                    if (!Set.of("RUNNING","SLICE_END","FAILED").contains(phase)) continue;
                    byThread.computeIfAbsent(e.getThread().getJavaThreadId(),k->new ArrayList<>())
                        .add(new Point(e.getStartTime(),phase.equals("RUNNING")?e.getLong("id"):-1,-1));
                }
                case "jdk.ExecutionSample" -> {
                    var t=e.getThread("sampledThread");
                    if (!t.getJavaName().contains("pm-forecast-dispatcher-")) continue;
                    int mask=0;
                    for (var f:e.getStackTrace().getFrames()) {
                        var m=f.getMethod();
                        String name=m.getType().getName()+"."+m.getName();
                        if(name.endsWith("SupplyPlanner$QuoteKey.equals"))mask|=1;
                        if(name.endsWith("SupplyPlanner$Process.equals"))mask|=2;
                        if(name.endsWith("ProductionPlanningContinuation.prepared"))mask|=4;
                        if(name.endsWith("OwnedProductionDemand$1.project"))mask|=8;
                    }
                    byThread.computeIfAbsent(t.getJavaThreadId(),k->new ArrayList<>())
                        .add(new Point(e.getStartTime(),-2,mask));
                }
                }
            }
        }
        for(var points:byThread.values()){
            points.sort(Comparator.comparing(Point::time));
            long id=-1;
            for(var p:points){
                if(p.mask()>=0)System.out.println(id+" "+p.mask());
                else id=p.id();
            }
        }
    }
}
