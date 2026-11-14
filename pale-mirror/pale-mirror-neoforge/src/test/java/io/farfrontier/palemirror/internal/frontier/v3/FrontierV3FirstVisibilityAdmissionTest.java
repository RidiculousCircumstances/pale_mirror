package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3FirstVisibilityAdmissionTest {

    @Test void admissionIsBoundedByBothReadCountAndTimeButCannotStarveFirstAttempt() {
        var clock = new AtomicLong();
        var timeBudget = new FrontierV3FirstVisibilityBudget(256, 8, 3_000_000, clock::get);
        clock.set(4_000_000);
        assertTrue(timeBudget.takeRead());
        assertTrue(timeBudget.takeWrite(), "an admitted operation may finish its whole safe effect");
        assertFalse(timeBudget.takeRead());
        var countBudget = new FrontierV3FirstVisibilityBudget(2, 8, 3_000_000, () -> 0L);
        assertTrue(countBudget.takeRead()); assertTrue(countBudget.takeRead());
        assertFalse(countBudget.takeRead());
    }

}
