package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class PedestrianInteractionStationsTest {
    @Test void changedGeometryBetweenSlicesKeepsTheCursorAndRejectsANewObstacleAhead() {
        var visits = new HashMap<TerrainColumn, Integer>();
        java.util.function.Function<Set<SurfaceAnchor>, PedestrianRouteGeometry> capture = blocked -> new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(-10,-10,21,21); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x,63,z); }
            public List<SurfaceAnchor> surfacesAt(int x, int z) {
                visits.merge(new TerrainColumn(x,z), 1, Integer::sum); return List.of(supportAt(x,z));
            }
            public boolean blocked(SurfaceAnchor point) { return blocked.contains(point); }
        };
        var scan = new PedestrianInteractionStations.Search(capture.apply(Set.of()), SurfaceAnchor.at(0,63,0), 2, Set.of());
        assertTrue(scan.advance(8).isEmpty());
        var obstacle = SurfaceAnchor.at(2,63,0); Optional<List<SurfaceAnchor>> result = Optional.empty();
        for (int turn=0; turn<100 && result.isEmpty(); turn++) {
            scan.rebase(capture.apply(Set.of(obstacle))); result = scan.advance(1);
        }
        assertFalse(result.orElseThrow().contains(obstacle), "a later obstacle cannot inherit the earlier open geometry");
        assertTrue(result.orElseThrow().contains(SurfaceAnchor.at(0,63,2)));
        assertTrue(visits.values().stream().allMatch(count -> count == 1), "fresh views cannot rewind already scanned columns");
    }
    @Test void blockedCardinalNeighboursDoNotHideTheRemainingLegalInteractionArea() {
        var target=SurfaceAnchor.at(0,63,0);
        var geometry=new PedestrianRouteGeometry() {
            public WorldBounds bounds(){return new WorldBounds(-10,-10,21,21);}
            public SurfaceAnchor supportAt(int x,int z){return SurfaceAnchor.at(x,63,z);}
            public boolean blocked(SurfaceAnchor p){return Math.abs(p.x())+Math.abs(p.z())==1;}
        };
        var reserved=SurfaceAnchor.at(0,63,2);
        var stations=PedestrianInteractionStations.within(geometry,target,2,Set.of(reserved));
        assertTrue(stations.contains(SurfaceAnchor.at(2,63,0)),"a farther legal contact remains available when all four immediate neighbours are blocked");
        assertTrue(stations.contains(SurfaceAnchor.at(1,63,1)),"diagonal contacts are part of the same admitted area");
        assertFalse(stations.contains(target));assertFalse(stations.contains(reserved));
        assertTrue(stations.stream().allMatch(p->p.manhattanDistance(target)<=2 && !geometry.blocked(p)));
    }
    @Test void tinySlicesRetainVerticalContactsWithoutRepeatingTheScannedPrefix() {
        var columns = new java.util.concurrent.atomic.AtomicInteger();
        var geometry = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(-10,-10,21,21); }
            public SurfaceAnchor supportAt(int x,int z) { throw new AssertionError("a heightmap loses stacked floors"); }
            public List<SurfaceAnchor> surfacesAt(int x,int z) {
                columns.incrementAndGet(); return List.of(SurfaceAnchor.at(x,63,z),SurfaceAnchor.at(x,64,z));
            }
            public boolean blocked(SurfaceAnchor p) { return p.x()==1 && p.z()==0 && p.y()==63; }
            public boolean clearanceKnown(SurfaceAnchor p) { return p.z()!=-1; }
        };
        var origin=SurfaceAnchor.at(0,63,0);var reserved=Set.of(SurfaceAnchor.at(0,64,1));
        var expected=PedestrianInteractionStations.within(geometry,origin,2,reserved);int visits=columns.get();columns.set(0);
        var scan=new PedestrianInteractionStations.Search(geometry,origin,2,reserved);
        Optional<List<SurfaceAnchor>> result=Optional.empty();int slices=0;
        while(result.isEmpty() && slices++<200)result=scan.advance(1);
        assertEquals(expected,result.orElseThrow());assertEquals(visits,columns.get());
        assertTrue(result.orElseThrow().stream().anyMatch(p->p.y()==64));
        assertEquals(result,scan.advance(1));assertEquals(visits,columns.get());
        columns.set(0);var revoked=new PedestrianInteractionStations.Search(geometry,origin,2,reserved);
        Optional<List<SurfaceAnchor>> resumed=Optional.empty();int turns=0;
        try(var grant=io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget.bind(()->false)) {
            while(resumed.isEmpty() && turns++<200)resumed=revoked.advance(512);
        }
        assertTrue(turns>1,"a revoked host grant yields even with a large operation allowance");
        assertEquals(expected,resumed.orElseThrow());assertEquals(visits,columns.get(),"host yields preserve the exact scan cursor");
    }

}
