package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain;
import io.farfrontier.palemirror.frontier.v3.worldgen.WorldTerrainSurvey;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SurveyedTerrainGeometryTest {
    private static FrontierWorldState world() {
        return world(false);
    }
    private static FrontierWorldState world(boolean omitCorner) {
        int[] starts=new int[257];short[] ends=new short[512],cells=new short[512],ground=new short[256];
        for(int i=0;i<256;i++) { starts[i]=i*2;ends[i*2]=64;ends[i*2+1]=320;cells[i*2+1]=1;ground[i]=63; }
        starts[256]=512;
        var tile=new SurveyedTerrain.Tile(-64,320,starts,ends,cells,ground);
        var rules=FrontierRulesets.production();var bounds=rules.worldLayout().bounds();var tiles=new HashMap<Region,SurveyedTerrain.Tile>();
        for(int x=bounds.minX()>>4;x<bounds.maxXExclusive()>>4;x++)for(int z=bounds.minZ()>>4;z<bounds.maxZExclusive()>>4;z++)
            if (!omitCorner || x != bounds.minX() >> 4 || z != bounds.minZ() >> 4) tiles.put(new Region(x,z),tile);
        var palette=List.of(new NavigationCell(NavigationShape.FULL,true,Optional.of(new NavigationBlockState("minecraft:stone",Map.of()))),
                new NavigationCell(NavigationShape.EMPTY,true,Optional.of(new NavigationBlockState("minecraft:air",Map.of()))));
        var source=new SurveyedTerrain(-64,320,palette,tiles);
        var worldId=new WorldId("frontier:surveyed-geometry");
        var owned=new WorldTerrainSurvey(WorldTerrainSurvey.Producer.NATIVE_GENERATOR,worldId,140L,"a".repeat(64),source);
        assertThrows(IllegalArgumentException.class,()->FrontierBootstrapper.create(worldId,141L,rules,TerrainSurfacePlan.surveyed(owned)));
        assertThrows(IllegalArgumentException.class,()->FrontierBootstrapper.create(new WorldId("frontier:foreign-survey"),140L,rules,TerrainSurfacePlan.surveyed(owned)));
        assertThrows(IllegalArgumentException.class,()->WorldTerrainSurvey.Producer.requireWireTag(0));
        return FrontierWorldState.initial(FrontierBootstrapper.create(worldId,140L,rules,TerrainSurfacePlan.surveyed(owned)));
    }
    @Test void runtimeSurveyExtendsUnknownCoverageButCannotResurrectAnObservedRemovalOrWriteFence() {
        var state = world(true); var bounds = state.bootstrap().bounds();
        var region = new Region(bounds.minX() >> 4, bounds.minZ() >> 4);
        var point = new BlockPosition(bounds.minX()+8, 63, bounds.minZ()+8);
        var original = state.bootstrap().terrain().surveyedTerrain().orElseThrow();
        var tile = original.tiles().values().iterator().next();
        var sample = new SurveyedTerrain(-64,320,original.data().palette(),Map.of(region,tile));
        assertFalse(KnownPedestrianGround.forFrontier(state).blockKnown(point));
        var surveyed = state.withChanges(FrontierWorldStateUpdate.begin().navigationGeometry(state.navigationGeometry().surveyed(sample)));
        var ground = KnownPedestrianGround.forFrontier(surveyed);
        assertTrue(ground.blockKnown(point));
        assertTrue(ground.supportColumnKnown(point.x(),point.z()));
        assertTrue(ground.surfacesAt(point.x(), point.z()).contains(new SurfaceAnchor(point)));
        assertTrue(ground.clearanceKnown(new SurfaceAnchor(point)), "new clearance cannot delegate to the old unknown baseline");
        var far = new WorldBounds(0,0,16,16);
        assertTrue(KnownPedestrianRouteKnowledge.sameGeometryInputs(state, surveyed, far), "a remote tile must not cancel local preparation");
        var removed = surveyed.withChanges(FrontierWorldStateUpdate.begin().navigationGeometry(
                surveyed.navigationGeometry().observe(surveyed.navigationGeometry().revision(), Map.of(point, NavigationObservation.known(NavigationCell.AIR)))));
        assertTrue(KnownPedestrianGround.forFrontier(removed).collisionAt(point).orElseThrow().shape().boxes().isEmpty());
        assertFalse(KnownPedestrianGround.forFrontier(removed).surfacesAt(point.x(),point.z()).contains(new SurfaceAnchor(point)));
        var fenced = removed.withChanges(FrontierWorldStateUpdate.begin().navigationGeometry(
                removed.navigationGeometry().observe(removed.navigationGeometry().revision(), Map.of(point, NavigationObservation.unavailable(NavigationObservation.Kind.WRITE_PENDING)))));
        assertFalse(KnownPedestrianGround.forFrontier(fenced).blockKnown(point));
        assertFalse(KnownPedestrianGround.forFrontier(fenced).supportColumnKnown(point.x(),point.z()), "an older complete survey cannot erase an unavailable observation");
        assertTrue(KnownPedestrianGround.forFrontier(fenced).collisionAt(point).isEmpty());
        assertFalse(KnownPedestrianGround.forFrontier(fenced).clearanceKnown(new SurfaceAnchor(point)));
    }
    @Test void completelyKnownEmptyNativeColumnIsNotAnUnknownSurveyRequest() {
        var state=world(true);var bounds=state.bootstrap().bounds();
        int x=bounds.minX()+8,z=bounds.minZ()+8;
        int[] starts=new int[257];short[] ends=new short[256],cells=new short[256],ground=new short[256];
        for(int i=0;i<256;i++){starts[i]=i;ends[i]=320;ground[i]=SurveyedTerrain.NO_GROUND;}starts[256]=256;
        var air=new NavigationCell(NavigationShape.EMPTY,true,Optional.of(new NavigationBlockState("minecraft:air",Map.of())));
        var sample=new SurveyedTerrain(-64,320,List.of(air),Map.of(new Region(x>>4,z>>4),new SurveyedTerrain.Tile(-64,320,starts,ends,cells,ground)));
        var surveyed=state.withChanges(FrontierWorldStateUpdate.begin().navigationGeometry(state.navigationGeometry().surveyed(sample)));
        var geometry=KnownPedestrianRouteKnowledge.forFrontier(surveyed).forProfile(
                io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile.VILLAGER).geometry();
        assertTrue(geometry.surfacesAt(x,z).isEmpty());
        assertTrue(geometry.supportColumnKnown(x,z),"absence of dry ground in a complete native column is positive knowledge");
        var point=new BlockPosition(x,63,z);
        var fenced=surveyed.withChanges(FrontierWorldStateUpdate.begin().navigationGeometry(
                surveyed.navigationGeometry().observe(surveyed.navigationGeometry().revision(),Map.of(point,NavigationObservation.unavailable(NavigationObservation.Kind.WRITE_PENDING)))));
        assertFalse(KnownPedestrianRouteKnowledge.forFrontier(fenced).geometry().supportColumnKnown(x,z));
    }
    @Test void repeatedSurveyReadsRetainWalkingViewsButNewObservationsStillReplaceTheirGeometry() {
        var state=world();var provider=new SurveyedTerrainKnownGeometry();
        var snapshot=provider.snapshot(state);
        var before=KnownPedestrianRouteKnowledge.forFrontier(state);
        assertSame(snapshot,provider.snapshot(state),"unchanged native survey facts must not invalidate the common geometry composer");
        assertSame(before,KnownPedestrianRouteKnowledge.forFrontier(state),"a repeated movement query must retain its captured walking view");
        assertTrue(before.geometry().knownRegionCoverage().isEmpty(), "owner inspection cannot build or wait for coverage labels");
        var coverage = io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRoutePlanning.prepare(
                io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRoutePlanning.readView(),
                () -> before.geometry().knownRegionCoverage()).observation().result().orElseThrow();
        assertSame(coverage, before.geometry().knownRegionCoverage().orElseThrow(), "only a completed immutable projection is published to owner reads");
        assertSame(coverage, before.forProfile(io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile.VILLAGER)
                .geometry().knownRegionCoverage().orElseThrow(), "body views share the conservative envelope");
        var point=new BlockPosition(0,63,0);
        var changed=new NavigationGeometryObserved(state.navigationGeometry().revision(),
                Map.of(point,NavigationObservation.known(NavigationCell.AIR))).apply(state,NavigationGeometryObserved.OWNER);
        assertSame(snapshot,provider.snapshot(changed),"live observations do not rewrite pristine genesis facts");
        var after=KnownPedestrianRouteKnowledge.forFrontier(changed);
        assertNotSame(before,after,"an actual observed geometry change must invalidate the affected captured view");
        assertTrue(after.geometry().collisions().orElseThrow().cell(point).orElseThrow().shape().boxes().isEmpty());
    }
    @Test void authoredWallsSupersedePristineSurveyButCurrentObservationAndUnknownStillWinAfterRestart() {
        var state=world();var building=state.bootstrap().settlements().getFirst().structures().getFirst();
        var wall=io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingSpatialPlan.of(building).blocks().values().stream()
                .filter(c->c.material() instanceof StructureMaterial.Authored a && !a.emptySpace() && c.position().y()>64)
                // One fixed block: the plan's own order varies between runs and can put a sign, which has no body, first.
                .min(Comparator.<GrayboxCell>comparingInt(c->c.position().y()).thenComparingInt(c->c.position().x()).thenComparingInt(c->c.position().z()))
                .orElseThrow().position();
        var current=KnownPedestrianGround.forFrontier(state);
        assertEquals("minecraft:stone",ExtractionTerrainFacts.at(state.bootstrap(),new BlockPosition(0,63,0)).orElseThrow().block().kind());
        assertTrue(ExtractionTerrainFacts.contains(state.bootstrap(),new BlockPosition(0,63,0)));
        assertTrue(ExtractionTerrainFacts.at(state.bootstrap(),new BlockPosition(0,-65,0)).isEmpty(),"unknown depth cannot inherit synthetic geology");
        assertFalse(ExtractionTerrainFacts.contains(state.bootstrap(),new BlockPosition(0,-65,0)));
        assertFalse(current.collisionAt(wall).orElseThrow().shape().boxes().isEmpty(),"authored wall replaces surveyed sky");
        var observed=new NavigationGeometryObserved(state.navigationGeometry().revision(),Map.of(wall,NavigationObservation.known(NavigationCell.AIR)))
                .apply(state,NavigationGeometryObserved.OWNER);
        assertTrue(KnownPedestrianGround.forFrontier(observed).collisionAt(wall).orElseThrow().shape().boxes().isEmpty());
        var unknown=new NavigationGeometryObserved(observed.navigationGeometry().revision(),Map.of(wall,
                NavigationObservation.unavailable(NavigationObservation.Kind.WRITE_PENDING))).apply(observed,NavigationGeometryObserved.OWNER);
        assertFalse(KnownPedestrianGround.forFrontier(unknown).blockKnown(wall));
        var codec=new FrontierWorldStateCodec();var recovered=codec.decode(codec.encode(unknown));
        assertEquals(unknown,recovered);assertFalse(KnownPedestrianGround.forFrontier(recovered).blockKnown(wall));
        assertEquals(state.bootstrap().terrain().surveyedTerrain(),recovered.bootstrap().terrain().surveyedTerrain());
        var outside=new BlockPosition(state.bootstrap().bounds().maxXExclusive()+1,64,0);
        assertFalse(KnownPedestrianGround.forFrontier(recovered).blockKnown(outside));
    }
}
