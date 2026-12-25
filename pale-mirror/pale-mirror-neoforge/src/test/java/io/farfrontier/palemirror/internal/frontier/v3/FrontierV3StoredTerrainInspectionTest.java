package io.farfrontier.palemirror.internal.frontier.v3;

import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3StoredTerrainInspectionTest {
    @Test void remoteWorldWritesDoNotInvalidateAnUnchangedRetainedSourceImage() {
        var epochs=new FrontierV3StoredTerrainInspection.Epochs<Object>();
        var level=new Object();var foreignLevel=new Object();var source=new ChunkPos(-4,7);
        var stamp=epochs.stamp(level,source);
        assertSame(stamp,epochs.stamp(level,source));
        for(int x=0;x<10_000;x++)epochs.wrote(level,new ChunkPos(x,0));
        epochs.wrote(foreignLevel,source);
        assertTrue(epochs.current(level,source,stamp),"another column or world cannot starve this source handoff");
        assertEquals(10_000,epochs.epoch(level),"native flush ordering still observes every write");
        assertFalse(epochs.current(foreignLevel,source,stamp));
        epochs.wrote(level,source);
        assertFalse(epochs.current(level,source,stamp),"even an identical newer save invalidates the old read");
        var replacement=epochs.stamp(level,source);
        assertNotSame(stamp,replacement);assertTrue(epochs.current(level,source,replacement));
        epochs.wrote(level,source);
        assertFalse(epochs.current(level,source,replacement));
        assertEquals(10_002,epochs.epoch(level));
    }
}
