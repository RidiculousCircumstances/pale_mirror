package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.worldgen.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SettlementPavingGeometryTest {
    private static final WorldBounds BOUNDS=new WorldBounds(-16,-16,64,64);
    private static final BlockPosition ROOT=new BlockPosition(0,63,0);
    private static Set<BlockPosition> road() {
        var result=new LinkedHashSet<BlockPosition>();for(int x=0;x<5;x++)result.add(new BlockPosition(x,63,0));return result;
    }
    private static final List<NavigationCell> PALETTE=List.of(new NavigationCell(NavigationShape.FULL,true,Optional.of(new NavigationBlockState("minecraft:stone",Map.of()))),
                new NavigationCell(NavigationShape.EMPTY,true,Optional.of(new NavigationBlockState("minecraft:air",Map.of()))),
                new NavigationCell(NavigationShape.FULL,true,Optional.of(new NavigationBlockState("minecraft:oak_log",Map.of("axis","y")))),
                new NavigationCell(NavigationShape.FULL,true,Optional.of(new NavigationBlockState("minecraft:acacia_leaves",Map.of("distance","1","persistent","false","waterlogged","false")))),
                new NavigationCell(NavigationShape.FULL,true,Optional.of(new NavigationBlockState("minecraft:andesite",Map.of()))),
                new NavigationCell(NavigationShape.EMPTY,false,Optional.of(new NavigationBlockState("minecraft:water",Map.of("level","0")))));
    private static SurveyedTerrain.Tile nativeTile(short bodyId) {
        return nativeTile(Map.of(2*16,bodyId));
    }
    private static SurveyedTerrain.Tile nativeTile(Map<Integer,Short> obstructions) {
        int[] starts=new int[257];var ends=new ArrayList<Short>();var ids=new ArrayList<Short>();short[] ground=new short[256];
        Arrays.fill(ground,(short)63);
        for(int c=0;c<256;c++) {
            short bodyId=obstructions.getOrDefault(c,(short)1);
            starts[c]=ends.size();ends.add((short)64);ids.add((short)0);
            if(bodyId!=1){ends.add((short)67);ids.add(bodyId);}
            ends.add((short)80);ids.add((short)1);
        }
        starts[256]=ends.size();short[] e=new short[ends.size()],v=new short[ids.size()];
        for(int n=0;n<e.length;n++){e[n]=ends.get(n);v[n]=ids.get(n);}
        return new SurveyedTerrain.Tile(55,80,starts,e,v,ground);
    }
    private static TerrainSurfacePlan nativeObstacle(short bodyId) {
        return nativeObstacle(Map.of(2*16,bodyId));
    }
    private static TerrainSurfacePlan nativeObstacle(Map<Integer,Short> obstructions) {
        var tiles=new HashMap<Region,SurveyedTerrain.Tile>();var clear=nativeTile((short)1);
        for(int x=-1;x<=1;x++)for(int z=-1;z<=1;z++)tiles.put(new Region(x,z),clear);
        tiles.put(new Region(0,0),nativeTile(obstructions));
        var data=new SurveyedTerrain(55,80,PALETTE,tiles);
        return TerrainSurfacePlan.surveyed(new WorldTerrainSurvey(WorldTerrainSurvey.Producer.NATIVE_GENERATOR,
                new WorldId("frontier:paving-test"),140,"a".repeat(64),data));
    }
    @Test void disconnectedUnassignedProposalDoesNotBecomeAnAdmittedStreet() {
        var terrain=TerrainSurfacePlan.uniform(63).withSurveyedSupport(2,1,60);var proposed=road();
        var stranded=new BlockPosition(2,60,1);proposed.add(stranded);
        var geometry=new SettlementPavingGeometry(terrain,BOUNDS,List.of(),proposed);
        assertEquals(road(),geometry.component(ROOT));
        assertFalse(geometry.joins(Set.of(stranded),road()),"a required frontage cannot join by height-map adjacency alone");
    }
    @Test void nativeUnknownAndOverheadObstaclesCannotBePavedIntoClearance() {
        for(short blocked: new short[]{SurveyedTerrain.UNKNOWN_CELL,2}) {
            var proposed=road();var geometry=new SettlementPavingGeometry(nativeObstacle(blocked),BOUNDS,List.of(),proposed);
            assertTrue(geometry.component(ROOT).contains(ROOT));
            assertFalse(geometry.component(ROOT).contains(new BlockPosition(2,63,0)));
            assertFalse(geometry.joins(proposed,Set.of(ROOT)));
        }
        var clear=new SettlementPavingGeometry(nativeObstacle((short)1),BOUNDS,List.of(),road());
        assertEquals(road(),clear.component(ROOT));assertTrue(clear.joins(road(),Set.of(ROOT)));
    }
    @Test void explicitFoliagePreparationProvidesTheSameTwoCellClearanceWithoutChangingSourceFacts() {
        var original=nativeObstacle((short)3);
        assertFalse(new SettlementPavingGeometry(original,BOUNDS,List.of(),road()).component(ROOT).contains(new BlockPosition(2,63,0)));
        var admitted=original.withPreparation(InitialSitePreparation.VANILLA_FOLIAGE_V1);
        assertEquals(Set.of(new BlockPosition(2,64,0),new BlockPosition(2,65,0)),InitialPavingPreparation.clearance(admitted,road()));
        assertEquals(road(),new SettlementPavingGeometry(admitted,BOUNDS,List.of(),road()).component(ROOT));
        assertEquals(original.surveyedTerrain(),admitted.surveyedTerrain(),"permission and planned AIR do not rewrite original observations");
        assertEquals("minecraft:acacia_leaves",admitted.surveyedTerrain().orElseThrow().cellAt(new BlockPosition(2,64,0))
                .orElseThrow().observedState().orElseThrow().kind());
    }
    @Test void foliagePermissionDoesNotClearTimberRockWaterOrUnknownCells() {
        for(short obstacle:new short[]{2,4,5,SurveyedTerrain.UNKNOWN_CELL}) {
            var terrain=nativeObstacle(obstacle).withPreparation(InitialSitePreparation.VANILLA_FOLIAGE_V1);
            assertTrue(InitialPavingPreparation.clearance(terrain,road()).isEmpty());
            assertFalse(new SettlementPavingGeometry(terrain,BOUNDS,List.of(),road()).component(ROOT).contains(new BlockPosition(2,63,0)));
        }
        assertThrows(IllegalArgumentException.class,()->TerrainSurfacePlan.uniform(63).withPreparation(InitialSitePreparation.VANILLA_FOLIAGE_V1));
        assertThrows(IllegalArgumentException.class,()->InitialSitePreparation.require(99));
    }
    @Test void vegetationPreparationRemovesTheWholeObservedTrunkBeyondRoadHeadroom() {
        var original=nativeObstacle((short)2);
        var terrain=original.withPreparation(InitialSitePreparation.VANILLA_VEGETATION_V1);
        assertEquals(Set.of(new BlockPosition(2,64,0),new BlockPosition(2,65,0),new BlockPosition(2,66,0)),
                InitialPavingPreparation.clearance(terrain,road()));
        assertEquals(road(),new SettlementPavingGeometry(terrain,BOUNDS,List.of(),road()).component(ROOT));
        assertEquals(original.surveyedTerrain(),terrain.surveyedTerrain());
        for(short obstacle:new short[]{4,5,SurveyedTerrain.UNKNOWN_CELL}) {
            var blocked=nativeObstacle(obstacle).withPreparation(InitialSitePreparation.VANILLA_VEGETATION_V1);
            assertFalse(new SettlementPavingGeometry(blocked,BOUNDS,List.of(),road()).component(ROOT).contains(new BlockPosition(2,63,0)));
        }
    }
    @Test void connectedBranchesAndCanopyAreClearedButAnUnobservedTreeBoundaryRefusesAdmission() {
        var terrain=nativeObstacle(Map.of(2*16,(short)2,3*16,(short)2,4*16,(short)3))
                .withPreparation(InitialSitePreparation.VANILLA_VEGETATION_V1);
        var clearance=InitialPavingPreparation.clearance(terrain,Set.of(ROOT,new BlockPosition(2,63,0)));
        assertTrue(clearance.contains(new BlockPosition(3,66,0)),"connected timber outside road headroom cannot remain floating");
        assertTrue(clearance.contains(new BlockPosition(4,66,0)),"the observed canopy is explicit work, not a random-decay assumption");
        var source=terrain.surveyedTerrain().orElseThrow();var data=source.data();var tiles=new HashMap<>(data.tiles());
        tiles.remove(new Region(0,-1));
        var incomplete=TerrainSurfacePlan.surveyed(new WorldTerrainSurvey(source.producer(),source.worldId(),source.seed(),source.generationSha256(),
                new SurveyedTerrain(data.minY(),data.maxY(),data.palette(),tiles))).withPreparation(InitialSitePreparation.VANILLA_VEGETATION_V1);
        assertThrows(io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingSitePlan.GeometryPending.class,
                ()->InitialPavingPreparation.clearance(incomplete,road()));
    }
}
