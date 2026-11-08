package io.farfrontier.palemirror.frontier.v3.worldgen;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingSiteSurvey;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.persistence.SurveyedTerrainCodec;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SurveyedTerrainTest {
    private static NavigationCell fact(String id,NavigationShape shape,boolean dry) {
        return new NavigationCell(shape,dry,Optional.of(new NavigationBlockState(id,Map.of())));
    }
    private static final List<NavigationCell> PALETTE=List.of(fact("minecraft:stone",NavigationShape.FULL,true),
            fact("minecraft:air",NavigationShape.EMPTY,true),fact("minecraft:water",NavigationShape.EMPTY,false));
    private static SurveyedTerrain.Tile tile() {
        int[] starts=new int[257];short[] ends=new short[256*4],cells=new short[256*4],ground=new short[256];
        for(int c=0;c<256;c++) {
            starts[c]=c*4;
            // Independent lower passage: stone toY1, air1..4, stone4..7, air7..12.
            ends[c*4]=1;ends[c*4+1]=4;ends[c*4+2]=7;ends[c*4+3]=12;
            cells[c*4]=0;cells[c*4+1]=1;cells[c*4+2]=0;cells[c*4+3]=1;ground[c]=6;
        }
        starts[256]=ends.length;return new SurveyedTerrain.Tile(starts,ends,cells,ground);
    }
    private static SurveyedTerrain terrain() { return new SurveyedTerrain(-4,12,PALETTE,Map.of(new Region(-1,0),tile())); }
    @Test void preservesOverhangAndCaveWithoutFillingUnknownColumnsOrHeights() {
        var source=terrain();
        assertThrows(IllegalArgumentException.class,()->new TerrainSurfacePlan(63,Map.of(),Optional.of(source)));
        var plan=TerrainSurfacePlan.surveyed(source);var site=BuildingSiteSurvey.terrain(plan);
        assertEquals(6,plan.supportYAt(-1,0));assertEquals(2,source.supportCandidates(-1,0).size());
        assertEquals(NavigationShape.EMPTY,site.cellAt(new BlockPosition(-1,2,0)).orElseThrow().shape());
        assertEquals(NavigationShape.FULL,site.cellAt(new BlockPosition(-1,5,0)).orElseThrow().shape());
        assertTrue(site.cellAt(new BlockPosition(0,2,0)).isEmpty());assertTrue(source.cellAt(new BlockPosition(-1,12,0)).isEmpty());
        assertTrue(plan.knownSupportYAt(0,0).isEmpty());assertThrows(IllegalArgumentException.class,()->plan.supportYAt(0,0));
        assertThrows(IllegalStateException.class,()->plan.withSurveyedSupport(0,0,63));
        assertTrue(site.uniformClearSite(new io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingVolume(
                new BlockPosition(-16,0,0),new BlockPosition(0,10,16))).isEmpty());
    }
    @Test void explicitUnknownRunsDoNotBecomeAirOrAStandableGround() {
        var original=tile();var cells=original.cells();for(int c=0;c<256;c++)cells[c*4+1]=SurveyedTerrain.UNKNOWN_CELL;
        var source=new SurveyedTerrain(-4,12,PALETTE,Map.of(new Region(0,0),new SurveyedTerrain.Tile(original.starts(),original.ends(),cells,original.ground())));
        assertTrue(source.cellAt(new BlockPosition(0,2,0)).isEmpty());
        assertEquals(source,SurveyedTerrainCodec.decode(SurveyedTerrainCodec.encode(source)));
        short[] grounds=original.ground();grounds[0]=2;
        assertThrows(IllegalArgumentException.class,()->new SurveyedTerrain(-4,12,PALETTE,Map.of(new Region(0,0),
                new SurveyedTerrain.Tile(original.starts(),original.ends(),cells,grounds))));
    }
    @Test void defensiveCopiesAndStableExactRecoveryRejectCorruptionTruncationAndOldGrammar() {
        var source=terrain();var bytes=SurveyedTerrainCodec.encode(source);
        assertEquals(source,SurveyedTerrainCodec.decode(bytes));assertArrayEquals(bytes,SurveyedTerrainCodec.encode(SurveyedTerrainCodec.decode(bytes)));
        var ends=source.tiles().values().iterator().next().ends();ends[0]=12;
        assertEquals(NavigationShape.FULL,source.cellAt(new BlockPosition(-1,0,0)).orElseThrow().shape());
        var old=bytes.clone();old[4]=0;assertThrows(IllegalArgumentException.class,()->SurveyedTerrainCodec.decode(old));
        var corrupt=bytes.clone();corrupt[11]^=1;assertThrows(IllegalArgumentException.class,()->SurveyedTerrainCodec.decode(corrupt));
        assertThrows(IllegalArgumentException.class,()->SurveyedTerrainCodec.decode(Arrays.copyOf(bytes,bytes.length-1)));
        assertThrows(IllegalArgumentException.class,()->SurveyedTerrainCodec.decode(Arrays.copyOf(bytes,bytes.length+1)));
    }
    @Test void incompleteOrAmbiguousColumnsAndForeignPaletteEntriesFailClosed() {
        var original=tile();var ends=original.ends();ends[3]=11;
        assertThrows(IllegalArgumentException.class,()->new SurveyedTerrain(-4,12,PALETTE,Map.of(new Region(0,0),
                new SurveyedTerrain.Tile(original.starts(),ends,original.cells(),original.ground()))));
        var cells=original.cells();cells[0]=55;
        assertThrows(IllegalArgumentException.class,()->new SurveyedTerrain(-4,12,PALETTE,Map.of(new Region(0,0),
                new SurveyedTerrain.Tile(original.starts(),original.ends(),cells,original.ground()))));
        assertThrows(IllegalArgumentException.class,()->new SurveyedTerrain(-4,12,List.of(NavigationCell.SOLID),Map.of(new Region(0,0),original)));
    }
}
