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
    private record Column(boolean dry, int firstAir) { }
    private final PedestrianRouteGeometry geometry;
    private final BoundedLongMemo<Column> columns = new BoundedLongMemo<>(8192);
    private final NavigationCollisionView collisions;
    private final SurfaceAnchor start;
    private final List<SurfaceAnchor> targets;
    private GeographicPassageDetour search;
    private SurfaceAnchor target;
    private int targetIndex;
    private long nearestDistance = Long.MAX_VALUE;
    private TravelCorridor corridor;
    private final Set<PedestrianRegion.Tile> tiles = new HashSet<>();
    private int segment, x, z, endX, endZ;
    private boolean rasterizing, finished;
    private int work;

    static PedestrianGeographicGuidance create(PedestrianRouteGeometry geometry, SurfaceAnchor start, List<SurfaceAnchor> targets) {
        if (geometry.collisions().isEmpty()) return null;
        return new PedestrianGeographicGuidance(geometry, start, targets);
    }
    private PedestrianGeographicGuidance(PedestrianRouteGeometry geometry, SurfaceAnchor start, List<SurfaceAnchor> targets) {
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
        var support = geometry.bounds().contains(new BlockPosition(at.x(),0,at.z())) ? geometry.supportAt(at.x(),at.z()) : null;
        boolean dry = support != null;
        if (dry) for (int y=0;y<=2;y++) {
            var cell = collisions.cell(at.x(),support.y()+y,at.z());
            if (cell.isEmpty() || !cell.orElseThrow().dry()) { dry=false; break; }
        }
        var result = new Column(dry, support==null?0:support.y()+1); columns.put(key,result); return result;
    }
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
            if (target == null || nearestDistance < 96 || nearestDistance > 1024) { tiles.clear(); finished = true; }
            else search = GeographicPassageDetour.forNavigationHint(point(start), point(target));
        }
        if (!finished && search != null && corridor==null) {
            var next=search.advance(at->column(at).dry(),at->column(at).firstAir(),()-> {
                if (work>=limit || !mayContinue.getAsBoolean())return false;
                work++;return true;
            });
            if (next.isPresent()) {
                if (next.orElseThrow().isEmpty()) { tiles.clear();finished=true; }
                else corridor=next.orElseThrow().orElseThrow();
            }
        }
        while (!finished && corridor!=null && work<limit && mayContinue.getAsBoolean()) {
            work++;
            if (!rasterizing) {
                if (segment==corridor.points().size()-1) {finished=true;break;}
                var from=corridor.points().get(segment);var to=corridor.points().get(segment+1);
                x=Math.floorDiv((int)Math.floor(from.x()),16);z=Math.floorDiv((int)Math.floor(from.z()),16);
                endX=Math.floorDiv((int)Math.floor(to.x()),16);endZ=Math.floorDiv((int)Math.floor(to.z()),16);rasterizing=true;
            }
            add(new PedestrianRegion.Tile(x,z));
            if (x==endX && z==endZ) {segment++;rasterizing=false;}
            else {x+=Integer.compare(endX,x);z+=Integer.compare(endZ,z);}
        }
        if (!finished && work==MAX_WORK) {tiles.clear();finished=true;}
        return work-before;
    }
    boolean finished() {return finished;}
    Set<PedestrianRegion.Tile> result() {return finished?Set.copyOf(tiles):Set.of();}
    long retainedBytes() {return 2L*1024*1024+64L*tiles.size();}
}
