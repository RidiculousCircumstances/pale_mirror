package io.farfrontier.palemirror.internal.frontier.v3;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3TerrainAtlasTest {
    @Test void neighbouringTilesShareBoundaryHeightsAndNegativeCoordinatesStayNegative() {
        int[] west={10,20,30,40},east={20,50,40,70};
        assertEquals(25,FrontierV3TerrainAtlas.interpolate(west,2,1,.25));
        assertEquals(25,FrontierV3TerrainAtlas.interpolate(east,2,0,.25));
        assertEquals(25,FrontierV3TerrainAtlas.interpolate(west,2,.5,.5));
        assertEquals("128_-1_-2.json",new FrontierV3TerrainAtlas.Tile(128,-1,-2).file());
    }
    @Test void tileEnvelopeRejectsUnexpectedDetailAndIntegerOverflowCoordinates() {
        assertThrows(IllegalArgumentException.class,()->new FrontierV3TerrainAtlas.Tile(1,0,0));
        assertThrows(IllegalArgumentException.class,()->new FrontierV3TerrainAtlas.Tile(128,Integer.MIN_VALUE,0));
        assertThrows(IllegalArgumentException.class,()->new FrontierV3TerrainAtlas.Tile(1024,0,Integer.MAX_VALUE));
    }
}
