package io.farfrontier.palemirror.internal.frontier.v3;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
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
    @Test void generatorReplacementRetiresOnlyItsDerivedCacheAndMatchingRestartKeepsIt(@TempDir Path directory) throws Exception {
        var world = UUID.randomUUID();
        var tile = directory.resolve("128_-1_-2.json"); var request = directory.resolve("request.json");
        var note = Files.writeString(directory.resolve("operator-notes.json"), "retain");
        Files.writeString(directory.resolve("manifest.json"), "{\"world\":\"" + world + "\",\"generation\":\"before\"}");
        Files.writeString(tile, "old tile"); Files.writeString(request, "old viewport");
        FrontierV3TerrainAtlas.prepareCache(directory, world, "after");
        assertFalse(Files.exists(tile)); assertFalse(Files.exists(request)); assertEquals("retain", Files.readString(note));
        Files.writeString(directory.resolve("manifest.json"), "{\"world\":\"" + world + "\",\"generation\":\"after\"}");
        Files.writeString(tile, "current tile"); Files.writeString(request, "current viewport");
        FrontierV3TerrainAtlas.prepareCache(directory, world, "after");
        assertEquals("current tile", Files.readString(tile)); assertEquals("current viewport", Files.readString(request));
        FrontierV3TerrainAtlas.prepareCache(directory, UUID.randomUUID(), "after");
        assertFalse(Files.exists(tile)); assertFalse(Files.exists(request)); assertTrue(Files.exists(note));
    }
    @Test void staleViewportCannotDisableNewGeneratorAndInvalidCurrentViewportIsRejectedWhole() {
        var world = UUID.randomUUID();
        var request = "{\"world\":\"" + world + "\",\"generation\":\"before\",\"tiles\":[{\"step\":128,\"x\":-1,\"z\":-2}]}";
        assertTrue(FrontierV3TerrainAtlas.requestedTiles(request, world, "after").isEmpty());
        var current = request.replace("before", "after");
        assertEquals(java.util.List.of(new FrontierV3TerrainAtlas.Tile(128, -1, -2)), FrontierV3TerrainAtlas.requestedTiles(current, world, "after"));
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TerrainAtlas.requestedTiles(current.replace("128", "1"), world, "after"));
    }
}
