package io.farfrontier.palemirror.internal.frontier.v3;

import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class FrontierV3SavedEntityColumnsTest {
    private static java.util.List<ChunkPos> enumerate(Path directory) throws IOException {
        var columns=new java.util.ArrayList<ChunkPos>();
        try(var cursor=FrontierV3SavedEntityColumns.open(directory)) {
            for(var page=cursor.next(64);!page.isEmpty();page=cursor.next(64))columns.addAll(page);
        }
        return java.util.List.copyOf(columns);
    }
    @Test void pagesThroughLargeWorldsAndVanillaEmptyPlaceholders(@TempDir Path directory) throws IOException {
        for(int i=0;i<100;i++)Files.createFile(directory.resolve("r."+i+".-1.mca"));
        var header=ByteBuffer.allocate(8_192);
        for(int slot=0;slot<1_024;slot++)header.putInt(slot*4,0x00000201);
        for(int i=0;i<9;i++)Files.write(directory.resolve("r."+i+".2.mca"),header.array());
        int columns=0;
        var distinct=new java.util.HashSet<ChunkPos>();
        try(var cursor=FrontierV3SavedEntityColumns.open(directory)) {
            for(var page=cursor.next(63);!page.isEmpty();page=cursor.next(63)) {
                assertTrue(page.size()<=63);columns+=page.size();distinct.addAll(page);
            }
        }
        assertEquals(9*1_024,columns);
        assertEquals(columns,distinct.size(),"page boundaries cannot lose or repeat occupied columns");
        assertTrue(distinct.contains(new ChunkPos(0,64)));
        assertTrue(distinct.contains(new ChunkPos(287,95)));
    }
    @Test void enumeratesOnlyOccupiedColumnsIncludingNegativeRegionCoordinates(@TempDir Path directory) throws IOException {
        var header = ByteBuffer.allocate(8_192);
        header.putInt(0, 0x00000201);
        header.putInt(1_023 * 4, 0x00000301);
        Files.write(directory.resolve("r.-1.2.mca"), header.array());
        assertEquals(java.util.List.of(new ChunkPos(-32, 64), new ChunkPos(-1, 95)),
                enumerate(directory));
    }

    @Test void malformedOrTruncatedRegionCannotProveIdentityAbsence(@TempDir Path directory) throws IOException {
        var path = directory.resolve("r.0.0.mca");
        Files.write(path, new byte[4_096]);
        assertThrows(IOException.class, () -> enumerate(directory));
        var header = ByteBuffer.allocate(8_192);
        header.putInt(0, 0x00000101);
        Files.write(path, header.array());
        assertThrows(IOException.class, () -> enumerate(directory));
    }

    @Test void emptyVanillaRegionPlaceholderHasNoOccupiedColumns(@TempDir Path directory) throws IOException {
        Files.createFile(directory.resolve("r.-2.-1.mca"));
        assertEquals(java.util.List.of(), enumerate(directory));
    }
}
