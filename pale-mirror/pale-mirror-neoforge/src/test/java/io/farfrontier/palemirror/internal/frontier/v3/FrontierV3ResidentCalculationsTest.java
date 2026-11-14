package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3ResidentCalculationsTest {
    @Test @Timeout(10) void ownerPreparationSlicesYieldAndCancellationCannotPublishAContinuation() throws Exception {
        var owner=new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.COMBAT,new SubjectId("settlement:prepared-owner"));
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var calls=new AtomicInteger();
        try(var host=new FrontierV3ResidentCalculations("frontier:prepared-owner",1)) {
            var preparation=host.prepareOwnerSlices(owner,ScheduledExecutionUrgency.COMBAT,()->{
                calls.incrementAndGet();entered.countDown();
                try { release.await(); } catch(InterruptedException failure){throw new AssertionError(failure);}
                return Optional.<Integer>empty();
            }).orElseThrow();
            assertTrue(entered.await(3,TimeUnit.SECONDS));assertTrue(preparation.cancel(false));release.countDown();
            var unrelated=host.prepareOwnerSlices(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.COMBAT,new SubjectId("settlement:other")),ScheduledExecutionUrgency.COMBAT,
                    ()->Optional.of(7)).orElseThrow();
            assertEquals(7,unrelated.get(3,TimeUnit.SECONDS));
            assertThrows(CancellationException.class,preparation::join);
            assertEquals(1,calls.get(),"a cancelled cursor cannot enqueue its next slice");
        } finally { release.countDown(); }
    }
}
