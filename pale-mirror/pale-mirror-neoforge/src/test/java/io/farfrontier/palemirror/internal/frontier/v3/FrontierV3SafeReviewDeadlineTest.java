package io.farfrontier.palemirror.internal.frontier.v3;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3SafeReviewDeadlineTest {
    private static FrontierV3SafeReviewDeadline.CriticalPath path(long need, long calculation, long delivery, long reserve) {
        return new FrontierV3SafeReviewDeadline.CriticalPath(need, OptionalLong.of(calculation), OptionalLong.of(delivery), OptionalLong.of(reserve));
    }
    @Test void latestStartSubtractsAllSequentialStagesAndRespectsEarlierReview() {
        var need = path(1200, 40, 150, 30);
        var initial = FrontierV3SafeReviewDeadline.assess(900, List.of(need), 1400, 1300, 1400, 1300);
        assertEquals(980, initial.lastSafeStart().orElseThrow());
        assertTrue(initial.permitsDelay(900));
        var heat = FrontierV3SafeReviewDeadline.assess(930, List.of(need), 1400, 950, 1400, 1300);
        assertEquals(950, heat.lastSafeStart().orElseThrow());
        assertFalse(heat.permitsDelay(950));
        var parallel = FrontierV3SafeReviewDeadline.assess(900, List.of(need, path(1190, 50, 160, 40)), 1400, 1300, 1400, 1300);
        assertEquals(940, parallel.lastSafeStart().orElseThrow());
    }
    @Test void uncertainCompletionAndTooShortAnIntervalPermitNoNewDelay() {
        var unbounded = new FrontierV3SafeReviewDeadline.CriticalPath(1200, OptionalLong.empty(), OptionalLong.of(150), OptionalLong.of(30));
        assertFalse(FrontierV3SafeReviewDeadline.assess(900,List.of(unbounded),1400,1300,1400,1300).permitsDelay(900));
        assertFalse(FrontierV3SafeReviewDeadline.assess(900,List.of(),1400,1300,1400,1300).permitsDelay(900));
        var large = path(1200,Long.MAX_VALUE,Long.MAX_VALUE,Long.MAX_VALUE);
        assertEquals(0, FrontierV3SafeReviewDeadline.assess(900,List.of(large),1400,1300,1400,1300).lastSafeStart().orElseThrow());
        assertThrows(IllegalArgumentException.class, () -> path(1200,-1,150,30));
    }
}
