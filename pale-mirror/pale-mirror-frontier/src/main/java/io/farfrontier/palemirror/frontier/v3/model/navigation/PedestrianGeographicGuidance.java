package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCollisionView;
import io.farfrontier.palemirror.frontier.v3.model.navigation.travel.*;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Captured coarse geography proposes preparation order, never a physical edge,
 * missing-geometry dependency, closed component or permission to move. */
final class PedestrianGeographicGuidance {
    private static final int MAX_WORK = 32_768;
    private record Column(boolean dry, int firstAir, String basis) { }
    private final PedestrianRouteGeometry geometry;
    private final BoundedLongMemo<Column> columns = new BoundedLongMemo<>(8192);
    private final NavigationCollisionView collisions;
    private final PedestrianGeographicSurface forecast;
    private final SurfaceAnchor start;
    private final List<SurfaceAnchor> targets;
    private GeographicPassageDetour search;
    private SurfaceAnchor target;
    private int targetIndex;
    private long nearestDistance = Long.MAX_VALUE;
    private TravelCorridor corridor;
    private PedestrianGeographicSurface.CorridorCursor regional;
    private java.util.concurrent.CompletableFuture<?> regionalWait;
    private boolean localFinished, regionalRequested;
    private String regionalStage = "NOT_REQUESTED";
    private final Set<PedestrianRegion.Tile> tiles = new HashSet<>();
    private int segment, x, z, endX, endZ, fromX, fromZ, rasterStep, rasterSteps;
    private boolean rasterizing, finished;
    private int work, forecastColumns;

    static PedestrianGeographicGuidance create(PedestrianRouteGeometry geometry, SurfaceAnchor start, List<SurfaceAnchor> targets) {
        return create(geometry, start, targets, PedestrianGeographicSurface.NONE);
    }
    static PedestrianGeographicGuidance create(PedestrianRouteGeometry geometry, SurfaceAnchor start, List<SurfaceAnchor> targets, PedestrianGeographicSurface forecast) {
        if (geometry.collisions().isEmpty()) return null;
        return new PedestrianGeographicGuidance(geometry, start, targets, forecast);
    }
    private PedestrianGeographicGuidance(PedestrianRouteGeometry geometry, SurfaceAnchor start, List<SurfaceAnchor> targets, PedestrianGeographicSurface forecast) {
        this.forecast = forecast;
        this.geometry = geometry;
        this.collisions = geometry.collisions().orElseThrow();
        this.start = start;
        this.targets = targets;
        add(PedestrianRegion.Tile.at(start));
    }
    private static TravelCorridor.Point point(SurfaceAnchor at) { return new TravelCorridor.Point(at.x()+.5, at.y()+1, at.z()+.5); }
    private Column column(GeographicSurfacePassage.Column at) {
        long key = (long)at.x()<<32 | (at.z()&0xffffffffL);
        var prior = columns.get(key); if (prior != null) return prior;
        Column result = readColumn(at);
        columns.put(key,result); return result;
    }
    private Column readColumn(GeographicSurfacePassage.Column at) {
        if (!geometry.bounds().contains(new BlockPosition(at.x(),0,at.z()))) return new Column(false,0,"OUTSIDE");
        var support = geometry.supportAt(at.x(),at.z());
        // Native known water/hazards dominate generator advice. Missing column
        // facts can use the existing world's forecast without becoming observations.
        var advice = support == null ? forecast(at) : Optional.<PedestrianGeographicSurface.Column>empty();
        int firstAir = support == null ? advice.map(PedestrianGeographicSurface.Column::firstAir).orElse(0) : support.y()+1;
        boolean missing = support == null;
        for (int y=firstAir-1;y<=firstAir+1;y++) {
            var cell = collisions.cell(at.x(),y,at.z());
            if (cell.isPresent() && !cell.orElseThrow().dry()) return new Column(false,firstAir,"NATIVE_WET");
            missing |= cell.isEmpty();
        }
        if (missing && support != null) advice = forecast(at);
        boolean dry = !missing || advice.isPresent() && !advice.orElseThrow().wet();
        return new Column(dry,firstAir,!missing ? "CAPTURED_DRY" : advice.isEmpty() ? "UNKNOWN" : dry ? "FORECAST_DRY" : "FORECAST_WET");
    }
    private Optional<PedestrianGeographicSurface.Column> forecast(GeographicSurfacePassage.Column at) {
        if (forecast == PedestrianGeographicSurface.NONE) return Optional.empty();
        forecastColumns++;
        return forecast.sample(at.x(),at.z());
    }
    int forecastColumns() { return forecastColumns; }
    private void add(PedestrianRegion.Tile tile) {
        for (int dx=-1;dx<=1;dx++) for (int dz=-1;dz<=1;dz++) tiles.add(new PedestrianRegion.Tile(tile.x()+dx,tile.z()+dz));
    }
    int advance(int budget, BooleanSupplier mayContinue) {
        int before=work, limit=(int)Math.min(MAX_WORK,(long)work+budget);
        if (finished || budget<1) return 0;
        // Even endpoint selection belongs to the cooperative allowance for multi-contact jobs.
        while (targetIndex < targets.size() && work < limit && mayContinue.getAsBoolean()) {
            work++;
            var next = targets.get(targetIndex++);
            add(PedestrianRegion.Tile.at(next));
            long distance = Math.abs((long)start.x()-next.x()) + Math.abs((long)start.z()-next.z());
            if (distance < nearestDistance) { nearestDistance = distance; target = next; }
        }
        if (targetIndex == targets.size() && search == null) {
            if (target == null || nearestDistance > 1024) { tiles.clear(); finished = true; }
            else search = GeographicPassageDetour.forNavigationHint(point(start), point(target));
        }
        if (!finished && !localFinished && search != null && corridor==null) {
            var next=search.advance(at->column(at).dry(),at->column(at).firstAir(),()-> {
                if (work>=limit || !mayContinue.getAsBoolean())return false;
                work++;return true;
            });
            if (next.isPresent()) {
                if (next.orElseThrow().isEmpty()) localFinished=true;
                else corridor=next.orElseThrow().orElseThrow();
            }
        }
        if (localFinished && corridor == null && !finished && work < limit && mayContinue.getAsBoolean()) {
            if (regionalWait != null && !regionalWait.isDone()) return work-before;
            regionalWait = null;
            work++;
            if (!regionalRequested) { regional = forecast.corridor(start,targets).orElse(null); regionalRequested = true; }
            if (regional == null) { regionalStage = "UNAVAILABLE"; tiles.clear(); finished = true; }
            else {
                var hint = regional.advance(); regionalStage = hint.stage();
                if (hint.corridor().isPresent()) corridor = hint.corridor().orElseThrow();
                else if (hint.pending().isPresent()) regionalWait = hint.pending().orElseThrow();
                else if (!hint.continuing()) { tiles.clear(); finished = true; }
            }
        }
        while (!finished && corridor!=null && work<limit && mayContinue.getAsBoolean()) {
            work++;
            if (!rasterizing) {
                if (segment==corridor.points().size()-1) {finished=true;break;}
                var from=corridor.points().get(segment);var to=corridor.points().get(segment+1);
                x=Math.floorDiv((int)Math.floor(from.x()),16);z=Math.floorDiv((int)Math.floor(from.z()),16);
                endX=Math.floorDiv((int)Math.floor(to.x()),16);endZ=Math.floorDiv((int)Math.floor(to.z()),16);
                fromX=x;fromZ=z;rasterStep=0;rasterSteps=Math.max(Math.abs(endX-fromX),Math.abs(endZ-fromZ));rasterizing=true;
            }
            double fraction=rasterSteps==0?0:(double)rasterStep/rasterSteps;
            x=fromX+(int)Math.round(((long)endX-fromX)*fraction);
            z=fromZ+(int)Math.round(((long)endZ-fromZ)*fraction);
            add(new PedestrianRegion.Tile(x,z));
            if (rasterStep==rasterSteps) {segment++;rasterizing=false;}
            else rasterStep++;
        }
        if (!finished && work==MAX_WORK) {tiles.clear();finished=true;}
        return work-before;
    }
    Map<String,Object> diagnostic() {
        var result = new LinkedHashMap<String,Object>();
        if (search != null) {
            result.putAll(search.diagnostic());
            var failures = new ArrayList<Map<String,Object>>();
            for (var rejected : search.connectorFailures()) {
                var at = rejected.column();
                var facts = columns.get((long)at.x()<<32 | (at.z()&0xffffffffL));
                failures.add(Map.of("connector", rejected, "basis", facts == null ? "EVICTED_FACT" : facts.basis()));
            }
            result.put("connectorFailures", List.copyOf(failures));
        }
        if (work == MAX_WORK && tiles.isEmpty()) result.put("outcome", "WORK_LIMIT");
        if (search == null) result.put("outcome", "DISTANCE_LIMIT");
        result.put("regionalStage", regionalStage);
        result.put("regionalPending", regionalWait != null && !regionalWait.isDone());
        // Keep the actual advice selected by the worker. Inspection must not
        // rerun the producer or infer its polyline from the rasterized tiles.
        if (corridor != null) {
            result.put("corridorPoints", corridor.points().stream().limit(32).toList());
            result.put("omittedCorridorPoints", Math.max(0, corridor.points().size() - 32));
        }
        result.put("work", work); result.put("preferredTiles", tiles.size()); result.put("forecastColumns", forecastColumns);
        return Map.copyOf(result);
    }
    java.util.concurrent.CompletableFuture<?> readiness() { return regionalWait; }
    boolean regionalPreparation() { return regionalRequested; }
    boolean finished() {return finished;}
    Set<PedestrianRegion.Tile> result() {return finished?Set.copyOf(tiles):Set.of();}
    long retainedBytes() {return 2L*1024*1024+64L*tiles.size()+(regional==null?0:regional.retainedBytes());}
}
