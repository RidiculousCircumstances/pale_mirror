package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3ReviewWakeupTest {
    @Test void earlyUnrelatedWakeupCannotRetireLaterPendingReview() {
        var queue = new FrontierV3DueQueue<CanonicalOwnerId>(Comparator.comparing(CanonicalOwnerId::toString));
        var owner = new CanonicalOwnerId(new WorldId("test:review"),CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY,new SubjectId("settlement:one"));
        queue.schedule(owner,930);
        assertTrue(FrontierV3ReviewWakeup.schedule(owner,900,OptionalLong.of(950),queue::schedule));
        assertEquals(930,queue.deadline(owner).orElseThrow());
        assertEquals(owner,queue.poll(930).orElseThrow());
        assertTrue(FrontierV3ReviewWakeup.schedule(owner,930,OptionalLong.of(950),queue::schedule));
        assertEquals(950,queue.deadline(owner).orElseThrow());
        assertEquals(owner,queue.poll(950).orElseThrow());
        assertFalse(FrontierV3ReviewWakeup.schedule(owner,950,OptionalLong.of(950),queue::schedule));
        assertTrue(queue.deadline(owner).isEmpty());
        assertFalse(FrontierV3ReviewWakeup.schedule(owner,950,OptionalLong.empty(),queue::schedule));
    }
}
