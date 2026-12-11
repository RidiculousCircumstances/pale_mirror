package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(30)
class PedestrianGeographicGuidanceTest {
    private static final SurfaceAnchor START=SurfaceAnchor.at(1,63,32), GOAL=SurfaceAnchor.at(1025,63,32);
    private static final NavigationCell WATER=new NavigationCell(NavigationShape.EMPTY,false);
    private static PedestrianRouteGeometry river(boolean misleading) {
        var revision=PedestrianGeometryRevision.initial();
        return new PedestrianRouteGeometry() {
            public WorldBounds bounds(){return new WorldBounds(0,0,1040,512);}
            public Optional<PedestrianGeometryRevision> regionalRevision(){return Optional.of(revision);}
            public SurfaceAnchor supportAt(int x,int z){return SurfaceAnchor.at(x,63,z);}
            public boolean supportColumnKnown(int x,int z){return true;}
            private boolean water(int x,int z){return x>=128&&x<176&&(z<320||z>=352);}
            public boolean blocked(SurfaceAnchor p){return water(p.x(),p.z());}
            public Optional<NavigationCollisionView> collisions(){return Optional.of(new NavigationCollisionView(){
                public Optional<NavigationCell> cell(BlockPosition p){return Optional.of(p.y()==63?NavigationCell.SOLID:
                        !misleading&&water(p.x(),p.z())&&p.y()<=65?WATER:NavigationCell.AIR);}
                public boolean detailedAt(int x,int z){return false;}
            });}
        };
    }
    @Test void aRiverGuidesPreparationToItsRealDryCrossing() {
        var geometry=river(false);var route=finish(geometry);
        assertEquals(GOAL,route.getLast());
        assertTrue(route.stream().anyMatch(p->p.x()>=128&&p.x()<176&&p.z()>=320&&p.z()<352));
        KnownPedestrianNavigation.requireRoute(geometry,route);
    }
    @Test void aMisleadingDryHintCannotHideThePhysicalDetourOutsideItsCorridor() {
        var geometry=river(true);var route=finish(geometry);
        assertEquals(GOAL,route.getLast());
        assertTrue(route.stream().anyMatch(p->p.z()>=320));
        KnownPedestrianNavigation.requireRoute(geometry,route);
    }
    @Test void aWetUpperLevelDoesNotRejectTheDryPassageUnderIt() {
        var revision=PedestrianGeometryRevision.initial();
        var geometry=new PedestrianRouteGeometry(){
            public WorldBounds bounds(){return new WorldBounds(0,0,1040,16);}
            public Optional<PedestrianGeometryRevision> regionalRevision(){return Optional.of(revision);}
            public SurfaceAnchor supportAt(int x,int z){return SurfaceAnchor.at(x,80,z);}
            public List<SurfaceAnchor> surfacesAt(int x,int z){return List.of(SurfaceAnchor.at(x,63,z),supportAt(x,z));}
            public boolean supportColumnKnown(int x,int z){return true;}
            public boolean blocked(SurfaceAnchor p){return p.y()!=63;}
            public Optional<NavigationCollisionView> collisions(){return Optional.of(new NavigationCollisionView(){
                public Optional<NavigationCell> cell(BlockPosition p){return Optional.of(p.y()==63||p.y()==80?NavigationCell.SOLID:
                        p.y()==81?WATER:NavigationCell.AIR);}
                public boolean detailedAt(int x,int z){return false;}
            });}
        };
        var start=SurfaceAnchor.at(1,63,1);var target=SurfaceAnchor.at(1025,63,1);
        try(var query=new HierarchicalPedestrianSearch(geometry,start,target)){
            var result=finish(query);assertEquals(PedestrianRouteResult.Status.FOUND,result.status(),result::reason);
            assertTrue(result.route().stream().allMatch(p->p.y()==63));
            KnownPedestrianNavigation.requireRoute(geometry,result.route());
        }
    }
    @Test void geographicPreparationYieldsWithinTheSharedWorkAllowance() {
        var cursor=PedestrianGeographicGuidance.create(river(false),START,List.of(GOAL));
        assertNotNull(cursor);long total=0;
        for(int i=0;i<32768&&!cursor.finished();i++){
            int work=cursor.advance(7,()->true);assertTrue(work>=0&&work<=7);total+=work;
        }
        assertTrue(cursor.finished());assertTrue(total<=32768);
        // Its output only orders tile preparation; it contains no cell-route result.
        assertFalse(cursor.result().isEmpty());
    }
    private static List<SurfaceAnchor> finish(PedestrianRouteGeometry geometry){
        try(var query=new HierarchicalPedestrianSearch(geometry,START,GOAL)){
            var result=finish(query);assertEquals(PedestrianRouteResult.Status.FOUND,result.status(),result::reason);return result.route();
        }
    }
    private static PedestrianRouteResult finish(HierarchicalPedestrianSearch query){
        for(int i=0;i<100000;i++){
            long before=query.workUnits();var next=query.advance(257);assertTrue(query.workUnits()-before<=257);
            if(next.status()!=PedestrianRouteResult.Status.PLANNING)return next;
        }
        throw new AssertionError("physical search did not finish");
    }
}
