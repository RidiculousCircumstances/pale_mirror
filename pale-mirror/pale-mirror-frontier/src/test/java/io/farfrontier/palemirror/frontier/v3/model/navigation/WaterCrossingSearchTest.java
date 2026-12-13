package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class WaterCrossingSearchTest {
    private static final NavigationCell WATER=new NavigationCell(NavigationShape.EMPTY,false,
            Optional.of(new NavigationBlockState("minecraft:water",Map.of("level","0"))));
    private static final NavigationCell LAVA=new NavigationCell(NavigationShape.EMPTY,false,
            Optional.of(new NavigationBlockState("minecraft:lava",Map.of("level","0"))));
    private static final UnitNavigationProfile PROFILE=UnitNavigationProfile.VILLAGER;
    private static NavigationContact shore(int x){return new NavigationContact(SurfaceAnchor.at(x,63,0),x+.5,64,.5);}
    private static PedestrianRouteGeometry river(int width,java.util.function.Function<BlockPosition,Optional<NavigationCell>> replace){
        return river(width,replace,at->false);
    }
    private static PedestrianRouteGeometry river(int width,java.util.function.Function<BlockPosition,Optional<NavigationCell>> replace,
            java.util.function.Predicate<BlockPosition> denied){
        return river(width,replace,denied,at->false);
    }
    private static PedestrianRouteGeometry river(int width,java.util.function.Function<BlockPosition,Optional<NavigationCell>> replace,
            java.util.function.Predicate<BlockPosition> denied,java.util.function.Predicate<BlockPosition> occupied){
        return new PedestrianRouteGeometry(){
            public WorldBounds bounds(){return new WorldBounds(-2,-2,width+6,5);}
            public SurfaceAnchor supportAt(int x,int z){return SurfaceAnchor.at(x,x>0&&x<=width?62:63,z);}
            public boolean supportColumnKnown(int x,int z){return true;}
            public boolean blocked(SurfaceAnchor at){return false;}
            public boolean supportExcluded(SurfaceAnchor at){return denied.test(at.support());}
            public Optional<PedestrianGeometryExport> nativeInput(){return Optional.of(PedestrianGeometryExport.raw(this,occupied::test));}
            public Optional<NavigationCollisionView> collisions(){return Optional.of(at->{
                var replaced=replace.apply(at);if(replaced!=null)return replaced;
                return Optional.of(at.y()<63?NavigationCell.SOLID:at.y()>63?NavigationCell.AIR:
                        at.x()>0&&at.x()<=width?WATER:NavigationCell.SOLID);
            });}
        };
    }
    @Test void PhysicalClearanceCannotOverrideDeniedShoresOrWaterVolume() {
        assertEquals(WaterCrossingSearch.Status.NO_SUPPORTED_CROSSING,
                finish(river(4,at->null,at->at.x()==5),4).status());
        assertEquals(WaterCrossingSearch.Status.NO_SUPPORTED_CROSSING,
                finish(river(4,at->null,at->false,at->at.x()==2),4).status());
    }
    @Test void AirAndWaterBeingExcludedAsSupportsDoesNotMakeThemSolidVolumes() {
        assertEquals(WaterCrossingSearch.Status.FOUND,
                finish(river(4,at->null,at->at.y()!=63||at.x()>0&&at.x()<5),4).status());
    }
    @Test void ConnectionDiscoveryFindsRealFarBankWithoutARequestedDryFloorInWater() {
        var geometry=river(12,at->null);
        var search=WaterCrossingSearch.connections(geometry,PROFILE,shore(0),at->at.support().x()==13,false,at->{});
        WaterCrossingSearch.Result result;
        do{result=search.advance(7,()->true);}while(result.status()==WaterCrossingSearch.Status.PLANNING);
        assertEquals(WaterCrossingSearch.Status.FOUND,result.status());
        assertEquals(shore(13),result.crossing().orElseThrow().exit());
        assertEquals(12,result.crossing().orElseThrow().waterDistance(),1e-7);
    }
    @Test void CommonHierarchyReturnsAWalkingPrefixAndTypedWaterHandoff() {
        for (int budget : List.of(1, 127)) {
        var swimmer=new UnitNavigationProfile(PROFILE.widthMicros(),PROFILE.heightMicros(),1,1,
                Set.of(TraversalCapability.PEDESTRIAN,TraversalCapability.SWIMMING),true);
        var geometry=new ProfiledPedestrianGeometry(river(4,at->null),swimmer,at->false);
        var search=new HierarchicalPedestrianSearch(geometry,shore(0).support(),shore(5).support());
        PedestrianRouteResult result=null;
        for(int i=0;i<100000;i++) {
            long before = search.workUnits();
            result=search.advance(budget);
            assertTrue(search.workUnits() - before <= budget, "finalization must yield inside the same work grant");
            if (result.status() == PedestrianRouteResult.Status.PLANNING) assertTrue(result.waterCrossing().isEmpty());
            if(result.status()!=PedestrianRouteResult.Status.PLANNING)break;
        }
        assertNotNull(result);
        assertEquals(PedestrianRouteResult.Status.SEGMENT_READY,result.status(),result.reason());
        assertEquals(shore(0).support(),result.route().getFirst());
        assertEquals(result.waterCrossing().orElseThrow().entry().support(),result.route().getLast());
        assertTrue(result.route().stream().allMatch(support->support.x()==0));
        assertEquals(Optional.of(shore(5).support()),result.destination());
        assertEquals(4,result.waterCrossing().orElseThrow().waterDistance(),1e-7);
        search.preparePublication();
        assertEquals(result.waterCrossing(),search.preparedRead().orElseThrow().result().waterCrossing());
        search.close();
        }
    }
    @Test void aClosedDryPlaceComponentCannotRefuseAnAllowedWaterConnection() {
        for (boolean swimming : List.of(false, true)) {
            var capabilities = swimming ? Set.of(TraversalCapability.PEDESTRIAN, TraversalCapability.SWIMMING)
                    : Set.of(TraversalCapability.PEDESTRIAN);
            var profile = new UnitNavigationProfile(PROFILE.widthMicros(), PROFILE.heightMicros(), 1, 1, capabilities, true);
            // The departure is one isolated dry column, wholly inside the
            // probe bounds. Only the real water section can connect its bank.
            var terrain = river(4, at -> null, at -> at.x() < 0 || at.z() != 0);
            var geometry = new PedestrianPlaceGeometry(new ProfiledPedestrianGeometry(terrain, profile, at -> false),
                    new PedestrianPlaceNetwork(List.of()));
            var search = new HierarchicalPedestrianSearch(PedestrianRouteRequest.toAny(geometry, shore(0).support(),
                    List.of(shore(5).support()), PedestrianRouteExtent.ACTIVITY_SEGMENT),
                    new PedestrianRegionCache(), new PedestrianCorridorCache(), new PedestrianItineraryCache());
            PedestrianRouteResult result = null;
            for (int i = 0; i < 10_000; i++) {
                result = search.advance(127);
                if (result.status() != PedestrianRouteResult.Status.PLANNING) break;
            }
            assertNotNull(result);
            if (!swimming) {
                assertEquals(PedestrianRouteResult.Status.NO_PATH, result.status(), result.reason());
                assertTrue(result.waterCrossing().isEmpty());
            } else {
                assertEquals(PedestrianRouteResult.Status.SEGMENT_READY, result.status(), result.reason());
                assertEquals(Optional.of(shore(5).support()), result.destination());
                assertEquals(4, result.waterCrossing().orElseThrow().waterDistance(), 1e-7);
                assertEquals(shore(0).support(), result.route().getLast());
            }
        }
    }
    private static WaterCrossingSearch.Result finish(PedestrianRouteGeometry g,int width){
        var search=new WaterCrossingSearch(g,PROFILE,shore(0),shore(width+1));
        for(int i=0;i<30000;i++){
            var result=search.advance(7,()->true);
            if(result.status()!=WaterCrossingSearch.Status.PLANNING)return result;
        }
        throw new AssertionError("bounded crossing did not finish");
    }
    @Test void sixtyFourWaterBlocksAreLegalButAnExtraBlockIsNot() {
        var result=finish(river(64,at->null),64);
        assertEquals(WaterCrossingSearch.Status.FOUND,result.status());
        var crossing=result.crossing().orElseThrow();assertEquals(64,crossing.waterDistance(),1e-7);
        assertEquals(64,crossing.water().size());assertEquals(shore(0),crossing.entry());assertEquals(shore(65),crossing.exit());
        var trajectory=crossing.corridor("water:test",2);
        assertEquals(.5,trajectory.points().getFirst().x());assertEquals(65.5,trajectory.points().getLast().x());
        assertTrue(trajectory.totalCost()>crossing.waterDistance());
        assertEquals(WaterCrossingSearch.Status.NO_SUPPORTED_CROSSING,finish(river(65,at->null),65).status());
    }
    @Test void LavaAndMissingFactsCannotBecomeWaterPermission() {
        assertEquals(WaterCrossingSearch.Status.NO_SUPPORTED_CROSSING,
                finish(river(4,at->at.y()==63&&at.x()>0&&at.x()<=4?Optional.of(LAVA):null),4).status());
        var missing=finish(river(4,at->at.x()==2?Optional.empty():null),4);
        assertEquals(WaterCrossingSearch.Status.UNKNOWN_GEOMETRY,missing.status());assertFalse(missing.missing().isEmpty());
        assertTrue(missing.crossing().isEmpty());
    }
    @Test void SourceWaterBesideADropDoesNotProveStillWater() {
        var result=finish(river(4,at->{
            if(at.z()==1&&at.x()>0&&at.x()<=4&&at.y()==63)return Optional.of(NavigationCell.AIR);
            if(at.z()==1&&at.x()>0&&at.x()<=4&&at.y()==62)return Optional.of(WATER);
            return null;
        }),4);
        assertEquals(WaterCrossingSearch.Status.NO_SUPPORTED_CROSSING,result.status());
    }
    @Test void ABlockedFarBankAndSolidObstacleInTheWaterRemainBlocked() {
        assertEquals(WaterCrossingSearch.Status.NO_SUPPORTED_CROSSING,
                finish(river(4,at->at.x()==5&&at.y()==64?Optional.of(NavigationCell.SOLID):null),4).status());
        assertEquals(WaterCrossingSearch.Status.NO_SUPPORTED_CROSSING,
                finish(river(4,at->at.x()==2&&at.y()==64?Optional.of(NavigationCell.SOLID):null),4).status());
    }
    @Test void UnreadFutureColumnsUseTheRebasedCapturedView() {
        var search=new WaterCrossingSearch(river(4,at->null),PROFILE,shore(0),shore(5));
        assertEquals(WaterCrossingSearch.Status.PLANNING,search.advance(3,()->true).status());
        search.rebase(river(4,at->at.x()==3&&at.y()==63?Optional.of(LAVA):null));
        WaterCrossingSearch.Result result;
        do{result=search.advance(7,()->true);}while(result.status()==WaterCrossingSearch.Status.PLANNING);
        assertEquals(WaterCrossingSearch.Status.NO_SUPPORTED_CROSSING,result.status());
    }
    @Test void AnUntypedWetFrontierCannotCloseTheSwimmingComponent() {
        var swimmer=new UnitNavigationProfile(PROFILE.widthMicros(),PROFILE.heightMicros(),1,1,
                Set.of(TraversalCapability.PEDESTRIAN,TraversalCapability.SWIMMING),true);
        var untyped=new NavigationCell(NavigationShape.EMPTY,false);
        var geometry=new ProfiledPedestrianGeometry(river(4,at->at.x()>0&&at.x()<5&&at.y()==63?Optional.of(untyped):null),swimmer,at->false);
        var search=new HierarchicalPedestrianSearch(geometry,shore(0).support(),shore(5).support());
        PedestrianRouteResult result;
        do{result=search.advance(1024);}while(result.status()==PedestrianRouteResult.Status.PLANNING);
        assertEquals(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY,result.status());
        assertFalse(result.missingGeometry().isEmpty());
    }
    @Test void changedExitAllowsValidatedReturnButNativeImpulseCannotCutThroughAWall(){
        var profile=new UnitNavigationProfile(PROFILE.widthMicros(),PROFILE.heightMicros(),1,1,
                Set.of(TraversalCapability.PEDESTRIAN,TraversalCapability.SWIMMING),true);
        var original=finish(river(4,at->null),4).crossing().orElseThrow();
        var crossing=new WaterCrossing(original.entry(),original.exit(),profile,original.water(),original.waterDistance());
        var order=new MovementOrder(new io.farfrontier.palemirror.frontier.v3.api.SubjectId("test:job"),
                new io.farfrontier.palemirror.frontier.v3.api.SubjectId("test:actor"),1,1,List.of(shore(8).support()),
                TraversalCapability.PEDESTRIAN,MovementOrder.ArrivalPolicy.EXACT_STATION);
        var water=WaterJourney.depart(order,crossing,0,.25,1).pause(16);
        var blocked=river(4,at->at.x()==5&&at.y()==64?Optional.of(NavigationCell.SOLID):null);
        assertEquals(WaterCrossingSearch.Status.NO_SUPPORTED_CROSSING,validate(blocked,water).status());
        var retreat=water.retreat(16);
        assertEquals(WaterCrossingSearch.Status.FOUND,validate(blocked,retreat).status());
        var actual=water.physicalPoint().orElseThrow();
        var displaced=water.observe(new io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor.Point(actual.x(),actual.y(),actual.z()+1),16);
        var wall=river(4,at->at.z()==1&&at.y()==64?Optional.of(NavigationCell.SOLID):null);
        assertEquals(WaterCrossingSearch.Status.NO_SUPPORTED_CROSSING,validate(wall,displaced).status(),
                "the actual native connector must be checked in addition to the old crossing");
    }
    private static WaterCrossingSearch.Result validate(PedestrianRouteGeometry geometry,WaterJourney water){
        var cursor=WaterCrossingSearch.validatePath(geometry,water.crossing(),water.remaining(water.departedAtTick()),water.targetShore());
        WaterCrossingSearch.Result result;
        do{result=cursor.advance(3,()->true);}while(result.status()==WaterCrossingSearch.Status.PLANNING);
        return result;
    }
}
