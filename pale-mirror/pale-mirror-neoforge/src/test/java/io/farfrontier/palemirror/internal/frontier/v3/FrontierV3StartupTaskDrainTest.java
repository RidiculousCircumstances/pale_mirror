package io.farfrontier.palemirror.internal.frontier.v3;

import org.junit.jupiter.api.Test;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3StartupTaskDrainTest {
    @Test void lateProducerCannotChangeTheReasonTheWaitAlreadyCompleted() {
        var pending=new AtomicInteger();var now=new AtomicLong(0);
        var drained=new FrontierV3GenesisChunkWindow.StartupDrainCondition(pending::get,now::get,30);
        assertTrue(drained.getAsBoolean());
        pending.incrementAndGet(); // The callback posts between managedBlock's exit and its caller's decision.
        assertFalse(drained.expired(),"a newly posted callback is not a timed-out previous wait");
        var waiting=new FrontierV3GenesisChunkWindow.StartupDrainCondition(pending::get,now::get,30);
        assertFalse(waiting.getAsBoolean());
        now.set(30);assertTrue(waiting.getAsBoolean());
        pending.set(0); // Conversely, a later consumer cannot erase an observed expiration.
        assertTrue(waiting.expired());
    }
}
