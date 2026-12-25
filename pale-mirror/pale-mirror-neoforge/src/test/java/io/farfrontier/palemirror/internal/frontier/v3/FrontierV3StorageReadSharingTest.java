package io.farfrontier.palemirror.internal.frontier.v3;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3StorageReadSharingTest {
    @Test void containerWaveSharesOneImageButAnotherWriteEpochReadsAgain() {
        var reads = new FrontierV3StorageReadSharing<FrontierV3StoredTerrainInspection.ReadKey, String>();
        var key = new FrontierV3StoredTerrainInspection.ReadKey(new ChunkPos(1, 2), new FrontierV3StoredTerrainInspection.ColumnStamp()); var count = new AtomicInteger();
        var pending = new CompletableFuture<String>();
        var first = reads.read(key, () -> { count.incrementAndGet(); return pending; });
        for (int i = 0; i < 2705; i++) assertSame(first, reads.read(key, () -> { throw new AssertionError("duplicate full chunk image"); }));
        pending.complete("saved image");
        assertSame(first, reads.read(key, () -> { throw new AssertionError("live reader lost sharing"); }));
        var newer = reads.read(new FrontierV3StoredTerrainInspection.ReadKey(key.column(), new FrontierV3StoredTerrainInspection.ColumnStamp()), () -> { count.incrementAndGet(); return CompletableFuture.completedFuture("new image"); });
        assertNotSame(first, newer); assertEquals(2, count.get()); assertEquals("new image", newer.join());
    }
    @Test void sharedSnapshotIsolatedFromBothStorageAndConsumerMutation() {
        var raw = new CompoundTag(); raw.putInt("xPos", 1); raw.putInt("zPos", 2); raw.putString("value", "saved");
        var image = new FrontierV3StoredTerrainInspection.Snapshot(new ChunkPos(1, 2), Optional.of(raw), new FrontierV3StoredTerrainInspection.ColumnStamp());
        raw.putString("value", "writer changed"); image.data().orElseThrow().putString("value", "reader changed");
        assertEquals("saved", image.data().orElseThrow().getString("value")); assertTrue(image.hasData());
    }
}
