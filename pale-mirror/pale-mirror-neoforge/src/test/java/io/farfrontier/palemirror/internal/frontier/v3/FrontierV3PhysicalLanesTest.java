package io.farfrontier.palemirror.internal.frontier.v3;

import org.junit.jupiter.api.Test;
import java.util.HashSet;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3PhysicalLanesTest {
    @Test void longDurableOrdinaryRoundCannotExpireResponsiveContactWindows() {
        sustainedTraffic(3, 200);
    }
    @Test void sustainedResponsiveTrafficCannotStarveOrdinaryCustodyProgress() {
        sustainedTraffic(200, 3);
    }
    private static void sustainedTraffic(int responseStages, int ordinaryStages) {
        var clock = new AtomicLong();
        var lanes = new FrontierV3PhysicalLanes(clock::get);
        var durable = new AtomicBoolean(true);
        int responsiveTotal = 0, ordinaryTotal = 0;
        for (int tick = 0; tick < 20; tick++) {
            assertTrue(lanes.begin(tick));
            var response = new HashSet<Integer>(); var ordinary = new HashSet<Integer>();
            var beforeWrites = new AtomicInteger();
            java.util.function.IntConsumer fast = stage -> {
                assertTrue(response.add(stage), "a ready callback cannot repeat a native effect");
                beforeWrites.incrementAndGet(); clock.addAndGet(2); durable.set(false);
            };
            java.util.function.IntConsumer slow = stage -> {
                assertTrue(ordinary.add(stage), "ordinary work retains its per-tick admission");
                beforeWrites.incrementAndGet(); clock.addAndGet(3); durable.set(false);
            };
            for (int wake = 0; wake < 12; wake++) {
                int before = beforeWrites.get();
                lanes.run(responseStages, ordinaryStages, durable::get, fast, slow);
                assertEquals(before + 1, beforeWrites.get());
                lanes.run(responseStages, ordinaryStages, durable::get,
                        stage -> fail("responsive work overtook its pending WAL"),
                        stage -> fail("ordinary work overtook its pending WAL"));
                clock.addAndGet(1000); // Idle disk time is not native work or a budget grant.
                durable.set(true);
                assertFalse(lanes.begin(tick), "readiness never invents another native tick");
            }
            assertTrue(response.size() >= 3, "ready reactions cannot wait for a 200-stage ordinary suffix");
            assertTrue(ordinary.size() >= 3, "reserved reaction capacity cannot monopolize native service");
            assertEquals(response.size() * 2L + ordinary.size() * 3L, lanes.elapsed());
            responsiveTotal += response.size(); ordinaryTotal += ordinary.size();
        }
        assertTrue(responsiveTotal >= 60 && ordinaryTotal >= 60);
    }
    @Test void completedServicesCannotReplayOnWorkerReadinessOrReenter() {
        var lanes = new FrontierV3PhysicalLanes(() -> 0L); lanes.begin(7);
        var count = new AtomicInteger();
        lanes.run(1, 1, () -> true, stage -> {
            count.incrementAndGet();
            assertThrows(IllegalStateException.class, () -> lanes.run(1, 1, () -> true, ignored -> {}, ignored -> {}));
        }, stage -> count.incrementAndGet());
        lanes.run(1, 1, () -> true, stage -> fail("repeat"), stage -> fail("repeat"));
        assertEquals(2, count.get());
        assertFalse(lanes.current(8));
    }
}
