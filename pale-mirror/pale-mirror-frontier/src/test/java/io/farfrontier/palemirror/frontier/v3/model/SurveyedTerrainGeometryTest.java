package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SurveyedTerrainGeometryTest {
    private static FrontierWorldState world() {
        int[] starts=new int[257];short[] ends=new short[512],cells=new short[512],ground=new short[256];
        for(int i=0;i<256;i++) { starts[i]=i*2;ends[i*2]=64;ends[i*2+1]=320;cells[i*2+1]=1;ground[i]=63; }
        starts[256]=512;
        var tile=new SurveyedTerrain.Tile(starts,ends,cells,ground);
        var rules=FrontierRulesets.production();var bounds=rules.worldLayout().bounds();var tiles=new HashMap<Region,SurveyedTerrain.Tile>();
        for(int x=bounds.minX()>>4;x<bounds.maxXExclusive()>>4;x++)for(int z=bounds.minZ()>>4;z<bounds.maxZExclusive()>>4;z++)tiles.put(new Region(x,z),tile);
        var palette=List.of(new NavigationCell(NavigationShape.FULL,true,Optional.of(new NavigationBlockState("minecraft:stone",Map.of()))),
                new NavigationCell(NavigationShape.EMPTY,true,Optional.of(new NavigationBlockState("minecraft:air",Map.of()))));
        var source=new SurveyedTerrain(-64,320,palette,tiles);
        return FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:surveyed-geometry"),140L,rules,TerrainSurfacePlan.surveyed(source)));
    }
    @Test void authoredWallsSupersedePristineSurveyButCurrentObservationAndUnknownStillWinAfterRestart() {
        var state=world();var building=state.bootstrap().settlements().getFirst().structures().getFirst();
        var wall=io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingSpatialPlan.of(building).blocks().values().stream()
                .filter(c->c.material() instanceof StructureMaterial.Authored a && !a.emptySpace() && c.position().y()>64)
                .sorted(Comparator.comparingInt(c->c.position().y())).findFirst().orElseThrow().position();
        var current=KnownPedestrianGround.forFrontier(state);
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
