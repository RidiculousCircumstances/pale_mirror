package io.farfrontier.palemirror.internal.frontier.v3;

import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3NativeSourceReadinessTest {
    @Test void completedWorkResumesOnceOnlyAfterItsWholeFootprintIsActuallyFull() {
        var readiness = new FrontierV3NativeSourceReadiness();
        var soil = new ChunkPos(-33, 191); var adjacent = new ChunkPos(-32, 191);
        var full = new HashSet<ChunkPos>(); var resumed = new AtomicInteger();
        readiness.await("completed-field-work", Set.of(soil, adjacent), resumed::incrementAndGet);
        readiness.advance(full::contains, budget());
        assertEquals(0, resumed.get(), "a load notification or ticket alone cannot resume source execution");
        full.add(soil); readiness.advance(full::contains, budget());
        assertEquals(0, resumed.get(), "one ready column cannot stand in for the whole footprint");
        full.add(adjacent); readiness.advance(full::contains, budget());
        assertEquals(1, resumed.get(), "readiness must resume completed labour without an unrelated owner change");
        readiness.advance(full::contains, budget());
        assertEquals(1, resumed.get()); assertEquals(0, readiness.pendingColumns());
    }

    @Test void cancelledAndReplacedOperationsCannotReceiveTheLateSourceWake() {
        var readiness = new FrontierV3NativeSourceReadiness();
        var old = new ChunkPos(1, 2); var next = new ChunkPos(3, 4);
        var cancelled = new AtomicInteger(); var replacement = new AtomicInteger(); var neighbour = new AtomicInteger();
        readiness.await("work", Set.of(old), cancelled::incrementAndGet);
        readiness.await("other-worker", Set.of(old), neighbour::incrementAndGet);
        readiness.cancel("work");
        readiness.await("work", Set.of(next), replacement::incrementAndGet);
        readiness.advance(old::equals, budget());
        assertEquals(0, cancelled.get()); assertEquals(0, replacement.get()); assertEquals(1, neighbour.get());
        readiness.advance(next::equals, budget());
        assertEquals(1, replacement.get()); assertEquals(0, cancelled.get());
        readiness.await("closing-world", Set.of(old), cancelled::incrementAndGet);
        readiness.clear(); readiness.advance(column -> true, budget());
        assertEquals(0, cancelled.get()); assertEquals(0, readiness.pendingColumns());
    }

    @Test void unavailableSourceCannotStarveOtherSettlementsAndSharedColumnsAreReadOnce() {
        var readiness = new FrontierV3NativeSourceReadiness();
        var blocked = new ChunkPos(1, 1); var usable = new ChunkPos(2, 2);
        var resumed = new AtomicInteger(); var reads = new AtomicInteger();
        readiness.await("blocked", Set.of(blocked), () -> fail("source not ready"));
        readiness.await("courier", Set.of(usable), resumed::incrementAndGet);
        readiness.await("equipment", Set.of(usable), resumed::incrementAndGet);
        // Each turn can inspect one column. Refreshing the blocked request may
        // not move the other column behind it or create a second subscription.
        for (int turn = 0; turn < 2; turn++) {
            readiness.await("blocked", Set.of(blocked), () -> fail("source not ready"));
            var clock = new AtomicInteger();
            readiness.advance(column -> { reads.incrementAndGet(); return column.equals(usable); },
                    new FrontierV3PhysicalTransitionBudget(1, () -> clock.getAndIncrement()));
        }
        assertEquals(2, resumed.get()); assertEquals(2, reads.get());
        assertEquals(1, readiness.pendingColumns());
    }

    private static FrontierV3PhysicalTransitionBudget budget() {
        return new FrontierV3PhysicalTransitionBudget(1, () -> 0);
    }
}
