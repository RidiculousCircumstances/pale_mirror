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
        starts[256]=ends.length;return new SurveyedTerrain.Tile(-4,12,starts,ends,cells,ground);
    }
    private static SurveyedTerrain terrain() { return new SurveyedTerrain(-4,12,PALETTE,Map.of(new Region(-1,0),tile())); }
    @Test void negativeAxesKeepDistinctTilesAndMissingNeighboursStayUnknown() {
        var original=tile(); var wet=original.cells();
        for(int c=0;c<256;c++)wet[c*4+1]=2;
        var source=new SurveyedTerrain(-4,12,PALETTE,Map.of(new Region(-1,0),original,new Region(0,-1),
                new SurveyedTerrain.Tile(-4,12,original.starts(),original.ends(),wet,original.ground())));
        assertEquals(PALETTE.get(1),source.cellAt(new BlockPosition(-1,2,0)).orElseThrow());
        assertEquals(PALETTE.get(2),source.cellAt(new BlockPosition(0,2,-1)).orElseThrow());
        assertTrue(source.cellAt(new BlockPosition(-17,2,0)).isEmpty());
        assertTrue(source.cellAt(new BlockPosition(-1,-5,0)).isEmpty());
        assertTrue(source.cellAt(new BlockPosition(0,2,0)).isEmpty());
    }
    @Test void earthworksChangeOnlyTheNamedCellsAndCanBeReadBackAsADifference() {
        var source=terrain();var dirt=fact("minecraft:dirt",NavigationShape.FULL,true);
        // A cut of one column to height 5 and a fill of its neighbour to height 8, over the same cave.
        var works=Map.of(new BlockPosition(-1,6,0),PALETTE.get(1),new BlockPosition(-2,7,0),dirt,new BlockPosition(-2,8,0),PALETTE.get(0));
        var worked=source.worked(works,Map.of(new TerrainColumn(-1,0),5,new TerrainColumn(-2,0),8));
        assertEquals(5,worked.groundAt(-1,0).orElseThrow());assertEquals(8,worked.groundAt(-2,0).orElseThrow());assertEquals(6,worked.groundAt(-3,0).orElseThrow());
        for(int x=-16;x<0;x++)for(int z=0;z<16;z++)for(int y=-4;y<12;y++) {
            var p=new BlockPosition(x,y,z);
            assertEquals(works.containsKey(p)?Optional.of(works.get(p)):source.cellAt(p),worked.cellAt(p),p.toString());
        }
        assertEquals(works,worked.worksSince(source));assertTrue(source.worksSince(source).isEmpty());
        assertEquals(worked,SurveyedTerrainCodec.decode(SurveyedTerrainCodec.encode(worked)));
        assertThrows(IllegalArgumentException.class,()->source.worked(Map.of(new BlockPosition(0,2,0),dirt),Map.of()));
    }
    @Test void assemblyRemapsPalettesWithoutLosingCavesUnknownsOrClimateAndRejectsOverlap() {
        var source=terrain();var original=tile();var reverse=List.of(PALETTE.get(1),PALETTE.get(0),PALETTE.get(2));
        var remapped=original.cells();for(int n=0;n<remapped.length;n++)remapped[n]=(short)(1-remapped[n]);
        var other=new SurveyedTerrain(-4,12,reverse,Map.of(new Region(0,0),new SurveyedTerrain.Tile(-4,12,
                original.starts(),original.ends(),remapped,original.ground())));
        var builder=new SurveyedTerrain.Builder(-4,12);builder.add(source);builder.add(other);
        var merged=builder.build();assertEquals(2,merged.tiles().size());
        for(int y=-4;y<12;y++)assertEquals(source.cellAt(new BlockPosition(-1,y,0)),merged.cellAt(new BlockPosition(0,y,0)));
        assertEquals(merged,SurveyedTerrainCodec.decode(SurveyedTerrainCodec.encode(merged)));
        assertThrows(IllegalArgumentException.class,()->builder.add(other));
        assertEquals(merged,builder.build());
        assertThrows(IllegalArgumentException.class,()->new SurveyedTerrain.Builder(0,12).add(source));
    }
    @Test void preservesOverhangAndCaveWithoutFillingUnknownColumnsOrHeights() {
        var source=terrain();var owned=new WorldTerrainSurvey(WorldTerrainSurvey.Producer.NATIVE_GENERATOR,
                new io.farfrontier.palemirror.frontier.v3.api.WorldId("frontier:terrain-test"),140L,"a".repeat(64),source);
        assertThrows(IllegalArgumentException.class,()->new TerrainSurfacePlan(63,Map.of(),Optional.of(owned)));
        var plan=TerrainSurfacePlan.surveyed(owned);var site=BuildingSiteSurvey.terrain(plan);
        assertTrue(source.supportColumnKnown(-1,0));assertFalse(source.supportColumnKnown(0,0));
        assertEquals(6,plan.supportYAt(-1,0));assertEquals(2,source.supportCandidates(-1,0).size());
        assertEquals(NavigationShape.EMPTY,site.cellAt(new BlockPosition(-1,2,0)).orElseThrow().shape());
        assertEquals(NavigationShape.FULL,site.cellAt(new BlockPosition(-1,5,0)).orElseThrow().shape());
        assertTrue(site.cellAt(new BlockPosition(0,2,0)).isEmpty());assertTrue(source.cellAt(new BlockPosition(-1,12,0)).isEmpty());
        assertTrue(plan.knownSupportYAt(0,0).isEmpty());assertThrows(IllegalArgumentException.class,()->plan.supportYAt(0,0));
        assertThrows(IllegalStateException.class,()->plan.withSurveyedSupport(0,0,63));
        assertTrue(site.uniformClearSite(new io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingVolume(
                new BlockPosition(-16,0,0),new BlockPosition(0,10,16))).isEmpty());
    }
    @Test void unobservedDepthBelowTheNativeSurfaceBandNeverBecomesSolidTerrain() {
        var original=tile();
        var source=new SurveyedTerrain(-4,12,PALETTE,Map.of(new Region(0,0),
                new SurveyedTerrain.Tile(0,12,original.starts(),original.ends(),original.cells(),original.ground())));
        assertFalse(source.supportColumnKnown(0,0),"a partial-height tile is not a complete support catalogue");
        assertTrue(source.cellAt(new BlockPosition(0,-1,0)).isEmpty());
        assertEquals(NavigationShape.FULL,source.cellAt(new BlockPosition(0,0,0)).orElseThrow().shape());
        var recovered=SurveyedTerrainCodec.decode(SurveyedTerrainCodec.encode(source));
        assertEquals(source,recovered);assertTrue(recovered.cellAt(new BlockPosition(0,-1,0)).isEmpty());
    }
    @Test void explicitUnknownRunsDoNotBecomeAirOrAStandableGround() {
        var original=tile();var cells=original.cells();for(int c=0;c<256;c++)cells[c*4+1]=SurveyedTerrain.UNKNOWN_CELL;
        var source=new SurveyedTerrain(-4,12,PALETTE,Map.of(new Region(0,0),new SurveyedTerrain.Tile(-4,12,original.starts(),original.ends(),cells,original.ground())));
        assertFalse(source.supportColumnKnown(0,0),"an explicit unknown run revokes full-column knowledge");
        assertTrue(source.cellAt(new BlockPosition(0,2,0)).isEmpty());
        assertEquals(source,SurveyedTerrainCodec.decode(SurveyedTerrainCodec.encode(source)));
        short[] grounds=original.ground();grounds[0]=2;
        assertThrows(IllegalArgumentException.class,()->new SurveyedTerrain(-4,12,PALETTE,Map.of(new Region(0,0),
                new SurveyedTerrain.Tile(-4,12,original.starts(),original.ends(),cells,grounds))));
    }
    @Test void defensiveCopiesAndStableExactRecoveryRejectCorruptionTruncationAndOldGrammar() {
        var source=terrain();var bytes=SurveyedTerrainCodec.encode(source);
        var mutableTiles=new HashMap<>(source.tiles());
        var copied=new SurveyedTerrain(source.minY(),source.maxY(),source.palette(),mutableTiles);
        mutableTiles.clear();assertEquals(source,copied);
        assertArrayEquals(bytes,SurveyedTerrainCodec.encode(copied));
        assertThrows(UnsupportedOperationException.class,()->copied.tiles().clear());
        assertEquals(source,SurveyedTerrainCodec.decode(bytes));assertArrayEquals(bytes,SurveyedTerrainCodec.encode(SurveyedTerrainCodec.decode(bytes)));
        var ends=source.tiles().values().iterator().next().ends();ends[0]=12;
        assertEquals(NavigationShape.FULL,source.cellAt(new BlockPosition(-1,0,0)).orElseThrow().shape());
        var old=bytes.clone();old[4]=0;assertThrows(IllegalArgumentException.class,()->SurveyedTerrainCodec.decode(old));
        var corrupt=bytes.clone();corrupt[11]^=1;assertThrows(IllegalArgumentException.class,()->SurveyedTerrainCodec.decode(corrupt));
        assertThrows(IllegalArgumentException.class,()->SurveyedTerrainCodec.decode(Arrays.copyOf(bytes,bytes.length-1)));
        assertThrows(IllegalArgumentException.class,()->SurveyedTerrainCodec.decode(Arrays.copyOf(bytes,bytes.length+1)));
    }
    @Test void climateBelongsToExactSurveyedGroundAndSurvivesRecoveryWithoutBiomeNameInference() {
        var original=tile();short[] ids=new short[256];ids[1]=SurveyedTerrain.UNKNOWN_CELL;
        var climate=new SurfaceClimate("external:arbitrary_name",700,500,true,false);
        var source=new SurveyedTerrain(-4,12,PALETTE,List.of(climate),Map.of(new Region(0,0),
                new SurveyedTerrain.Tile(-4,12,original.starts(),original.ends(),original.cells(),original.ground(),ids)));
        assertEquals(climate,source.climateAt(SurfaceAnchor.at(0,6,0)).orElseThrow());
        assertTrue(source.climateAt(SurfaceAnchor.at(0,5,0)).isEmpty());
        assertTrue(source.climateAt(SurfaceAnchor.at(0,6,1)).isEmpty());
        assertTrue(source.climateAt(SurfaceAnchor.at(16,6,0)).isEmpty());
        assertEquals(source,SurveyedTerrainCodec.decode(SurveyedTerrainCodec.encode(source)));
        var arid=new SurfaceClimate("terralith:steppe",400,-500,true,false);
        var signed=new SurveyedTerrain(source.minY(),source.maxY(),source.palette(),List.of(arid),source.tiles());
        assertEquals(arid,SurveyedTerrainCodec.decode(SurveyedTerrainCodec.encode(signed)).climateAt(SurfaceAnchor.at(0,6,0)).orElseThrow());
        var old=SurveyedTerrainCodec.encode(source);old[4]=1;
        assertThrows(IllegalArgumentException.class,()->SurveyedTerrainCodec.decode(old));
        ids[2]=2;
        assertThrows(IllegalArgumentException.class,()->new SurveyedTerrain(-4,12,PALETTE,List.of(climate),Map.of(new Region(0,0),
                new SurveyedTerrain.Tile(-4,12,original.starts(),original.ends(),original.cells(),original.ground(),ids))));
    }
    @Test void incompleteOrAmbiguousColumnsAndForeignPaletteEntriesFailClosed() {
        var original=tile();var ends=original.ends();ends[3]=11;
        assertThrows(IllegalArgumentException.class,()->new SurveyedTerrain(-4,12,PALETTE,Map.of(new Region(0,0),
                new SurveyedTerrain.Tile(-4,12,original.starts(),ends,original.cells(),original.ground()))));
        var cells=original.cells();cells[0]=55;
        assertThrows(IllegalArgumentException.class,()->new SurveyedTerrain(-4,12,PALETTE,Map.of(new Region(0,0),
                new SurveyedTerrain.Tile(-4,12,original.starts(),original.ends(),cells,original.ground()))));
        assertThrows(IllegalArgumentException.class,()->new SurveyedTerrain(-4,12,List.of(NavigationCell.SOLID),Map.of(new Region(0,0),original)));
    }
}
