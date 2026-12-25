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
    private static PedestrianRouteGeometry river(boolean misleading) { return river(misleading,true); }
    private static PedestrianRouteGeometry river(boolean misleading,boolean crossing) { return river(misleading,crossing,320,512); }
    private static PedestrianRouteGeometry river(boolean misleading,boolean crossing,int crossingZ,int depth) {
        var revision=PedestrianGeometryRevision.initial();
        return new PedestrianRouteGeometry() {
            public WorldBounds bounds(){return new WorldBounds(0,0,1040,depth);}
            public Optional<PedestrianGeometryRevision> regionalRevision(){return Optional.of(revision);}
            public SurfaceAnchor supportAt(int x,int z){return SurfaceAnchor.at(x,63,z);}
            public boolean supportColumnKnown(int x,int z){return true;}
            private boolean water(int x,int z){return x>=128&&x<176&&(!crossing||z<crossingZ||z>=crossingZ+32);}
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
    @Test void aNearbyGoalCanRequireADistantPhysicalCrossing() {
        var geometry=river(false);var start=SurfaceAnchor.at(97,63,32);var goal=SurfaceAnchor.at(177,63,32);
        try(var query=new HierarchicalPedestrianSearch(geometry,start,goal)){
            var result=finish(query);
            assertEquals(PedestrianRouteResult.Status.FOUND,result.status(),result::reason);
            assertEquals(goal,result.route().getLast());
            assertTrue(result.route().stream().anyMatch(p->p.x()>=128&&p.x()<176&&p.z()>=320&&p.z()<352));
            KnownPedestrianNavigation.requireRoute(geometry,result.route());
        }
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
    @Test void generatorAdviceCannotOpenKnownNativeWater() {
        var cursor=PedestrianGeographicGuidance.create(river(false,false),START,List.of(GOAL),
                (x,z)->Optional.of(new PedestrianGeographicSurface.Column(64,false)));
        while(!cursor.finished())cursor.advance(257,()->true);
        assertTrue(cursor.result().isEmpty());
    }
    @Test void adviceAcrossUncapturedColumnsStillRequiresPhysicalKnowledge() {
        var revision=PedestrianGeometryRevision.initial();
        var geometry=new PedestrianRouteGeometry(){
            boolean missing(int x){return x>=512&&x<528;}
            public WorldBounds bounds(){return new WorldBounds(0,0,1040,32);}
            public Optional<PedestrianGeometryRevision> regionalRevision(){return Optional.of(revision);}
            public SurfaceAnchor supportAt(int x,int z){return missing(x)?null:SurfaceAnchor.at(x,63,z);}
            public boolean supportColumnKnown(int x,int z){return !missing(x);}
            public boolean blocked(SurfaceAnchor p){return missing(p.x());}
            public boolean clearanceKnown(SurfaceAnchor p){return !missing(p.x());}
            public boolean blockKnown(BlockPosition p){return !missing(p.x());}
            public Optional<NavigationCollisionView> collisions(){return Optional.of(new NavigationCollisionView(){
                public Optional<NavigationCell> cell(BlockPosition p){return missing(p.x())?Optional.empty():Optional.of(p.y()==63?NavigationCell.SOLID:NavigationCell.AIR);}
                public boolean detailedAt(int x,int z){return false;}
            });}
        };
        var start=SurfaceAnchor.at(1,63,8);var goal=SurfaceAnchor.at(1025,63,8);
        PedestrianGeographicSurface advice=(x,z)->Optional.of(new PedestrianGeographicSurface.Column(64,false));
        var hint=PedestrianGeographicGuidance.create(geometry,start,List.of(goal),advice);
        while(!hint.finished())hint.advance(257,()->true);
        assertFalse(hint.result().isEmpty());
        try(var query=new HierarchicalPedestrianSearch(PedestrianRouteRequest.of(geometry,start,goal),new PedestrianRegionCache(),null,null,advice)){
            var result=finish(query);
            assertEquals(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY,result.status(),result::reason);
            assertTrue(result.route().isEmpty());
            assertFalse(result.missingGeometry().isEmpty());
            assertNull(geometry.supportAt(520,8));
        }
    }
    @Test void physicalSearchContinuesWhileRegionalAdviceWaitsAndClosingAnotherQueryPreservesItsProducer() {
        var geometry=river(false,true,768,1024);
        var points=List.of(new io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor.Point(1.5,64,32.5),
                new io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor.Point(64.5,64,768.5),
                new io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor.Point(192.5,64,768.5),
                new io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor.Point(1025.5,64,32.5));
        var corridor=new io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor("regional-test",points,
                List.of(points.get(0).distance(points.get(1)),points.get(1).distance(points.get(2)),points.get(2).distance(points.get(3))));
        var producer=new java.util.concurrent.CompletableFuture<Void>();int[] calls={0};
        PedestrianGeographicSurface provider=new PedestrianGeographicSurface(){
            public Optional<Column> sample(int x,int z){return Optional.empty();}
            public Optional<CorridorCursor> corridor(SurfaceAnchor from,List<SurfaceAnchor> targets){return Optional.of(new CorridorCursor(){
                int refinements;
                public Hint advance(){
                    calls[0]++;
                    if(refinements++<2)return Hint.progress("REGIONAL_ADVICE_REFINING");
                    return producer.isDone()?Hint.ready(corridor):Hint.waiting(producer,"IMAGE");
                }
            });}
        };
        var request=PedestrianRouteRequest.of(geometry,START,GOAL);
        try(var first=new HierarchicalPedestrianSearch(request,new PedestrianRegionCache(),null,null,provider)){
            awaitAdvice(first,()->calls[0]>=3);
            int next=calls[0]+3;
            try(var second=new HierarchicalPedestrianSearch(request,new PedestrianRegionCache(),null,null,provider)){
                awaitAdvice(second,()->calls[0]>=next);
            }
            assertFalse(producer.isCancelled());
            long work=first.workUnits();int callsBefore=calls[0];
            for(int i=0;i<5;i++)assertEquals(PedestrianRouteResult.Status.PLANNING,first.advance(257).status());
            assertTrue(first.workUnits()>work,"optional advice must not stop the physical search");
            assertEquals(callsBefore,calls[0],"an unready producer must not be polled again");
            // Advice arrives after both physical frontiers have progressed.
            // Adoption must preserve their work and still prove the real route.
            for(int i=0;i<20000&&(first.progress().forwardExpanded()==0||first.progress().reverseExpanded()==0);i++)
                assertEquals(PedestrianRouteResult.Status.PLANNING,first.advance(257).status());
            assertTrue(first.progress().forwardExpanded()>0&&first.progress().reverseExpanded()>0);
            producer.complete(null);
            var result=finish(first);assertEquals(PedestrianRouteResult.Status.FOUND,result.status(),result::reason);
            assertTrue(result.route().stream().anyMatch(p->p.x()>=128&&p.x()<176&&p.z()>=768&&p.z()<800));
            KnownPedestrianNavigation.requireRoute(geometry,result.route());
        }
        var hint=PedestrianGeographicGuidance.create(geometry,START,List.of(GOAL),provider);
        while(!hint.finished())hint.advance(257,()->true);
        // A steep oblique leg must cover its actual midpoint rather than a diagonal-then-straight shortcut.
        assertTrue(hint.result().contains(new PedestrianRegion.Tile(2,25)));
    }
    private static void awaitAdvice(HierarchicalPedestrianSearch query,java.util.function.BooleanSupplier started){
        for(int i=0;i<4096&&!started.getAsBoolean();i++){
            var result=query.advance(257);assertEquals(PedestrianRouteResult.Status.PLANNING,result.status(),result::reason);
        }
        assertTrue(started.getAsBoolean());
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
